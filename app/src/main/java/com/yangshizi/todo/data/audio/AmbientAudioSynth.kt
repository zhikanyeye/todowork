package com.yangshizi.todo.data.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Random

/**
 * 合成背景音生成器
 *
 * 使用 AudioTrack 实时合成白噪音和棕噪音。
 *
 * 其余自然音效（雨声、海浪、溪流、篝火等）已使用 res/raw 中的
 * 高保真 MP3 录音，通过 [RealAudioPlayer] 播放，不再在此合成。
 */
object AmbientAudioSynth {
    private const val TAG = "AmbientAudioSynth"
    private const val SAMPLE_RATE = 44100
    private val playbackMutex = Mutex()
    private var synthJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default)

    enum class SoundType(val displayName: String) {
        NONE("无背景音"),
        WHITE_NOISE("深度全神 (白噪音)"),
        BROWN_NOISE("低频安定 (棕噪音)"),
        // 兼容旧版本持久化值：FOCUS_PAD 仅用于解析迁移，不再展示或播放。
        FOCUS_PAD("已移除的和弦铺底"),
        CUSTOM("自定义音乐 (导入外部音频)")
    }

    private var currentType = SoundType.NONE

    @Synchronized
    fun start(type: SoundType) {
        if (currentType == type && synthJob?.isActive == true) return
        stop()
        if (type == SoundType.NONE || type == SoundType.CUSTOM || type == SoundType.FOCUS_PAD) return
        currentType = type

        synthJob = scope.launch {
            playbackMutex.withLock { playNoise(type) }
        }
    }

    private fun CoroutineScope.playNoise(type: SoundType) {
        var trackToRelease: AudioTrack? = null
        try {
            val minBufferSize = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBufferSize * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            trackToRelease = track

            val random = Random()
            val buffer = ShortArray(1024)

            var lastOut = 0f
            var brownOut = 0f
            track.setVolume(0.88f)
            track.play()
            while (isActive) {
                for (i in buffer.indices) {
                    val sample: Float = when (type) {
                        SoundType.WHITE_NOISE -> {
                            val noise = random.nextFloat() * 2f - 1f
                            val filtered = lastOut + 0.35f * (noise - lastOut)
                            lastOut = filtered
                            filtered * 0.12f
                        }
                        SoundType.BROWN_NOISE -> {
                            val white = random.nextFloat() * 2f - 1f
                            brownOut = (brownOut + white * 0.018f).coerceIn(-1f, 1f)
                            brownOut * 0.32f
                        }
                        else -> 0f
                    }

                    val pcmSample = (sample * 32767).toInt().coerceIn(-32768, 32767)
                    buffer[i] = pcmSample.toShort()
                }
                val written = track.write(buffer, 0, buffer.size)
                if (written <= 0) {
                    Log.w(TAG, "AudioTrack write returned $written")
                    break
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Audio synthesis failed", e)
        } finally {
            trackToRelease?.let { track ->
                runCatching { track.stop() }
                track.release()
            }
        }
    }

    @Synchronized
    fun stop() {
        currentType = SoundType.NONE
        synthJob?.cancel()
        synthJob = null
    }
}
