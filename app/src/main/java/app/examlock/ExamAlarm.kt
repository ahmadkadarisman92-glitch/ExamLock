package app.examlock

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper

/**
 * Sirene keras lewat aliran ALARM (tidak ikut volume media/dering, tembus mode senyap).
 * Volume alarm dipaksa maksimum tiap 300 ms, jadi menurunkan volume tidak berpengaruh.
 * Tidak berbunyi bila mode "Jangan ganggu: hanya alarm tertentu/senyap total" aktif atau
 * suara dialihkan ke headset/Bluetooth.
 */
object ExamAlarm {
    private var track: AudioTrack? = null
    private var audio: AudioManager? = null
    private var oldVolume = -1
    private val handler = Handler(Looper.getMainLooper())
    private val keepLoud = object : Runnable {
        override fun run() {
            forceMax()
            handler.postDelayed(this, 300)
        }
    }

    val isOn: Boolean get() = track != null

    fun start(context: Context) {
        if (track != null) return
        try {
            val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio = am
            oldVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            forceMax()

            val sampleRate = 22050
            val frames = sampleRate * 2                    // sirene naik-turun 2 detik, diulang terus
            val pcm = ShortArray(frames)
            var phase = 0.0
            for (i in 0 until frames) {
                val pos = i.toDouble() / frames
                val freq = 600.0 + 900.0 * (if (pos < 0.5) pos * 2 else (1 - pos) * 2)
                phase += 2 * Math.PI * freq / sampleRate
                val v = (Math.sin(phase) * 1.8).coerceIn(-1.0, 1.0)   // dipotong -> hampir gelombang kotak (nyaring)
                pcm[i] = (v * Short.MAX_VALUE).toInt().toShort()
            }
            val at = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(frames * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            at.write(pcm, 0, frames)
            at.setLoopPoints(0, frames, -1)
            at.setVolume(1.0f)
            at.play()
            track = at
            handler.post(keepLoud)
        } catch (e: Exception) {
            track = null
        }
    }

    private fun forceMax() {
        try {
            val am = audio ?: return
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        } catch (_: Exception) { }
    }

    fun stop() {
        handler.removeCallbacks(keepLoud)
        track?.let {
            try { it.stop() } catch (_: Exception) { }
            it.release()
        }
        track = null
        try { if (oldVolume >= 0) audio?.setStreamVolume(AudioManager.STREAM_ALARM, oldVolume, 0) } catch (_: Exception) { }
    }
}
