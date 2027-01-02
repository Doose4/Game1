package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.game.GameSoundEffect
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

interface SoundPlayer {
    fun setVolume(volume: Float)
    fun play(effect: GameSoundEffect)
    fun release()
}

internal interface SoundTrackHandle {
    fun write(samples: ShortArray, offsetInShorts: Int, sizeInShorts: Int)
    fun play()
    fun stop()
    fun release()
}

private class ManagedSoundTrack(private val delegate: SoundTrackHandle) {
    private val released = AtomicBoolean(false)

    fun write(samples: ShortArray) = delegate.write(samples, 0, samples.size)
    fun play() = delegate.play()

    fun stopAndReleaseOnce() {
        if (!released.compareAndSet(false, true)) return
        runCatching { delegate.stop() }
        runCatching { delegate.release() }
    }
}

private class AndroidAudioTrackHandle(
    private val track: AudioTrack
) : SoundTrackHandle {
    override fun write(samples: ShortArray, offsetInShorts: Int, sizeInShorts: Int) {
        track.write(samples, offsetInShorts, sizeInShorts)
    }

    override fun play() {
        track.play()
    }

    override fun stop() {
        track.stop()
    }

    override fun release() {
        track.release()
    }
}

class SoundFxManager internal constructor(
    private val trackFactory: (sampleRate: Int, bufferBytes: Int) -> SoundTrackHandle,
    private val sleepMs: (Long) -> Unit,
    private val executorFactory: () -> ExecutorService
) : SoundPlayer {

    constructor() : this(
        trackFactory = { sampleRate, bufferBytes ->
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val resolvedBytes = maxOf(minBuf, bufferBytes)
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
                .setBufferSizeInBytes(resolvedBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            AndroidAudioTrackHandle(track)
        },
        sleepMs = { Thread.sleep(it) },
        executorFactory = { Executors.newSingleThreadExecutor() }
    )

    private val lifecycleLock = Any()
    private val activeTracks = LinkedHashSet<ManagedSoundTrack>()

    @Volatile
    private var volume: Float = 0.75f

    @Volatile
    private var released: Boolean = false

    private val executor: ExecutorService = executorFactory()

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
    }

    override fun play(effect: GameSoundEffect) {
        val vol = volume
        if (vol <= 0.01f || released) return
        val task = Runnable {
            if (released || Thread.currentThread().isInterrupted) return@Runnable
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
                    GameSoundEffect.BELL_CHIME -> playTone(880.0, 660.0, 260, vol * 0.45f)
                    GameSoundEffect.STONE_CLICK -> playTone(310.0, 180.0, 55, vol * 0.35f)
                    GameSoundEffect.BOULDER_SETTLE -> playTone(125.0, 68.0, 115, vol * 0.40f)
                }
            }
        }
        synchronized(lifecycleLock) {
            if (released || executor.isShutdown) return
            try {
                executor.execute(task)
            } catch (_: RejectedExecutionException) {
                // Safe ignore during concurrent release/shutdown.
            }
        }
    }

    private fun playTone(startHz: Double, endHz: Double, durationMs: Int, gain: Float) {
        if (released || Thread.currentThread().isInterrupted) return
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

        val bufferBytes = samples.size * 2
        val managed = ManagedSoundTrack(trackFactory(sampleRate, bufferBytes))
        val shouldPlay = synchronized(lifecycleLock) {
            if (released) {
                false
            } else {
                activeTracks.add(managed)
                true
            }
        }
        if (!shouldPlay) {
            managed.stopAndReleaseOnce()
            return
        }
        try {
            if (Thread.currentThread().isInterrupted || released) return
            managed.write(samples)
            if (Thread.currentThread().isInterrupted || released) return
            managed.play()
            sleepMs(durationMs.toLong() + 25L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            synchronized(lifecycleLock) {
                activeTracks.remove(managed)
            }
            managed.stopAndReleaseOnce()
        }
    }

    override fun release() {
        val tracksToRelease: List<ManagedSoundTrack>
        synchronized(lifecycleLock) {
            if (released) return
            released = true
            tracksToRelease = activeTracks.toList()
            activeTracks.clear()
            executor.shutdownNow()
        }
        tracksToRelease.forEach { it.stopAndReleaseOnce() }
    }
}
