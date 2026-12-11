package com.example.engine

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream
import kotlin.math.roundToInt

enum class ZonosEnginePhase {
    UNLOADED,
    LOADING,
    READY,
    GENERATING,
    ERROR
}

data class ZonosEngineState(
    val phase: ZonosEnginePhase = ZonosEnginePhase.UNLOADED,
    val loadFraction: Float = 0f,
    val loadDetailTr: String = "Model henüz belleğe yüklenmedi",
    val runtimeBuild: String = "",
    val activeThreads: Int = 0,
    val crossOriginIsolated: Boolean = false,
    val turkishLaciSupported: Boolean = false,
    val generationStageTr: String = "",
    val generationStepIndex: Int = 1,
    val generationStepTotal: Int = 4,
    val generationFraction: Float = 0f,
    val generationRows: Int = 0,
    val generationAudioSeconds: Float = 0f,
    val generationTargetTextChars: Int = 0,
    val generationElapsedMs: Long = 0L,
    val errorMessageTr: String? = null,
    val recentLogTr: String = ""
)

data class ZonosSynthesisResult(
    val wavFile: File,
    val sampleCount: Int,
    val decodeMs: Double,
    val networkRequestsSinceReady: Int
)

class ZonosWasmEngine(
    context: Context,
    private val modelsDir: File
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val initMutex = Mutex()
    private val synthMutex = Mutex()

    private val _state = MutableStateFlow(ZonosEngineState())
    val state: StateFlow<ZonosEngineState> = _state.asStateFlow()

    private val logLines = ArrayDeque<String>(12)
    private val logLock = Any()

    private var hostContainer: FrameLayout? = null
    private var webView: WebView? = null
    private var bridgeReadyDeferred: CompletableDeferred<Unit>? = null
    private var engineReadyDeferred: CompletableDeferred<Result<Unit>>? = null

    @Volatile
    private var lastProgressAtMs: Long = 0L

    @Volatile
    private var generationStartedAtMs: Long = 0L

    @Volatile
    private var generationTargetTextChars: Int = 0

    private val jobCounter = AtomicLong(1L)
    private val activeClipFiles = ConcurrentHashMap<String, File>()

    private data class ActiveJobContext(
        val jobId: Long,
        val outputFile: File,
        val chunkStream: ByteArrayOutputStream = ByteArrayOutputStream(),
        val deferred: CompletableDeferred<Result<ZonosSynthesisResult>> = CompletableDeferred()
    )

    @Volatile
    private var currentJob: ActiveJobContext? = null

    fun getOrCreateHostContainer(activityContext: Context): FrameLayout {
        val existing = hostContainer
        if (existing != null && existing.context === activityContext) {
            return existing
        }
        val container = FrameLayout(activityContext)
        hostContainer = container
        webView?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            container.addView(
                wv,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            wv.onResume()
            wv.resumeTimers()
        }
        return container
    }

    suspend fun ensureLoaded(threads: Int): Result<Unit> = initMutex.withLock {
        val current = _state.value
        if (current.phase == ZonosEnginePhase.READY || current.phase == ZonosEnginePhase.GENERATING) {
            return Result.success(Unit)
        }

        val speechManifest = File(modelsDir, "speech/manifest.json")
        val codecManifest = File(modelsDir, "codec/manifest.json")
        if (!speechManifest.exists() || !codecManifest.exists()) {
            val msg = "ZONOS3-Mini paketleri (speech ve codec) cihazda bulunamadı. Lütfen Model sekmesinden indirin."
            _state.value = ZonosEngineState(
                phase = ZonosEnginePhase.ERROR,
                errorMessageTr = msg,
                recentLogTr = currentLogsText()
            )
            return Result.failure(IllegalStateException(msg))
        }

        appendLog("Motor başlatılıyor (istek: $threads çekirdek)...")
        lastProgressAtMs = System.currentTimeMillis()
        _state.value = ZonosEngineState(
            phase = ZonosEnginePhase.LOADING,
            loadFraction = 0f,
            loadDetailTr = "ZONOS3-Mini WASM motoru başlatılıyor...",
            recentLogTr = currentLogsText()
        )

        val bridgeReady = ensureWebViewCreated()
        val bridgeCompleted = withTimeoutOrNull(20_000L) {
            runCatching { bridgeReady.await() }
        }
        if (bridgeCompleted == null || bridgeCompleted.isFailure) {
            val errMsg = bridgeCompleted?.exceptionOrNull()?.localizedMessage
                ?: "WebView ZONOS3-Mini betiği 20 saniye içinde yanıt vermedi."
            appendLog("HATA: $errMsg")
            resetWebViewAfterFailure()
            _state.value = ZonosEngineState(
                phase = ZonosEnginePhase.ERROR,
                errorMessageTr = errMsg,
                recentLogTr = currentLogsText()
            )
            return Result.failure(IllegalStateException(errMsg))
        }

        val readySignal = CompletableDeferred<Result<Unit>>()
        engineReadyDeferred = readySignal
        lastProgressAtMs = System.currentTimeMillis()

        withContext(Dispatchers.Main) {
            webView?.onResume()
            webView?.resumeTimers()
            val modelUrl = "https://appassets.androidplatform.net/models/zonos3-web/"
            val js = "window.ZonosBridge && window.ZonosBridge.initEngine(${JSONObject.quote(modelUrl)}, ${threads.coerceIn(1, 6)}, '');"
            webView?.evaluateJavascript(js, null)
        }

        while (!readySignal.isCompleted) {
            val completed = withTimeoutOrNull(3_000L) { readySignal.await() }
            if (completed != null) {
                return completed
            }
            val idleMs = System.currentTimeMillis() - lastProgressAtMs
            if (idleMs > 30_000L) {
                val errMsg = "WASM motor yüklemesi 30 saniyedir ilerleme kaydetmedi (zaman aşımı). Tekrar başlatmayı deneyin."
                appendLog("HATA: $errMsg")
                resetWebViewAfterFailure()
                if (!readySignal.isCompleted) {
                    readySignal.complete(Result.failure(IllegalStateException(errMsg)))
                }
                _state.value = ZonosEngineState(
                    phase = ZonosEnginePhase.ERROR,
                    errorMessageTr = errMsg,
                    recentLogTr = currentLogsText()
                )
                return Result.failure(IllegalStateException(errMsg))
            }
        }
        return readySignal.await()
    }

    suspend fun synthesizeClonedVoice(
        text: String,
        speakerWavFile: File,
        speedFactor: Float,
        useCodebookCloning: Boolean,
        outputWavFile: File
    ): Result<ZonosSynthesisResult> = synthMutex.withLock {
        if (!speakerWavFile.exists() || speakerWavFile.length() <= 44L) {
            return Result.failure(IllegalArgumentException("Referans ses dosyası bulunamadı."))
        }

        val readyRes = ensureLoaded(threads = 4)
        if (readyRes.isFailure) {
            return Result.failure(readyRes.exceptionOrNull() ?: IllegalStateException("Motor hazır değil"))
        }

        val jobId = jobCounter.getAndIncrement()
        val clipToken = "clip_${jobId}_${UUID.randomUUID().toString().take(8)}.wav"
        activeClipFiles[clipToken] = speakerWavFile

        val jobCtx = ActiveJobContext(jobId = jobId, outputFile = outputWavFile)
        currentJob = jobCtx
        generationStartedAtMs = System.currentTimeMillis()
        generationTargetTextChars = text.trim().length

        _state.value = _state.value.copy(
            phase = ZonosEnginePhase.GENERATING,
            generationStageTr = "Referans ses dosyası hazırlanıyor...",
            generationStepIndex = 1,
            generationStepTotal = 4,
            generationFraction = 0.05f,
            generationRows = 0,
            generationAudioSeconds = 0f,
            generationTargetTextChars = generationTargetTextChars,
            generationElapsedMs = 0L,
            errorMessageTr = null
        )

        val requestJson = buildZonosRequestJson(
            text = text,
            speedFactor = speedFactor,
            useCodebookCloning = useCodebookCloning
        )
        val clipUrl = "https://appassets.androidplatform.net/clips/$clipToken"
        val modelUrl = "https://appassets.androidplatform.net/models/zonos3-web/"

        withContext(Dispatchers.Main) {
            webView?.onResume()
            webView?.resumeTimers()
            val js = """
                window.ZonosBridge.synthesize(
                    $jobId,
                    ${JSONObject.quote(requestJson)},
                    ${JSONObject.quote(clipUrl)},
                    ${JSONObject.quote(modelUrl)}
                );
            """.trimIndent()
            webView?.evaluateJavascript(js, null)
        }

        return try {
            jobCtx.deferred.await()
        } finally {
            activeClipFiles.remove(clipToken)
            if (currentJob?.jobId == jobId) {
                currentJob = null
            }
            if (_state.value.phase == ZonosEnginePhase.GENERATING) {
                _state.value = _state.value.copy(
                    phase = ZonosEnginePhase.READY,
                    generationStageTr = "",
                    generationStepIndex = 1,
                    generationFraction = 0f,
                    generationRows = 0,
                    generationAudioSeconds = 0f
                )
            }
        }
    }

    fun stopActiveSynthesis() {
        val job = currentJob ?: return
        mainHandler.post {
            webView?.evaluateJavascript("window.ZonosBridge && window.ZonosBridge.stopJob(${job.jobId});", null)
        }
    }

    fun unloadEngine() {
        mainHandler.post {
            runCatching {
                webView?.evaluateJavascript("window.ZonosBridge && window.ZonosBridge.dispose();", null)
                (webView?.parent as? ViewGroup)?.removeView(webView)
                webView?.destroy()
            }
            webView = null
            bridgeReadyDeferred = null
            engineReadyDeferred?.let {
                if (!it.isCompleted) it.complete(Result.failure(IllegalStateException("Motor bellekten boşaltıldı.")))
            }
            engineReadyDeferred = null
            currentJob?.let { j ->
                if (!j.deferred.isCompleted) {
                    j.deferred.complete(Result.failure(IllegalStateException("Motor durduruldu.")))
                }
            }
            _state.value = ZonosEngineState(
                phase = ZonosEnginePhase.UNLOADED,
                recentLogTr = currentLogsText()
            )
        }
    }

    private fun resetWebViewAfterFailure() {
        mainHandler.post {
            runCatching {
                webView?.evaluateJavascript("window.ZonosBridge && window.ZonosBridge.dispose();", null)
                (webView?.parent as? ViewGroup)?.removeView(webView)
                webView?.destroy()
            }
            webView = null
            bridgeReadyDeferred = null
        }
    }

    private suspend fun ensureWebViewCreated(): CompletableDeferred<Unit> {
        bridgeReadyDeferred?.let { existing ->
            if (webView != null && !existing.isCompleted) return existing
            if (webView != null && existing.isCompleted && !existing.isCancelled) {
                val failed = runCatching { existing.getCompletionExceptionOrNull() }.getOrNull() != null
                if (!failed) return existing
            }
        }
        val deferred = CompletableDeferred<Unit>()
        bridgeReadyDeferred = deferred

        withContext(Dispatchers.Main) {
            webView?.let { existing ->
                runCatching {
                    (existing.parent as? ViewGroup)?.removeView(existing)
                    existing.destroy()
                }
                webView = null
            }
            createHostWebView(deferred)
        }
        return deferred
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createHostWebView(bridgeSignal: CompletableDeferred<Unit>) {
        val ctx = hostContainer?.context ?: appContext
        val view = WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mediaPlaybackRequiresUserGesture = false

            addJavascriptInterface(NativeJsBridge(), "SesimWasmNative")

            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                    if (consoleMessage != null) {
                        val line = "[${consoleMessage.messageLevel()}] ${consoleMessage.message()} (${consoleMessage.lineNumber()})"
                        Log.d("ZonosWasm", line)
                        if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR ||
                            consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.WARNING
                        ) {
                            appendLog(line)
                        }
                    }
                    return true
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val uri = request?.url ?: return null
                    if (uri.host != "appassets.androidplatform.net") return null
                    val path = uri.path ?: return null
                    return serveLocalIntercept(path)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    val uri = request?.url ?: return
                    if (uri.host == "appassets.androidplatform.net") {
                        val desc = error?.description?.toString() ?: "Yükleme hatası"
                        val msg = "WebView kaynak hatası (${uri.path}): $desc"
                        Log.e("ZonosWasm", msg)
                        appendLog(msg)
                        if (request.isForMainFrame || uri.path?.startsWith("/assets/") == true) {
                            if (!bridgeSignal.isCompleted) {
                                bridgeSignal.completeExceptionally(IllegalStateException(msg))
                            }
                        }
                    }
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?
                ) {
                    val uri = request?.url ?: return
                    if (uri.host == "appassets.androidplatform.net" && errorResponse != null) {
                        val msg = "HTTP ${errorResponse.statusCode} (${uri.path})"
                        Log.e("ZonosWasm", msg)
                        appendLog(msg)
                        if (uri.path?.startsWith("/assets/") == true && !bridgeSignal.isCompleted) {
                            bridgeSignal.completeExceptionally(IllegalStateException("Dahili motor dosyası bulunamadı: ${uri.path}"))
                        }
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    val crashed = detail?.didCrash() == true
                    val msg = if (crashed) {
                        "Android bellek sınırı nedeniyle ZONOS3-Mini motoru kapatıldı. Lütfen gereksiz uygulamaları kapatıp tekrar deneyin."
                    } else {
                        "ZONOS3-Mini motor işlemi sistem tarafından sonlandırıldı."
                    }
                    Log.e("ZonosWasm", "RenderProcessGone crashed=$crashed")
                    appendLog("HATA: $msg")
                    mainHandler.post {
                        runCatching {
                            (webView?.parent as? ViewGroup)?.removeView(webView)
                            webView?.destroy()
                        }
                        webView = null
                        bridgeReadyDeferred = null
                        engineReadyDeferred?.let {
                            if (!it.isCompleted) it.complete(Result.failure(IllegalStateException(msg)))
                        }
                        currentJob?.let { j ->
                            if (!j.deferred.isCompleted) j.deferred.complete(Result.failure(IllegalStateException(msg)))
                        }
                        if (!bridgeSignal.isCompleted) {
                            bridgeSignal.completeExceptionally(IllegalStateException(msg))
                        }
                        _state.value = _state.value.copy(
                            phase = ZonosEnginePhase.ERROR,
                            errorMessageTr = msg,
                            recentLogTr = currentLogsText()
                        )
                    }
                    return true
                }
            }

            hostContainer?.let { container ->
                container.removeAllViews()
                container.addView(
                    this,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }
            onResume()
            resumeTimers()
            loadUrl("https://appassets.androidplatform.net/assets/zonos_host.html")
        }
        webView = view
    }

    private fun serveLocalIntercept(path: String): WebResourceResponse? {
        val securityHeaders = mapOf(
            "Cross-Origin-Opener-Policy" to "same-origin",
            "Cross-Origin-Embedder-Policy" to "require-corp",
            "Cross-Origin-Resource-Policy" to "same-origin",
            "Access-Control-Allow-Origin" to "*",
            "Cache-Control" to "no-store"
        )

        return when {
            path.startsWith("/assets/") -> {
                val rel = path.removePrefix("/assets/").trimStart('/')
                if (rel.contains("..")) return notFoundResponse(securityHeaders)
                val assetPath = "zonos3_wasm/$rel"

                val directStream = runCatching {
                    BufferedInputStream(appContext.assets.open(assetPath), 64 * 1024)
                }.getOrNull()
                if (directStream != null) {
                    val (mime, enc) = mimeAndEncodingFor(rel)
                    return WebResourceResponse(mime, enc, 200, "OK", securityHeaders, directStream)
                }

                if (assetPath.endsWith(".wasm", ignoreCase = true)) {
                    val gzStream = runCatching {
                        GZIPInputStream(BufferedInputStream(appContext.assets.open("$assetPath.gz"), 64 * 1024), 64 * 1024)
                    }.getOrNull()
                    if (gzStream != null) {
                        return WebResourceResponse("application/wasm", null, 200, "OK", securityHeaders, gzStream)
                    }
                }

                appendLog("Eksik APK asset: $assetPath")
                Log.e("ZonosWasm", "Missing APK asset: $assetPath")
                notFoundResponse(securityHeaders)
            }

            path.startsWith("/models/zonos3-web/") -> {
                val rel = path.removePrefix("/models/zonos3-web/").trimStart('/')
                if (rel.contains("..")) return notFoundResponse(securityHeaders)
                val file = File(modelsDir, rel)
                val canonicalRoot = modelsDir.canonicalPath
                val canonicalFile = runCatching { file.canonicalPath }.getOrNull()
                    ?: return notFoundResponse(securityHeaders)
                if (!canonicalFile.startsWith(canonicalRoot) || !file.exists() || !file.isFile) {
                    appendLog("Eksik model dosyası: $rel")
                    return notFoundResponse(securityHeaders)
                }
                val (mime, enc) = mimeAndEncodingFor(rel)
                val headers = securityHeaders + ("Content-Length" to file.length().toString())
                WebResourceResponse(mime, enc, 200, "OK", headers, BufferedInputStream(FileInputStream(file), 64 * 1024))
            }

            path.startsWith("/clips/") -> {
                val token = path.removePrefix("/clips/").trimStart('/')
                val clipFile = activeClipFiles[token] ?: return notFoundResponse(securityHeaders)
                if (!clipFile.exists() || !clipFile.isFile) return notFoundResponse(securityHeaders)
                val headers = securityHeaders + ("Content-Length" to clipFile.length().toString())
                WebResourceResponse("audio/wav", null, 200, "OK", headers, BufferedInputStream(FileInputStream(clipFile), 32 * 1024))
            }

            else -> notFoundResponse(securityHeaders)
        }
    }

    private fun notFoundResponse(securityHeaders: Map<String, String>): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            404,
            "Not Found",
            securityHeaders,
            ByteArrayInputStream(ByteArray(0))
        )
    }

    private fun mimeAndEncodingFor(name: String): Pair<String, String?> {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".html") -> "text/html" to "UTF-8"
            lower.endsWith(".js") || lower.endsWith(".mjs") -> "application/javascript" to "UTF-8"
            lower.endsWith(".wasm") -> "application/wasm" to null
            lower.endsWith(".json") -> "application/json" to "UTF-8"
            lower.endsWith(".txt") -> "text/plain" to "UTF-8"
            lower.endsWith(".wav") -> "audio/wav" to null
            else -> "application/octet-stream" to null
        }
    }

    private fun appendLog(line: String) {
        synchronized(logLock) {
            if (logLines.size >= 10) {
                logLines.removeFirst()
            }
            logLines.addLast(line.take(240))
        }
        val text = currentLogsText()
        _state.value = _state.value.copy(recentLogTr = text)
    }

    private fun currentLogsText(): String = synchronized(logLock) {
        logLines.joinToString("\n")
    }

    private fun buildZonosRequestJson(
        text: String,
        speedFactor: Float,
        useCodebookCloning: Boolean
    ): String {
        val speaker = JSONObject().apply {
            put("kind", if (useCodebookCloning) "codes" else "clip")
        }

        val conditionBuckets = JSONObject()
        if (kotlin.math.abs(speedFactor - 1.0f) >= 0.05f) {
            val normalized = ((speedFactor - 0.7f) / 0.7f).coerceIn(0f, 1f)
            val bucket = (4 + (normalized * 22f).roundToInt()).coerceIn(0, 29)
            conditionBuckets.put("speaking_rate", bucket)
        }

        val sampling = JSONObject().apply {
            put("temperature", 0.75)
            put("top_k", 80)
            put("top_p", 0.69)
            put("min_p", 0.0)
            put("repetition_penalty", 2.4)
            put("repetition_window", 96)
            put("repetition_codebooks", 6)
        }

        val req = JSONObject().apply {
            put("text", text.trim())
            put("seed", (System.currentTimeMillis() and 0x7FFFFFFFL))
            put("speaker", speaker)
            put("condition_buckets", conditionBuckets)
            put("sampling", sampling)
            put("speaker_cfg_scale", 1.0)
            put("controls_cfg_scale", 1.0)
            put("controls", JSONObject())
            put("language", "tr")
            put("laci", true)
        }
        return req.toString()
    }

    private inner class NativeJsBridge {
        @JavascriptInterface
        fun onBridgeScriptReady() {
            lastProgressAtMs = System.currentTimeMillis()
            appendLog("Bridge JS hazır.")
            bridgeReadyDeferred?.let { if (!it.isCompleted) it.complete(Unit) }
        }

        @JavascriptInterface
        fun onBridgeScriptError(message: String) {
            val clean = message.ifBlank { "WASM köprü betiği hatası" }
            Log.e("ZonosWasm", "BridgeScriptError: $clean")
            appendLog("HATA: $clean")
            bridgeReadyDeferred?.let {
                if (!it.isCompleted) it.completeExceptionally(IllegalStateException(clean))
            }
            engineReadyDeferred?.let {
                if (!it.isCompleted) it.complete(Result.failure(IllegalStateException(clean)))
            }
            _state.value = _state.value.copy(
                phase = ZonosEnginePhase.ERROR,
                errorMessageTr = clean,
                recentLogTr = currentLogsText()
            )
        }

        @JavascriptInterface
        fun onLoadProgress(fraction: Double, doneBytes: Double, totalBytes: Double) {
            lastProgressAtMs = System.currentTimeMillis()
            val doneMb = doneBytes / (1024.0 * 1024.0)
            val totalMb = totalBytes / (1024.0 * 1024.0)
            val detail = if (totalBytes > 0.0) {
                String.format(java.util.Locale.US, "Cihazdan belleğe yükleniyor: %.0f / %.0f MB", doneMb, totalMb)
            } else {
                "WASM motoru hazırlanıyor..."
            }
            _state.value = _state.value.copy(
                phase = ZonosEnginePhase.LOADING,
                loadFraction = fraction.toFloat().coerceIn(0f, 1f),
                loadDetailTr = detail
            )
        }

        @JavascriptInterface
        fun onEngineReady(infoJson: String) {
            lastProgressAtMs = System.currentTimeMillis()
            val obj = runCatching { JSONObject(infoJson) }.getOrNull()
            val build = obj?.optString("build", "wasm") ?: "wasm"
            val threads = obj?.optInt("threads", 1) ?: 1
            val isolated = obj?.optBoolean("crossOriginIsolated", false) ?: false
            val langsArr = obj?.optJSONArray("languages")
            var hasTr = false
            if (langsArr != null) {
                for (i in 0 until langsArr.length()) {
                    if (langsArr.optString(i) == "tr") {
                        hasTr = true
                        break
                    }
                }
            }
            appendLog("Motor hazır ($build • $threads çekirdek).")
            _state.value = ZonosEngineState(
                phase = ZonosEnginePhase.READY,
                loadFraction = 1f,
                loadDetailTr = "Çevrimdışı Hazır ($build • $threads çekirdek)",
                runtimeBuild = build,
                activeThreads = threads,
                crossOriginIsolated = isolated,
                turkishLaciSupported = hasTr,
                recentLogTr = currentLogsText()
            )
            engineReadyDeferred?.let { if (!it.isCompleted) it.complete(Result.success(Unit)) }
        }

        @JavascriptInterface
        fun onEngineFatal(message: String) {
            appendLog("HATA: $message")
            _state.value = _state.value.copy(
                phase = ZonosEnginePhase.ERROR,
                errorMessageTr = message,
                recentLogTr = currentLogsText()
            )
            engineReadyDeferred?.let {
                if (!it.isCompleted) it.complete(Result.failure(IllegalStateException(message)))
            }
            currentJob?.let {
                if (!it.deferred.isCompleted) it.deferred.complete(Result.failure(IllegalStateException(message)))
            }
        }

        @JavascriptInterface
        fun onGenerationProgress(
            jobId: Long,
            stage: String,
            rows: Int,
            elapsedMs: Double,
            audioSamples: Int
        ) {
            if (currentJob?.jobId != jobId) return
            val audioSec = (audioSamples / 44100f).coerceAtLeast(0f)
            val wallElapsed = (System.currentTimeMillis() - generationStartedAtMs).coerceAtLeast(0L)
            val effectiveElapsed = maxOf(elapsedMs.toLong(), wallElapsed)
            val charCount = generationTargetTextChars.coerceAtLeast(12)
            val baseEstimatedFrames = (charCount * 1.15f).roundToInt().coerceIn(24, 900)
            val dynamicFrameBudget = maxOf(baseEstimatedFrames, (rows * 1.18f).roundToInt())

            val (stepIdx, stageTr, frac) = when {
                stage == "preparing_clip" -> Triple(
                    1,
                    "Referans ses dosyası çözümleniyor...",
                    0.06f
                )
                stage.startsWith("encoder_load_") -> {
                    val pct = stage.removePrefix("encoder_load_").toIntOrNull() ?: 0
                    Triple(1, "Ham kodlayıcı yükleniyor (%$pct)...", 0.07f + (pct / 100f) * 0.05f)
                }
                stage == "encoding_clip" || stage.startsWith("encoding_clip_") -> Triple(
                    1,
                    "Referans ses ZAC-1 kodlarına işleniyor (Adım $rows)...",
                    0.13f
                )
                stage == "embed" -> Triple(
                    1,
                    "Konuşmacı ses kimliği çıkarılıyor...",
                    0.16f
                )
                stage == "prefill" -> Triple(
                    2,
                    "Türkçe metin ve LACI hizalaması hazırlanıyor...",
                    0.24f
                )
                stage == "speak" -> {
                    val speakFrac = 0.26f + 0.66f * (rows.toFloat() / dynamicFrameBudget.toFloat()).coerceIn(0f, 1f)
                    val label = if (audioSec > 0.05f) {
                        String.format(java.util.Locale.US, "Nöral ses kareleri üretiliyor • Adım %d • %.1f sn ses", rows, audioSec)
                    } else {
                        "Nöral ses kareleri üretiliyor • Adım $rows..."
                    }
                    Triple(3, label, speakFrac)
                }
                stage == "finalizing" || stage == "decoding" -> Triple(
                    4,
                    String.format(java.util.Locale.US, "44.1 kHz stüdyo WAV dosyası tamamlanıyor (%.1f sn)...", audioSec),
                    0.96f
                )
                else -> Triple(3, "İşleniyor ($stage)...", _state.value.generationFraction.coerceAtLeast(0.25f))
            }

            _state.value = _state.value.copy(
                phase = ZonosEnginePhase.GENERATING,
                generationStageTr = stageTr,
                generationStepIndex = stepIdx,
                generationStepTotal = 4,
                generationFraction = frac.coerceIn(0.04f, 0.98f),
                generationRows = rows,
                generationAudioSeconds = audioSec,
                generationElapsedMs = effectiveElapsed
            )
        }

        @JavascriptInterface
        fun onWavChunk(jobId: Long, chunkIndex: Int, totalChunks: Int, base64Data: String) {
            val job = currentJob ?: return
            if (job.jobId != jobId) return
            runCatching {
                val decoded = Base64.decode(base64Data, Base64.DEFAULT)
                synchronized(job) {
                    job.chunkStream.write(decoded)
                }
            }.onFailure { err ->
                if (!job.deferred.isCompleted) {
                    job.deferred.complete(Result.failure(err))
                }
            }
        }

        @JavascriptInterface
        fun onWavComplete(
            jobId: Long,
            stopped: Boolean,
            samplesCount: Int,
            decodeMs: Double,
            networkRequests: Int
        ) {
            val job = currentJob ?: return
            if (job.jobId != jobId) return
            if (stopped || samplesCount <= 0) {
                if (!job.deferred.isCompleted) {
                    job.deferred.complete(
                        Result.failure(IllegalStateException("Ses üretimi durduruldu veya boş çıktı üretildi."))
                    )
                }
                return
            }

            runCatching {
                val bytes = synchronized(job) { job.chunkStream.toByteArray() }
                if (bytes.size <= 44) error("Üretilen WAV verisi geçersiz.")
                job.outputFile.parentFile?.mkdirs()
                FileOutputStream(job.outputFile).use { it.write(bytes) }
                ZonosSynthesisResult(
                    wavFile = job.outputFile,
                    sampleCount = samplesCount,
                    decodeMs = decodeMs,
                    networkRequestsSinceReady = networkRequests
                )
            }.fold(
                onSuccess = { res ->
                    if (!job.deferred.isCompleted) job.deferred.complete(Result.success(res))
                },
                onFailure = { err ->
                    if (!job.deferred.isCompleted) job.deferred.complete(Result.failure(err))
                }
            )
        }

        @JavascriptInterface
        fun onGenerationError(jobId: Long, message: String) {
            val job = currentJob ?: return
            if (job.jobId != jobId) return
            appendLog("Üretim Hatası: $message")
            if (!job.deferred.isCompleted) {
                job.deferred.complete(Result.failure(IllegalStateException(message)))
            }
        }
    }
}
