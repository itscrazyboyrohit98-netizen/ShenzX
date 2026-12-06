package com.shenzox.finder.ui

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.View
import android.view.animation.AnimationUtils
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.shenzox.finder.R
import com.shenzox.finder.databinding.ActivityMainBinding
import com.shenzox.finder.injector.RuntimeInjector
import com.shenzox.finder.scanner.ApkExtractor
import com.shenzox.finder.scanner.Il2CppScanner
import com.shenzox.finder.utils.OffsetEntry
import com.shenzox.finder.utils.OffsetResult
import com.shenzox.finder.utils.OffsetSerializer
import com.shenzox.finder.utils.RootChecker
import com.shenzox.finder.utils.ScanResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var rootAvailable = false
    private var currentScanResult: ScanResult? = null
    private var manualApkPath: String? = null

    // Toggle refs (label + switch pairs)
    private data class ToggleRef(val label: TextView, val offset: TextView, val switch: Switch)
    private lateinit var toggleHeadshot: ToggleRef
    private lateinit var toggleBody:     ToggleRef
    private lateinit var toggleHP:       ToggleRef
    private lateinit var toggleFullChar: ToggleRef

    private val pickApkLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        val path = getRealPath(uri)
        if (path != null) {
            manualApkPath = path
            binding.tvFFStatus.text = "APK selected: ${path.substringAfterLast('/')}"
        } else {
            appendLog("Could not resolve path from URI — copy APK to /sdcard/ and select again")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        rootAvailable = intent.getBooleanExtra("rootAvailable", false)

        setupToggles()
        setupRootBadge()
        setupFFDetection()
        setupClickListeners()
        animateEntrance()
    }

    private fun setupToggles() {
        fun ref(view: View): ToggleRef = ToggleRef(
            label  = view.findViewById(R.id.tvToggleLabel),
            offset = view.findViewById(R.id.tvToggleOffset),
            switch = view.findViewById(R.id.switchToggle)
        )
        toggleHeadshot = ref(binding.toggleHeadshot)
        toggleBody     = ref(binding.toggleBody)
        toggleHP       = ref(binding.toggleHP)
        toggleFullChar = ref(binding.toggleFullChar)

        toggleHeadshot.label.text = "Headshot Modifier"
        toggleBody.label.text     = "Body Damage Mod"
        toggleHP.label.text       = "HP Modifier"
        toggleFullChar.label.text = "Full Character Base"

        toggleHeadshot.offset.text = "Offset: scan first"
        toggleBody.offset.text     = "Offset: scan first"
        toggleHP.offset.text       = "Offset: scan first"
        toggleFullChar.offset.text = "Offset: scan first"
    }

    private fun setupRootBadge() {
        if (rootAvailable) {
            binding.tvRootStatus.text = "Root access available — runtime inject enabled"
            binding.tvRootBadge.text  = "ROOTED"
            binding.tvRootBadge.setTextColor(ContextCompat.getColor(this, R.color.success))
            binding.rootIndicator.setBackgroundColor(ContextCompat.getColor(this, R.color.success))
        } else {
            binding.tvRootStatus.text = "No root — runtime inject disabled"
            binding.tvRootBadge.text  = "NO ROOT"
            binding.tvRootBadge.setTextColor(ContextCompat.getColor(this, R.color.error))
            binding.rootIndicator.setBackgroundColor(ContextCompat.getColor(this, R.color.error))
        }
    }

    private fun setupFFDetection() {
        lifecycleScope.launch(Dispatchers.IO) {
            val installed = isFFInstalled()
            withContext(Dispatchers.Main) {
                if (installed) {
                    binding.tvFFStatus.text = "FF Max detected on device"
                    binding.tvFFVersion.text = getFFVersion() ?: "version unknown"
                } else {
                    binding.tvFFStatus.text  = "FF Max not installed — select APK manually"
                    binding.tvFFVersion.text = "---"
                }
            }
        }
    }

    private fun setupClickListeners() {
        binding.btnSelectApk.setOnClickListener {
            pickApkLauncher.launch("application/vnd.android.package-archive")
        }

        binding.btnScan.setOnClickListener { startScan() }

        binding.btnInject.setOnClickListener { startInject() }
    }

    private fun startScan() {
        binding.btnScan.isEnabled = false
        binding.scanProgress.visibility = View.VISIBLE
        binding.scanProgress.isIndeterminate = true
        clearLog()

        lifecycleScope.launch(Dispatchers.IO) {
            val extractor = ApkExtractor(this@MainActivity) { msg ->
                runOnUiThread { appendLog(msg) }
            }

            appendLog("Locating FF Max APK…")
            val extracted = extractor.findAndExtract(manualApkPath)

            if (extracted.libPath == null) {
                runOnUiThread {
                    appendLog("ERROR: libil2cpp.so not found — select APK manually")
                    binding.btnScan.isEnabled = true
                    binding.scanProgress.visibility = View.GONE
                }
                return@launch
            }

            appendLog("Starting IL2CPP scan…")
            val scanner = Il2CppScanner(
                libPath      = extracted.libPath,
                metadataPath = extracted.metaPath ?: "",
                onLog        = { msg -> runOnUiThread { appendLog(msg) } }
            )

            val result = scanner.scan()
            currentScanResult = result

            runOnUiThread {
                binding.scanProgress.isIndeterminate = false
                binding.scanProgress.progress = 100

                if (result.offsets.isNotEmpty()) {
                    updateToggleOffsets(result.offsets)
                    binding.btnInject.isEnabled = rootAvailable
                    appendLog("─── Scan complete: ${result.offsets.size} offsets found ───")

                    // Go to result screen
                    val intent = Intent(this@MainActivity, OffsetResultActivity::class.java)
                    intent.putExtra("scanJson", OffsetSerializer.toJson(result))
                    startActivity(intent)
                    overridePendingTransition(R.anim.slide_up, android.R.anim.fade_out)
                } else {
                    appendLog("No offsets found — may need AOB patterns or newer metadata")
                }

                binding.btnScan.isEnabled = true
            }
        }
    }

    private fun startInject() {
        val result = currentScanResult ?: run {
            Toast.makeText(this, "Scan first!", Toast.LENGTH_SHORT).show()
            return
        }

        binding.btnInject.isEnabled = false
        binding.tvInjectStatus.text = "Injecting…"
        binding.tvInjectStatus.setTextColor(ContextCompat.getColor(this, R.color.warning))

        val config = RuntimeInjector.InjectConfig(
            enableHeadshot = toggleHeadshot.switch.isChecked,
            enableBody     = toggleBody.switch.isChecked,
            enableHP       = toggleHP.switch.isChecked
        )

        lifecycleScope.launch(Dispatchers.IO) {
            val injector = RuntimeInjector { msg -> runOnUiThread { appendLog(msg) } }
            val ok = injector.inject(result.offsets, config)

            withContext(Dispatchers.Main) {
                if (ok) {
                    binding.tvInjectStatus.text = "✓ Inject successful"
                    binding.tvInjectStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.success))
                } else {
                    binding.tvInjectStatus.text = "✗ Inject failed — check log"
                    binding.tvInjectStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.error))
                }
                binding.btnInject.isEnabled = true
            }
        }
    }

    private fun updateToggleOffsets(offsets: List<OffsetEntry>) {
        for (entry in offsets) {
            when {
                entry.name.contains("Headshot", ignoreCase = true) ->
                    toggleHeadshot.offset.text = "Offset: ${entry.hexOffset}"
                entry.name.contains("Body", ignoreCase = true) ->
                    toggleBody.offset.text = "Offset: ${entry.hexOffset}"
                entry.name.contains("HP", ignoreCase = true) ->
                    toggleHP.offset.text = "Offset: ${entry.hexOffset}"
                entry.name.contains("Character", ignoreCase = true) ->
                    toggleFullChar.offset.text = "Offset: ${entry.hexOffset}"
            }
        }
    }

    private fun appendLog(msg: String) {
        val current = binding.tvScanLog.text.toString()
        val newText  = if (current == "Ready to scan.") msg else "$current\n$msg"
        binding.tvScanLog.text = newText
    }

    private fun clearLog() {
        binding.tvScanLog.text = ""
    }

    private fun animateEntrance() {
        val slideUp = AnimationUtils.loadAnimation(this, R.anim.slide_up)
        binding.cardRoot.startAnimation(slideUp)
        binding.cardFF.postDelayed({ binding.cardFF.startAnimation(slideUp) }, 100)
        binding.cardScan.postDelayed({ binding.cardScan.startAnimation(slideUp) }, 200)
        binding.cardInject.postDelayed({ binding.cardInject.startAnimation(slideUp) }, 300)
    }

    private fun isFFInstalled(): Boolean = try {
        packageManager.getApplicationInfo(ApkExtractor.FF_PACKAGE, 0)
        true
    } catch (e: Exception) { false }

    private fun getFFVersion(): String? = try {
        packageManager.getPackageInfo(ApkExtractor.FF_PACKAGE, 0).versionName
    } catch (e: Exception) { null }

    private fun getRealPath(uri: Uri): String? {
        // Try content resolver path
        return try {
            contentResolver.openFileDescriptor(uri, "r")?.use {
                // Use proc/fd to get real path
                val fdPath = "/proc/self/fd/${it.fd}"
                java.io.File(fdPath).canonicalPath.takeIf { p -> p.startsWith("/") }
            }
        } catch (e: Exception) { null }
    }

    private fun appendLog(msg: String, fromThread: Boolean = false) {
        if (fromThread) runOnUiThread { appendLog(msg) } else {
            val current = binding.tvScanLog.text.toString()
            val newText  = if (current.isEmpty() || current == "Ready to scan.") msg else "$current\n$msg"
            binding.tvScanLog.text = newText
        }
    }
}
