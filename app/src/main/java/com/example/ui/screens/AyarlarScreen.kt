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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.StudioSettings
import com.example.engine.ZonosEnginePhase
import com.example.engine.ZonosEngineState
import com.example.ui.components.StudioRackCard
import kotlin.math.roundToInt

@Composable
fun AyarlarScreen(
    settings: StudioSettings,
    engineState: ZonosEngineState,
    encoderBundleReady: Boolean,
    onUpdateThreadCount: (Int) -> Unit,
    onToggleCodebookCloning: (Boolean) -> Unit,
    onUnloadEngine: () -> Unit,
    onToggleNormalizeWav: (Boolean) -> Unit,
    onClearGeneratedFiles: () -> Unit
) {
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
                    text = "Ayarlar",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Dahili ZONOS3-Mini işlemci çekirdeği, ses klonlama modu, WAV çıktısı ve bellek yönetimi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            StudioRackCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Dahili ZONOS3-Mini İşlemci Ayarları", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("WASM İş Parçacığı (Çekirdek)", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "${settings.wasmThreadCount} Çekirdek",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = settings.wasmThreadCount.toFloat(),
                    onValueChange = { onUpdateThreadCount(it.roundToInt()) },
                    valueRange = 1f..6f,
                    steps = 4
                )
                Text(
                    text = "Galaxy S23 (8 çekirdek) için 4 çekirdek önerilir. Çok çekirdek desteği cihaz WebView'unda otomatik olarak devreye girer.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (engineState.phase == ZonosEnginePhase.READY) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onUnloadEngine,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("unload_engine_settings_button")
                    ) {
                        Text("ZONOS3-Mini Motorunu RAM'den Boşalt")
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
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("ZAC-1 Kod Tabanlı Klonlama", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (encoderBundleReady) {
                                    "İsteğe bağlı Ham Kodlayıcı paketi cihazda hazır. Ses benzerliğini en üst düzeye çıkarır."
                                } else {
                                    "Model sekmesinden 'Ham Referans Kodlayıcı (+1.50 GB)' paketi indirildiğinde etkinleşir."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = settings.preferCodebookCloningWhenAvailable && encoderBundleReady,
                        enabled = encoderBundleReady,
                        onCheckedChange = onToggleCodebookCloning
                    )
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Stüdyo WAV Seviye Normalizasyonu", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Üretilen 44.1 kHz WAV dosyalarının ses seviyesini dengeler.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.normalizeExportWav,
                        onCheckedChange = onToggleNormalizeWav
                    )
                }

                Spacer(Modifier.height(14.dp))

                OutlinedButton(
                    onClick = onClearGeneratedFiles,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("clear_audio_cache_button"),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.CleaningServices,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Üretilen Ses Geçmişini Temizle", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        item {
            StudioRackCard(accentBorder = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(8.dp))
                    Text("Tam Çevrimdışı ve Gizlilik Garantisi", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "• Ses kayıtlarınız ve Türkçe metinleriniz hiçbir uzak sunucuya gönderilmez.\n" +
                        "• Model ağırlıkları yalnızca ilk indirmede HuggingFace'ten telefonunuza alınır; ardından tamamen internet olmadan bu APK içinden çalışır.\n" +
                        "• Harici tarayıcı, Termux veya ücretli API kullanılmaz.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}
