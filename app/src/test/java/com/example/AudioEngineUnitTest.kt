package com.example

import com.example.audio.AcousticProfileAnalyzer
import com.example.audio.DecodedWav
import com.example.audio.WavFileCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

class AudioEngineUnitTest {

    @Test
    fun wavCodec_roundTrip_preservesSamplesAndSampleRate() {
        val sr = 44100
        val count = 4410 // 0.1 sec
        val samples = ShortArray(count) { i ->
            (sin(2.0 * PI * 220.0 * i / sr) * 12000.0).toInt().toShort()
        }
        val tmpFile = File.createTempFile("sesim_test", ".wav")
        try {
            WavFileCodec.writePcm16MonoWav(tmpFile, samples, sr)
            val decoded = WavFileCodec.readWav(tmpFile)
            assertEquals(sr, decoded.sampleRateHz)
            assertEquals(1, decoded.channels)
            assertEquals(count, decoded.samples.size)
            assertEquals(samples[100], decoded.samples[100])
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun acousticAnalyzer_detects140HzFundamentalPitch() {
        val sr = 44100
        val durationSamples = sr * 2 // 2 seconds
        val freq = 140.0
        val samples = ShortArray(durationSamples) { i ->
            (sin(2.0 * PI * freq * i / sr) * 10000.0).toInt().toShort()
        }
        val analysis = AcousticProfileAnalyzer.analyze(DecodedWav(sr, 1, samples))
        assertTrue(
            "Expected pitch near 140 Hz but got ${analysis.fundamentalPitchHz}",
            analysis.fundamentalPitchHz in 135f..145f
        )
        assertEquals(48, analysis.waveformPreviewCsv.split(",").size)
    }
}
