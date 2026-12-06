package com.shenzox.finder.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.AnimationUtils
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.shenzox.finder.R
import com.shenzox.finder.databinding.ActivitySplashBinding
import com.shenzox.finder.utils.RootChecker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Entrance animation
        binding.tvSplashTitle.alpha = 0f
        binding.tvSplashSub.alpha   = 0f

        binding.tvSplashTitle.animate().alpha(1f).setDuration(800).start()
        binding.tvSplashSub.animate().alpha(1f).setDuration(800).setStartDelay(300).start()

        // Glow pulse
        val pulseAnim = AnimationUtils.loadAnimation(this, R.anim.pulse)
        binding.glowCircle.startAnimation(pulseAnim)

        lifecycleScope.launch {
            runStartupChecks()
        }
    }

    private suspend fun runStartupChecks() {
        setStatus("Initializing Shenzo X…")
        delay(600)

        setStatus("Checking root access…")
        delay(400)
        val rooted = RootChecker.isRooted()

        if (rooted) {
            setStatus("Root found — verifying shell access…")
            delay(400)
            val rootShell = RootChecker.hasRootAccess()
            setStatus(if (rootShell) "Root shell confirmed ✓" else "Root binary found — shell limited")
        } else {
            setStatus("Root not detected — runtime inject unavailable")
        }

        delay(500)
        setStatus("Loading scanner engine…")
        delay(400)
        setStatus("Ready.")
        delay(300)

        startActivity(Intent(this@SplashActivity, MainActivity::class.java).apply {
            putExtra("rootAvailable", rooted)
        })
        finish()
        overridePendingTransition(R.anim.fade_in, android.R.anim.fade_out)
    }

    private fun setStatus(msg: String) {
        binding.tvSplashStatus.text = msg
    }
}
