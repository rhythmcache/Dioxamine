package io.github.rhythmcache.dioxamine.adb.builtin.packagemanager

import android.content.Context
import android.net.Uri
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.core.AppLogger
import io.github.rhythmcache.dioxamine.core.Constants
import io.github.rhythmcache.dioxamine.core.FileUtils
import io.github.rhythmcache.dioxamine.core.LONG_SHELL_TIMEOUT_MS
import io.github.rhythmcache.dioxamine.core.executeShell
import io.github.rhythmcache.dioxamine.core.shellQuote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal object PackageManagerHelpers {
    suspend fun pullPackage(
        context: Context,
        client: AdbClient,
        app: AppPackageItem,
        uri: Uri
    ) {
        if (!app.hasSplits) {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                client.sync.pull(remotePath = app.sourceDir, output = out)
            }
        } else {
            val tempDir = File(context.cacheDir, "pull_${app.packageName}_${System.currentTimeMillis()}")
            tempDir.mkdirs()
            try {
                val baseMasterFile = File(tempDir, "base-master.apk")
                FileOutputStream(baseMasterFile).use { out ->
                    client.sync.pull(remotePath = app.sourceDir, output = out)
                }

                val pulledSplits = mutableListOf<Pair<String, File>>()
                app.splitDirs.forEachIndexed { idx, splitRemotePath ->
                    val filename = splitRemotePath.substringAfterLast('/')
                    val splitLocalName = if (filename.startsWith("split_")) {
                        "base-${filename.removePrefix("split_")}"
                    } else if (!filename.endsWith(".apk")) {
                        "base-split_$idx.apk"
                    } else {
                        filename
                    }
                    val splitLocalFile = File(tempDir, splitLocalName)
                    FileOutputStream(splitLocalFile).use { out ->
                        client.sync.pull(remotePath = splitRemotePath, output = out)
                    }
                    pulledSplits.add(Pair(splitLocalName, splitLocalFile))
                }

                val apkDescArray = JSONArray()

                val baseDesc = JSONObject()
                baseDesc.put("path", "splits/base-master.apk")
                baseDesc.put("targeting", JSONObject())
                apkDescArray.put(baseDesc)

                pulledSplits.forEach { (name, _) ->
                    val desc = JSONObject()
                    desc.put("path", "splits/$name")
                    val targeting = JSONObject()
                    val lower = name.lowercase()
                    when {
                        lower.contains("arm64") || lower.contains("v8a") -> {
                            val abiObj = JSONObject().put("value", JSONArray().put(JSONObject().put("alias", "ARM64_V8A")))
                            targeting.put("abi", abiObj)
                        }
                        lower.contains("armeabi") || lower.contains("v7a") -> {
                            val abiObj = JSONObject().put("value", JSONArray().put(JSONObject().put("alias", "ARMEABI_V7A")))
                            targeting.put("abi", abiObj)
                        }
                        lower.contains("x86_64") -> {
                            val abiObj = JSONObject().put("value", JSONArray().put(JSONObject().put("alias", "X86_64")))
                            targeting.put("abi", abiObj)
                        }
                        lower.contains("x86") -> {
                            val abiObj = JSONObject().put("value", JSONArray().put(JSONObject().put("alias", "X86")))
                            targeting.put("abi", abiObj)
                        }
                        lower.contains("xxhdpi") -> {
                            val densityObj = JSONObject().put("value", JSONArray().put(JSONObject().put("density_alias", "XXHDPI")))
                            targeting.put("screen_density", densityObj)
                        }
                        lower.contains("xhdpi") -> {
                            val densityObj = JSONObject().put("value", JSONArray().put(JSONObject().put("density_alias", "XHDPI")))
                            targeting.put("screen_density", densityObj)
                        }
                        lower.contains("hdpi") -> {
                            val densityObj = JSONObject().put("value", JSONArray().put(JSONObject().put("density_alias", "HDPI")))
                            targeting.put("screen_density", densityObj)
                        }
                    }
                    desc.put("targeting", targeting)
                    apkDescArray.put(desc)
                }

                val apkSetObj = JSONObject()
                val moduleMeta = JSONObject().apply {
                    put("name", "base")
                    put("is_instant", false)
                }
                apkSetObj.put("module_metadata", moduleMeta)
                apkSetObj.put("apk_description", apkDescArray)

                val variantObj = JSONObject()
                variantObj.put("apk_set", JSONArray().put(apkSetObj))

                val tocJson = JSONObject()
                tocJson.put("package_name", app.packageName)
                tocJson.put("version_code", app.versionCode)
                tocJson.put("version_name", app.versionName)
                tocJson.put("variant", JSONArray().put(variantObj))

                context.contentResolver.openOutputStream(uri)?.use { rawOut ->
                    ZipOutputStream(BufferedOutputStream(rawOut)).use { zos ->
                        val tocEntry = ZipEntry("toc.json")
                        zos.putNextEntry(tocEntry)
                        zos.write(tocJson.toString(2).toByteArray(Charsets.UTF_8))
                        zos.closeEntry()

                        val baseEntry = ZipEntry("splits/base-master.apk")
                        zos.putNextEntry(baseEntry)
                        baseMasterFile.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()

                        pulledSplits.forEach { (name, file) ->
                            val splitEntry = ZipEntry("splits/$name")
                            zos.putNextEntry(splitEntry)
                            file.inputStream().use { it.copyTo(zos) }
                            zos.closeEntry()
                        }
                    }
                }
            } finally {
                tempDir.deleteRecursively()
            }
        }
    }

    suspend fun installPackages(
        context: Context,
        client: AdbClient,
        supportsShellV2: Boolean,
        uris: List<Uri>
    ) {
        val tempDir = File(context.cacheDir, "install_${System.currentTimeMillis()}")
        tempDir.mkdirs()

        try {
            val copiedFiles = mutableListOf<File>()
            for (uri in uris) {
                val displayName = FileUtils.resolveDisplayName(context, uri, fallbackToLastPathSegment = true)
                    ?.substringAfterLast('/')?.takeIf { it.isNotBlank() && it != "." && it != ".." }
                    ?: "temp_${copiedFiles.size}.apk"
                val targetFile = File(tempDir, displayName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        input.copyTo(output)
                    }
                }
                if (displayName.endsWith(".apks", ignoreCase = true) || displayName.endsWith(".xapk", ignoreCase = true) || displayName.endsWith(".zip", ignoreCase = true)) {
                    ZipInputStream(targetFile.inputStream()).use { zis ->
                        var entry: ZipEntry? = zis.nextEntry
                        while (entry != null) {
                            if (!entry.isDirectory && entry.name.endsWith(".apk", ignoreCase = true)) {
                                val extractedName = entry.name.substringAfterLast('/')
                                val extractedFile = File(tempDir, extractedName)
                                FileOutputStream(extractedFile).use { out -> zis.copyTo(out) }
                                copiedFiles.add(extractedFile)
                            }
                            entry = zis.nextEntry
                        }
                    }
                    targetFile.delete()
                } else {
                    copiedFiles.add(targetFile)
                }
            }

            if (copiedFiles.isEmpty()) {
                throw Exception("No valid APK files found in selection")
            }

            if (copiedFiles.size == 1 && copiedFiles.first().name.endsWith(".apk", ignoreCase = true)) {
                val apkFile = copiedFiles.first()
                val remotePath = "${Constants.DEVICE_TMP_DIR}/temp_install.apk"
                apkFile.inputStream().use { input ->
                    client.sync.push(input, remotePath)
                }
                val output = client.executeShell("pm install -r $remotePath", supportsShellV2, LONG_SHELL_TIMEOUT_MS)
                client.executeShell("rm -f $remotePath", supportsShellV2)

                if (!output.contains("Success", ignoreCase = true)) {
                    throw Exception(output.trim())
                }
            } else {
                val remoteDir = "${Constants.DEVICE_TMP_DIR}/split_install_${System.currentTimeMillis()}"
                client.executeShell("mkdir -p $remoteDir", supportsShellV2)

                try {
                    copiedFiles.forEach { file ->
                        file.inputStream().use { input ->
                            client.sync.push(input, "$remoteDir/${file.name}")
                        }
                    }

                    val createOutput = client.executeShell("pm install-create -r", supportsShellV2)
                    val sessionIdMatch = Regex("(?:session|created|\\s|^)\\[?(\\d+)\\]?").find(createOutput)
                    val sessionId = sessionIdMatch?.groupValues?.get(1)
                        ?: throw Exception("Failed to parse session ID from: $createOutput")

                    copiedFiles.forEachIndexed { index, file ->
                        val writeCmd = "pm install-write $sessionId split_$index.apk ${shellQuote("$remoteDir/${file.name}")}"
                        val writeOut = client.executeShell(writeCmd, supportsShellV2, LONG_SHELL_TIMEOUT_MS)
                        if (!writeOut.contains("Success", ignoreCase = true)) {
                            client.executeShell("pm install-abandon $sessionId", supportsShellV2)
                            throw Exception(writeOut.ifBlank { "Failed to write ${file.name}" })
                        }
                    }

                    val commitOutput = client.executeShell("pm install-commit $sessionId", supportsShellV2, LONG_SHELL_TIMEOUT_MS)
                    if (!commitOutput.contains("Success", ignoreCase = true)) {
                        throw Exception(commitOutput.trim())
                    }
                } finally {
                    client.executeShell("rm -rf $remoteDir", supportsShellV2)
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    suspend fun streamPackages(
        context: Context,
        client: AdbClient,
        onItem: suspend (AppPackageItem) -> Unit
    ) {
        try {
            val killStream = client.open("shell:pkill -f DioxAgent || killall DioxAgent || pkill -f PkgDump")
            val buf = ByteArray(256)
            while (killStream.read(buf) > 0) { /* drain */ }
            killStream.close()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        context.assets.open("diox-agent.jar").use { input ->
            client.sync.push(input, "${Constants.DEVICE_TMP_DIR}/diox-agent.jar")
        }

        val cmd = "CLASSPATH=${Constants.DEVICE_TMP_DIR}/diox-agent.jar app_process / DioxAgent --icons"
        val stream = client.open("exec:$cmd")
        val stdoutStream = RawStdoutStream(stream)

        if (!stdoutStream.findMagic()) {
            throw Exception("Could not locate PKGD magic header in stream")
        }

        val version = stdoutStream.readByte().toInt()

        var recordCount = 0
        while (currentCoroutineContext().isActive) {
            val item = stdoutStream.readNextAppPackageItem() ?: break
            recordCount++
            onItem(item)
        }
        AppLogger.i("PKGDUMP_DIAGNOSTIC", ">>> [PKGDUMP_DIAGNOSTIC] STREAM_FINISHED total_records=$recordCount")
        stream.close()
    }
}
