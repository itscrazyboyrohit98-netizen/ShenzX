package com.shenzox.finder.utils

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

object RootChecker {

    fun isRooted(): Boolean = checkSuBinary() || checkSuPath()

    fun hasRootAccess(): Boolean {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val reader = BufferedReader(InputStreamReader(process.inputStream))
            val output = reader.readLine() ?: ""
            process.waitFor()
            output.contains("uid=0")
        } catch (e: Exception) { false }
    }

    // Execute a root command, return stdout lines
    fun execRoot(cmd: String): List<String> {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            val reader = BufferedReader(InputStreamReader(process.inputStream))
            val lines = reader.readLines()
            process.waitFor()
            lines
        } catch (e: Exception) { emptyList() }
    }

    private fun checkSuBinary(): Boolean {
        return try {
            val p = Runtime.getRuntime().exec("which su")
            p.waitFor() == 0
        } catch (e: Exception) { false }
    }

    private fun checkSuPath(): Boolean {
        val paths = listOf(
            "/system/bin/su", "/system/xbin/su",
            "/sbin/su", "/su/bin/su", "/magisk/.core/bin/su"
        )
        return paths.any { File(it).exists() }
    }
}
