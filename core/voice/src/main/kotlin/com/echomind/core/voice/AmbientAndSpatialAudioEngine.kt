package com.echomind.core.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Zero-asset offline audio synthesizer providing:
 * 1. Seamless gentle brown-noise bed ("Focus Through Noise" / cocktail-party training)
 * 2. True stereo-panned chime cues for Method of Loci ("Sound Palace")
 */
class AmbientAndSpatialAudioEngine {
    @Volatile
    private var ambientRunning = false
    private var ambientThread: Thread? = null
    private var ambientTrack: AudioTrack? = null

    fun startAmbientNoise() {
        if (ambientRunning) return
        ambientRunning = true
        ambientThread = Thread {
            val sampleRate = 16000
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull()

            if (track == null) {
                ambientRunning = false
                return@Thread
            }

            ambientTrack = track
            runCatching { track.play() }

            val chunk = ShortArray(1024)
            var last = 0f
            val rng = Random(42)
            while (ambientRunning) {
                for (i in chunk.indices) {
                    val white = (rng.nextFloat() * 2f - 1f)
                    // Soft warm brown noise filter
                    last = (last + 0.03f * white) / 1.03f
                    val sample = (last * 4200f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    chunk[i] = sample.toShort()
                }
                runCatching { track.write(chunk, 0, chunk.size) }
            }

            runCatching {
                track.stop()
                track.release()
            }
            ambientTrack = null
        }.apply {
            isDaemon = true
            name = "EchoMindAmbientNoise"
            start()
        }
    }

    fun stopAmbientNoise() {
        ambientRunning = false
        ambientThread?.interrupt()
        ambientThread = null
    }

    /**
     * Plays a gentle stereo-panned sine chime (-1.0 left .. +1.0 right) for spatial loci anchors.
     */
    suspend fun playSpatialAnchorChime(pan: Float, freqHz: Float = 520f, durationMs: Int = 180) =
        withContext(Dispatchers.IO) {
            val sampleRate = 22050
            val frames = (sampleRate * durationMs) / 1000
            val stereo = ShortArray(frames * 2)
            val clampedPan = pan.coerceIn(-1f, 1f)
            // Equal-power stereo panning
            val angle = ((clampedPan + 1f) * 0.25f) * PI
            val leftGain = cos(angle).toFloat()
            val rightGain = sin(angle).toFloat()

            for (i in 0 until frames) {
                val t = i.toDouble() / sampleRate
                val env = sin(PI * i / frames).toFloat() // smooth fade in/out
                val wave = sin(2.0 * PI * freqHz * t).toFloat() * env * 0.22f
                val l = (wave * leftGain * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                val r = (wave * rightGain * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                stereo[i * 2] = l
                stereo[i * 2 + 1] = r
            }

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(stereo.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
            }.getOrNull() ?: return@withContext

            runCatching {
                track.write(stereo, 0, stereo.size)
                track.play()
                Thread.sleep(durationMs.toLong() + 40L)
                track.stop()
                track.release()
            }
        }
}
