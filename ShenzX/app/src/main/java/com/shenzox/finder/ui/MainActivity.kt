package com.shenzox.finder.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.shenzox.finder.databinding.ActivityMainBinding
import com.shenzox.finder.databinding.ItemToggleBinding
import com.shenzox.finder.injector.RuntimeInjector
import com.shenzox.finder.scanner.ApkExtractor
import com.shenzox.finder.scanner.Il2CppScanner
import com.shenzox.finder.scanner.ScanResult
import com.shenzox.finder.utils.OffsetEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var scanResult: ScanResult? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val rootAvailable = intent.getBooleanExtra("rootAvailable", false)
        setupRootBadge(rootAvailable)
        detectFFMax()
        setupButtons()
    }

    private fun setupRootBadge(rootAvailable: Boolean) {
        if (rootAvailable) {
            binding.tvRootStatus.text = "● ROOT ACTIVE"
            binding.tvRootStatus.setTextColor(getColor(com.shenzox.finder.R.color.success))
        } else {
            binding.tvRootStatus.text = "● NO ROOT"
            binding.tvRootStatus.setTextColor(getColor(com.shenzox.finder.R.color.error))
        }
    }

    private fun detectFFMax() {
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                try {
                    packageManager.getApplicationInfo("com.dts.freefiremax", 0)
                    true
                } catch (e: Exception) { false }
            }
            binding.tvFfDetect.text = if (found) "Free Fire Max: DETECTED" else "Free Fire Max: NOT FOUND"
            binding.tvFfDetect.setTextColor(
                if (found) getColor(com.shenzox.finder.R.color.success)
                else getColor(com.shenzox.finder.R.color.error)
            )
        }
    }

    private fun setupButtons() {
        binding.btnScan.setOnClickListener { startScan() }
        binding.btnInject.setOnClickListener { startInject() }
    }

    private fun startScan() {
        binding.btnScan.isEnabled = false
        appendLog("Starting scan...")

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val extractResult = ApkExtractor(applicationContext).extract()
                        ?: return@withContext null
                    Il2CppScanner().scan(
                        libPath = extractResult.libPath,
                        metadataPath = extractResult.metaPath,
                        onLog = { msg -> android.util.Log.d("ShenzX", msg) }
                    )
                } catch (e: Exception) {
                    android.util.Log.e("ShenzX", "Scan error", e)
                    null
                }
            }

            binding.btnScan.isEnabled = true

            if (result != null) {
                scanResult = result
                appendLog("Found ${result.offsets.size} offsets")
                showOffsets(result.offsets)
            } else {
                appendLog("Scan failed — FF Max installed?")
            }
        }
    }

    private fun showOffsets(offsets: List<OffsetEntry>) {
        binding.containerOffsets.removeAllViews()
        offsets.forEachIndexed { i, entry ->
            val item = ItemToggleBinding.inflate(LayoutInflater.from(this))
            item.tvOffsetName.text = entry.name
            item.tvOffsetValue.text = entry.hexOffset
            binding.containerOffsets.addView(item.root)
        }
    }

    private fun startInject() {
        val result = scanResult ?: run {
            Toast.makeText(this, "Run scan first", Toast.LENGTH_SHORT).show()
            return
        }
        binding.btnInject.isEnabled = false
        appendLog("Injecting...")

        lifecycleScope.launch {
            val success = withContext(Dispatchers.IO) {
                try {
                    RuntimeInjector().inject(result)
                } catch (e: Exception) { false }
            }
            binding.btnInject.isEnabled = true
            appendLog(if (success) "Inject OK" else "Inject failed — root required")
        }
    }

    private fun appendLog(msg: String) {
        val cur = binding.tvLog.text.toString()
        binding.tvLog.text = if (cur.isEmpty()) msg else "$cur\n$msg"
    }
}
