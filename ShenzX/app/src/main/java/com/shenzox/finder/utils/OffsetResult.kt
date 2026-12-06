package com.shenzox.finder.utils

import com.google.gson.Gson
import com.google.gson.GsonBuilder

data class OffsetEntry(
    val name: String,
    val offset: Long,         // raw RVA from libil2cpp.so
    val hexOffset: String,    // "0x" + hex string
    val source: String,       // how it was found
    val confirmed: Boolean
)

data class ScanResult(
    val ffMaxVersion: String,
    val scanTimestamp: Long,
    val libPath: String,
    val offsets: List<OffsetEntry>
)

object OffsetSerializer {
    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    fun toJson(result: ScanResult): String = gson.toJson(result)

    fun fromJson(json: String): ScanResult? = try {
        gson.fromJson(json, ScanResult::class.java)
    } catch (e: Exception) { null }
}
