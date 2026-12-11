package com.example.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class DecodedWav(
    val sampleRateHz: Int,
    val channels: Int,
    val samples: ShortArray
) {
    val durationMs: Long
        get() = if (sampleRateHz > 0) (samples.size.toLong() * 1000L) / (sampleRateHz * max(1, channels)) else 0L
}

object WavFileCodec {
    const val TARGET_SAMPLE_RATE = 44100

    fun writePcm16MonoWav(file: File, samples: ShortArray, sampleRateHz: Int = TARGET_SAMPLE_RATE) {
        val dataSize = samples.size * 2
        FileOutputStream(file).use { out ->
            out.write(buildWavHeader(dataSize, sampleRateHz, 1, 16))
            val buffer = ByteBuffer.allocate(min(dataSize, 16384)).order(ByteOrder.LITTLE_ENDIAN)
            var idx = 0
            while (idx < samples.size) {
                buffer.clear()
                val chunk = min(buffer.capacity() / 2, samples.size - idx)
                for (i in 0 until chunk) {
                    buffer.putShort(samples[idx + i])
                }
                out.write(buffer.array(), 0, chunk * 2)
                idx += chunk
            }
        }
    }

    fun buildWavHeader(
        pcmDataBytes: Int,
        sampleRateHz: Int,
        channels: Int,
        bitsPerSample: Int
    ): ByteArray {
        val byteRate = sampleRateHz * channels * bitsPerSample / 8
        val blockAlign = (channels * bitsPerSample / 8).toShort()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + pcmDataBytes)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM fmt chunk size
        header.putShort(1.toShort()) // AudioFormat = 1 (PCM)
        header.putShort(channels.toShort())
        header.putInt(sampleRateHz)
        header.putInt(byteRate)
        header.putShort(blockAlign)
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmDataBytes)
        return header.array()
    }

    fun finalizeWavHeader(file: File, totalPcmBytes: Int, sampleRateHz: Int) {
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(buildWavHeader(totalPcmBytes, sampleRateHz, 1, 16))
        }
    }

    fun readWav(file: File): DecodedWav {
        FileInputStream(file).use { fis ->
            val allBytes = fis.readBytes()
            if (allBytes.size < 44) return DecodedWav(TARGET_SAMPLE_RATE, 1, ShortArray(0))
            val bb = ByteBuffer.wrap(allBytes).order(ByteOrder.LITTLE_ENDIAN)
            var channels = 1
            var sampleRate = TARGET_SAMPLE_RATE
            var bitsPerSample = 16
            var dataOffset = 44
            var dataSize = allBytes.size - 44

            // Parse RIFF chunks safely (handles Samsung/Android TTS wavs with extra metadata chunks)
            if (allBytes[0] == 'R'.code.toByte() && allBytes[1] == 'I'.code.toByte()) {
                var pos = 12
                while (pos + 8 <= allBytes.size) {
                    val chunkId = String(allBytes, pos, 4, Charsets.US_ASCII)
                    val chunkSize = bb.getInt(pos + 4)
                    val bodyStart = pos + 8
                    if (chunkId == "fmt " && bodyStart + 16 <= allBytes.size) {
                        channels = bb.getShort(bodyStart + 2).toInt().coerceAtLeast(1)
                        sampleRate = bb.getInt(bodyStart + 4).coerceAtLeast(8000)
                        bitsPerSample = bb.getShort(bodyStart + 14).toInt().coerceAtLeast(8)
                    } else if (chunkId == "data") {
                        dataOffset = bodyStart
                        dataSize = min(chunkSize, allBytes.size - bodyStart).coerceAtLeast(0)
                        break
                    }
                    val paddedSize = if (chunkSize % 2 != 0) chunkSize + 1 else chunkSize
                    pos = bodyStart + max(0, paddedSize)
                }
            }

            if (bitsPerSample != 16 || dataSize <= 0) {
                return DecodedWav(sampleRate, channels, ShortArray(0))
            }

            val sampleCount = dataSize / 2
            val out = ShortArray(sampleCount)
            val dataBuffer = ByteBuffer.wrap(allBytes, dataOffset, sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until sampleCount) {
                out[i] = dataBuffer.getShort()
            }

            // Mix down to mono if stereo
            val mono = if (channels > 1) {
                val monoCount = out.size / channels
                ShortArray(monoCount) { idx ->
                    var sum = 0
                    for (c in 0 until channels) {
                        sum += out[idx * channels + c].toInt()
                    }
                    (sum / channels).toShort()
                }
            } else {
                out
            }

            return DecodedWav(sampleRate, 1, mono)
        }
    }

    suspend fun importAudioToCanonicalWav(
        context: Context,
        sourceUri: Uri,
        destWavFile: File,
        maxDurationSeconds: Int = 60
    ): Result<DecodedWav> = withContext(Dispatchers.IO) {
        runCatching {
            val extractor = MediaExtractor()
            context.contentResolver.openFileDescriptor(sourceUri, "r")?.use { pfd ->
                extractor.setDataSource(pfd.fileDescriptor)
            } ?: error("Ses dosyası açılamadı.")

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = format
                    break
                }
            }
            if (audioTrackIndex == -1 || inputFormat == null) {
                extractor.release()
                error("Seçilen dosyada geçerli bir ses kanalı bulunamadı.")
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val pcmOut = ByteArrayOutputStream()
            val maxBytes = maxDurationSeconds * sampleRate * channelCount * 2
            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val read = extractor.readSampleData(inBuf, 0)
                        if (read < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)!!
                    if (bufferInfo.size > 0) {
                        val chunk = ByteArray(bufferInfo.size)
                        outBuf.position(bufferInfo.offset)
                        outBuf.get(chunk)
                        pcmOut.write(chunk)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || pcmOut.size() >= maxBytes) {
                        outputDone = true
                    }
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val newFormat = codec.outputFormat
                    if (newFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = newFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (newFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channelCount = newFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                }
            }

            codec.stop()
            codec.release()
            extractor.release()

            val rawBytes = pcmOut.toByteArray()
            val totalShorts = rawBytes.size / 2
            val bb = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
            val rawShorts = ShortArray(totalShorts) { bb.getShort() }

            val mono = if (channelCount > 1) {
                val monoLen = rawShorts.size / channelCount
                ShortArray(monoLen) { i ->
                    var sum = 0
                    for (c in 0 until channelCount) sum += rawShorts[i * channelCount + c].toInt()
                    (sum / channelCount).toShort()
                }
            } else rawShorts

            val resampled = if (sampleRate != TARGET_SAMPLE_RATE) {
                resampleLinear(mono, sampleRate, TARGET_SAMPLE_RATE)
            } else mono

            val normalized = normalizePeak(resampled, targetPeakRatio = 0.88f)
            writePcm16MonoWav(destWavFile, normalized, TARGET_SAMPLE_RATE)
            DecodedWav(TARGET_SAMPLE_RATE, 1, normalized)
        }
    }

    fun postProcessStudioWav(
        wavFile: File,
        normalize: Boolean,
        warmthBoost: Float = 0.12f
    ): DecodedWav {
        val decoded = readWav(wavFile)
        if (decoded.samples.isEmpty()) return decoded

        val processed = FloatArray(decoded.samples.size) { decoded.samples[it].toFloat() }

        // Subtle single-pole low-pass warmth smoothing to tame robotic metallic harshness
        if (warmthBoost > 0.01f) {
            val alpha = (1f - warmthBoost.coerceIn(0f, 0.45f))
            var prev = processed[0]
            for (i in 1 until processed.size) {
                val smoothed = prev + alpha * (processed[i] - prev)
                processed[i] = smoothed
                prev = smoothed
            }
        }

        val shorts = ShortArray(processed.size) {
            processed[it].roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        val finalSamples = if (normalize) normalizePeak(shorts, 0.90f) else shorts
        writePcm16MonoWav(wavFile, finalSamples, decoded.sampleRateHz)
        return DecodedWav(decoded.sampleRateHz, 1, finalSamples)
    }

    fun normalizePeak(samples: ShortArray, targetPeakRatio: Float = 0.88f): ShortArray {
        if (samples.isEmpty()) return samples
        var maxAmp = 1
        for (s in samples) {
            val a = abs(s.toInt())
            if (a > maxAmp) maxAmp = a
        }
        val targetMax = (Short.MAX_VALUE * targetPeakRatio.coerceIn(0.2f, 0.98f))
        val gain = (targetMax / maxAmp.toFloat()).coerceAtMost(6.0f)
        if (gain in 0.95f..1.05f) return samples
        return ShortArray(samples.size) { i ->
            (samples[i] * gain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    fun resampleLinear(input: ShortArray, srcRate: Int, dstRate: Int): ShortArray {
        if (input.isEmpty() || srcRate <= 0 || srcRate == dstRate) return input
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val outLen = max(1, (input.size / ratio).roundToInt())
        val out = ShortArray(outLen)
        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, input.lastIndex)
            val idx1 = (idx0 + 1).coerceIn(0, input.lastIndex)
            val frac = (srcPos - idx0).toFloat()
            val sample = input[idx0] * (1f - frac) + input[idx1] * frac
            out[i] = sample.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    fun computeWaveformPeaks(samples: ShortArray, bins: Int = 48): List<Float> {
        if (samples.isEmpty()) return List(bins) { 0.08f }
        val step = max(1, samples.size / bins)
        val peaks = MutableList(bins) { 0f }
        var globalMax = 1f
        for (b in 0 until bins) {
            val start = b * step
            val end = min(samples.size, start + step)
            var peak = 0
            for (i in start until end) {
                val a = abs(samples[i].toInt())
                if (a > peak) peak = a
            }
            peaks[b] = peak.toFloat()
            if (peak > globalMax) globalMax = peak.toFloat()
        }
        return peaks.map { (it / globalMax).coerceIn(0.06f, 1.0f) }
    }
}
