package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.StatFs
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

data class DeviceDiagnostics(
    val deviceModel: String = "${Build.MANUFACTURER} ${Build.MODEL}",
    val androidVersion: String = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
    val primaryAbi: String = Build.SUPPORTED_ABIS.firstOrNull() ?: "Bilinmiyor",
    val isArm64: Boolean = Build.SUPPORTED_ABIS.contains("arm64-v8a"),
    val totalRamGb: Double = 0.0,
    val availableRamGb: Double = 0.0,
    val freeStorageGb: Double = 0.0,
    val hasVulkan: Boolean = false,
    val webViewVersion: String = "Bilinmiyor",
    val wasmSupported: Boolean = false,
    val wasmSimdSupported: Boolean = false,
    val wasmRelaxedSimdSupported: Boolean = false,
    val wasmThreadsSupported: Boolean = false,
    val wasmStatusTr: String = "Henüz test edilmedi"
)

object DeviceCompatibilityChecker {

    suspend fun runFullDiagnostics(context: Context): DeviceDiagnostics {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val statFs = StatFs(context.filesDir.absolutePath)
        val freeBytes = statFs.availableBytes

        val hasVulkan = context.packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)
        val webViewVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { WebView.getCurrentWebViewPackage()?.versionName }.getOrNull() ?: "Bilinmiyor"
        } else {
            "API < 26"
        }

        val probe = probeInAppWebViewWasm(context)

        return DeviceDiagnostics(
            deviceModel = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "Bilinmiyor",
            isArm64 = Build.SUPPORTED_ABIS.contains("arm64-v8a"),
            totalRamGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0),
            availableRamGb = memInfo.availMem / (1024.0 * 1024.0 * 1024.0),
            freeStorageGb = freeBytes / (1024.0 * 1024.0 * 1024.0),
            hasVulkan = hasVulkan,
            webViewVersion = webViewVersion,
            wasmSupported = probe.wasm,
            wasmSimdSupported = probe.simd,
            wasmRelaxedSimdSupported = probe.relaxed,
            wasmThreadsSupported = probe.threads,
            wasmStatusTr = probe.summaryTr
        )
    }

    private data class WasmProbeResult(
        val wasm: Boolean = false,
        val simd: Boolean = false,
        val relaxed: Boolean = false,
        val threads: Boolean = false,
        val summaryTr: String = "Test zaman aşımına uğradı"
    )

    private suspend fun probeInAppWebViewWasm(context: Context): WasmProbeResult {
        val result = withTimeoutOrNull(4000L) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    var webView: WebView? = null
                    try {
                        val html = """
                            <!DOCTYPE html>
                            <html><body><script>
                            (() => {
                              try {
                                const hasWasm = typeof WebAssembly === 'object' && typeof WebAssembly.validate === 'function';
                                const simdBytes = new Uint8Array([0,97,115,109,1,0,0,0,1,5,1,96,0,1,123,3,2,1,0,10,10,1,8,0,65,0,253,15,253,98,11]);
                                const relaxedBytes = new Uint8Array([0,97,115,109,1,0,0,0,1,5,1,96,0,1,123,3,2,1,0,10,19,1,17,0,65,1,253,15,65,2,253,15,65,3,253,15,253,147,2,11]);
                                const hasSimd = hasWasm && WebAssembly.validate(simdBytes);
                                const hasRelaxed = hasWasm && WebAssembly.validate(relaxedBytes);
                                const hasThreads = Boolean(self.crossOriginIsolated) && typeof SharedArrayBuffer !== 'undefined';
                                SesimWasmProbe.onResult(JSON.stringify({
                                  wasm: hasWasm,
                                  simd: hasSimd,
                                  relaxed: hasRelaxed,
                                  threads: hasThreads,
                                  cores: navigator.hardwareConcurrency || 4
                                }));
                              } catch (e) {
                                SesimWasmProbe.onResult(JSON.stringify({ wasm: false, simd: false, relaxed: false, threads: false, error: String(e) }));
                              }
                            })();
                            </script></body></html>
                        """.trimIndent()

                        webView = WebView(context).apply {
                            settings.javaScriptEnabled = true
                            addJavascriptInterface(object {
                                @JavascriptInterface
                                fun onResult(jsonText: String) {
                                    if (!cont.isActive) return
                                    val obj = runCatching { JSONObject(jsonText) }.getOrNull()
                                    val wasm = obj?.optBoolean("wasm") == true
                                    val simd = obj?.optBoolean("simd") == true
                                    val relaxed = obj?.optBoolean("relaxed") == true
                                    val threads = obj?.optBoolean("threads") == true
                                    val cores = obj?.optInt("cores", 4) ?: 4
                                    val summary = when {
                                        threads && relaxed -> "Çok Çekirdekli Relaxed SIMD ($cores çekirdek) Hazır"
                                        threads && simd -> "Çok Çekirdekli SIMD128 ($cores çekirdek) Hazır"
                                        relaxed -> "Tek Çekirdekli Relaxed SIMD Hazır"
                                        simd -> "Tek Çekirdekli SIMD128 Hazır"
                                        wasm -> "Temel WASM Hazır (SIMD yok)"
                                        else -> "WebAssembly desteklenmiyor"
                                    }
                                    cont.resume(WasmProbeResult(wasm, simd, relaxed, threads, summary))
                                    post { destroy() }
                                }
                            }, "SesimWasmProbe")

                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val url = request?.url?.toString().orEmpty()
                                    if (url == "https://appassets.androidplatform.net/probe.html") {
                                        val headers = mapOf(
                                            "Cross-Origin-Opener-Policy" to "same-origin",
                                            "Cross-Origin-Embedder-Policy" to "require-corp",
                                            "Cross-Origin-Resource-Policy" to "same-origin"
                                        )
                                        return WebResourceResponse(
                                            "text/html",
                                            "UTF-8",
                                            200,
                                            "OK",
                                            headers,
                                            ByteArrayInputStream(html.toByteArray(Charsets.UTF_8))
                                        )
                                    }
                                    return null
                                }
                            }
                            loadUrl("https://appassets.androidplatform.net/probe.html")
                        }
                        cont.invokeOnCancellation {
                            runCatching { webView?.destroy() }
                        }
                    } catch (e: Throwable) {
                        if (cont.isActive) {
                            cont.resume(
                                WasmProbeResult(
                                    summaryTr = "WebView WASM testi başlatılamadı: ${e.localizedMessage ?: ""}"
                                )
                            )
                        }
                    }
                }
            }
        }
        return result ?: WasmProbeResult(summaryTr = "WebView WASM yanıt vermedi")
    }
}
