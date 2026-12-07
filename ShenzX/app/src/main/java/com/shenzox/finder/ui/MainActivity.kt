package com.shenzox.finder.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.shenzox.finder.databinding.ActivityMainBinding
import com.shenzox.finder.databinding.ItemToggleBinding
import com.shenzox.finder.injector.InjectConfig
import com.shenzox.finder.injector.RuntimeInjector
import com.shenzox.finder.scanner.ApkExtractor
import com.shenzox.finder.scanner.Il2CppScanner
import com.shenzox.finder.utils.OffsetResult
import com.shenzox.finder.utils.RootChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var scanResult: com.shenzox.finder.utils.ScanResult? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val rootAvailable = intent.getBooleanExtra("rootAvailable", false)
        setupRootBadge(rootAvailable)
        setupButtons()
        detectFFMax()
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
            if (found) {
                binding.tvFfStatus.text = "Free Fire Max: DETECTED"
                binding.tvFfStatus.setTextColor(getColor(com.shenzox.finder.R.color.success))
            } else {
                binding.tvFfStatus.text = "Free Fire Max: NOT FOUND"
                binding.tvFfStatus.setTextColor(getColor(com.shenzox.finder.R.color.error))
            }
        }
    }

    private fun setupButtons() {
        binding.btnScan.setOnClickListener { startScan() }
        binding.btnInject.setOnClickListener { startInject() }
        binding.btnPickApk.setOnClickListener {
            Toast.makeText(this, "APK picker coming soon", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startScan() {
        binding.btnScan.isEnabled = false
        binding.progressScan.visibility = View.VISIBLE
        binding.tvScanStatus.text = "Scanning..."
        appendLog("Starting scan...")

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val extractResult = ApkExtractor(applicationContext).extract()
                        ?: return@withContext null
                    Il2CppScanner().scan(extractResult.libPath, extractResult.metaPath)
                } catch (e: Exception) {
                    null
                }
            }

            binding.btnScan.isEnabled = true
            binding.progressScan.visibility = View.GONE

            if (result != null) {
                scanResult = result
                binding.tvScanStatus.text = "Found ${result.offsets.size} offsets"
                appendLog("Scan complete: ${result.offsets.size} offsets found")
                populateOffsets(result.offsets)
            } else {
                binding.tvScanStatus.text = "Scan failed"
                appendLog("Scan failed — check if FF Max is installed")
            }
        }
    }

    private fun populateOffsets(offsets: List<OffsetResult>) {
        binding.containerOffsets.removeAllViews()
        offsets.forEach { entry ->
            val itemBinding = ItemToggleBinding.inflate(LayoutInflater.from(this))
            itemBinding.tvOffsetName.text = entry.name
            itemBinding.tvOffsetValue.text = entry.hexOffset
            binding.containerOffsets.addView(itemBinding.root)
        }
    }

    private fun startInject() {
        val result = scanResult
        if (result == null) {
            Toast.makeText(this, "Run scan first", Toast.LENGTH_SHORT).show()
            return
        }

        binding.btnInject.isEnabled = false
        appendLog("Injecting...")

        lifecycleScope.launch {
            val success = withContext(Dispatchers.IO) {
                try {
                    val config = InjectConfig(
                        enableHeadshot = true,
                        headshotValue = 2.0f,
                        enableBody = true,
                        bodyValue = 1.5f,
                        enableHP = true,
                        hpValue = 100
                    )
                    RuntimeInjector().inject(result, config)
                } catch (e: Exception) { false }
            }

            binding.btnInject.isEnabled = true
            if (success) {
                appendLog("Inject successful")
                Toast.makeText(this@MainActivity, "Injected!", Toast.LENGTH_SHORT).show()
            } else {
                appendLog("Inject failed — root required")
                Toast.makeText(this@MainActivity, "Inject failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun appendLog(msg: String) {
        val current = binding.tvLog.text.toString()
        binding.tvLog.text = if (current.isEmpty()) msg else "$current\n$msg"
    }
}
