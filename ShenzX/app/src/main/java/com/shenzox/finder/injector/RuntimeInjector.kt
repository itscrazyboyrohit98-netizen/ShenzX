package com.shenzox.finder.injector

import android.util.Log
import com.shenzox.finder.utils.OffsetEntry
import com.shenzox.finder.utils.RootChecker
import java.io.RandomAccessFile

/**
 * Runtime memory injector — requires root.
 * Finds FF Max PID, opens /proc/<pid>/mem, writes patch values at confirmed offsets.
 *
 * All addresses resolved at runtime — none hardcoded.
 * Source of each base address: /proc/<pid>/maps parsing.
 */
class RuntimeInjector(
    private val onLog: (String) -> Unit
) {
    companion object {
        const val FF_PROCESS = "FFGame"
        const val FF_PACKAGE = "com.dts.freefiremax"
    }

    data class InjectConfig(
        val enableHeadshot: Boolean = false,
        val headshotValue: Float    = 2.0f,  // multiplier — tune in-game
        val enableBody:    Boolean  = false,
        val bodyValue:     Float    = 1.5f,  // multiplier — tune in-game
        val enableHP:      Boolean  = false,
        val hpValue:       Int      = 100    // HP value to maintain
    )

    fun inject(offsets: List<OffsetEntry>, config: InjectConfig): Boolean {
        if (!RootChecker.hasRootAccess()) {
            log("Root access denied — cannot inject at runtime")
            return false
        }
        log("Root confirmed.")

        val pid = findFFPid()
        if (pid < 0) {
            log("FF Max process not running — start the game first")
            return false
        }
        log("FF Max PID: $pid")

        val libBase = getLibBase(pid, "libil2cpp.so")
        if (libBase < 0) {
            log("Could not resolve libil2cpp.so base address in /proc/$pid/maps")
            return false
        }
        log("libil2cpp.so base: 0x${libBase.toString(16)}")

        // Build offset → (value bytes) map from config + found offsets
        val patches = buildPatchMap(offsets, config, libBase)
        if (patches.isEmpty()) {
            log("No patches to apply — enable at least one toggle")
            return false
        }

        return applyPatches(pid, patches)
    }

    // ── PID finder ────────────────────────────────────────────────────────────
    private fun findFFPid(): Int {
        // Walk /proc/*/cmdline looking for FF Max package
        val procDir = java.io.File("/proc")
        for (entry in procDir.listFiles() ?: return -1) {
            if (!entry.isDirectory) continue
            val pid = entry.name.toIntOrNull() ?: continue
            try {
                val cmdline = java.io.File(entry, "cmdline").readText().trim('\u0000')
                if (cmdline.contains(FF_PACKAGE) || cmdline.contains(FF_PROCESS)) {
                    return pid
                }
            } catch (e: Exception) { /* no permission on some pids, skip */ }
        }
        return -1
    }

    // ── Module base resolver ──────────────────────────────────────────────────
    // Reads /proc/<pid>/maps (requires root on modern Android) to find VA base
    private fun getLibBase(pid: Int, libName: String): Long {
        val lines = RootChecker.execRoot("cat /proc/$pid/maps")
        for (line in lines) {
            if (line.contains(libName) && line.contains("r-xp")) {
                // Format: startVA-endVA perms offset dev inode path
                val range = line.split(" ")[0]
                val start = range.split("-")[0]
                return start.toLong(16)
            }
        }
        return -1L
    }

    // ── Patch map builder ─────────────────────────────────────────────────────
    private fun buildPatchMap(
        offsets: List<OffsetEntry>,
        config: InjectConfig,
        libBase: Long
    ): Map<Long, ByteArray> {
        val map = mutableMapOf<Long, ByteArray>()

        for (entry in offsets) {
            val absAddr = libBase + entry.offset
            when {
                entry.name.contains("Headshot", ignoreCase = true) && config.enableHeadshot -> {
                    map[absAddr] = floatToBytes(config.headshotValue)
                    log("Patch queued: ${entry.name} @ 0x${absAddr.toString(16)} = ${config.headshotValue}")
                }
                entry.name.contains("Body", ignoreCase = true) && config.enableBody -> {
                    map[absAddr] = floatToBytes(config.bodyValue)
                    log("Patch queued: ${entry.name} @ 0x${absAddr.toString(16)} = ${config.bodyValue}")
                }
                entry.name.contains("HP", ignoreCase = true) && config.enableHP -> {
                    map[absAddr] = intToBytes(config.hpValue)
                    log("Patch queued: ${entry.name} @ 0x${absAddr.toString(16)} = ${config.hpValue}")
                }
            }
        }
        return map
    }

    // ── Memory writer via /proc/<pid>/mem ────────────────────────────────────
    private fun applyPatches(pid: Int, patches: Map<Long, ByteArray>): Boolean {
        var allOk = true
        // /proc/<pid>/mem requires root + ptrace attach on Android 10+
        // We use 'su -c' to write via dd for compatibility
        for ((addr, bytes) in patches) {
            val hex = bytes.joinToString("") { "%02x".format(it) }
            // Write bytes at addr using dd reading from /dev/stdin via hex pipe
            val cmd = "printf '\\x${bytes.joinToString("\\x") { "%02x".format(it) }}' | " +
                      "dd of=/proc/$pid/mem bs=1 seek=$addr count=${bytes.size} conv=notrunc 2>/dev/null"
            val result = RootChecker.execRoot(cmd)
            val ok = result.any { it.contains("records out") || it.isEmpty() }
            if (!ok) {
                log("WARN: patch may have failed at 0x${addr.toString(16)} — verify in-game")
                allOk = false
            } else {
                log("OK: patched 0x${addr.toString(16)}")
            }
        }
        return allOk
    }

    private fun floatToBytes(f: Float): ByteArray {
        val bits = java.lang.Float.floatToIntBits(f)
        return byteArrayOf(
            (bits and 0xFF).toByte(),
            ((bits shr 8) and 0xFF).toByte(),
            ((bits shr 16) and 0xFF).toByte(),
            ((bits shr 24) and 0xFF).toByte()
        )
    }

    private fun intToBytes(i: Int): ByteArray = byteArrayOf(
        (i and 0xFF).toByte(),
        ((i shr 8) and 0xFF).toByte(),
        ((i shr 16) and 0xFF).toByte(),
        ((i shr 24) and 0xFF).toByte()
    )

    private fun log(msg: String) {
        Log.d("RuntimeInjector", msg)
        onLog(msg)
    }
}
