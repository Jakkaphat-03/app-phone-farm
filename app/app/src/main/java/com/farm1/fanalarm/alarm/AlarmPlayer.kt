package com.farm1.fanalarm.alarm

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlin.math.PI
import kotlin.math.sin

/**
 * Siren + vibration on the ALARM stream, so it plays in silent mode and through Do Not Disturb
 * (alarms are allowed by default). The siren is synthesized in memory: nothing depends on the
 * phone's ringtone files, which a user (or an OEM update) could change or delete.
 */
class AlarmPlayer(context: Context) {

    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator: Vibrator =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "farm:alarm")
        .apply { setReferenceCounted(false) }

    private var track: AudioTrack? = null
    private var savedVolume: Int? = null

    val isPlaying: Boolean @Synchronized get() = track != null

    /** Idempotent: calling it while already ringing does nothing. */
    @SuppressLint("WakelockTimeout") // rings until acknowledged — by design
    @Synchronized
    fun start() {
        if (track != null) return
        wakeLock.acquire()
        try {
            savedVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        } catch (e: SecurityException) {
            Log.w(TAG, "cannot raise alarm volume", e)
        }
        track = buildSiren().also { it.play() }
        vibrate()
    }

    @Synchronized
    fun stop() {
        track?.let {
            runCatching { it.stop() }
            it.release()
        }
        track = null
        vibrator.cancel()
        savedVolume?.let { v -> runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, v, 0) } }
        savedVolume = null
        if (wakeLock.isHeld) wakeLock.release()
    }

    private fun vibrate() {
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 800, 400), 0)
        if (Build.VERSION.SDK_INT >= 33) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, ALARM_ATTRS)
        }
    }

    /** "Wail" siren: 650 → 1500 Hz and back over 2 s, looped forever. */
    private fun buildSiren(): AudioTrack {
        val rate = 22_050
        val frames = rate * 2
        val pcm = ShortArray(frames)
        var phase = 0.0
        for (i in 0 until frames) {
            val t = i.toDouble() / frames // 0..1 over the loop
            val tri = if (t < 0.5) t * 2 else (1 - t) * 2 // 0→1→0
            val freq = 650 + 850 * tri
            phase += 2 * PI * freq / rate
            pcm[i] = (sin(phase) * 0.9 * Short.MAX_VALUE).toInt().toShort()
        }
        val t = AudioTrack.Builder()
            .setAudioAttributes(ALARM_ATTRS)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(frames * 2)
            .build()
        t.write(pcm, 0, frames)
        t.setLoopPoints(0, frames, -1)
        return t
    }

    companion object {
        private const val TAG = "AlarmPlayer"
        private val ALARM_ATTRS: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    }
}
