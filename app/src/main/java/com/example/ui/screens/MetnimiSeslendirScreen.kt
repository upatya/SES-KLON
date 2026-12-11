package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.PlayerState
import com.example.data.GeneratedAudioEntity
import com.example.data.StudioSettings
import com.example.data.VoiceProfileEntity
import com.example.engine.ZonosEnginePhase
import com.example.engine.ZonosEngineState
import com.example.ui.components.StaticWaveformPreview
import com.example.ui.components.StudioRackCard
import com.example.ui.components.StudioStatusBadge
import com.example.ui.components.formatDurationMs
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

private val quickTurkishSamples = listOf(
    "Merhaba, bu ses tamamen kendi referans kaydımdan Zyphra ZONOS3-Mini ile klonlandı.",
    "Bugün güneşli bir İstanbul sabahında yeni ses projemizi çevrimdışı olarak üretiyoruz.",
    "Toplantı saat on dörtte başlayacak, lütfen tüm dosyalarınızı hazırlayın."
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MetnimiSeslendirScreen(
    settings: StudioSettings,
    engineState: ZonosEngineState,
    requiredModelsReady: Boolean,
    voiceProfiles: List<VoiceProfileEntity>,
    selectedProfileId: Long?,
    isSynthesizing: Boolean,
    latestAudio: GeneratedAudioEntity?,
    playerState: PlayerState,
    onSelectProfile: (Long?) -> Unit,
    onLoadEngine: () -> Unit,
    onSynthesizeWithZonos3: (String, Float) -> Unit,
    onStopSynthesis: () -> Unit,
    onPlayAudio: (String, String, String) -> Unit,
    onExportWav: (GeneratedAudioEntity) -> Unit,
    onGoToClone: () -> Unit,
    onGoToModelStatus: () -> Unit
) {
    var textPrompt by remember {
        mutableStateOf("Merhaba! Bu Türkçe metin uygulama içindeki Zyphra ZONOS3-Mini motoruyla kendi sesimden üretiliyor.")
    }
    var speedFactor by remember(settings.defaultSpeechRate) { mutableFloatStateOf(settings.defaultSpeechRate) }

    val selectedProfile = voiceProfiles.firstOrNull { it.id == selectedProfileId }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Metnimi Seslendir",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Gerçek Zyphra ZONOS3-Mini WASM nöral motoru doğrudan bu APK içinden, internet gerektirmeden çalışır.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            val isEngineReady = engineState.phase == ZonosEnginePhase.READY || engineState.phase == ZonosEnginePhase.GENERATING
            val isLoading = engineState.phase == ZonosEnginePhase.LOADING
            val badgeText = when {
                !requiredModelsReady -> "MODEL İNDİRME GEREKLİ"
                engineState.phase == ZonosEnginePhase.READY -> "DAHİLİ ZONOS3-MINI HAZIR"
                engineState.phase == ZonosEnginePhase.GENERATING -> "SES ÜRETİLİYOR"
                engineState.phase == ZonosEnginePhase.LOADING -> "BELLEĞE YÜKLENİYOR"
                engineState.phase == ZonosEnginePhase.ERROR -> "MOTOR HATASI"
                else -> "CİHAZDA HAZIR (YÜKLENMEDİ)"
            }
            val badgeColor = when {
                !requiredModelsReady || engineState.phase == ZonosEnginePhase.ERROR -> MaterialTheme.colorScheme.secondary
                isEngineReady -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.primary
            }

            StudioRackCard(accentBorder = badgeColor.copy(alpha = 0.65f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StudioStatusBadge(text = badgeText, dotColor = badgeColor)
                    TextButton(onClick = onGoToModelStatus) {
                        Text("Model Durumu")
                    }
                }
                Spacer(Modifier.height(6.dp))

                when {
                    !requiredModelsReady -> {
                        Text(
                            text = "Çevrimdışı ses klonlama için önce Model sekmesinden ZONOS3-Mini dosyalarını (~1.13 GB) bir kez indirmeniz gerekir. Harici tarayıcı, Termux veya sunucu gerekmez.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = onGoToModelStatus,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("go_to_model_download_button")
                        ) {
                            Icon(Icons.Filled.CloudDownload, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Model Dosyalarını İndir (~1.13 GB)")
                        }
                    }
                    isLoading -> {
                        Text(
                            text = engineState.loadDetailTr,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { engineState.loadFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                        )
                    }
                    engineState.phase == ZonosEnginePhase.GENERATING -> {
                        val animatedTopProgress by animateFloatAsState(
                            targetValue = engineState.generationFraction.coerceIn(0.03f, 0.99f),
                            animationSpec = tween(durationMillis = 300),
                            label = "top_gen_progress"
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Aşama ${engineState.generationStepIndex}/${engineState.generationStepTotal} • ${engineState.generationStageTr.ifBlank { "ZONOS3-Mini ses üretiyor..." }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "%${(animatedTopProgress * 100).toInt()}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { animatedTopProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                        )
                    }
                    isEngineReady -> {
                        Text(
                            text = "Çalışma Ortamı: ${engineState.runtimeBuild} • ${engineState.activeThreads} Çekirdek • Türkçe LACI ${if (engineState.turkishLaciSupported) "Aktif" else "Standart"} • Sıfır İnternet",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    engineState.phase == ZonosEnginePhase.ERROR -> {
                        Text(
                            text = engineState.errorMessageTr ?: "WASM motoru başlatılamadı.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        if (engineState.recentLogTr.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = engineState.recentLogTr,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onLoadEngine,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Filled.Memory, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("ZONOS3-Mini Motorunu Yeniden Başlat")
                        }
                    }
                    else -> {
                        Text(
                            text = "Model dosyaları cihazınızda hazır. Üretime bastığınızda otomatik yüklenir veya şimdi önden belleğe alabilirsiniz.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onLoadEngine,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("preload_engine_button")
                        ) {
                            Icon(Icons.Filled.Memory, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Motoru Şimdi Belleğe Yükle")
                        }
                    }
                }
            }
        }

        item {
            StudioRackCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.RecordVoiceOver,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(text = "Klonlanacak Referans Ses", style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(onClick = onGoToClone) {
                        Text("+ Yeni Kayıt")
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (voiceProfiles.isEmpty()) {
                    Text(
                        text = "Henüz referans sesiniz yok. Önce 'Klonla' sekmesinden kendi sesinizi kaydedin veya ses dosyası yükleyin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(voiceProfiles, key = { it.id }) { profile ->
                            FilterChip(
                                selected = selectedProfileId == profile.id,
                                onClick = { onSelectProfile(profile.id) },
                                label = {
                                    Text("${profile.name} (${String.format(Locale.US, "%.1fs", profile.durationMs / 1000f)})")
                                }
                            )
                        }
                    }
                }
                if (selectedProfile != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Seçili Profil: ${selectedProfile.name} • 44.1 kHz Mono WAV",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        item {
            StudioRackCard {
                Text(text = "Türkçe Metin Editörü", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = textPrompt,
                    onValueChange = { if (it.length <= 800) textPrompt = it },
                    placeholder = { Text("ZONOS3-Mini ile kendi sesinizle okutulacak Türkçe metni yazın...") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tts_text_input")
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Dil: Türkçe (tr) • LACI Hizalama Koruması Açık",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = "${textPrompt.length} / 800",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickTurkishSamples.forEachIndexed { idx, sample ->
                        AssistChip(
                            onClick = { textPrompt = sample },
                            label = { Text("Örnek ${idx + 1}") }
                        )
                    }
                }
            }
        }

        item {
            StudioRackCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(8.dp))
                    Text("Nöral Konuşma Parametreleri", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Konuşma Hızı Koşulu", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = String.format(Locale.US, "%.2fx", speedFactor),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = speedFactor,
                    onValueChange = { speedFactor = it },
                    valueRange = 0.7f..1.4f
                )

                Spacer(Modifier.height(10.dp))

                if (isSynthesizing) {
                    LiveSynthesisMonitor(
                        engineState = engineState,
                        onStopSynthesis = onStopSynthesis
                    )
                } else {
                    Button(
                        onClick = { onSynthesizeWithZonos3(textPrompt, speedFactor) },
                        enabled = requiredModelsReady && textPrompt.isNotBlank() && selectedProfile != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("generate_speech_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Icon(Icons.Filled.GraphicEq, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (requiredModelsReady) "ZONOS3-Mini ile Ses Üret (WAV)" else "Önce Model Dosyalarını İndirin",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }

        item {
            AnimatedVisibility(visible = latestAudio != null) {
                latestAudio?.let { audio ->
                    val itemId = "gen_${audio.id}"
                    val isPlaying = playerState.activeItemId == itemId && playerState.isPlaying
                    StudioRackCard(accentBorder = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f)) {
                        Text(
                            text = "Son ZONOS3-Mini Çıktısı",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(text = audio.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${audio.voiceProfileName} • ${formatDurationMs(audio.durationMs)} • ${audio.sampleRateHz / 1000} kHz WAV",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        StaticWaveformPreview(
                            csv = audio.waveformPreviewCsv,
                            isPlaying = isPlaying,
                            progressRatio = if (isPlaying && playerState.durationMs > 0) {
                                playerState.positionMs.toFloat() / playerState.durationMs.toFloat()
                            } else 0f
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onPlayAudio(itemId, audio.title, audio.wavFilePath) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("play_latest_button")
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = null
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (isPlaying) "Duraklat" else "Dinle")
                            }
                            OutlinedButton(
                                onClick = { onExportWav(audio) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("export_latest_wav_button"),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("WAV Kaydet", color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun LiveSynthesisMonitor(
    engineState: ZonosEngineState,
    onStopSynthesis: () -> Unit
) {
    var liveElapsedMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val started = System.currentTimeMillis()
        while (true) {
            liveElapsedMs = System.currentTimeMillis() - started
            delay(250L)
        }
    }

    val effectiveElapsedMs = maxOf(liveElapsedMs, engineState.generationElapsedMs)
    val isLoadingEngine = engineState.phase == ZonosEnginePhase.LOADING
    val targetFraction = if (isLoadingEngine) {
        engineState.loadFraction.coerceIn(0.02f, 1f)
    } else {
        engineState.generationFraction.coerceIn(0.04f, 0.99f)
    }
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = 320),
        label = "live_synth_progress"
    )

    val stageLabel = when {
        isLoadingEngine -> engineState.loadDetailTr.ifBlank { "ZONOS3-Mini motoru belleğe yükleniyor..." }
        engineState.generationStageTr.isNotBlank() -> engineState.generationStageTr
        else -> "ZONOS3-Mini hazırlanıyor..."
    }

    val stepIdx = if (isLoadingEngine) 0 else engineState.generationStepIndex
    val stepBadges = listOf(
        1 to "1. Ses Analizi",
        2 to "2. Metin",
        3 to "3. Klonlama",
        4 to "4. WAV"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "synth_wave")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("live_synthesis_monitor"),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isLoadingEngine) "Motor Yükleniyor" else "Aşama $stepIdx/4 • Canlı Takip",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = "%${(animatedFraction * 100).toInt()}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(
                text = stageLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            LinearProgressIndicator(
                progress = { animatedFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.background
            )

            if (!isLoadingEngine) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    stepBadges.forEach { (idx, label) ->
                        val isDone = stepIdx > idx
                        val isCurrent = stepIdx == idx
                        val bgColor = when {
                            isDone -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
                            isCurrent -> MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                            else -> MaterialTheme.colorScheme.background.copy(alpha = 0.5f)
                        }
                        val txtColor = when {
                            isDone -> MaterialTheme.colorScheme.tertiary
                            isCurrent -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            modifier = Modifier.weight(1f),
                            color = bgColor,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                            )
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = txtColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            // Live acoustic activity pulse + metrics
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val barCount = 24
                for (i in 0 until barCount) {
                    val activityBoost = if (engineState.generationRows > 0) 0.85f else 0.45f
                    val norm = (0.28f + 0.65f * activityBoost * ((sin(wavePhase + i * 0.45f + engineState.generationRows * 0.25f) + 1f) / 2f))
                        .coerceIn(0.18f, 1f)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height((20f * norm).dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                if (i.toFloat() / barCount <= animatedFraction) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                }
                            )
                    )
                }
            }

            val elapsedSec = effectiveElapsedMs / 1000.0
            val rateText = if (engineState.generationRows > 0 && elapsedSec >= 1.5) {
                String.format(Locale.US, "%d kare (%.1f/sn)", engineState.generationRows, engineState.generationRows / elapsedSec)
            } else {
                "${engineState.generationRows} kare"
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SynthMetricChip(
                    label = "Geçen Süre",
                    value = formatDurationMs(effectiveElapsedMs),
                    modifier = Modifier.weight(1f)
                )
                SynthMetricChip(
                    label = "Üretilen Ses",
                    value = String.format(Locale.US, "%.1f sn", engineState.generationAudioSeconds),
                    modifier = Modifier.weight(1f)
                )
                SynthMetricChip(
                    label = "Nöral Adım",
                    value = rateText,
                    modifier = Modifier.weight(1f)
                )
            }

            Button(
                onClick = onStopSynthesis,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("stop_synthesis_button")
            ) {
                Icon(Icons.Filled.Stop, contentDescription = "Durdur")
                Spacer(Modifier.width(6.dp))
                Text("Üretimi Durdur")
            }
        }
    }
}

@Composable
private fun SynthMetricChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.background.copy(alpha = 0.7f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
