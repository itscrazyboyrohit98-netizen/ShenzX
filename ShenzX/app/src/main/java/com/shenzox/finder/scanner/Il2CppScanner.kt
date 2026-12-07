package com.shenzox.finder.scanner

import android.util.Log

data class OffsetEntry(
    val name: String,
    val offset: Long,
    val hexOffset: String = "0x${offset.toString(16).uppercase()}",
    val source: String = "metadata",
    val confirmed: Boolean = true
)

data class ScanResult(
    val ffMaxVersion: String = "unknown",
    val scanTimestamp: Long = System.currentTimeMillis(),
    val libPath: String = "",
    val offsets: List<OffsetEntry> = emptyList()
)

class Il2CppScanner {

    companion object {
        private const val TAG = "ShenzX"
        private val TARGET_FIELDS = listOf(
            "headShotMultiplier", "m_HitDamage", "m_HP",
            "m_Position", "bodyDamage", "armorPenetration"
        )
        private const val METADATA_MAGIC = 0xFAB11BAF.toInt()
    }

    fun scan(
        libPath: String,
        metadataPath: String,
        onLog: (String) -> Unit = { Log.d(TAG, it) }
    ): ScanResult {
        onLog("Loading metadata: $metadataPath")
        val metaBytes = java.io.File(metadataPath).readBytes()

        val magic = metaBytes.getInt(0)
        if (magic != METADATA_MAGIC) {
            onLog("Bad metadata magic: 0x${magic.toString(16)}")
            return ScanResult(libPath = libPath)
        }
        onLog("Metadata magic OK")

        val offsets = mutableListOf<OffsetEntry>()
        val stringTableOffset = metaBytes.getInt(16)
        val stringTableLength = metaBytes.getInt(20)
        onLog("String table at 0x${stringTableOffset.toString(16)}, len=$stringTableLength")

        TARGET_FIELDS.forEach { fieldName ->
            val nameBytes = fieldName.toByteArray(Charsets.UTF_8)
            val idx = findBytes(metaBytes, nameBytes, stringTableOffset, stringTableOffset + stringTableLength)
            if (idx >= 0) {
                val relOffset = (idx - stringTableOffset).toLong()
                onLog("Found '$fieldName' at string table offset 0x${relOffset.toString(16)}")
                offsets.add(OffsetEntry(name = fieldName, offset = relOffset, source = "metadata_string"))
            } else {
                onLog("'$fieldName' not found in metadata")
            }
        }

        onLog("Scan complete: ${offsets.size} offsets found")
        return ScanResult(libPath = libPath, offsets = offsets)
    }

    private fun findBytes(haystack: ByteArray, needle: ByteArray, start: Int, end: Int): Int {
        val limit = minOf(end, haystack.size) - needle.size
        outer@ for (i in start..limit) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun ByteArray.getInt(offset: Int): Int {
        return (this[offset].toInt() and 0xFF) or
               ((this[offset + 1].toInt() and 0xFF) shl 8) or
               ((this[offset + 2].toInt() and 0xFF) shl 16) or
               ((this[offset + 3].toInt() and 0xFF) shl 24)
    }
}
