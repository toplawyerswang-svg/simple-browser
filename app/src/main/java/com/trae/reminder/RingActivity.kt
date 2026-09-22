package com.trae.reminder

import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RingActivity : AppCompatActivity() {

    companion object {
        private const val RING_DURATION_MS = 10 * 60_000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private val stopRunnable = Runnable { stopAndFinish() }
    private val externalStopCallback = Runnable { finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyLockScreenFlags()
        setContentView(R.layout.activity_ring)
        findViewById<Button>(R.id.btnStop).setOnClickListener { stopAndFinish() }
        Ringer.onStopped = externalStopCallback
        startRinging()
        scheduleAutoStop()
    }

    override fun onResume() {
        super.onResume()
        if (!Ringer.ringing) finish()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handler.removeCallbacks(stopRunnable)
        Ringer.extend()
        startRinging()
        scheduleAutoStop()
    }

    private fun applyLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun scheduleAutoStop() {
        handler.postDelayed(stopRunnable, RING_DURATION_MS)
    }

    private fun startRinging() {
        val title = intent.getStringExtra("title") ?: "提醒"
        findViewById<TextView>(R.id.tvTitle).text = title
        findViewById<TextView>(R.id.tvNow).text =
            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        Ringer.start(this)
    }

    private fun stopAndFinish() {
        handler.removeCallbacks(stopRunnable)
        Ringer.stop()
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (Ringer.onStopped === externalStopCallback) Ringer.onStopped = null
        handler.removeCallbacks(stopRunnable)
        Ringer.stop()
    }
}
