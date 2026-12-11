package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

class VoiceRecorderEngine {
    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    private val _liveAmplitude = MutableStateFlow(0f)
    val liveAmplitude: StateFlow<Float> = _liveAmplitude.asStateFlow()

    private val _liveWaveformBars = MutableStateFlow(List(36) { 0.06f })
    val liveWaveformBars: StateFlow<List<Float>> = _liveWaveformBars.asStateFlow()

    private var recordJob: Job? = null
    private var activeFile: File? = null

    @SuppressLint("MissingPermission")
    fun startRecording(
        scope: CoroutineScope,
        outputWavFile: File,
        onError: (String) -> Unit
    ) {
        if (_isRecording.value) return

        val sampleRate = WavFileCodec.TARGET_SAMPLE_RATE
        val minBufBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val audioRecord = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBufBytes * 2
            )
        } catch (e: Exception) {
            onError("Mikrofon başlatılamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}")
            return
        }

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            onError("Mikrofon donanımı hazır değil.")
            return
        }

        activeFile = outputWavFile
        _elapsedMs.value = 0L
        _liveAmplitude.value = 0f
        _liveWaveformBars.value = List(36) { 0.06f }
        _isRecording.value = true

        recordJob = scope.launch(Dispatchers.IO) {
            var totalPcmBytes = 0
            val startTime = System.currentTimeMillis()
            val shortBuf = ShortArray(minBufBytes / 2)
            val byteBuf = ByteBuffer.allocate(shortBuf.size * 2).order(ByteOrder.LITTLE_ENDIAN)

            try {
                FileOutputStream(outputWavFile).use { fos ->
                    fos.write(WavFileCodec.buildWavHeader(0, sampleRate, 1, 16))
                    audioRecord.startRecording()

                    while (isActive && _isRecording.value) {
                        val readShorts = audioRecord.read(shortBuf, 0, shortBuf.size)
                        if (readShorts > 0) {
                            byteBuf.clear()
                            var sumSq = 0.0
                            var peak = 0
                            for (i in 0 until readShorts) {
                                val s = shortBuf[i]
                                byteBuf.putShort(s)
                                val a = abs(s.toInt())
                                if (a > peak) peak = a
                                sumSq += s.toDouble() * s.toDouble()
                            }
                            fos.write(byteBuf.array(), 0, readShorts * 2)
                            totalPcmBytes += readShorts * 2

                            val rms = sqrt(sumSq / max(1, readShorts)).toFloat()
                            val normalizedLevel = ((rms / 6500f) * 0.7f + (peak / 28000f) * 0.3f)
                                .coerceIn(0.04f, 1.0f)

                            _liveAmplitude.value = normalizedLevel
                            _elapsedMs.value = System.currentTimeMillis() - startTime
                            _liveWaveformBars.value = (_liveWaveformBars.value.drop(1) + normalizedLevel)
                        }
                    }
                }
            } catch (e: Exception) {
                onError("Ses kaydı yazılırken hata oluştu: ${e.localizedMessage}")
            } finally {
                runCatching {
                    if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        audioRecord.stop()
                    }
                }
                audioRecord.release()
                if (outputWavFile.exists()) {
                    WavFileCodec.finalizeWavHeader(outputWavFile, totalPcmBytes, sampleRate)
                }
                _isRecording.value = false
                _liveAmplitude.value = 0f
            }
        }
    }

    suspend fun stopRecording(): File? {
        _isRecording.value = false
        recordJob?.join()
        recordJob = null
        return activeFile
    }
}
