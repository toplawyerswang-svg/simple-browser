package com.trae.reminder

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator

object Ringer {
    private const val DURATION_MS = 10 * 60_000L
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private val stopRunnable = Runnable { stop() }

    val ringing: Boolean
        get() = player?.isPlaying == true || vibrator != null

    var onStopped: Runnable? = null

    fun start(context: Context) {
        if (ringing) return
        stop()
        val app = context.applicationContext
        wakeLock = (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "trae:reminder:ring")
            .apply { acquire(DURATION_MS) }

        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        player = MediaPlayer().apply {
            runCatching {
                setDataSource(app, uri)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                isLooping = true
                prepare()
                start()
            }
        }

        @Suppress("DEPRECATION")
        vibrator = app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        val pattern = longArrayOf(0, 600, 400, 600, 1200)
        if (Build.VERSION.SDK_INT >= 26) {
            vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            vibrator?.vibrate(pattern, 0)
        }

        handler.postDelayed(stopRunnable, DURATION_MS)
    }

    fun extend() {
        if (ringing) {
            handler.removeCallbacks(stopRunnable)
            handler.postDelayed(stopRunnable, DURATION_MS)
        }
    }

    fun stop() {
        handler.removeCallbacks(stopRunnable)
        val wasRinging = ringing
        runCatching { player?.takeIf { it.isPlaying }?.stop() }
        player?.release()
        player = null
        vibrator?.cancel()
        vibrator = null
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        if (wasRinging) onStopped?.let { cb -> handler.post(cb) }
    }
}
