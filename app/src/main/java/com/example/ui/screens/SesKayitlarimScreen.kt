package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.audio.PlayerState
import com.example.data.GeneratedAudioEntity
import com.example.ui.components.StaticWaveformPreview
import com.example.ui.components.StudioRackCard
import com.example.ui.components.StudioStatusBadge
import com.example.ui.components.formatDurationMs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SesKayitlarimScreen(
    generatedAudios: List<GeneratedAudioEntity>,
    playerState: PlayerState,
    onPlayAudio: (String, String, String) -> Unit,
    onSeek: (Int) -> Unit,
    onExportWav: (GeneratedAudioEntity) -> Unit,
    onBuildShareIntent: (String, String) -> Intent?,
    onDeleteAudio: (GeneratedAudioEntity) -> Unit,
    onGoToSpeak: () -> Unit
) {
    val context = LocalContext.current
    val dateFormatter = SimpleDateFormat("dd MMM HH:mm", Locale.forLanguageTag("tr-TR"))

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Ses Kayıtlarım",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Üretilen tüm Türkçe seslendirmeleri dinleyin, paylaşın veya telefonunuza WAV olarak kaydedin.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (generatedAudios.isEmpty()) {
            item {
                StudioRackCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AudioFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                            modifier = Modifier.size(42.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Henüz üretilmiş ses kaydınız yok",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Metnimi Seslendir sekmesinden ilk Türkçe WAV kaydınızı oluşturabilirsiniz.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = onGoToSpeak) {
                            Text("Metin Seslendir")
                        }
                    }
                }
            }
        } else {
            items(generatedAudios, key = { it.id }) { audio ->
                val itemId = "gen_${audio.id}"
                val isCurrent = playerState.activeItemId == itemId
                val isPlaying = isCurrent && playerState.isPlaying
                val progress = if (isCurrent && playerState.durationMs > 0) {
                    (playerState.positionMs.toFloat() / playerState.durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f

                StudioRackCard(
                    accentBorder = if (isCurrent) MaterialTheme.colorScheme.primary else null
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = audio.title,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${audio.voiceProfileName} • ${formatDurationMs(audio.durationMs)} • ${dateFormatter.format(Date(audio.createdAtMillis))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (audio.exportedUriString != null) {
                            StudioStatusBadge(
                                text = "WAV Kayıtlı",
                                dotColor = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    StaticWaveformPreview(
                        csv = audio.waveformPreviewCsv,
                        isPlaying = isCurrent,
                        progressRatio = progress,
                        height = 40.dp
                    )

                    if (isCurrent && playerState.durationMs > 0) {
                        Slider(
                            value = progress,
                            onValueChange = { ratio ->
                                onSeek((ratio * playerState.durationMs).toInt())
                            }
                        )
                    } else {
                        Spacer(Modifier.height(10.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { onPlayAudio(itemId, audio.title, audio.wavFilePath) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("play_audio_${audio.id}")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = null
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (isPlaying) "Duraklat" else "Dinle")
                        }

                        OutlinedButton(
                            onClick = { onExportWav(audio) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("save_wav_${audio.id}"),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary)
                        ) {
                            Icon(
                                imageVector = if (audio.exportedUriString != null) Icons.Filled.CheckCircle else Icons.Filled.Download,
                                contentDescription = "WAV Olarak Kaydet",
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("WAV", color = MaterialTheme.colorScheme.secondary)
                        }

                        IconButton(
                            onClick = {
                                onBuildShareIntent(audio.wavFilePath, audio.title)?.let { shareIntent ->
                                    context.startActivity(Intent.createChooser(shareIntent, "WAV Dosyasını Paylaş"))
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("share_wav_${audio.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Share,
                                contentDescription = "Paylaş",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        IconButton(
                            onClick = { onDeleteAudio(audio) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("delete_wav_${audio.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Sil",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}
