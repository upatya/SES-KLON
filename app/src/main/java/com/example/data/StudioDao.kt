package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface StudioDao {
    @Query("SELECT * FROM voice_profiles ORDER BY createdAtMillis DESC")
    fun observeVoiceProfiles(): Flow<List<VoiceProfileEntity>>

    @Query("SELECT * FROM voice_profiles WHERE id = :id LIMIT 1")
    suspend fun getVoiceProfileById(id: Long): VoiceProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVoiceProfile(profile: VoiceProfileEntity): Long

    @Query("DELETE FROM voice_profiles WHERE id = :id")
    suspend fun deleteVoiceProfileById(id: Long)

    @Query("SELECT * FROM generated_audios ORDER BY createdAtMillis DESC")
    fun observeGeneratedAudios(): Flow<List<GeneratedAudioEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGeneratedAudio(audio: GeneratedAudioEntity): Long

    @Query("UPDATE generated_audios SET exportedUriString = :uriString WHERE id = :id")
    suspend fun updateExportedUri(id: Long, uriString: String)

    @Query("DELETE FROM generated_audios WHERE id = :id")
    suspend fun deleteGeneratedAudioById(id: Long)
}
