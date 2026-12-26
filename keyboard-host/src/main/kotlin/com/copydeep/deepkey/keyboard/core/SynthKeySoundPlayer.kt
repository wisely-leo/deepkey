package com.copydeep.deepkey.keyboard.core

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * [SoundPool]-backed [KeySoundPlayer] playing the in-memory synthesised voices
 * from [KeySoundSynth].
 *
 * PCM is rendered once per voice, written to a tiny WAV under the app cache
 * directory and preloaded by [SoundPool]. If a voice is not ready yet (or
 * preloading failed), playback silently degrades to [fallback] so a key press
 * never ends up mute.
 */
class SynthKeySoundPlayer(
    context: Context,
    private val fallback: KeySoundPlayer,
) : KeySoundPlayer {

    private val appContext = context.applicationContext

    private val soundIds = IntArray(KeySound.entries.size)

    private var soundPool: SoundPool? = null

    override fun prepare() {
        if (soundPool != null) return
        val pool = runCatching { createPool() }.getOrNull() ?: return
        soundPool = pool
        val dir = File(appContext.cacheDir, CACHE_DIR).apply { mkdirs() }
        for (sound in KeySound.entries) {
            runCatching {
                val file = cachedVoiceFile(dir, sound)
                // 合成结果只取决于 [KeySoundSynth] 的参数：缓存文件在（文件名带参数指纹）
                // 就跳过渲染与写盘，避免每次输入法进程启动都在主线程重写三份 WAV。
                if (!file.isFile) writeVoiceFile(file, KeySoundSynth.render(sound))
                soundIds[sound.ordinal] = pool.load(file.absolutePath, LOAD_PRIORITY)
            }
        }
    }

    /** 缓存文件名带合成参数指纹：音色参数改动后自动换名重写，不会读到过期音频。 */
    private fun cachedVoiceFile(dir: File, sound: KeySound): File {
        val voice = KeySoundSynth.voice(sound)
        val fingerprint = listOf(
            voice.frequencies.contentHashCode(),
            voice.coefficients.contentHashCode(),
            voice.attackSamples,
            voice.decaySamples,
            voice.frameCount,
            voice.phaseOffsetSamples,
            voice.peak,
        ).hashCode()
        val base = FILE_NAMES[sound.ordinal].substringBeforeLast('.')
        return File(dir, "$base-${Integer.toHexString(fingerprint)}.wav")
    }

    /** 先写临时文件再改名：进程写到一半被杀也不会留下"文件在但内容截断"的缓存。 */
    private fun writeVoiceFile(target: File, pcm: ShortArray) {
        val tmp = File(target.parentFile, target.name + TMP_SUFFIX)
        writeWav(tmp, pcm)
        if (!tmp.renameTo(target)) tmp.delete()
    }

    override fun play(sound: KeySound) {
        val pool = soundPool
        val id = soundIds[sound.ordinal]
        val played = pool != null && id != 0 && runCatching {
            pool.play(id, VOLUME, VOLUME, PLAY_PRIORITY, NO_LOOP, NORMAL_RATE) != 0
        }.getOrDefault(false)
        if (!played) fallback.play(sound)
    }

    override fun release() {
        val pool = soundPool ?: return
        soundPool = null
        soundIds.fill(0)
        runCatching { pool.release() }
    }

    private fun createPool(): SoundPool = SoundPool.Builder()
        .setMaxStreams(MAX_STREAMS)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    private fun writeWav(file: File, pcm: ShortArray) {
        val dataBytes = pcm.size * Short.SIZE_BYTES
        val header = ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(WAV_HEADER_BYTES - 8 + dataBytes)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(PCM_FMT_CHUNK_BYTES)
        header.putShort(PCM_FORMAT)
        header.putShort(CHANNELS)
        header.putInt(KeySoundSynth.SAMPLE_RATE)
        header.putInt(KeySoundSynth.SAMPLE_RATE * Short.SIZE_BYTES * CHANNELS)
        header.putShort((Short.SIZE_BYTES * CHANNELS).toShort())
        header.putShort(BITS_PER_SAMPLE)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataBytes)

        val body = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in pcm) body.putShort(sample)
        FileOutputStream(file).use { out ->
            out.write(header.array())
            out.write(body.array())
        }
    }

    private companion object {
        const val CACHE_DIR = "deepkey-key-sounds"
        const val TMP_SUFFIX = ".tmp"
        const val MAX_STREAMS = 4
        const val LOAD_PRIORITY = 1
        const val PLAY_PRIORITY = 1
        // 25% gain: leaves the synthesised clicks quieter than the system FX
        const val VOLUME = 0.25f
        const val NO_LOOP = 0
        const val NORMAL_RATE = 1.0f
        const val WAV_HEADER_BYTES = 44
        const val PCM_FMT_CHUNK_BYTES = 16
        const val PCM_FORMAT: Short = 1
        const val CHANNELS: Short = 1
        const val BITS_PER_SAMPLE: Short = 16

        val FILE_NAMES = arrayOf("standard.wav", "modifier.wav", "delete.wav")
    }
}
