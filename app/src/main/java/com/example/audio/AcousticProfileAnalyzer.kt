package com.example.audio

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class AcousticVoiceAnalysis(
    val durationMs: Long,
    val sampleRateHz: Int,
    val fundamentalPitchHz: Float,
    val pitchMinHz: Float,
    val pitchMaxHz: Float,
    val warmthIndex: Float,
    val rmsEnergyDb: Float,
    val waveformPreviewCsv: String,
    val qualityVerdictTr: String
)

object AcousticProfileAnalyzer {

    fun analyze(wav: DecodedWav): AcousticVoiceAnalysis {
        val samples = wav.samples
        val sr = wav.sampleRateHz.coerceAtLeast(8000)
        val peaks = WavFileCodec.computeWaveformPeaks(samples, 48)
        val waveformCsv = peaks.joinToString(",") { "%.3f".format(java.util.Locale.US, it) }

        if (samples.size < sr / 2) {
            return AcousticVoiceAnalysis(
                durationMs = wav.durationMs,
                sampleRateHz = sr,
                fundamentalPitchHz = 150f,
                pitchMinHz = 120f,
                pitchMaxHz = 185f,
                warmthIndex = 0.5f,
                rmsEnergyDb = -40f,
                waveformPreviewCsv = waveformCsv,
                qualityVerdictTr = "Kayıt çok kısa (< 1 sn), en az 5 saniye önerilir."
            )
        }

        // Global RMS energy in dBFS
        var sumSq = 0.0
        for (s in samples) {
            val f = s / 32768.0
            sumSq += f * f
        }
        val rms = sqrt(sumSq / samples.size).coerceAtLeast(1e-6)
        val rmsDb = (20.0 * log10(rms)).toFloat().coerceIn(-60f, 0f)

        // Frame-based autocorrelation F0 estimation (70 Hz - 340 Hz human voice range)
        val frameSize = (sr * 0.040).toInt().coerceAtLeast(512) // 40ms window
        val hopSize = frameSize / 2
        val minLag = (sr / 340f).toInt().coerceAtLeast(20)
        val maxLag = (sr / 70f).toInt().coerceAtMost(frameSize / 2)

        val detectedPitches = mutableListOf<Float>()
        var zcrSum = 0f
        var voicedFrames = 0

        var start = 0
        while (start + frameSize < samples.size) {
            var frameEnergy = 0.0
            var zeroCrossings = 0
            for (i in 0 until frameSize) {
                val cur = samples[start + i].toDouble()
                frameEnergy += cur * cur
                if (i > 0) {
                    val prev = samples[start + i - 1].toInt()
                    if ((prev < 0 && cur >= 0) || (prev >= 0 && cur < 0)) zeroCrossings++
                }
            }
            val frameRms = sqrt(frameEnergy / frameSize)
            if (frameRms > 450.0) { // voiced speech threshold
                var bestLag = -1
                var bestCorr = 0.0
                for (lag in minLag..maxLag) {
                    var corr = 0.0
                    var normA = 0.0
                    var normB = 0.0
                    val limit = frameSize - lag
                    for (j in 0 until limit step 2) {
                        val a = samples[start + j].toDouble()
                        val b = samples[start + j + lag].toDouble()
                        corr += a * b
                        normA += a * a
                        normB += b * b
                    }
                    val denom = sqrt(normA * normB).coerceAtLeast(1e-9)
                    val normCorr = corr / denom
                    if (normCorr > bestCorr) {
                        bestCorr = normCorr
                        bestLag = lag
                    }
                }
                if (bestLag > 0 && bestCorr > 0.62) {
                    val pitch = sr.toFloat() / bestLag.toFloat()
                    detectedPitches.add(pitch)
                    zcrSum += zeroCrossings.toFloat() / frameSize.toFloat()
                    voicedFrames++
                }
            }
            start += hopSize
        }

        val sortedPitches = detectedPitches.sorted()
        val medianPitch = if (sortedPitches.isNotEmpty()) {
            sortedPitches[sortedPitches.size / 2]
        } else 155f
        val p15 = if (sortedPitches.size > 4) sortedPitches[(sortedPitches.size * 0.15f).toInt()] else medianPitch - 18f
        val p85 = if (sortedPitches.size > 4) sortedPitches[(sortedPitches.size * 0.85f).toInt()] else medianPitch + 22f

        val avgZcr = if (voicedFrames > 0) zcrSum / voicedFrames else 0.08f
        // Lower zero-crossing rate corresponds to warmer, deeper harmonic balance
        val warmth = (1f - (avgZcr / 0.18f)).coerceIn(0.15f, 0.95f)

        val durationSec = wav.durationMs / 1000f
        val quality = when {
            rmsDb < -36f -> "Ses seviyesi düşük, mikrofona biraz daha yakın konuşun."
            durationSec < 4.5f -> "Süre kısa (${durationSec.toInt()} sn) — ideal ZONOS3 klonlaması için 5–12 sn önerilir."
            sortedPitches.size < 5 -> "Konuşma net algılanamadı, arka plan gürültüsünü azaltıp tekrar deneyin."
            else -> "Mükemmel stüdyo kalitesi • F0 ${medianPitch.toInt()} Hz net yakalandı."
        }

        return AcousticVoiceAnalysis(
            durationMs = wav.durationMs,
            sampleRateHz = sr,
            fundamentalPitchHz = medianPitch,
            pitchMinHz = min(p15, medianPitch),
            pitchMaxHz = max(p85, medianPitch),
            warmthIndex = warmth,
            rmsEnergyDb = rmsDb,
            waveformPreviewCsv = waveformCsv,
            qualityVerdictTr = quality
        )
    }
}
