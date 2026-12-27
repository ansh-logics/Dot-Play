package com.anshbhatt.dotmusic.android.ui.pod

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.HandlerThread
import android.view.HapticFeedbackConstants
import android.view.View
import java.util.concurrent.atomic.AtomicBoolean

object PodClicker {
    private const val SAMPLE_RATE = 44100

    private val worker: HandlerThread by lazy { HandlerThread("pod-clicker").apply { start() } }
    private val handler: Handler by lazy { Handler(worker.looper) }
    private val playPending = AtomicBoolean(false)

    @Volatile
    private var initialized = false
    @Volatile
    private var initStarted = false
    @Volatile
    private var tickTrack: AudioTrack? = null
    @Volatile
    private var pressTrack: AudioTrack? = null

    fun init(context: Context) {
        if (initialized || initStarted) return
        synchronized(this) {
            if (initialized || initStarted) return
            initStarted = true
            handler.post {
                try {
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    val format = AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()

                    tickTrack = buildTrack(attrs, format, durationMs = 3, freqHz = 2200.0)
                    pressTrack = buildTrack(attrs, format, durationMs = 5, freqHz = 1300.0)
                } catch (_: Throwable) {
                    tickTrack = null
                    pressTrack = null
                } finally {
                    initialized = true
                }
            }
        }
    }

    fun tick(view: View) {
        if (PodPrefs.clicker.value) {
            play(tickTrack)
        }
        if (PodPrefs.haptics.value) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    fun press(view: View) {
        if (PodPrefs.clicker.value) {
            play(pressTrack)
        }
        if (PodPrefs.haptics.value) {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    private fun buildTrack(
        attrs: AudioAttributes,
        format: AudioFormat,
        durationMs: Int,
        freqHz: Double,
    ): AudioTrack {
        val sampleCount = (SAMPLE_RATE * durationMs) / 1000
        val pcm = ShortArray(sampleCount)
        val peak = 0.22 * Short.MAX_VALUE
        for (i in 0 until sampleCount) {
            val phase = (i * freqHz / SAMPLE_RATE) % 1.0
            val square = if (phase < 0.5) 1.0 else -1.0
            val envelope = 1.0 - (i.toDouble() / sampleCount)
            pcm[i] = (square * envelope * peak).toInt().toShort()
        }
        return AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
            .apply {
                write(pcm, 0, pcm.size)
            }
    }

    private fun play(track: AudioTrack?) {
        if (track == null) return
        // Coalesce: if a click is still waiting to play, drop this one instead of queueing a burst.
        if (!playPending.compareAndSet(false, true)) return
        handler.post {
            try {
                track.stop()
                track.reloadStaticData()
                track.play()
            } catch (_: Throwable) {
            } finally {
                playPending.set(false)
            }
        }
    }
}
