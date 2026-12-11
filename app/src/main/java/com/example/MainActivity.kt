package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.components.PersistentMiniPlayerBar
import com.example.ui.screens.AyarlarScreen
import com.example.ui.screens.MetnimiSeslendirScreen
import com.example.ui.screens.ModelDurumuScreen
import com.example.ui.screens.SesKayitlarimScreen
import com.example.ui.screens.SesimiKlonlaScreen
import com.example.ui.theme.SesimAiTheme
import com.example.viewmodel.StudioViewModel

enum class StudioDestination(
    val route: String,
    val labelTr: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    CLONE("sesimi_klonla", "Klonla", Icons.Filled.Mic, Icons.Outlined.Mic),
    SPEAK("metnimi_seslendir", "Seslendir", Icons.Filled.GraphicEq, Icons.Outlined.GraphicEq),
    RECORDINGS("ses_kayitlarim", "Kayıtlar", Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic),
    MODEL("model_durumu", "Model", Icons.Filled.CloudDownload, Icons.Outlined.CloudDownload),
    SETTINGS("ayarlar", "Ayarlar", Icons.Filled.Settings, Icons.Outlined.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            SesimAiTheme {
                SesimAiApp()
            }
        }
    }
}

@Composable
fun SesimAiApp(
    viewModel: StudioViewModel = viewModel()
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: StudioDestination.CLONE.route
    val snackbarHostState = remember { SnackbarHostState() }

    val voiceProfiles by viewModel.voiceProfiles.collectAsStateWithLifecycle()
    val generatedAudios by viewModel.generatedAudios.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecording.collectAsStateWithLifecycle()
    val elapsedMs by viewModel.recordingElapsedMs.collectAsStateWithLifecycle()
    val amplitude by viewModel.recordingAmplitude.collectAsStateWithLifecycle()
    val liveBars by viewModel.liveWaveformBars.collectAsStateWithLifecycle()
    val isAnalyzing by viewModel.isAnalyzingAudio.collectAsStateWithLifecycle()
    val pendingSample by viewModel.pendingSample.collectAsStateWithLifecycle()
    val selectedProfileId by viewModel.selectedProfileId.collectAsStateWithLifecycle()
    val isSynthesizing by viewModel.isSynthesizing.collectAsStateWithLifecycle()
    val latestAudio by viewModel.latestGeneratedAudio.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val isProbingDiagnostics by viewModel.isProbingDiagnostics.collectAsStateWithLifecycle()
    val modelArtifacts by viewModel.modelArtifacts.collectAsStateWithLifecycle()
    val engineState by viewModel.engineState.collectAsStateWithLifecycle()
    val requiredModelsReady by viewModel.requiredModelsReady.collectAsStateWithLifecycle()
    val encoderBundleReady by viewModel.encoderBundleReady.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val navigateTo: (StudioDestination) -> Unit = { dest ->
        navController.navigate(dest.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val useRail = maxWidth >= 720.dp

        AndroidView(
            factory = { ctx -> viewModel.getOrCreateEngineHostView(ctx) },
            modifier = Modifier
                .size(1.dp)
                .alpha(0f)
        )

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                Column {
                    PersistentMiniPlayerBar(
                        playerState = playerState,
                        onTogglePlay = {
                            val id = playerState.activeItemId ?: return@PersistentMiniPlayerBar
                            val wavPath = when {
                                id == "pending_sample" -> pendingSample?.wavFile?.absolutePath
                                id.startsWith("profile_") -> {
                                    val pid = id.removePrefix("profile_").toLongOrNull()
                                    voiceProfiles.firstOrNull { it.id == pid }?.wavFilePath
                                }
                                id.startsWith("gen_") -> {
                                    val gid = id.removePrefix("gen_").toLongOrNull()
                                    generatedAudios.firstOrNull { it.id == gid }?.wavFilePath
                                        ?: latestAudio?.takeIf { it.id == gid }?.wavFilePath
                                }
                                else -> null
                            }
                            if (wavPath != null) {
                                viewModel.playOrToggleAudio(id, playerState.activeTitle, wavPath)
                            }
                        },
                        onStop = viewModel::stopPlayback
                    )

                    if (!useRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 8.dp
                        ) {
                            StudioDestination.entries.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest) },
                                    modifier = Modifier.testTag("nav_${dest.route}"),
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.labelTr
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = dest.labelTr,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        modifier = Modifier
                            .fillMaxHeight()
                            .statusBarsPadding(),
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        StudioDestination.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.labelTr
                                    )
                                },
                                label = { Text(dest.labelTr) }
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = StudioDestination.CLONE.route
                    ) {
                        composable(StudioDestination.CLONE.route) {
                            SesimiKlonlaScreen(
                                isRecording = isRecording,
                                elapsedMs = elapsedMs,
                                amplitude = amplitude,
                                liveBars = liveBars,
                                isAnalyzing = isAnalyzing,
                                pendingSample = pendingSample,
                                voiceProfiles = voiceProfiles,
                                selectedProfileId = selectedProfileId,
                                playerState = playerState,
                                onStartRecording = viewModel::startRecording,
                                onStopRecording = viewModel::stopRecording,
                                onImportAudioUri = viewModel::importAudioFromUri,
                                onSavePendingProfile = viewModel::savePendingVoiceProfile,
                                onDiscardPending = viewModel::discardPendingSample,
                                onSelectProfile = viewModel::selectVoiceProfile,
                                onPlayAudio = viewModel::playOrToggleAudio,
                                onExportProfileWav = viewModel::exportVoiceProfileWav,
                                onDeleteProfile = viewModel::deleteVoiceProfile,
                                onGoToSpeak = { navigateTo(StudioDestination.SPEAK) }
                            )
                        }
                        composable(StudioDestination.SPEAK.route) {
                            MetnimiSeslendirScreen(
                                settings = settings,
                                engineState = engineState,
                                requiredModelsReady = requiredModelsReady,
                                voiceProfiles = voiceProfiles,
                                selectedProfileId = selectedProfileId,
                                isSynthesizing = isSynthesizing,
                                latestAudio = latestAudio,
                                playerState = playerState,
                                onSelectProfile = viewModel::selectVoiceProfile,
                                onLoadEngine = viewModel::loadZonosEngine,
                                onSynthesizeWithZonos3 = viewModel::synthesizeWithZonos3,
                                onStopSynthesis = viewModel::stopSynthesis,
                                onPlayAudio = viewModel::playOrToggleAudio,
                                onExportWav = viewModel::exportGeneratedWav,
                                onGoToClone = { navigateTo(StudioDestination.CLONE) },
                                onGoToModelStatus = { navigateTo(StudioDestination.MODEL) }
                            )
                        }
                        composable(StudioDestination.RECORDINGS.route) {
                            SesKayitlarimScreen(
                                generatedAudios = generatedAudios,
                                playerState = playerState,
                                onPlayAudio = viewModel::playOrToggleAudio,
                                onSeek = viewModel::seekPlayback,
                                onExportWav = viewModel::exportGeneratedWav,
                                onBuildShareIntent = viewModel::buildShareIntent,
                                onDeleteAudio = viewModel::deleteGeneratedAudio,
                                onGoToSpeak = { navigateTo(StudioDestination.SPEAK) }
                            )
                        }
                        composable(StudioDestination.MODEL.route) {
                            ModelDurumuScreen(
                                engineState = engineState,
                                requiredModelsReady = requiredModelsReady,
                                diagnostics = diagnostics,
                                isProbing = isProbingDiagnostics,
                                artifacts = modelArtifacts,
                                onRefreshDiagnostics = viewModel::refreshDiagnostics,
                                onLoadEngine = viewModel::loadZonosEngine,
                                onUnloadEngine = viewModel::unloadZonosEngine,
                                onDownloadArtifact = viewModel::downloadArtifact,
                                onPauseArtifact = viewModel::pauseArtifact,
                                onDeleteArtifact = viewModel::deleteArtifact,
                                onDownloadRequired = viewModel::downloadRequiredZonosBundles
                            )
                        }
                        composable(StudioDestination.SETTINGS.route) {
                            AyarlarScreen(
                                settings = settings,
                                engineState = engineState,
                                encoderBundleReady = encoderBundleReady,
                                onUpdateThreadCount = viewModel::setWasmThreadCount,
                                onToggleCodebookCloning = viewModel::setPreferCodebookCloning,
                                onUnloadEngine = viewModel::unloadZonosEngine,
                                onToggleNormalizeWav = viewModel::setNormalizeExportWav,
                                onClearGeneratedFiles = viewModel::clearAllGeneratedFiles
                            )
                        }
                    }
                }
            }
        }
    }
}
