package com.shenzox.finder.scanner

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import java.io.File
import java.util.zip.ZipFile

data class ExtractResult(
    val libPath: String,
    val metaPath: String,
    val apkPath: String,
    val ffVersion: String
)

class ApkExtractor(private val context: Context) {

    companion object {
        private const val TAG = "ShenzX"
        private const val FF_MAX_PKG = "com.dts.freefiremax"
    }

    fun extract(): ExtractResult? {
        val apkPath = findApk() ?: run {
            Log.e(TAG, "APK not found")
            return null
        }
        Log.d(TAG, "Found APK: $apkPath")

        val version = getVersion()
        Log.d(TAG, "FF Max version: $version")

        val cacheDir = context.cacheDir
        val libFile = File(cacheDir, "libil2cpp.so")
        val metaFile = File(cacheDir, "global-metadata.dat")

        return try {
            ZipFile(apkPath).use { zip ->
                val libEntry = zip.getEntry("lib/arm64-v8a/libil2cpp.so")
                val metaEntry = zip.getEntry("assets/bin/Data/Managed/Metadata/global-metadata.dat")

                if (libEntry == null) {
                    Log.e(TAG, "libil2cpp.so not found in APK")
                    return null
                }
                if (metaEntry == null) {
                    Log.e(TAG, "global-metadata.dat not found in APK")
                    return null
                }

                Log.d(TAG, "Extracting libil2cpp.so (${libEntry.size} bytes)...")
                zip.getInputStream(libEntry).use { input ->
                    libFile.outputStream().use { output -> input.copyTo(output) }
                }
                Log.d(TAG, "libil2cpp.so extracted")

                Log.d(TAG, "Extracting global-metadata.dat (${metaEntry.size} bytes)...")
                zip.getInputStream(metaEntry).use { input ->
                    metaFile.outputStream().use { output -> input.copyTo(output) }
                }
                Log.d(TAG, "global-metadata.dat extracted")
            }

            ExtractResult(
                libPath = libFile.absolutePath,
                metaPath = metaFile.absolutePath,
                apkPath = apkPath,
                ffVersion = version
            )
        } catch (e: Exception) {
            Log.e(TAG, "Extraction failed: ${e.message}", e)
            null
        }
    }

    private fun findApk(): String? {
        return try {
            val info = context.packageManager.getApplicationInfo(FF_MAX_PKG, 0)
            Log.d(TAG, "Found via PackageManager: ${info.sourceDir}")
            info.sourceDir
        } catch (e: PackageManager.NameNotFoundException) {
            Log.d(TAG, "FF Max not installed, scanning storage...")
            scanStorage()
        }
    }

    private fun scanStorage(): String? {
        val searchDirs = listOf(
            File("/sdcard/Android/data/$FF_MAX_PKG"),
            File("/storage/emulated/0/Android/data/$FF_MAX_PKG")
        )
        for (dir in searchDirs) {
            if (dir.exists()) {
                dir.walkTopDown().find { it.name.endsWith(".apk") }?.let {
                    Log.d(TAG, "Found APK via scan: ${it.absolutePath}")
                    return it.absolutePath
                }
            }
        }
        return null
    }

    private fun getVersion(): String {
        return try {
            context.packageManager.getPackageInfo(FF_MAX_PKG, 0).versionName ?: "unknown"
        } catch (e: Exception) {
            "unknown"
        }
    }
}
