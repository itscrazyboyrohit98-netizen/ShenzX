package com.shenzox.finder.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.animation.AnimationUtils
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.shenzox.finder.R
import com.shenzox.finder.databinding.ActivityOffsetResultBinding
import com.shenzox.finder.utils.OffsetEntry
import com.shenzox.finder.utils.OffsetSerializer
import com.shenzox.finder.utils.ScanResult
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class OffsetResultActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOffsetResultBinding
    private var scanResult: ScanResult? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOffsetResultBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val json = intent.getStringExtra("scanJson")
        scanResult = json?.let { OffsetSerializer.fromJson(it) }

        scanResult?.let { renderResults(it) }

        binding.btnDownload.setOnClickListener { downloadJson() }
        binding.btnBack.setOnClickListener { finish() }
    }

    private fun renderResults(result: ScanResult) {
        val inflater = LayoutInflater.from(this)
        val slideAnim = AnimationUtils.loadAnimation(this, R.anim.slide_up)

        for ((index, entry) in result.offsets.withIndex()) {
            val itemView = inflater.inflate(R.layout.item_offset, binding.containerOffsets, false)

            itemView.findViewById<TextView>(R.id.tvOffsetName).text  = entry.name
            itemView.findViewById<TextView>(R.id.tvOffsetValue).text = entry.hexOffset
            itemView.findViewById<TextView>(R.id.tvOffsetSource).text =
                "Source: ${entry.source}" + if (!entry.confirmed) " ⚠ verify in-game" else " ✓"

            itemView.postDelayed({ itemView.startAnimation(slideAnim) }, index * 80L)
            binding.containerOffsets.addView(itemView)
        }

        if (result.offsets.isEmpty()) {
            val empty = TextView(this).apply {
                text = "No offsets found.\nCheck scan log for details."
                setTextColor(resources.getColor(R.color.white_40, null))
                textSize = 14f
                setPadding(0, 32, 0, 0)
            }
            binding.containerOffsets.addView(empty)
        }
    }

    private fun downloadJson() {
        val result = scanResult ?: return
        val json   = OffsetSerializer.toJson(result)
        val date   = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val file   = File("/sdcard/ShenzX_offsets_$date.json")
        try {
            FileWriter(file).use { it.write(json) }
            Toast.makeText(this, "Saved to ${file.absolutePath}", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            // Fallback to app external files dir
            val fallback = File(getExternalFilesDir(null), "ShenzX_offsets_$date.json")
            FileWriter(fallback).use { it.write(json) }
            Toast.makeText(this, "Saved to ${fallback.absolutePath}", Toast.LENGTH_LONG).show()
        }
    }
}
