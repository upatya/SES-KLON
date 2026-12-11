package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class StudioRepository(
    context: Context,
    private val dao: StudioDao,
    val preferences: StudioPreferences
) {
    private val appContext = context.applicationContext

    val voiceProfilesDir: File = File(appContext.filesDir, "voice_profiles").apply { mkdirs() }
    val generatedAudioDir: File = File(appContext.filesDir, "generated_audio").apply { mkdirs() }
    val modelsDir: File = File(appContext.filesDir, "models/zonos3-web").apply { mkdirs() }

    val voiceProfiles: Flow<List<VoiceProfileEntity>> = dao.observeVoiceProfiles()
    val generatedAudios: Flow<List<GeneratedAudioEntity>> = dao.observeGeneratedAudios()

    suspend fun saveVoiceProfile(profile: VoiceProfileEntity): Long = dao.insertVoiceProfile(profile)

    suspend fun getVoiceProfile(id: Long): VoiceProfileEntity? = dao.getVoiceProfileById(id)

    suspend fun deleteVoiceProfile(profile: VoiceProfileEntity) {
        withContext(Dispatchers.IO) {
            runCatching { File(profile.wavFilePath).delete() }
        }
        dao.deleteVoiceProfileById(profile.id)
    }

    suspend fun saveGeneratedAudio(audio: GeneratedAudioEntity): Long = dao.insertGeneratedAudio(audio)

    suspend fun markAudioExported(id: Long, uriString: String) = dao.updateExportedUri(id, uriString)

    suspend fun deleteGeneratedAudio(audio: GeneratedAudioEntity) {
        withContext(Dispatchers.IO) {
            runCatching { File(audio.wavFilePath).delete() }
        }
        dao.deleteGeneratedAudioById(audio.id)
    }

    fun newVoiceProfileFile(prefix: String = "ses_profil"): File {
        return File(voiceProfilesDir, "${prefix}_${System.currentTimeMillis()}.wav")
    }

    fun newGeneratedAudioFile(prefix: String = "sesim_ai"): File {
        return File(generatedAudioDir, "${prefix}_${System.currentTimeMillis()}.wav")
    }

    suspend fun clearGeneratedAudiosCache(): Int = withContext(Dispatchers.IO) {
        val files = generatedAudioDir.listFiles()?.toList().orEmpty()
        var removed = 0
        files.forEach { if (it.delete()) removed++ }
        removed
    }
}
