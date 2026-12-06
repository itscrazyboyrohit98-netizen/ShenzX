package com.shenzox.finder.scanner

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

/**
 * Finds FF Max APK on device and extracts libil2cpp.so + global-metadata.dat.
 * Works without root — only reads APK files the system makes readable.
 */
class ApkExtractor(
    private val context: Context,
    private val onLog: (String) -> Unit
) {
    companion object {
        const val FF_PACKAGE = "com.dts.freefiremax"
        const val LIB_NAME   = "libil2cpp.so"
        const val META_NAME   = "global-metadata.dat"

        // Inside APK, libs are under lib/arm64-v8a/ (prioritize arm64)
        val LIB_PATHS = listOf(
            "lib/arm64-v8a/$LIB_NAME",
            "lib/armeabi-v7a/$LIB_NAME"
        )
        const val META_PATH = "assets/bin/Data/Managed/Metadata/$META_NAME"
    }

    // Output dir in app's private cache — no special permission needed
    private val outDir: File get() = File(context.cacheDir, "shenzx_extract").also { it.mkdirs() }

    data class ExtractResult(
        val libPath: String?,
        val metaPath: String?,
        val apkPath: String?,
        val ffVersion: String?
    )

    fun findAndExtract(manualApkPath: String? = null): ExtractResult {
        val apkPath = manualApkPath ?: findInstalledApk()

        if (apkPath == null) {
            log("FF Max APK not found on device — try selecting manually")
            return ExtractResult(null, null, null, null)
        }
        log("APK found: $apkPath")

        val version = getFFVersion()
        log("FF Max version: ${version ?: "unknown"}")

        return extractFromApk(apkPath, version)
    }

    private fun findInstalledApk(): String? {
        return try {
            val info = context.packageManager.getApplicationInfo(FF_PACKAGE, 0)
            log("FF Max installed at: ${info.sourceDir}")
            info.sourceDir
        } catch (e: PackageManager.NameNotFoundException) {
            log("FF Max not found via PackageManager — scanning storage…")
            scanStorageForApk()
        }
    }

    private fun scanStorageForApk(): String? {
        // Check common APK backup locations
        val searchPaths = listOf(
            "/sdcard/Android/data/$FF_PACKAGE/",
            "/sdcard/Download/",
            "/sdcard/DCIM/",
            "/sdcard/"
        )
        for (path in searchPaths) {
            val dir = File(path)
            if (!dir.exists()) continue
            dir.walkTopDown().maxDepth(3).forEach { f ->
                if (f.name.endsWith(".apk") && f.name.contains("freefire", ignoreCase = true)) {
                    log("Found APK candidate: ${f.absolutePath}")
                    return f.absolutePath
                }
            }
        }
        return null
    }

    private fun getFFVersion(): String? = try {
        val info = context.packageManager.getPackageInfo(FF_PACKAGE, 0)
        info.versionName
    } catch (e: Exception) { null }

    private fun extractFromApk(apkPath: String, version: String?): ExtractResult {
        val libOut  = File(outDir, LIB_NAME)
        val metaOut = File(outDir, META_NAME)

        var libExtracted  = false
        var metaExtracted = false

        try {
            ZipFile(apkPath).use { zip ->
                // Extract libil2cpp.so
                for (libZipPath in LIB_PATHS) {
                    val entry = zip.getEntry(libZipPath) ?: continue
                    log("Extracting $libZipPath (${entry.size / 1024}KB)…")
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(libOut).use { out ->
                            input.copyTo(out)
                        }
                    }
                    libExtracted = true
                    log("libil2cpp.so extracted → ${libOut.absolutePath}")
                    break
                }

                // Extract global-metadata.dat
                val metaEntry = zip.getEntry(META_PATH)
                if (metaEntry != null) {
                    log("Extracting global-metadata.dat (${metaEntry.size / 1024}KB)…")
                    zip.getInputStream(metaEntry).use { input ->
                        FileOutputStream(metaOut).use { out ->
                            input.copyTo(out)
                        }
                    }
                    metaExtracted = true
                    log("global-metadata.dat extracted → ${metaOut.absolutePath}")
                } else {
                    log("WARN: global-metadata.dat not found in APK — may be split APK")
                    log("Recipe: extract from base.apk or config.arm64_v8a.apk in the XAPK bundle")
                }
            }
        } catch (e: Exception) {
            log("Extraction error: ${e.message}")
            Log.e("ApkExtractor", "extract failed", e)
        }

        return ExtractResult(
            libPath    = if (libExtracted) libOut.absolutePath else null,
            metaPath   = if (metaExtracted) metaOut.absolutePath else null,
            apkPath    = apkPath,
            ffVersion  = version
        )
    }
}
