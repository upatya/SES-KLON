package com.example.audio

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object WavExporter {
    suspend fun exportToPublicMusicFolder(
        context: Context,
        sourceWav: File,
        displayName: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (!sourceWav.exists()) error("Kaynak WAV dosyası bulunamadı.")
            val safeName = displayName
                .replace(Regex("[^a-zA-Z0-9çğıöşüÇĞIİÖŞÜ_-]"), "_")
                .trim('_')
                .ifBlank { "sesim_ai_${System.currentTimeMillis()}" }
            val fileName = if (safeName.endsWith(".wav", ignoreCase = true)) safeName else "$safeName.wav"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/SesimAI")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val uri = resolver.insert(collection, values)
                    ?: error("MediaStore ses kaydı oluşturulamadı.")

                resolver.openOutputStream(uri)?.use { out ->
                    sourceWav.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Hedef dosya yazılamadı.")

                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri.toString()
            } else {
                val musicDir = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_MUSIC),
                    "SesimAI"
                ).apply { mkdirs() }
                val dest = File(musicDir, fileName)
                sourceWav.copyTo(dest, overwrite = true)
                dest.absolutePath
            }
        }
    }

    fun buildShareWavIntent(context: Context, wavFile: File, title: String): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            wavFile
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "audio/wav"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
