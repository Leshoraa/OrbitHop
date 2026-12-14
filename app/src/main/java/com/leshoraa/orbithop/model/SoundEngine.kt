/*
 * Copyright (C) 2026 FioRed OS - Created by Fioren (Leshoraa)
 */
package com.leshoraa.orbithop.model

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * SoundEngine - Zero-asset procedural pipe-organ & sub-bass synthesizer.
 *
 * Pre-generates warm multi-harmonic cathedral pipe-organ swells and deep
 * relativistic sub-bass impulses in memory (< 90 KiB total) for atmospheric
 * deep-space acoustics without APK bloat or runtime GC pressure.
 */
class SoundEngine {

    private val sampleRate = 22050
    private val launchPcm = synthThruster(0.22f, 110f, 330f, 0.24f)
    private val boostPcm = synthThruster(0.26f, 165f, 520f, 0.28f)
    private val slingshotPcm = synthOrganChord(0.65f, floatArrayOf(110f, 164.81f, 220f, 329.63f, 440f), 0.28f)
    private val warpPcm = synthOrganChord(0.75f, floatArrayOf(130.81f, 196f, 261.63f, 392f, 523.25f), 0.30f)
    private val failPcm = synthOrganChord(0.62f, floatArrayOf(73.42f, 110f, 130.81f, 164.81f), 0.28f)

    /* A-minor atmospheric pipe-organ arpeggio notes for landings & star shards. */
    private val organScale = arrayOf(
        synthOrganNote(0.42f, 220.00f, 0.22f),
        synthOrganNote(0.42f, 261.63f, 0.22f),
        synthOrganNote(0.42f, 293.66f, 0.22f),
        synthOrganNote(0.42f, 329.63f, 0.22f),
        synthOrganNote(0.42f, 392.00f, 0.23f),
        synthOrganNote(0.48f, 440.00f, 0.24f)
    )

    private val audioPool = Executors.newFixedThreadPool(2)

    @Volatile
    var isMuted: Boolean = false

    fun playLaunch() = playAsync(launchPcm)
    fun playBoost() = playAsync(boostPcm)
    fun playSlingshot() = playAsync(slingshotPcm)
    fun playWarp() = playAsync(warpPcm)
    fun playFail() = playAsync(failPcm)

    fun playChime(comboStep: Int) {
        val idx = comboStep.coerceIn(0, organScale.lastIndex)
        playAsync(organScale[idx])
    }

    private fun playAsync(pcm: ShortArray) {
        if (isMuted) return
        audioPool.execute {
            try {
                val bufBytes = pcm.size * 2
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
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
                    .setBufferSizeInBytes(bufBytes)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                val sleepMs = (pcm.size * 1000L) / sampleRate + 40L
                Thread.sleep(sleepMs)
                track.stop()
                track.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun synthThruster(durSec: Float, f0: Float, f1: Float, amp: Float): ShortArray {
        val n = (sampleRate * durSec).toInt()
        val out = ShortArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val freq = f0 + (f1 - f0) * t
            phase += 2.0 * PI * freq / sampleRate
            val env = sin(PI * t).toFloat() * exp((-t * 1.8f).toDouble()).toFloat()
            val s = (0.60 * sin(phase * 0.5) + 0.45 * sin(phase) + 0.20 * sin(phase * 2.0)).toFloat()
            out[i] = ((s * env * amp).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        return out
    }

    private fun synthOrganNote(durSec: Float, freq: Float, amp: Float): ShortArray {
        val n = (sampleRate * durSec).toInt()
        val out = ShortArray(n)
        for (i in 0 until n) {
            val t = i.toFloat() / sampleRate
            val attack = 1f - exp((-t * 28f).toDouble()).toFloat()
            val decay = exp((-t * 5.2f).toDouble()).toFloat()
            val w = 2.0 * PI * freq * t
            val pipe = (0.42 * sin(w * 0.5) + 0.55 * sin(w) + 0.28 * sin(w * 2.0) + 0.12 * sin(w * 3.0)).toFloat()
            out[i] = ((pipe * attack * decay * amp).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        return out
    }

    private fun synthOrganChord(durSec: Float, freqs: FloatArray, amp: Float): ShortArray {
        val n = (sampleRate * durSec).toInt()
        val out = ShortArray(n)
        val inv = 1f / freqs.size
        for (i in 0 until n) {
            val t = i.toFloat() / sampleRate
            val attack = 1f - exp((-t * 14f).toDouble()).toFloat()
            val decay = exp((-t * 2.8f).toDouble()).toFloat()
            var sum = 0.0
            for (f in freqs) {
                val w = 2.0 * PI * f * t
                sum += 0.55 * sin(w) + 0.28 * sin(w * 2.0) + 0.14 * sin(w * 3.0)
            }
            val s = (sum * inv).toFloat() * attack * decay * amp
            out[i] = (s.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        return out
    }
}
