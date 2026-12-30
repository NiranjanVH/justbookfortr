package com.example.data.scanner

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

/**
 * Gentle, ringer-aware alert helper:
 * - When phone is in SILENT or VIBRATE mode: NO beep — triggers vibration pulses instead.
 * - When phone is in NORMAL mode: plays a soft, low-volume notification beep via AudioTrack.
 */
object SignalSoundAlertHelper {
    private const val TAG = "SignalSoundAlert"
    private const val SAMPLE_RATE = 44100
    private val playMutex = Mutex()

    suspend fun playDmiBeep(context: Context) = playMutex.withLock {
        val appContext = context.applicationContext
        withContext(Dispatchers.IO) {
            if (isSilentOrVibrateMode(appContext)) {
                playVibrationPattern(
                    context = appContext,
                    timings = longArrayOf(0L, 120L, 100L, 120L, 100L, 120L),
                    amplitudes = intArrayOf(0, 140, 0, 140, 0, 140)
                )
                return@withContext
            }

            val played = playPcmPattern(
                beeps = 3,
                freqHz = 880.0,
                secondaryFreqHz = 0.0,
                beepDurationMs = 150,
                gapDurationMs = 130,
                amplitude = 0.14,
                usage = AudioAttributes.USAGE_NOTIFICATION
            )
            if (!played) {
                val mediaPlayed = playPcmPattern(
                    beeps = 3,
                    freqHz = 880.0,
                    secondaryFreqHz = 0.0,
                    beepDurationMs = 150,
                    gapDurationMs = 130,
                    amplitude = 0.12,
                    usage = AudioAttributes.USAGE_MEDIA
                )
                if (!mediaPlayed) {
                    playToneGeneratorFallback(
                        beeps = 3,
                        durationMs = 150,
                        gapMs = 260L,
                        stream = AudioManager.STREAM_NOTIFICATION,
                        volume = 25
                    )
                }
            }
        }
    }

    /**
     * Gentle alert for BTC 1D / 4H signals:
     * - Silent/Vibrate mode: 4 vibration pulses (no sound).
     * - Normal mode: 4 soft low-volume dual-tone beeps.
     */
    suspend fun playBtcLoudBeep(context: Context) = playMutex.withLock {
        val appContext = context.applicationContext
        withContext(Dispatchers.IO) {
            if (isSilentOrVibrateMode(appContext)) {
                playVibrationPattern(
                    context = appContext,
                    timings = longArrayOf(0L, 160L, 110L, 160L, 110L, 160L, 110L, 160L),
                    amplitudes = intArrayOf(0, 180, 0, 180, 0, 180, 0, 180)
                )
                return@withContext
            }

            val played = playPcmPattern(
                beeps = 4,
                freqHz = 960.0,
                secondaryFreqHz = 480.0,
                beepDurationMs = 180,
                gapDurationMs = 130,
                amplitude = 0.20,
                usage = AudioAttributes.USAGE_NOTIFICATION
            )
            if (!played) {
                val mediaPlayed = playPcmPattern(
                    beeps = 4,
                    freqHz = 960.0,
                    secondaryFreqHz = 480.0,
                    beepDurationMs = 180,
                    gapDurationMs = 130,
                    amplitude = 0.16,
                    usage = AudioAttributes.USAGE_MEDIA
                )
                if (!mediaPlayed) {
                    playToneGeneratorFallback(
                        beeps = 4,
                        durationMs = 180,
                        gapMs = 290L,
                        stream = AudioManager.STREAM_NOTIFICATION,
                        volume = 35
                    )
                }
            }
        }
    }

    internal fun shouldVibrateInsteadOfBeep(ringerMode: Int): Boolean {
        return ringerMode == AudioManager.RINGER_MODE_SILENT ||
            ringerMode == AudioManager.RINGER_MODE_VIBRATE
    }

    private fun isSilentOrVibrateMode(context: Context): Boolean {
        return try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return false
            shouldVibrateInsteadOfBeep(audioManager.ringerMode)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read ringerMode: ${e.message}")
            false
        }
    }

    private fun playVibrationPattern(
        context: Context,
        timings: LongArray,
        amplitudes: IntArray
    ) {
        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = if (vibrator.hasAmplitudeControl()) {
                    VibrationEffect.createWaveform(timings, amplitudes, -1)
                } else {
                    VibrationEffect.createWaveform(timings, -1)
                }
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(timings, -1)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Vibration alert failed: ${e.message}")
        }
    }

    private fun playPcmPattern(
        beeps: Int,
        freqHz: Double,
        secondaryFreqHz: Double,
        beepDurationMs: Int,
        gapDurationMs: Int,
        amplitude: Double,
        usage: Int
    ): Boolean {
        var track: AudioTrack? = null
        return try {
            val beepSamples = (SAMPLE_RATE * beepDurationMs) / 1000
            val gapSamples = (SAMPLE_RATE * gapDurationMs) / 1000
            val totalSamples = beeps * beepSamples + (beeps - 1).coerceAtLeast(0) * gapSamples
            val pcm = ShortArray(totalSamples)
            val fadeSamples = (SAMPLE_RATE * 14) / 1000 // smooth fade to eliminate clicks

            var offset = 0
            for (b in 0 until beeps) {
                for (i in 0 until beepSamples) {
                    val env = when {
                        i < fadeSamples -> i.toDouble() / fadeSamples.toDouble()
                        i > beepSamples - fadeSamples -> (beepSamples - i).toDouble() / fadeSamples.toDouble()
                        else -> 1.0
                    }
                    val t = i.toDouble() / SAMPLE_RATE.toDouble()
                    val wave = if (secondaryFreqHz > 0.0) {
                        0.72 * sin(2.0 * PI * freqHz * t) + 0.28 * sin(2.0 * PI * secondaryFreqHz * t)
                    } else {
                        sin(2.0 * PI * freqHz * t)
                    }
                    pcm[offset + i] = (wave * env * amplitude * Short.MAX_VALUE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                offset += beepSamples + if (b < beeps - 1) gapSamples else 0
            }

            val attrs = AudioAttributes.Builder()
                .setUsage(usage)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            val byteCount = pcm.size * 2
            track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(byteCount)
                .build()

            val written = track.write(pcm, 0, pcm.size)
            if (written <= 0) {
                Log.w(TAG, "AudioTrack write returned $written")
                return false
            }

            track.play()
            val totalDurationMs = (beeps * beepDurationMs + (beeps - 1).coerceAtLeast(0) * gapDurationMs).toLong()
            Thread.sleep(totalDurationMs + 140L)
            true
        } catch (e: Exception) {
            Log.w(TAG, "PCM beep failed (usage=$usage): ${e.message}")
            false
        } finally {
            try {
                track?.stop()
            } catch (_: Exception) {
            }
            try {
                track?.release()
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun playToneGeneratorFallback(
        beeps: Int,
        durationMs: Int,
        gapMs: Long,
        stream: Int,
        volume: Int
    ) {
        var tg: ToneGenerator? = null
        try {
            tg = ToneGenerator(stream, volume.coerceIn(10, 50))
            repeat(beeps) { idx ->
                tg.startTone(ToneGenerator.TONE_PROP_BEEP, durationMs)
                delay(if (idx < beeps - 1) gapMs else durationMs.toLong() + 80L)
            }
        } catch (e: Exception) {
            Log.w(TAG, "ToneGenerator fallback failed: ${e.message}")
        } finally {
            try {
                tg?.release()
            } catch (_: Exception) {
            }
        }
    }
}
