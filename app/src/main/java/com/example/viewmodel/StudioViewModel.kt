package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.FrameLayout
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AcousticProfileAnalyzer
import com.example.audio.AcousticVoiceAnalysis
import com.example.audio.PlayerState
import com.example.audio.StudioAudioPlayer
import com.example.audio.VoiceRecorderEngine
import com.example.audio.WavExporter
import com.example.audio.WavFileCodec
import com.example.data.GeneratedAudioEntity
import com.example.data.StudioDatabase
import com.example.data.StudioPreferences
import com.example.data.StudioRepository
import com.example.data.StudioSettings
import com.example.data.VoiceProfileEntity
import com.example.engine.ArtifactDownloadStatus
import com.example.engine.DeviceCompatibilityChecker
import com.example.engine.DeviceDiagnostics
import com.example.engine.ModelArtifactState
import com.example.engine.ZonosEnginePhase
import com.example.engine.ZonosEngineState
import com.example.engine.ZonosModelDownloader
import com.example.engine.ZonosWasmEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class PendingSample(
    val wavFile: File,
    val sourceType: String,
    val analysis: AcousticVoiceAnalysis
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {
    private val context = application.applicationContext
    private val database = StudioDatabase.getInstance(context)
    private val preferences = StudioPreferences(context)
    private val repository = StudioRepository(context, database.studioDao(), preferences)

    private val recorder = VoiceRecorderEngine()
    private val player = StudioAudioPlayer()
    private val modelDownloader = ZonosModelDownloader(repository.modelsDir)
    private val wasmEngine = ZonosWasmEngine(context, repository.modelsDir)

    val voiceProfiles: StateFlow<List<VoiceProfileEntity>> = repository.voiceProfiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val generatedAudios: StateFlow<List<GeneratedAudioEntity>> = repository.generatedAudios
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<StudioSettings> = preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudioSettings())

    val isRecording: StateFlow<Boolean> = recorder.isRecording
    val recordingElapsedMs: StateFlow<Long> = recorder.elapsedMs
    val recordingAmplitude: StateFlow<Float> = recorder.liveAmplitude
    val liveWaveformBars: StateFlow<List<Float>> = recorder.liveWaveformBars

    val playerState: StateFlow<PlayerState> = player.state
    val modelArtifacts: StateFlow<List<ModelArtifactState>> = modelDownloader.artifacts
    val engineState: StateFlow<ZonosEngineState> = wasmEngine.state

    val requiredModelsReady: StateFlow<Boolean> = modelArtifacts
        .map { list -> list.filter { it.isRequired }.all { it.status == ArtifactDownloadStatus.READY } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), modelDownloader.areRequiredBundlesReady())

    val encoderBundleReady: StateFlow<Boolean> = modelArtifacts
        .map { list -> list.firstOrNull { it.id == "encoder" }?.status == ArtifactDownloadStatus.READY }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), modelDownloader.isEncoderBundleReady())

    private val _pendingSample = MutableStateFlow<PendingSample?>(null)
    val pendingSample: StateFlow<PendingSample?> = _pendingSample.asStateFlow()

    private val _isAnalyzingAudio = MutableStateFlow(false)
    val isAnalyzingAudio: StateFlow<Boolean> = _isAnalyzingAudio.asStateFlow()

    private val _selectedProfileId = MutableStateFlow<Long?>(null)
    val selectedProfileId: StateFlow<Long?> = _selectedProfileId.asStateFlow()

    private val _isSynthesizing = MutableStateFlow(false)
    val isSynthesizing: StateFlow<Boolean> = _isSynthesizing.asStateFlow()

    private val _latestGeneratedAudio = MutableStateFlow<GeneratedAudioEntity?>(null)
    val latestGeneratedAudio: StateFlow<GeneratedAudioEntity?> = _latestGeneratedAudio.asStateFlow()

    private val _diagnostics = MutableStateFlow(DeviceDiagnostics())
    val diagnostics: StateFlow<DeviceDiagnostics> = _diagnostics.asStateFlow()

    private val _isProbingDiagnostics = MutableStateFlow(false)
    val isProbingDiagnostics: StateFlow<Boolean> = _isProbingDiagnostics.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    init {
        refreshDiagnostics()
        viewModelScope.launch {
            modelDownloader.fetchRemoteCatalogSizes()
        }
        viewModelScope.launch {
            voiceProfiles.collect { list ->
                if (_selectedProfileId.value == null && list.isNotEmpty()) {
                    _selectedProfileId.value = list.first().id
                } else if (_selectedProfileId.value != null && list.none { it.id == _selectedProfileId.value }) {
                    _selectedProfileId.value = list.firstOrNull()?.id
                }
            }
        }
    }

    fun startRecording() {
        player.stop()
        _pendingSample.value = null
        val file = repository.newVoiceProfileFile("referans")
        recorder.startRecording(viewModelScope, file) { msg ->
            _snackbarEvents.tryEmit(msg)
        }
    }

    fun stopRecording() {
        viewModelScope.launch {
            _isAnalyzingAudio.value = true
            val file = recorder.stopRecording()
            if (file != null && file.exists() && file.length() > 44) {
                val analysis = withContext(Dispatchers.IO) {
                    val wav = WavFileCodec.readWav(file)
                    val normalized = WavFileCodec.normalizePeak(wav.samples, 0.88f)
                    WavFileCodec.writePcm16MonoWav(file, normalized, wav.sampleRateHz)
                    AcousticProfileAnalyzer.analyze(wav.copy(samples = normalized))
                }
                _pendingSample.value = PendingSample(file, "RECORDED", analysis)
            } else {
                _snackbarEvents.tryEmit("Ses kaydı oluşturulamadı, lütfen tekrar deneyin.")
            }
            _isAnalyzingAudio.value = false
        }
    }

    fun importAudioFromUri(uri: Uri) {
        viewModelScope.launch {
            player.stop()
            _isAnalyzingAudio.value = true
            val destFile = repository.newVoiceProfileFile("ice_aktarilan")
            val decodedRes = WavFileCodec.importAudioToCanonicalWav(context, uri, destFile)
            decodedRes.fold(
                onSuccess = { wav ->
                    val analysis = withContext(Dispatchers.IO) {
                        AcousticProfileAnalyzer.analyze(wav)
                    }
                    _pendingSample.value = PendingSample(destFile, "IMPORTED", analysis)
                    _snackbarEvents.tryEmit("Ses dosyası 44.1 kHz WAV olarak hazırlandı.")
                },
                onFailure = { err ->
                    runCatching { destFile.delete() }
                    _snackbarEvents.tryEmit("Ses dosyası çözümlenemedi: ${err.localizedMessage ?: "Desteklenmeyen biçim"}")
                }
            )
            _isAnalyzingAudio.value = false
        }
    }

    fun discardPendingSample() {
        val pending = _pendingSample.value ?: return
        player.stop()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { pending.wavFile.delete() }
        }
        _pendingSample.value = null
    }

    fun savePendingVoiceProfile(profileName: String) {
        val pending = _pendingSample.value ?: return
        val cleanName = profileName.trim().ifBlank { "Referans Sesim" }
        viewModelScope.launch {
            val entity = VoiceProfileEntity(
                name = cleanName,
                sourceType = pending.sourceType,
                wavFilePath = pending.wavFile.absolutePath,
                durationMs = pending.analysis.durationMs,
                sampleRateHz = pending.analysis.sampleRateHz,
                fundamentalPitchHz = pending.analysis.fundamentalPitchHz,
                pitchMinHz = pending.analysis.pitchMinHz,
                pitchMaxHz = pending.analysis.pitchMaxHz,
                warmthIndex = pending.analysis.warmthIndex,
                rmsEnergyDb = pending.analysis.rmsEnergyDb,
                waveformPreviewCsv = pending.analysis.waveformPreviewCsv
            )
            val newId = repository.saveVoiceProfile(entity)
            _selectedProfileId.value = newId
            _pendingSample.value = null
            _snackbarEvents.tryEmit("'$cleanName' ses profili kaydedildi.")
        }
    }

    fun selectVoiceProfile(id: Long?) {
        _selectedProfileId.value = id
    }

    fun exportVoiceProfileWav(profile: VoiceProfileEntity) {
        viewModelScope.launch {
            val res = WavExporter.exportToPublicMusicFolder(
                context,
                File(profile.wavFilePath),
                "${profile.name}_referans"
            )
            res.fold(
                onSuccess = { _snackbarEvents.tryEmit("Referans WAV kaydedildi: Müzik/SesimAI") },
                onFailure = { err -> _snackbarEvents.tryEmit("WAV kaydedilemedi: ${err.localizedMessage}") }
            )
        }
    }

    fun deleteVoiceProfile(profile: VoiceProfileEntity) {
        viewModelScope.launch {
            if (playerState.value.activeItemId == "profile_${profile.id}") {
                player.stop()
            }
            repository.deleteVoiceProfile(profile)
            _snackbarEvents.tryEmit("'${profile.name}' silindi.")
        }
    }

    fun getOrCreateEngineHostView(activityContext: Context): FrameLayout {
        return wasmEngine.getOrCreateHostContainer(activityContext)
    }

    fun loadZonosEngine() {
        if (!modelDownloader.areRequiredBundlesReady()) {
            _snackbarEvents.tryEmit("Önce Model sekmesinden zorunlu ZONOS3-Mini paketlerini indirin.")
            return
        }
        viewModelScope.launch {
            val res = wasmEngine.ensureLoaded(threads = settings.value.wasmThreadCount)
            res.fold(
                onSuccess = {
                    _snackbarEvents.tryEmit("ZONOS3-Mini motoru çevrimdışı kullanım için hazır.")
                },
                onFailure = { err ->
                    _snackbarEvents.tryEmit("Motor yüklenemedi: ${err.localizedMessage ?: "Bilinmeyen hata"}")
                }
            )
        }
    }

    fun unloadZonosEngine() {
        wasmEngine.unloadEngine()
        _snackbarEvents.tryEmit("ZONOS3-Mini motoru bellekten boşaltıldı.")
    }

    fun synthesizeWithZonos3(
        text: String,
        speedFactor: Float
    ) {
        val cleanText = text.trim()
        if (cleanText.isBlank()) {
            _snackbarEvents.tryEmit("Lütfen seslendirilecek Türkçe metni yazın.")
            return
        }
        if (!modelDownloader.areRequiredBundlesReady()) {
            _snackbarEvents.tryEmit("Model dosyaları henüz indirilmedi. Lütfen Model sekmesinden indirin.")
            return
        }
        val selectedProfile = voiceProfiles.value.firstOrNull { it.id == _selectedProfileId.value }
        if (selectedProfile == null) {
            _snackbarEvents.tryEmit("Önce Klonla sekmesinden kendi sesinizi kaydedin.")
            return
        }
        if (_isSynthesizing.value) return

        viewModelScope.launch {
            _isSynthesizing.value = true
            player.stop()

            val currentSettings = settings.value
            if (wasmEngine.state.value.phase == ZonosEnginePhase.UNLOADED ||
                wasmEngine.state.value.phase == ZonosEnginePhase.ERROR
            ) {
                val loadRes = wasmEngine.ensureLoaded(threads = currentSettings.wasmThreadCount)
                if (loadRes.isFailure) {
                    _snackbarEvents.tryEmit(
                        loadRes.exceptionOrNull()?.localizedMessage ?: "ZONOS3-Mini motoru yüklenemedi."
                    )
                    _isSynthesizing.value = false
                    return@launch
                }
            }

            val outFile = repository.newGeneratedAudioFile("zonos3_tr")
            val useCodes = currentSettings.preferCodebookCloningWhenAvailable &&
                modelDownloader.isEncoderBundleReady()

            val result = wasmEngine.synthesizeClonedVoice(
                text = cleanText,
                speakerWavFile = File(selectedProfile.wavFilePath),
                speedFactor = speedFactor,
                useCodebookCloning = useCodes,
                outputWavFile = outFile
            ).map { synthRes ->
                withContext(Dispatchers.IO) {
                    val wav = if (currentSettings.normalizeExportWav) {
                        WavFileCodec.postProcessStudioWav(synthRes.wavFile, normalize = true, warmthBoost = 0f)
                    } else {
                        WavFileCodec.readWav(synthRes.wavFile)
                    }
                    wav to synthRes
                }
            }

            result.fold(
                onSuccess = { (wav, synthRes) ->
                    val peaks = withContext(Dispatchers.IO) {
                        WavFileCodec.computeWaveformPeaks(wav.samples, 48)
                            .joinToString(",") { "%.3f".format(Locale.US, it) }
                    }
                    val title = cleanText.take(38).let { if (cleanText.length > 38) "$it…" else it }
                    val engineLabel = if (useCodes) "ZONOS3_MINI_CODES" else "ZONOS3_MINI_WASM"
                    val entity = GeneratedAudioEntity(
                        title = title,
                        textPrompt = cleanText,
                        voiceProfileId = selectedProfile.id,
                        voiceProfileName = selectedProfile.name,
                        engineUsed = engineLabel,
                        wavFilePath = outFile.absolutePath,
                        durationMs = wav.durationMs,
                        sampleRateHz = wav.sampleRateHz,
                        speedFactor = speedFactor,
                        pitchShiftSemitones = 0f,
                        waveformPreviewCsv = peaks
                    )
                    val savedId = repository.saveGeneratedAudio(entity)
                    val savedEntity = entity.copy(id = savedId)
                    _latestGeneratedAudio.value = savedEntity
                    player.playOrToggle(
                        viewModelScope,
                        "gen_$savedId",
                        title,
                        outFile
                    ) { msg -> _snackbarEvents.tryEmit(msg) }
                    val sec = String.format(Locale.US, "%.1f", synthRes.decodeMs / 1000.0)
                    _snackbarEvents.tryEmit("ZONOS3-Mini klonlama tamamlandı ($sec sn, ağ isteği: ${synthRes.networkRequestsSinceReady}).")
                },
                onFailure = { err ->
                    runCatching { outFile.delete() }
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "ZONOS3-Mini ses üretimi başarısız oldu.")
                }
            )
            _isSynthesizing.value = false
        }
    }

    fun stopSynthesis() {
        wasmEngine.stopActiveSynthesis()
    }

    fun playOrToggleAudio(itemId: String, title: String, wavPath: String) {
        player.playOrToggle(
            viewModelScope,
            itemId,
            title,
            File(wavPath)
        ) { msg -> _snackbarEvents.tryEmit(msg) }
    }

    fun seekPlayback(positionMs: Int) {
        player.seekTo(positionMs)
    }

    fun stopPlayback() {
        player.stop()
    }

    fun exportGeneratedWav(audio: GeneratedAudioEntity) {
        viewModelScope.launch {
            val file = File(audio.wavFilePath)
            val res = WavExporter.exportToPublicMusicFolder(context, file, audio.title)
            res.fold(
                onSuccess = { exportedPath ->
                    repository.markAudioExported(audio.id, exportedPath)
                    _snackbarEvents.tryEmit("WAV telefona kaydedildi: Müzik/SesimAI")
                },
                onFailure = { err ->
                    _snackbarEvents.tryEmit("WAV kaydedilemedi: ${err.localizedMessage}")
                }
            )
        }
    }

    fun buildShareIntent(wavPath: String, title: String): Intent? {
        val file = File(wavPath)
        if (!file.exists()) {
            _snackbarEvents.tryEmit("Paylaşılacak WAV dosyası bulunamadı.")
            return null
        }
        return WavExporter.buildShareWavIntent(context, file, title)
    }

    fun deleteGeneratedAudio(audio: GeneratedAudioEntity) {
        viewModelScope.launch {
            if (playerState.value.activeItemId == "gen_${audio.id}") {
                player.stop()
            }
            if (_latestGeneratedAudio.value?.id == audio.id) {
                _latestGeneratedAudio.value = null
            }
            repository.deleteGeneratedAudio(audio)
            _snackbarEvents.tryEmit("Kayıt silindi.")
        }
    }

    fun refreshDiagnostics() {
        viewModelScope.launch {
            _isProbingDiagnostics.value = true
            _diagnostics.value = DeviceCompatibilityChecker.runFullDiagnostics(context)
            _isProbingDiagnostics.value = false
        }
    }

    fun downloadArtifact(id: String) {
        modelDownloader.startOrResumeDownload(viewModelScope, id)
    }

    fun pauseArtifact(id: String) {
        modelDownloader.pauseDownload(id)
    }

    fun deleteArtifact(id: String) {
        wasmEngine.unloadEngine()
        modelDownloader.deleteArtifact(id)
        _snackbarEvents.tryEmit("Model paketi cihazdan kaldırıldı.")
    }

    fun downloadRequiredZonosBundles() {
        modelDownloader.artifacts.value
            .filter { it.isRequired && it.status != ArtifactDownloadStatus.READY }
            .forEach { modelDownloader.startOrResumeDownload(viewModelScope, it.id) }
    }

    fun setNormalizeExportWav(enabled: Boolean) {
        viewModelScope.launch { preferences.setNormalizeExportWav(enabled) }
    }

    fun setWasmThreadCount(threads: Int) {
        viewModelScope.launch {
            preferences.setWasmThreadCount(threads)
            if (wasmEngine.state.value.phase == ZonosEnginePhase.READY) {
                wasmEngine.unloadEngine()
                _snackbarEvents.tryEmit("Çekirdek ayarı güncellendi. Motor sonraki üretimde yeniden yüklenecek.")
            }
        }
    }

    fun setPreferCodebookCloning(enabled: Boolean) {
        viewModelScope.launch { preferences.setPreferCodebookCloning(enabled) }
    }

    fun clearAllGeneratedFiles() {
        viewModelScope.launch {
            player.stop()
            val count = repository.clearGeneratedAudiosCache()
            generatedAudios.value.forEach { repository.deleteGeneratedAudio(it) }
            _latestGeneratedAudio.value = null
            _snackbarEvents.tryEmit("$count adet ses dosyası temizlendi.")
        }
    }

    override fun onCleared() {
        super.onCleared()
        player.stop()
        wasmEngine.unloadEngine()
    }
}
