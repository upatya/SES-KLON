package com.example.audio

import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class PlayerState(
    val activeItemId: String? = null,
    val activeTitle: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0
)

class StudioAudioPlayer {
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var tickerJob: Job? = null

    fun playOrToggle(
        scope: CoroutineScope,
        itemId: String,
        title: String,
        wavFile: File,
        onError: (String) -> Unit
    ) {
        val current = _state.value
        if (current.activeItemId == itemId && mediaPlayer != null) {
            if (current.isPlaying) {
                mediaPlayer?.pause()
                _state.value = current.copy(isPlaying = false)
            } else {
                mediaPlayer?.start()
                _state.value = current.copy(isPlaying = true)
                startTicker(scope)
            }
            return
        }

        stop()
        if (!wavFile.exists() || wavFile.length() < 44) {
            onError("Ses dosyası bulunamadı veya bozuk.")
            return
        }

        try {
            val mp = MediaPlayer().apply {
                setDataSource(wavFile.absolutePath)
                prepare()
                setOnCompletionListener {
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        positionMs = 0
                    )
                    tickerJob?.cancel()
                }
                start()
            }
            mediaPlayer = mp
            _state.value = PlayerState(
                activeItemId = itemId,
                activeTitle = title,
                isPlaying = true,
                positionMs = 0,
                durationMs = mp.duration.coerceAtLeast(1)
            )
            startTicker(scope)
        } catch (e: Exception) {
            onError("Ses çalınamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}")
            stop()
        }
    }

    fun seekTo(positionMs: Int) {
        val mp = mediaPlayer ?: return
        val clamped = positionMs.coerceIn(0, _state.value.durationMs)
        runCatching {
            mp.seekTo(clamped)
            _state.value = _state.value.copy(positionMs = clamped)
        }
    }

    fun stop() {
        tickerJob?.cancel()
        tickerJob = null
        runCatching {
            mediaPlayer?.stop()
        }
        runCatching {
            mediaPlayer?.release()
        }
        mediaPlayer = null
        _state.value = PlayerState()
    }

    private fun startTicker(scope: CoroutineScope) {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive && _state.value.isPlaying) {
                val mp = mediaPlayer ?: break
                val pos = runCatching { mp.currentPosition }.getOrDefault(_state.value.positionMs)
                _state.value = _state.value.copy(positionMs = pos)
                delay(50)
            }
        }
    }
}
