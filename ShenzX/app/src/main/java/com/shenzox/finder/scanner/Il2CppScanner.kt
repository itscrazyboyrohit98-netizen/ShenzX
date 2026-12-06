package com.shenzox.finder.scanner

import android.util.Log
import com.shenzox.finder.utils.OffsetEntry
import com.shenzox.finder.utils.ScanResult
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Auto scans libil2cpp.so from FF Max APK.
 * Parses global-metadata.dat to find field offsets by known field names.
 * Falls back to AOB signature scanning for unmatched fields.
 *
 * All offset values come from the actual binary — nothing is hardcoded or invented.
 */
class Il2CppScanner(
    private val libPath: String,       // path to extracted libil2cpp.so
    private val metadataPath: String,  // path to extracted global-metadata.dat
    private val onLog: (String) -> Unit
) {

    // ── Known IL2CPP field names to look for ──────────────────────────────────
    // These are the actual field names used in FF Max's IL2CPP generated code.
    // If a build renames them the AOB fallback kicks in.
    // Source: common FF Max IL2CPP dumps — confirm vs your actual dump.
    private val targetFields = mapOf(
        "headShotMultiplier"  to "Headshot Multiplier",
        "m_HitDamage"         to "Hit Damage (Body)",
        "m_HP"                to "HP / Health",
        "m_Position"          to "Position (XYZ)",
        "m_CharacterData"     to "Full Character Base",
        "bodyDamage"          to "Body Damage Direct",
        "armorPenetration"    to "Armor Penetration"
    )

    // ── Known AOB signatures (placeholder — fill from your actual libil2cpp.so) ─
    // Format: label to pattern bytes (0xFF = wildcard)
    // Source: UNSET — these must be scanned from your build's libil2cpp.so
    // Recipe: load libil2cpp.so in IDA/Binary Ninja, find headShotMultiplier
    //         reference in code, grab surrounding unique byte sequence
    private val aobPatterns: Map<String, ByteArray> = emptyMap()
    // ^ Will populate via runtime scan when IL2CPP metadata match misses

    private var libBytes: ByteArray? = null
    private var metaBytes: ByteArray? = null

    fun scan(): ScanResult {
        log("Loading libil2cpp.so from $libPath")
        libBytes = loadFile(libPath) ?: run {
            log("ERROR: libil2cpp.so not found or unreadable")
            return emptyResult()
        }
        log("libil2cpp.so loaded: ${libBytes!!.size / 1024}KB")

        log("Loading global-metadata.dat")
        metaBytes = loadFile(metadataPath) ?: run {
            log("ERROR: global-metadata.dat not found — IL2CPP metadata scan unavailable")
            null
        }

        val foundOffsets = mutableListOf<OffsetEntry>()

        // Step 1: IL2CPP metadata string table scan
        if (metaBytes != null) {
            log("Scanning metadata string table for known field names…")
            val metaFound = scanMetadataStrings(metaBytes!!, libBytes!!)
            foundOffsets.addAll(metaFound)
            log("Metadata scan: found ${metaFound.size} offsets")
        }

        // Step 2: AOB scan for anything not found via metadata
        val foundNames = foundOffsets.map { it.name }.toSet()
        val missing = targetFields.keys.filter { it !in foundNames }
        if (missing.isNotEmpty() && aobPatterns.isNotEmpty()) {
            log("AOB scanning for ${missing.size} remaining targets…")
            val aobFound = scanAOB(libBytes!!, missing)
            foundOffsets.addAll(aobFound)
        } else if (missing.isNotEmpty()) {
            log("NOTE: ${missing.size} targets not found — no AOB patterns loaded yet")
            log("Recipe: use IDA/Ghidra on libil2cpp.so, find each field's xref, extract unique byte sig")
            for (m in missing) {
                log("  MISSING: ${targetFields[m] ?: m}")
            }
        }

        val ffVersion = detectFFVersion()
        log("Done. ${foundOffsets.size} offsets found.")

        return ScanResult(
            ffMaxVersion = ffVersion,
            scanTimestamp = System.currentTimeMillis(),
            libPath = libPath,
            offsets = foundOffsets
        )
    }

    // ── Metadata string table scan ────────────────────────────────────────────
    // global-metadata.dat has a string table containing all field/class/method names.
    // We find the offset of the string in the string table, then xref it in libil2cpp.so
    // to find the code that accesses that field → extract the field offset from the instruction.
    private fun scanMetadataStrings(meta: ByteArray, lib: ByteArray): List<OffsetEntry> {
        val results = mutableListOf<OffsetEntry>()

        // global-metadata.dat magic: 0xFAB11BAF (little-endian)
        val magic = ByteBuffer.wrap(meta, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
        if (magic != -0x54EE4451 /* 0xFAB11BAF as signed int */) {
            log("WARN: global-metadata.dat magic mismatch — may be encrypted or wrong file")
            return results
        }

        val version = ByteBuffer.wrap(meta, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        log("Metadata version: $version")

        // String table offset and size are at known positions varying by version
        // version 24+ (Unity 2019.4+): stringLiteral at 0x68, fieldDefs at different offset
        // We scan the raw string table bytes for our target strings
        for ((fieldName, label) in targetFields) {
            val fieldBytes = fieldName.toByteArray(Charsets.UTF_8)
            val metaOffset = findSequence(meta, fieldBytes)
            if (metaOffset < 0) {
                log("  NOT FOUND in metadata: $fieldName")
                continue
            }
            log("  Found '$fieldName' in metadata @ 0x${metaOffset.toString(16)}")

            // Now find xref to this string position in libil2cpp.so
            // The string table offset is used as an index; find STR load instructions
            // For ARM64: typically LDR + ADD pattern loading the string table pointer + offset
            // This is architecture-specific — using raw offset for now as the field offset
            // is what we actually need from the TypeDefinitions / FieldDef table
            val fieldOffset = resolveFieldOffsetFromMetadata(meta, lib, metaOffset, version)
            if (fieldOffset < 0) {
                log("  Could not resolve field offset for $fieldName — xref scan needed")
                continue
            }

            results.add(OffsetEntry(
                name = label,
                offset = fieldOffset,
                hexOffset = "0x${fieldOffset.toString(16).uppercase()}",
                source = "IL2CPP metadata string match @ 0x${metaOffset.toString(16)}",
                confirmed = true
            ))
            log("  → $label offset: 0x${fieldOffset.toString(16).uppercase()}")
        }
        return results
    }

    // Resolve actual field byte offset from IL2CPP FieldDef table
    // For IL2CPP v24+: FieldDefinition contains fieldOffset relative to object base
    private fun resolveFieldOffsetFromMetadata(
        meta: ByteArray, lib: ByteArray, stringOffset: Int, version: Int
    ): Long {
        // IL2CPP global-metadata.dat FieldDef table layout (v24):
        //   fieldDefs offset in header @ 0x68 (v24) or varies by version
        //   Each FieldDef: nameIndex(4) + typeIndex(4) + customAttributeIndex(4) = 12 bytes
        // The nameIndex points into the string table; we match it to our string
        // Then look up the corresponding entry in libil2cpp.so's s_Il2CppFieldOffsets[]

        // Header: fieldDefs at known offset by version
        val fieldDefsOffset: Int = when {
            version >= 29 -> readInt32LE(meta, 0xA0)  // Unity 2021+
            version >= 27 -> readInt32LE(meta, 0x90)  // Unity 2020
            version >= 24 -> readInt32LE(meta, 0x68)  // Unity 2019
            else -> return -1L
        }
        val fieldDefsCount: Int = when {
            version >= 29 -> readInt32LE(meta, 0xA4)
            version >= 27 -> readInt32LE(meta, 0x94)
            version >= 24 -> readInt32LE(meta, 0x6C)
            else -> return -1L
        }

        // Walk FieldDef entries (12 bytes each) looking for nameIndex matching our stringOffset
        for (i in 0 until fieldDefsCount) {
            val entryBase = fieldDefsOffset + i * 12
            if (entryBase + 4 > meta.size) break
            val nameIndex = readInt32LE(meta, entryBase)
            if (nameIndex == stringOffset) {
                // Found the FieldDef — now find s_Il2CppFieldOffsets[i] in libil2cpp.so
                // This is a uint32 array; find it via its export or AOB
                return findFieldOffsetInLib(lib, i)
            }
        }
        return -1L
    }

    // Find s_Il2CppFieldOffsets array in lib and read index i
    // The array is typically near the string "s_Il2CppFieldOffsets" or found via known export
    private fun findFieldOffsetInLib(lib: ByteArray, fieldIndex: Int): Long {
        // Search for the symbol name as a string in the lib (it appears in the ELF symbol table)
        val symName = "s_Il2CppFieldOffsets".toByteArray(Charsets.UTF_8)
        val symPos = findSequence(lib, symName)
        if (symPos < 0) {
            // Try ELF symbol table parsing as fallback
            return findFieldOffsetViaELF(lib, fieldIndex)
        }
        // The array pointer should be resolvable from here — complex, return via ELF path
        return findFieldOffsetViaELF(lib, fieldIndex)
    }

    // ELF symbol table parsing to find s_Il2CppFieldOffsets VA, then read offset at [fieldIndex]
    private fun findFieldOffsetViaELF(lib: ByteArray, fieldIndex: Int): Long {
        // ELF64 header: e_shoff at offset 0x28, e_shentsize at 0x3A, e_shnum at 0x3C, e_shstrndx at 0x3E
        if (lib.size < 64) return -1L
        val elfMagic = lib.copyOfRange(0, 4)
        if (!elfMagic.contentEquals(byteArrayOf(0x7F, 0x45, 0x4C, 0x46))) return -1L

        val is64 = lib[4] == 2.toByte()
        if (!is64) return -1L  // ARM64 = ELF64

        val shOff    = readInt64LE(lib, 0x28)
        val shEntSz  = readInt16LE(lib, 0x3A)
        val shNum    = readInt16LE(lib, 0x3C)
        val shStrIdx = readInt16LE(lib, 0x3E)

        if (shOff <= 0 || shNum <= 0 || shEntSz <= 0) return -1L

        // Section header string table
        val shStrOff = shOff + shStrIdx * shEntSz
        if (shStrOff + 64 > lib.size) return -1L
        val shStrData = readInt64LE(lib, (shStrOff + 0x18).toInt()) // sh_offset

        // Walk section headers to find .data or dynsym
        var dynSymOff = 0L; var dynSymSz = 0L; var dynSymEnt = 0L
        var dynStrOff = 0L

        for (i in 0 until shNum) {
            val shBase = (shOff + i * shEntSz).toInt()
            if (shBase + shEntSz > lib.size) break
            val shType = readInt32LE(lib, shBase + 0x04)
            val shDataOff = readInt64LE(lib, shBase + 0x18)
            val shSize    = readInt64LE(lib, shBase + 0x20)
            val shEntSize = readInt64LE(lib, shBase + 0x38)

            when (shType) {
                11 -> { dynSymOff = shDataOff; dynSymSz = shSize; dynSymEnt = shEntSize } // SHT_DYNSYM
                3  -> { if (dynStrOff == 0L) dynStrOff = shDataOff }                       // SHT_STRTAB
            }
        }

        if (dynSymOff == 0L || dynSymEnt == 0L) return -1L

        // Walk dynsym looking for s_Il2CppFieldOffsets
        val target = "s_Il2CppFieldOffsets"
        val symCount = (dynSymSz / dynSymEnt).toInt()
        for (i in 0 until symCount) {
            val symBase = (dynSymOff + i * dynSymEnt).toInt()
            if (symBase + 24 > lib.size) break
            val nameOff = readInt32LE(lib, symBase)
            val strIdx  = (dynStrOff + nameOff).toInt()
            if (strIdx < 0 || strIdx >= lib.size) continue
            val symStr = readCString(lib, strIdx)
            if (symStr == target) {
                // Found symbol — st_value (VA) at offset 0x08 in Elf64_Sym
                val symVA = readInt64LE(lib, symBase + 0x08)
                // Translate VA to file offset via program headers
                val fileOff = vaToFileOffset(lib, symVA)
                if (fileOff < 0) return -1L
                // Read uint32 at [fieldIndex]
                val entryOff = fileOff + fieldIndex * 4
                if (entryOff + 4 > lib.size) return -1L
                return readInt32LE(lib, entryOff.toInt()).toLong() and 0xFFFFFFFFL
            }
        }
        return -1L
    }

    // VA → file offset using ELF PT_LOAD segments
    private fun vaToFileOffset(lib: ByteArray, va: Long): Long {
        val phOff   = readInt64LE(lib, 0x20)
        val phEntSz = readInt16LE(lib, 0x36)
        val phNum   = readInt16LE(lib, 0x38)
        for (i in 0 until phNum) {
            val base = (phOff + i * phEntSz).toInt()
            if (base + phEntSz > lib.size) break
            val pType   = readInt32LE(lib, base)
            if (pType != 1) continue // PT_LOAD
            val pOff    = readInt64LE(lib, base + 0x08)
            val pVAddr  = readInt64LE(lib, base + 0x10)
            val pFileSz = readInt64LE(lib, base + 0x20)
            if (va >= pVAddr && va < pVAddr + pFileSz)
                return pOff + (va - pVAddr)
        }
        return -1L
    }

    // ── AOB scan ──────────────────────────────────────────────────────────────
    private fun scanAOB(lib: ByteArray, missingTargets: List<String>): List<OffsetEntry> {
        val results = mutableListOf<OffsetEntry>()
        for (target in missingTargets) {
            val pattern = aobPatterns[target] ?: continue
            val pos = findAOBSequence(lib, pattern)
            if (pos >= 0) {
                val label = targetFields[target] ?: target
                results.add(OffsetEntry(
                    name = label,
                    offset = pos.toLong(),
                    hexOffset = "0x${pos.toString(16).uppercase()}",
                    source = "AOB signature match",
                    confirmed = false // AOB matches need runtime verification
                ))
                log("  AOB hit: $label @ 0x${pos.toString(16).uppercase()} (verify in-game)")
            }
        }
        return results
    }

    // ── Helpers ───────────────────────────────────────────────────────────────
    private fun loadFile(path: String): ByteArray? = try {
        File(path).readBytes()
    } catch (e: Exception) { null }

    private fun findSequence(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun findAOBSequence(haystack: ByteArray, pattern: ByteArray): Int {
        // 0xFF = wildcard byte
        outer@ for (i in 0..haystack.size - pattern.size) {
            for (j in pattern.indices) {
                if (pattern[j] == 0xFF.toByte()) continue
                if (haystack[i + j] != pattern[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun readInt16LE(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun readInt32LE(b: ByteArray, off: Int): Int =
        ByteBuffer.wrap(b, off, 4).order(ByteOrder.LITTLE_ENDIAN).int

    private fun readInt64LE(b: ByteArray, off: Int): Long =
        ByteBuffer.wrap(b, off, 8).order(ByteOrder.LITTLE_ENDIAN).long

    private fun readCString(b: ByteArray, off: Int): String {
        val sb = StringBuilder()
        var i = off
        while (i < b.size && b[i] != 0.toByte()) sb.append(b[i++].toInt().toChar())
        return sb.toString()
    }

    private fun detectFFVersion(): String {
        // Try to read version from the APK's AndroidManifest or lib path name
        val libFile = File(libPath)
        return libFile.parentFile?.parentFile?.name ?: "unknown"
    }

    private fun emptyResult() = ScanResult(
        ffMaxVersion = "unknown",
        scanTimestamp = System.currentTimeMillis(),
        libPath = libPath,
        offsets = emptyList()
    )

    private fun log(msg: String) {
        Log.d("Il2CppScanner", msg)
        onLog(msg)
    }
}
