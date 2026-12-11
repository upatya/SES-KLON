package com.example.ui.screens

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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.ArtifactDownloadStatus
import com.example.engine.DeviceDiagnostics
import com.example.engine.ModelArtifactState
import com.example.engine.ZonosEnginePhase
import com.example.engine.ZonosEngineState
import com.example.ui.components.StudioRackCard
import com.example.ui.components.StudioStatusBadge
import com.example.ui.components.formatBytesHuman
import java.util.Locale

@Composable
fun ModelDurumuScreen(
    engineState: ZonosEngineState,
    requiredModelsReady: Boolean,
    diagnostics: DeviceDiagnostics,
    isProbing: Boolean,
    artifacts: List<ModelArtifactState>,
    onRefreshDiagnostics: () -> Unit,
    onLoadEngine: () -> Unit,
    onUnloadEngine: () -> Unit,
    onDownloadArtifact: (String) -> Unit,
    onPauseArtifact: (String) -> Unit,
    onDeleteArtifact: (String) -> Unit,
    onDownloadRequired: () -> Unit
) {
    val requiredArtifacts = artifacts.filter { it.isRequired }
    val requiredTotal = requiredArtifacts.sumOf { it.totalBytes }
    val requiredDownloaded = requiredArtifacts.sumOf { it.downloadedBytes }
    val overallProgress = if (requiredTotal > 0L) {
        (requiredDownloaded.toFloat() / requiredTotal.toFloat()).coerceIn(0f, 1f)
    } else 0f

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
                    text = "Model ve İndirme Durumu",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Zyphra ZONOS3-Mini WASM motoru doğrudan APK içinde gömülüdür. Ağırlık dosyaları bir kez telefona indirilir ve ardından internet olmadan çalışır.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            StudioRackCard(
                accentBorder = if (requiredModelsReady) {
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.75f)
                } else {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "Zorunlu ZONOS3-Mini Paketi", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "${formatBytesHuman(requiredDownloaded)} / ${formatBytesHuman(requiredTotal)} cihazda",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    StudioStatusBadge(
                        text = if (requiredModelsReady) "ÇEVRİMDIŞI HAZIR" else "%${(overallProgress * 100).toInt()}",
                        dotColor = if (requiredModelsReady) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary
                    )
                }

                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { overallProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp),
                    color = if (requiredModelsReady) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )

                Spacer(Modifier.height(12.dp))
                if (!requiredModelsReady) {
                    Button(
                        onClick = onDownloadRequired,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("download_all_models_button")
                    ) {
                        Icon(Icons.Filled.CloudDownload, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Zorunlu Paketleri İndir (~1.13 GB)")
                    }
                } else {
                    when (engineState.phase) {
                        ZonosEnginePhase.READY -> {
                            Text(
                                text = "Motor RAM'de aktif: ${engineState.runtimeBuild} (${engineState.activeThreads} çekirdek). Artık internet olmadan ses üretebilirsiniz.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = onUnloadEngine,
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Text("Motoru RAM'den Boşalt")
                            }
                        }
                        ZonosEnginePhase.LOADING -> {
                            Text(
                                text = engineState.loadDetailTr,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { engineState.loadFraction },
                                modifier = Modifier.fillMaxWidth().height(6.dp)
                            )
                        }
                        ZonosEnginePhase.ERROR -> {
                            Text(
                                text = engineState.errorMessageTr ?: "ZONOS3-Mini WASM motoru başlatılamadı.",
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
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = onLoadEngine,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("load_engine_from_model_tab")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Motoru Yeniden Başlat")
                            }
                        }
                        else -> {
                            Button(
                                onClick = onLoadEngine,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("load_engine_from_model_tab")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("ZONOS3-Mini Motorunu Belleğe Yükle")
                            }
                        }
                    }
                }
            }
        }

        items(artifacts, key = { it.id }) { artifact ->
            StudioRackCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = artifact.displayName, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = artifact.descriptionTr,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (artifact.status == ArtifactDownloadStatus.READY) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "İndirildi",
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                LinearProgressIndicator(
                    progress = { artifact.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                    color = when (artifact.status) {
                        ArtifactDownloadStatus.READY -> MaterialTheme.colorScheme.tertiary
                        ArtifactDownloadStatus.ERROR -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.primary
                    }
                )

                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val statusText = when (artifact.status) {
                        ArtifactDownloadStatus.NOT_DOWNLOADED -> "Bekliyor • ${formatBytesHuman(artifact.totalBytes)}"
                        ArtifactDownloadStatus.DOWNLOADING ->
                            "${artifact.completedParts}/${artifact.totalParts} parça • ${formatBytesHuman(artifact.downloadedBytes)} / ${formatBytesHuman(artifact.totalBytes)} • ${formatBytesHuman(artifact.speedBytesPerSec)}/sn"
                        ArtifactDownloadStatus.PAUSED ->
                            "Duraklatıldı • ${artifact.completedParts}/${artifact.totalParts} parça (%${(artifact.progress * 100).toInt()})"
                        ArtifactDownloadStatus.READY ->
                            "Cihazda Hazır (${artifact.totalParts} parça) • ${formatBytesHuman(artifact.totalBytes)}"
                        ArtifactDownloadStatus.ERROR -> artifact.errorMessage ?: "İndirme hatası"
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (artifact.status == ArtifactDownloadStatus.ERROR) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.weight(1f)
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        when (artifact.status) {
                            ArtifactDownloadStatus.DOWNLOADING -> {
                                OutlinedButton(
                                    onClick = { onPauseArtifact(artifact.id) },
                                    modifier = Modifier.height(40.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp)
                                ) {
                                    Icon(Icons.Filled.Pause, contentDescription = "Duraklat", modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Duraklat")
                                }
                            }
                            ArtifactDownloadStatus.READY -> {
                                IconButton(
                                    onClick = { onDeleteArtifact(artifact.id) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "Paketi Sil",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            else -> {
                                Button(
                                    onClick = { onDownloadArtifact(artifact.id) },
                                    modifier = Modifier
                                        .height(40.dp)
                                        .testTag("download_${artifact.id}"),
                                    contentPadding = PaddingValues(horizontal = 14.dp)
                                ) {
                                    Text(if (artifact.status == ArtifactDownloadStatus.PAUSED) "Devam Et" else "İndir")
                                }
                            }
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
                            imageVector = Icons.Filled.Memory,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Galaxy S23 & Dahili WASM Tanılama", style = MaterialTheme.typography.titleMedium)
                    }
                    IconButton(
                        onClick = onRefreshDiagnostics,
                        enabled = !isProbing,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        if (isProbing) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "Yeniden Test Et")
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                DiagnosticRow("Cihaz", diagnostics.deviceModel)
                DiagnosticRow(
                    "İşlemci Mimarisi",
                    "${diagnostics.primaryAbi} (${if (diagnostics.isArm64) "ARM64 Uyumlu" else "ARM64 Değil"})",
                    highlight = diagnostics.isArm64
                )
                DiagnosticRow(
                    "RAM Bellek",
                    String.format(Locale.US, "%.1f GB Boş / %.1f GB Toplam", diagnostics.availableRamGb, diagnostics.totalRamGb),
                    highlight = diagnostics.totalRamGb >= 6.0
                )
                DiagnosticRow(
                    "Boş Depolama",
                    String.format(Locale.US, "%.1f GB", diagnostics.freeStorageGb),
                    highlight = diagnostics.freeStorageGb >= 2.0
                )
                DiagnosticRow("Android WebView", diagnostics.webViewVersion)
                DiagnosticRow(
                    "Dahili WASM Motoru",
                    diagnostics.wasmStatusTr,
                    highlight = diagnostics.wasmSimdSupported
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String, highlight: Boolean = false) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        color = MaterialTheme.colorScheme.background.copy(alpha = 0.55f),
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = if (highlight) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
