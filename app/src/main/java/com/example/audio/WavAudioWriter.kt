package com.example.audio

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object WavAudioWriter {
    const val DEFAULT_SAMPLE_RATE = 24_000
    const val DEFAULT_CHANNELS = 1
    const val DEFAULT_BITS_PER_SAMPLE = 16

    fun isWavContainer(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        return bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()
    }

    fun wrapPcmAsWav(
        pcmBytes: ByteArray,
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
        channels: Int = DEFAULT_CHANNELS,
        bitsPerSample: Int = DEFAULT_BITS_PER_SAMPLE
    ): ByteArray {
        if (isWavContainer(pcmBytes)) return pcmBytes

        val dataSize = pcmBytes.size
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val chunkSize = 36 + dataSize

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(chunkSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM subchunk size
            putShort(1.toShort()) // AudioFormat = 1 (PCM)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        return ByteArrayOutputStream(44 + dataSize).apply {
            write(header)
            write(pcmBytes)
        }.toByteArray()
    }

    fun writeAudioToFile(
        audioBytes: ByteArray,
        mimeType: String,
        targetFile: File,
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
        channels: Int = DEFAULT_CHANNELS,
        bitsPerSample: Int = DEFAULT_BITS_PER_SAMPLE
    ): Long {
        targetFile.parentFile?.mkdirs()
        val finalBytes = if (mimeType.contains("wav", ignoreCase = true) || isWavContainer(audioBytes)) {
            audioBytes
        } else {
            wrapPcmAsWav(
                pcmBytes = audioBytes,
                sampleRate = sampleRate,
                channels = channels,
                bitsPerSample = bitsPerSample
            )
        }
        FileOutputStream(targetFile).use { fos ->
            fos.write(finalBytes)
            fos.flush()
        }
        return estimateWavDurationMs(finalBytes.size, sampleRate, channels, bitsPerSample)
    }

    fun estimateWavDurationMs(
        fileByteCount: Int,
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
        channels: Int = DEFAULT_CHANNELS,
        bitsPerSample: Int = DEFAULT_BITS_PER_SAMPLE
    ): Long {
        val pcmByteCount = (fileByteCount - 44).coerceAtLeast(0)
        val bytesPerSecond = (sampleRate * channels * (bitsPerSample / 8)).coerceAtLeast(1)
        return (pcmByteCount * 1000L) / bytesPerSecond
    }
}
