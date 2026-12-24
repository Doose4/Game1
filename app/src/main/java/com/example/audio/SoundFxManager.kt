package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.game.GameSoundEffect
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

interface SoundPlayer {
    fun setVolume(volume: Float)
    fun play(effect: GameSoundEffect)
    fun release()
}

class SoundFxManager : SoundPlayer {
    @Volatile
    private var volume: Float = 0.75f
    private val executor = Executors.newSingleThreadExecutor()

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
    }

    override fun play(effect: GameSoundEffect) {
        val vol = volume
        if (vol <= 0.01f) return
        executor.execute {
            runCatching {
                when (effect) {
                    GameSoundEffect.CAST_CLOSE -> playTone(520.0, 320.0, 85, vol * 0.45f)
                    GameSoundEffect.CAST_MID -> playTone(380.0, 540.0, 130, vol * 0.50f)
                    GameSoundEffect.CAST_FAR -> playTone(260.0, 680.0, 190, vol * 0.60f)
                    GameSoundEffect.HIT -> playTone(190.0, 110.0, 70, vol * 0.40f)
                    GameSoundEffect.HEAL -> playTone(523.25, 783.99, 180, vol * 0.45f)
                    GameSoundEffect.PLAYER_HURT -> playTone(150.0, 85.0, 140, vol * 0.55f)
                    GameSoundEffect.BOSS_VICTORY -> playTone(440.0, 880.0, 320, vol * 0.65f)
                    GameSoundEffect.DEFEAT -> playTone(210.0, 75.0, 420, vol * 0.65f)
                }
            }
        }
    }

    private fun playTone(startHz: Double, endHz: Double, durationMs: Int, gain: Float) {
        val sampleRate = 22050
        val count = (sampleRate * durationMs) / 1000
        if (count <= 0) return
        val samples = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val freq = startHz + (endHz - startHz) * t
            phase += 2.0 * PI * freq / sampleRate
            val env = exp(-3.8 * t) * (1.0 - t * 0.25)
            val v = (sin(phase) * env * gain * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            samples[i] = v.toShort()
        }

        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferBytes = maxOf(minBuf, samples.size * 2)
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
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        track.write(samples, 0, samples.size)
        track.play()
        Thread.sleep(durationMs.toLong() + 25L)
        track.stop()
        track.release()
    }

    override fun release() {
        executor.shutdownNow()
    }
}
