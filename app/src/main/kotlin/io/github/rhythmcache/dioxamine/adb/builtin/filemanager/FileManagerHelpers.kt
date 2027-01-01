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
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException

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
        val shutdownStream = AdbFileManagerStream(client.open("localabstract:dxls"))
        withStreamCloseOnCancel(shutdownStream) {
            val req = JSONObject().put("cmd", "shutdown").toString() + "\n"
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
                val assetPath = "dxls/dxls-$abi"
                context.assets.open(assetPath).use { input ->
                    client.sync.push(input, "${Constants.DEVICE_TMP_DIR}/dxls", mode = 493) // 493 = octal 0755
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
            val pingStream = openStream("localabstract:dxls")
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

            val chmodStream = openStream("shell:chmod 755 ${Constants.DEVICE_TMP_DIR}/dxls")
            chmodStream.close()

            daemonScope.launch(Dispatchers.IO) {
                try {
                    val daemonExecStream = openStream("shell:${Constants.DEVICE_TMP_DIR}/dxls")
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
                    val testStream = openStream("localabstract:dxls")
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

        val stream = openStream("localabstract:dxls")
        val sb = withStreamCloseOnCancel(stream) {
            val jsonReq = JSONObject().put("cmd", "list").put("path", cmdPath).toString() + "\n"
            stream.write(jsonReq.toByteArray(Charsets.UTF_8))

            val buf = ByteArray(16384)
            val builder = StringBuilder()
            while (currentCoroutineContext().isActive) {
                val n = stream.read(buf)
                if (n == -1) break
                builder.append(String(buf, 0, n, Charsets.UTF_8))
                if (builder.contains("\"type\":\"done\"")) break
            }
            builder
        }

        val rawLines = sb.toString().lines()
        val parsedItems = mutableListOf<RemoteFileItem>()
        var isWritable = true
        var metaError: String? = null

        for (line in rawLines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            try {
                val json = JSONObject(trimmed)
                when (json.optString("type")) {
                    "meta" -> {
                        val readable = json.optBoolean("readable", true)
                        isWritable = json.optBoolean("writable", true)
                        if (!readable) {
                            metaError = "Permission Denied: Directory is not readable"
                        } else if (!json.isNull("error")) {
                            metaError = json.optString("error")
                        }
                    }
                    "entry" -> {
                        val name = json.getString("name")
                        val ftype = json.getString("ftype")
                        val isDir = ftype == "dir"
                        val isSym = ftype == "symlink"
                        val targetIsDir = json.optBoolean("target_is_dir", isDir)
                        val size = json.optLong("size", 0L)
                        val mtime = json.optLong("mtime", 0L)
                        val mode = json.optString("mode", "")
                        val symlinkTarget = if (!json.isNull("symlink_target")) json.optString("symlink_target") else null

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
                        val name = json.optString("name", "")
                        val err = json.optString("error", "Access Error")
                        if (name.isNotEmpty()) {
                            val fullPath = if (cmdPath == "/") "/$name" else "$cmdPath/$name"
                            parsedItems.add(
                                RemoteFileItem(
                                    name = name,
                                    path = fullPath,
                                    isDirectory = false,
                                    hasWarnError = true,
                                    warnErrorMsg = err
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
            }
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
