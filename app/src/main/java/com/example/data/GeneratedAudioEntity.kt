package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "generated_audios")
data class GeneratedAudioEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val textPrompt: String,
    val voiceProfileId: Long?,
    val voiceProfileName: String,
    val engineUsed: String, // "DEVICE_TTS_ACOUSTIC" or "ZONOS3_LOCAL_SERVER"
    val wavFilePath: String,
    val exportedUriString: String? = null,
    val durationMs: Long,
    val sampleRateHz: Int,
    val speedFactor: Float,
    val pitchShiftSemitones: Float,
    val waveformPreviewCsv: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)
