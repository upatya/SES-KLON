package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "voice_profiles")
data class VoiceProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val sourceType: String, // "RECORDED" or "IMPORTED"
    val wavFilePath: String,
    val durationMs: Long,
    val sampleRateHz: Int,
    val fundamentalPitchHz: Float,
    val pitchMinHz: Float,
    val pitchMaxHz: Float,
    val warmthIndex: Float, // 0f..1f spectral warmth
    val rmsEnergyDb: Float,
    val waveformPreviewCsv: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)
