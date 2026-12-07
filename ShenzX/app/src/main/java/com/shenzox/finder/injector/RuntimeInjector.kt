package com.shenzox.finder.injector

import android.util.Log
import com.shenzox.finder.scanner.ScanResult

class RuntimeInjector {

    companion object {
        private const val TAG = "ShenzX"
        private const val FF_PKG = "com.dts.freefiremax"
    }

    fun inject(
        scanResult: ScanResult,
        onLog: (String) -> Unit = { Log.d(TAG, it) },
        config: Map<String, Float> = emptyMap()
    ): Boolean {
        return try {
            val pid = findPid(onLog) ?: run {
                onLog("FF Max not running")
                return false
            }
            onLog("FF Max PID: $pid")

            val baseAddr = getModuleBase(pid, "libil2cpp.so", onLog) ?: run {
                onLog("Could not find libil2cpp.so base")
                return false
            }
            onLog("libil2cpp.so base: 0x${baseAddr.toString(16)}")

            scanResult.offsets.forEach { entry ->
                val patchVal = config[entry.name] ?: return@forEach
                val targetAddr = baseAddr + entry.offset
                onLog("Patching ${entry.name} @ 0x${targetAddr.toString(16)} = $patchVal")
                writeFloat(pid, targetAddr, patchVal, onLog)
            }

            onLog("Injection complete")
            true
        } catch (e: Exception) {
            onLog("Inject error: ${e.message}")
            false
        }
    }

    private fun findPid(onLog: (String) -> Unit): Int? {
        return try {
            val result = execRoot("for d in /proc/[0-9]*; do [ -f \"\$d/cmdline\" ] && grep -qla '$FF_PKG' \"\$d/cmdline\" 2>/dev/null && echo \"\${d##*/}\"; done")
            result.trim().toIntOrNull()
        } catch (e: Exception) {
            onLog("findPid error: ${e.message}")
            null
        }
    }

    private fun getModuleBase(pid: Int, module: String, onLog: (String) -> Unit): Long? {
        return try {
            val maps = execRoot("cat /proc/$pid/maps")
            maps.lines().firstOrNull { it.contains(module) && it.contains("r-xp") }?.let { line ->
                line.split("-").firstOrNull()?.toLong(16)
            }
        } catch (e: Exception) {
            onLog("getModuleBase error: ${e.message}")
            null
        }
    }

    private fun writeFloat(pid: Int, addr: Long, value: Float, onLog: (String) -> Unit) {
        val bits = java.lang.Float.floatToIntBits(value)
        val hex = "%08x".format(bits)
        val cmd = "printf '\\x${hex.substring(6,8)}\\x${hex.substring(4,6)}\\x${hex.substring(2,4)}\\x${hex.substring(0,2)}' | dd of=/proc/$pid/mem bs=1 seek=$addr conv=notrunc 2>/dev/null"
        execRoot(cmd)
    }

    private fun execRoot(cmd: String): String {
        val proc = ProcessBuilder("su", "-c", cmd)
            .redirectErrorStream(true)
            .start()
        val out = proc.inputStream.bufferedReader().readText()
        proc.waitFor()
        return out
    }
}
