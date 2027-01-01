package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

import android.content.Context
import android.net.Uri
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.adb.AdbStream
import io.github.rhythmcache.dioxamine.core.Constants
import io.github.rhythmcache.dioxamine.core.executeShellResult
import io.github.rhythmcache.dioxamine.core.shellQuote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException

internal class DxlsDaemonConnectionException : IOException()
internal class DirectoryNotReadableException : IOException()

internal interface FileManagerStream : Closeable {
    suspend fun read(buffer: ByteArray): Int
    suspend fun write(data: ByteArray)
}

private class AdbFileManagerStream(private val delegate: AdbStream) : FileManagerStream {
    override suspend fun read(buffer: ByteArray): Int = delegate.read(buffer)
    override suspend fun write(data: ByteArray) {
        delegate.write(data)
    }

    override fun close() = delegate.close()
}

internal data class DirectoryListingResult(
    val currentPath: String,
    val items: List<RemoteFileItem>,
    val isDirectoryWritable: Boolean
)

internal object FileManagerHelpers {

    fun buildCreateFolderCommand(targetPath: String): String =
        "mkdir -p ${shellQuote(targetPath)}"

    fun buildRenameCommand(oldPath: String, newPath: String): String =
        "mv ${shellQuote(oldPath)} ${shellQuote(newPath)}"

    fun buildDeleteCommand(targetPath: String): String =
        "rm -rf ${shellQuote(targetPath)}"

    private suspend inline fun <T> withStreamCloseOnCancel(
        stream: Closeable,
        crossinline block: suspend () -> T
    ): T {
        return try {
            coroutineScope {
                val closer = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        runCatching { stream.close() }
                    }
                }
                try {
                    block()
                } finally {
                    closer.cancel()
                    runCatching { stream.close() }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            throw e
        }
    }

    suspend fun shutdownDxlsDaemon(client: AdbClient) {
        val shutdownStream = AdbFileManagerStream(client.open(Constants.DXLS_SOCKET_SERVICE))
        withStreamCloseOnCancel(shutdownStream) {
            val req = buildJsonObject { put("cmd", "shutdown") }.toString() + "\n"
            shutdownStream.write(req.toByteArray(Charsets.UTF_8))
        }
    }

    suspend fun ensureDxlsDaemon(
        context: Context,
        client: AdbClient,
        daemonScope: CoroutineScope
    ): Boolean {
        return ensureDxlsDaemon(
            openStream = { service -> AdbFileManagerStream(client.open(service)) },
            pushBinary = { abi ->
                val assetPath = "${Constants.DXLS_ASSET_PREFIX}$abi"
                context.assets.open(assetPath).use { input ->
                    client.sync.push(input, Constants.DXLS_REMOTE_PATH, mode = 493) // 493 = octal 0755
                }
            },
            daemonScope = daemonScope
        )
    }

    internal suspend fun ensureDxlsDaemon(
        openStream: suspend (String) -> FileManagerStream,
        pushBinary: suspend (String) -> Unit,
        daemonScope: CoroutineScope
    ): Boolean {
        var daemonReady = false
        try {
            val pingStream = openStream(Constants.DXLS_SOCKET_SERVICE)
            pingStream.close()
            daemonReady = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        if (!daemonReady) {
            val abiStream = openStream("shell:getprop ro.product.cpu.abi")
            val rawAbi = withStreamCloseOnCancel(abiStream) {
                val buf = ByteArray(128)
                val n = abiStream.read(buf)
                if (n > 0) String(buf, 0, n, Charsets.UTF_8).trim() else "arm64-v8a"
            }

            val abi = when {
                rawAbi.startsWith("arm64") || rawAbi.contains("aarch64") -> "arm64-v8a"
                rawAbi.startsWith("arm") || rawAbi.contains("v7a") -> "armeabi-v7a"
                rawAbi.contains("x86_64") -> "x86_64"
                rawAbi.contains("x86") -> "x86"
                else -> "arm64-v8a"
            }

            pushBinary(abi)

            val chmodStream = openStream("shell:chmod 755 ${Constants.DXLS_REMOTE_PATH}")
            chmodStream.close()

            daemonScope.launch(Dispatchers.IO) {
                try {
                    val daemonExecStream = openStream("shell:${Constants.DXLS_REMOTE_PATH}")
                    withStreamCloseOnCancel(daemonExecStream) {
                        val readBuf = ByteArray(1024)
                        while (currentCoroutineContext().isActive && daemonExecStream.read(readBuf) != -1) {
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }

            for (i in 1..10) {
                delay(100)
                try {
                    val testStream = openStream(Constants.DXLS_SOCKET_SERVICE)
                    testStream.close()
                    daemonReady = true
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }

        return daemonReady
    }

    suspend fun listDirectory(
        client: AdbClient,
        targetPath: String
    ): DirectoryListingResult {
        return listDirectory(
            openStream = { service -> AdbFileManagerStream(client.open(service)) },
            targetPath = targetPath
        )
    }

    internal suspend fun listDirectory(
        openStream: suspend (String) -> FileManagerStream,
        targetPath: String
    ): DirectoryListingResult {
        val cleanPath = targetPath.trimEnd('/')
        val cmdPath = if (cleanPath.isEmpty()) "/" else cleanPath

        val parsedItems = mutableListOf<RemoteFileItem>()
        var isWritable = true
        var metaNotReadable = false
        var metaError: String? = null

        fun handleJsonLine(rawLine: String): Boolean {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return false
            try {
                val json = Json.parseToJsonElement(trimmed).jsonObject
                when (json["type"]?.jsonPrimitive?.contentOrNull) {
                    "meta" -> {
                        val readable = json["readable"]?.jsonPrimitive?.booleanOrNull ?: true
                        isWritable = json["writable"]?.jsonPrimitive?.booleanOrNull ?: true
                        val errEl = json["error"]
                        if (!readable) {
                            metaNotReadable = true
                        } else if (errEl != null && errEl !is JsonNull) {
                            metaError = errEl.jsonPrimitive.contentOrNull
                        }
                    }
                    "entry" -> {
                        val name = json["name"]?.jsonPrimitive?.content ?: return false
                        val ftype = json["ftype"]?.jsonPrimitive?.content ?: return false
                        val isDir = ftype == "dir"
                        val isSym = ftype == "symlink"
                        val targetIsDir = json["target_is_dir"]?.jsonPrimitive?.booleanOrNull ?: isDir
                        val size = json["size"]?.jsonPrimitive?.longOrNull ?: 0L
                        val mtime = json["mtime"]?.jsonPrimitive?.longOrNull ?: 0L
                        val mode = json["mode"]?.jsonPrimitive?.contentOrNull ?: ""
                        val symEl = json["symlink_target"]
                        val symlinkTarget = if (symEl != null && symEl !is JsonNull) symEl.jsonPrimitive.contentOrNull else null

                        val fullPath = if (cmdPath == "/") "/$name" else "$cmdPath/$name"
                        parsedItems.add(
                            RemoteFileItem(
                                name = name,
                                path = fullPath,
                                isDirectory = targetIsDir,
                                isSymlink = isSym,
                                size = size,
                                permissions = mode,
                                mtime = mtime,
                                symlinkTarget = symlinkTarget
                            )
                        )
                    }
                    "warn" -> {
                        val name = json["name"]?.jsonPrimitive?.contentOrNull ?: ""
                        val errEl = json["error"]
                        val err = if (errEl != null && errEl !is JsonNull) errEl.jsonPrimitive.contentOrNull else null
                        if (name.isNotEmpty()) {
                            val fullPath = if (cmdPath == "/") "/$name" else "$cmdPath/$name"
                            parsedItems.add(
                                RemoteFileItem(
                                    name = name,
                                    path = fullPath,
                                    isDirectory = false,
                                    hasWarnError = true,
                                    warnErrorMsg = err?.takeIf { it.isNotBlank() }
                                )
                            )
                        }
                    }
                    "done" -> return true
                }
            } catch (_: Exception) {
            }
            return false
        }

        val stream = openStream(Constants.DXLS_SOCKET_SERVICE)
        withStreamCloseOnCancel(stream) {
            val jsonReq = buildJsonObject {
                put("cmd", "list")
                put("path", cmdPath)
            }.toString() + "\n"
            stream.write(jsonReq.toByteArray(Charsets.UTF_8))

            val buf = ByteArray(16384)
            val lineBuffer = ByteArrayOutputStream()
            var done = false
            while (currentCoroutineContext().isActive && !done) {
                val n = stream.read(buf)
                if (n == -1) break
                for (i in 0 until n) {
                    val b = buf[i]
                    if (b == '\n'.code.toByte()) {
                        val line = String(lineBuffer.toByteArray(), Charsets.UTF_8)
                        lineBuffer.reset()
                        if (handleJsonLine(line)) {
                            done = true
                            break
                        }
                    } else {
                        lineBuffer.write(b.toInt())
                    }
                }
            }
            if (!done && lineBuffer.size() > 0) {
                handleJsonLine(String(lineBuffer.toByteArray(), Charsets.UTF_8))
            }
        }

        if (metaNotReadable) {
            throw DirectoryNotReadableException()
        }
        if (metaError != null) {
            throw Exception(metaError)
        }

        val sorted = parsedItems.sortedWith(
            compareByDescending<RemoteFileItem> { it.isDirectory }.thenBy { it.name.lowercase() }
        )

        val finalList = mutableListOf<RemoteFileItem>()
        if (cmdPath != "/") {
            val parentPath = if (cmdPath.substringBeforeLast('/').isEmpty()) "/" else cmdPath.substringBeforeLast('/')
            finalList.add(
                RemoteFileItem(
                    name = "..",
                    path = parentPath,
                    isDirectory = true,
                    isParentDir = true
                )
            )
        }
        finalList.addAll(sorted)

        return DirectoryListingResult(
            currentPath = cmdPath,
            items = finalList,
            isDirectoryWritable = isWritable
        )
    }

    suspend fun pushFile(
        context: Context,
        client: AdbClient,
        uri: Uri,
        remotePath: String,
        onProgress: (Long) -> Unit
    ) {
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Failed to open input stream for $uri")
        inputStream.use { stream ->
            client.sync.push(
                input = stream,
                remotePath = remotePath,
                onProgress = onProgress
            )
        }
    }

    suspend fun pullFile(
        context: Context,
        client: AdbClient,
        remotePath: String,
        uri: Uri,
        onProgress: (Long) -> Unit
    ) {
        val outputStream = context.contentResolver.openOutputStream(uri)
            ?: throw IOException("Failed to open output stream for $uri")
        outputStream.use { stream ->
            client.sync.pull(
                remotePath = remotePath,
                output = stream,
                onProgress = onProgress
            )
        }
    }

    suspend fun createFolder(client: AdbClient, supportsShellV2: Boolean, targetPath: String) {
        val res = client.executeShellResult(buildCreateFolderCommand(targetPath), supportsShellV2)
        if (!res.isSuccess) {
            throw IOException(res.output.trim().ifBlank { "mkdir failed (exit ${res.exitCode})" })
        }
    }

    suspend fun renameItem(client: AdbClient, supportsShellV2: Boolean, oldPath: String, newPath: String) {
        val res = client.executeShellResult(buildRenameCommand(oldPath, newPath), supportsShellV2)
        if (!res.isSuccess) {
            throw IOException(res.output.trim().ifBlank { "mv failed (exit ${res.exitCode})" })
        }
    }

    suspend fun deleteItem(client: AdbClient, supportsShellV2: Boolean, targetPath: String) {
        val res = client.executeShellResult(buildDeleteCommand(targetPath), supportsShellV2)
        if (!res.isSuccess) {
            throw IOException(res.output.trim().ifBlank { "rm failed (exit ${res.exitCode})" })
        }
    }
}
