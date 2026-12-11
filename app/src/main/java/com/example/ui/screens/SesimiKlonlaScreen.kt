package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.audio.PlayerState
import com.example.data.VoiceProfileEntity
import com.example.ui.components.LiveStudioWaveform
import com.example.ui.components.StaticWaveformPreview
import com.example.ui.components.StudioRackCard
import com.example.ui.components.StudioStatusBadge
import com.example.ui.components.formatDurationMs
import com.example.viewmodel.PendingSample
import java.util.Locale

private val samplePromptsTr = listOf(
    "Merhaba, bugün ZONOS3-Mini için kendi sesimden temiz bir Türkçe referans kaydı alıyorum.",
    "Sabah rüzgarı İstanbul Boğazı'ndan serin bir esinti getirirken, şehir yeni bir güne uyanıyordu."
)

@Composable
fun SesimiKlonlaScreen(
    isRecording: Boolean,
    elapsedMs: Long,
    amplitude: Float,
    liveBars: List<Float>,
    isAnalyzing: Boolean,
    pendingSample: PendingSample?,
    voiceProfiles: List<VoiceProfileEntity>,
    selectedProfileId: Long?,
    playerState: PlayerState,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onImportAudioUri: (android.net.Uri) -> Unit,
    onSavePendingProfile: (String) -> Unit,
    onDiscardPending: () -> Unit,
    onSelectProfile: (Long) -> Unit,
    onPlayAudio: (String, String, String) -> Unit,
    onExportProfileWav: (VoiceProfileEntity) -> Unit,
    onDeleteProfile: (VoiceProfileEntity) -> Unit,
    onGoToSpeak: () -> Unit
) {
    val context = LocalContext.current
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var showPermissionWarning by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        showPermissionWarning = !granted
        if (granted) onStartRecording()
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { onImportAudioUri(it) }
    }

    var profileNameInput by remember(pendingSample) {
        mutableStateOf("Referans Sesim ${voiceProfiles.size + 1}")
    }
    var promptIndex by remember { mutableStateOf(0) }

    val pulseTransition = rememberInfiniteTransition(label = "mic_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.16f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "mic_ring_scale"
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_studio_hero),
                    contentDescription = "Sesim AI Stüdyo Arka Planı",
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                    alpha = 0.42f
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.94f),
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.65f)
                                )
                            )
                        )
                )
                Column(modifier = Modifier.padding(18.dp)) {
                    StudioStatusBadge(
                        text = "44.1 kHz REFERANS SES STÜDYOSU",
                        dotColor = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Sesimi Klonla",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "ZONOS3-Mini sıfır-atış ses klonlaması için 5–12 saniyelik temiz referans WAV kaydı oluşturun veya telefondan ses yükleyin.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            StudioRackCard(
                accentBorder = if (isRecording) MaterialTheme.colorScheme.error.copy(alpha = 0.75f) else null
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StudioStatusBadge(
                        text = if (isRecording) "KAYIT ALINIYOR • 44.1 kHz" else "STÜDYO HAZIR • MONO PCM",
                        dotColor = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        pulsing = isRecording
                    )
                    Text(
                        text = formatDurationMs(elapsedMs),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = MaterialTheme.typography.labelMedium.fontFamily
                        ),
                        color = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(Modifier.height(14.dp))

                LiveStudioWaveform(
                    bars = liveBars,
                    isActive = isRecording,
                    primaryColor = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    secondaryColor = MaterialTheme.colorScheme.secondary,
                    height = 84.dp
                )

                Spacer(Modifier.height(14.dp))

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Örnek Okuma Metni",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            TextButton(
                                onClick = { promptIndex = (promptIndex + 1) % samplePromptsTr.size },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Değiştir", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        Text(
                            text = "“${samplePromptsTr[promptIndex]}”",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                if (showPermissionWarning) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Mikrofon izni verilmedi. Aşağıdan ses dosyası yükleyerek de referans WAV hazırlayabilirsiniz.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Button(
                            onClick = {
                                if (isRecording) {
                                    onStopRecording()
                                } else if (hasMicPermission) {
                                    onStartRecording()
                                } else {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .scale(if (isRecording) 1f + (amplitude * 0.04f) else 1f)
                                .testTag("record_voice_button"),
                            shape = MaterialTheme.shapes.medium,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                contentColor = if (isRecording) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (isRecording) 24.dp else 22.dp)
                                    .scale(if (isRecording) pulseScale else 1f),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isRecording) Icons.Filled.Stop else Icons.Filled.Mic,
                                    contentDescription = if (isRecording) "Kaydı Durdur" else "Ses Kaydet"
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isRecording) "Kaydı Bitir" else "Sesimi Kaydet",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                        enabled = !isRecording && !isAnalyzing,
                        modifier = Modifier
                            .height(54.dp)
                            .testTag("import_audio_button"),
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Icon(imageVector = Icons.Filled.UploadFile, contentDescription = "Ses Dosyası Yükle")
                        Spacer(Modifier.width(6.dp))
                        Text("Dosya Yükle")
                    }
                }
            }
        }

        if (isAnalyzing) {
            item {
                StudioRackCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                        Text(
                            text = "Ses dosyası 44.1 kHz mono WAV formatına dönüştürülüyor...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }

        item {
            AnimatedVisibility(visible = pendingSample != null) {
                pendingSample?.let { sample ->
                    val isPlayingPending = playerState.activeItemId == "pending_sample" && playerState.isPlaying
                    StudioRackCard(accentBorder = MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f)) {
                        Text(
                            text = "Referans Kayıt Kalitesi Kontrolü",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = sample.analysis.qualityVerdictTr,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(12.dp))

                        StaticWaveformPreview(
                            csv = sample.analysis.waveformPreviewCsv,
                            isPlaying = isPlayingPending,
                            progressRatio = if (isPlayingPending && playerState.durationMs > 0) {
                                playerState.positionMs.toFloat() / playerState.durationMs.toFloat()
                            } else 0f
                        )

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MetricChip("Süre", formatDurationMs(sample.analysis.durationMs), Modifier.weight(1f))
                            MetricChip("Örnekleme", "${sample.analysis.sampleRateHz / 1000} kHz", Modifier.weight(1f))
                            MetricChip("Seviye", "${sample.analysis.rmsEnergyDb.toInt()} dB", Modifier.weight(1f))
                        }

                        Spacer(Modifier.height(14.dp))

                        OutlinedTextField(
                            value = profileNameInput,
                            onValueChange = { profileNameInput = it },
                            label = { Text("Referans Ses Adı") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("profile_name_input")
                        )

                        Spacer(Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    onPlayAudio("pending_sample", "Önizleme Kaydı", sample.wavFile.absolutePath)
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("preview_pending_button")
                            ) {
                                Icon(
                                    imageVector = if (isPlayingPending) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = "Dinle"
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(if (isPlayingPending) "Duraklat" else "Dinle")
                            }

                            Button(
                                onClick = { onSavePendingProfile(profileNameInput) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("save_profile_button")
                            ) {
                                Icon(Icons.Filled.Save, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("WAV Kaydet")
                            }

                            IconButton(
                                onClick = onDiscardPending,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "İptal Et",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Referans Seslerim (${voiceProfiles.size})",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (voiceProfiles.isNotEmpty()) {
                    TextButton(onClick = onGoToSpeak) {
                        Text("ZONOS3 ile Seslendir →")
                    }
                }
            }
        }

        if (voiceProfiles.isEmpty()) {
            item {
                StudioRackCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                            modifier = Modifier.size(38.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Henüz kayıtlı referans sesiniz yok",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "ZONOS3-Mini'de sesinizi klonlamak için 5–12 saniye konuşup kaydedin veya bir ses dosyası yükleyin.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(voiceProfiles, key = { it.id }) { profile ->
                val isSelected = profile.id == selectedProfileId
                val itemId = "profile_${profile.id}"
                val isPlaying = playerState.activeItemId == itemId && playerState.isPlaying
                StudioRackCard(
                    modifier = Modifier
                        .clickable { onSelectProfile(profile.id) }
                        .testTag("voice_profile_card_${profile.id}"),
                    accentBorder = if (isSelected) MaterialTheme.colorScheme.primary else null
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.AudioFile,
                                contentDescription = if (isSelected) "Seçili referans" else "Referans ses",
                                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = profile.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%s • 44.1 kHz WAV • %.1f sn",
                                        if (profile.sourceType == "RECORDED") "Mikrofon" else "İçe Aktarılan",
                                        profile.durationMs / 1000f
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { onPlayAudio(itemId, profile.name, profile.wavFilePath) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (isPlaying) "Duraklat" else "Oynat",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = { onExportProfileWav(profile) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = "Referans WAV'ı Telefona Kaydet",
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                            IconButton(
                                onClick = { onDeleteProfile(profile) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Sil",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    StaticWaveformPreview(
                        csv = profile.waveformPreviewCsv,
                        isPlaying = isPlaying,
                        progressRatio = if (isPlaying && playerState.durationMs > 0) {
                            playerState.positionMs.toFloat() / playerState.durationMs.toFloat()
                        } else 0f,
                        height = 32.dp
                    )
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun MetricChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.background.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
