package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

import android.content.Context
import android.net.Uri
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.core.Constants
import io.github.rhythmcache.dioxamine.core.shellQuote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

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

    suspend fun shutdownDxlsDaemon(client: AdbClient) {
        val shutdownStream = client.open("localabstract:dxls")
        val req = JSONObject().put("cmd", "shutdown").toString() + "\n"
        shutdownStream.write(req.toByteArray(Charsets.UTF_8))
        shutdownStream.close()
    }

    suspend fun ensureDxlsDaemon(
        context: Context,
        client: AdbClient,
        daemonScope: CoroutineScope
    ): Boolean {
        var daemonReady = false
        try {
            val pingStream = client.open("localabstract:dxls")
            pingStream.close()
            daemonReady = true
        } catch (_: Exception) {
        }

        if (!daemonReady) {
            val abiStream = client.open("shell:getprop ro.product.cpu.abi")
            val buf = ByteArray(128)
            val n = abiStream.read(buf)
            val rawAbi = if (n > 0) String(buf, 0, n, Charsets.UTF_8).trim() else "arm64-v8a"
            abiStream.close()

            val abi = when {
                rawAbi.startsWith("arm64") || rawAbi.contains("aarch64") -> "arm64-v8a"
                rawAbi.startsWith("arm") || rawAbi.contains("v7a") -> "armeabi-v7a"
                rawAbi.contains("x86_64") -> "x86_64"
                rawAbi.contains("x86") -> "x86"
                else -> "arm64-v8a"
            }

            val assetPath = "dxls/dxls-$abi"
            context.assets.open(assetPath).use { input ->
                client.sync.push(input, "${Constants.DEVICE_TMP_DIR}/dxls", mode = 493) // 493 = octal 0755
            }

            val chmodStream = client.open("shell:chmod 755 ${Constants.DEVICE_TMP_DIR}/dxls")
            chmodStream.close()

            daemonScope.launch(Dispatchers.IO) {
                runCatching {
                    val daemonExecStream = client.open("shell:${Constants.DEVICE_TMP_DIR}/dxls")
                    val readBuf = ByteArray(1024)
                    while (daemonExecStream.read(readBuf) != -1) {
                    }
                    daemonExecStream.close()
                }
            }

            for (i in 1..10) {
                delay(100)
                try {
                    val testStream = client.open("localabstract:dxls")
                    testStream.close()
                    daemonReady = true
                    break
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
        val cleanPath = targetPath.trimEnd('/')
        val cmdPath = if (cleanPath.isEmpty()) "/" else cleanPath

        val stream = client.open("localabstract:dxls")
        val jsonReq = JSONObject().put("cmd", "list").put("path", cmdPath).toString() + "\n"
        stream.write(jsonReq.toByteArray(Charsets.UTF_8))

        val buf = ByteArray(16384)
        val sb = StringBuilder()
        while (true) {
            val n = stream.read(buf)
            if (n == -1) break
            sb.append(String(buf, 0, n, Charsets.UTF_8))
            if (sb.contains("\"type\":\"done\"")) break
        }
        stream.close()

        val rawLines = sb.toString().lines()
        val parsedItems = mutableListOf<RemoteFileItem>()
        var isWritable = true
        var metaError: String? = null

        for (line in rawLines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            runCatching {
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
        context.contentResolver.openInputStream(uri)?.use { inputStream ->
            client.sync.push(
                input = inputStream,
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
        context.contentResolver.openOutputStream(uri)?.use { outputStream ->
            client.sync.pull(
                remotePath = remotePath,
                output = outputStream,
                onProgress = onProgress
            )
        }
    }

    suspend fun createFolder(client: AdbClient, targetPath: String) {
        val stream = client.open("shell:${buildCreateFolderCommand(targetPath)}")
        stream.close()
    }

    suspend fun renameItem(client: AdbClient, oldPath: String, newPath: String) {
        val stream = client.open("shell:${buildRenameCommand(oldPath, newPath)}")
        stream.close()
    }

    suspend fun deleteItem(client: AdbClient, targetPath: String) {
        val stream = client.open("shell:${buildDeleteCommand(targetPath)}")
        stream.close()
    }
}
