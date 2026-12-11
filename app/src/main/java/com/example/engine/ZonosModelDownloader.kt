package com.example.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

enum class ArtifactDownloadStatus {
    NOT_DOWNLOADED,
    DOWNLOADING,
    PAUSED,
    READY,
    ERROR
}

data class BundlePartSpec(
    val relativeFile: String,
    val bytes: Long,
    val blake3: String
)

data class ModelArtifactState(
    val id: String,
    val displayName: String,
    val descriptionTr: String,
    val bundleDirName: String,
    val manifestUrl: String,
    val isRequired: Boolean,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val completedParts: Int = 0,
    val totalParts: Int = 0,
    val speedBytesPerSec: Long = 0L,
    val status: ArtifactDownloadStatus = ArtifactDownloadStatus.NOT_DOWNLOADED,
    val errorMessage: String? = null
) {
    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

class ZonosModelDownloader(
    private val modelsDir: File
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val baseRepoUrl = "https://huggingface.co/fusorlabs/zonos3-mini-web/resolve/main"

    private val defaultSpecs = listOf(
        ModelArtifactState(
            id = "speech",
            displayName = "ZONOS3-Mini Dil ve Konuşmacı Paketi (Zorunlu)",
            descriptionTr = "Türkçe LACI destekli ana dil omurgası, ses klonlama kodlayıcısı ve sözlük (~997 MB, 29 parça)",
            bundleDirName = "speech",
            manifestUrl = "$baseRepoUrl/speech/manifest.json",
            isRequired = true,
            totalBytes = 1_046_500_000L,
            totalParts = 29
        ),
        ModelArtifactState(
            id = "codec",
            displayName = "ZAC-1 44.1 kHz Ses Dekoderi (Zorunlu)",
            descriptionTr = "Üretilen nöral kodları stüdyo kalitesinde 44.1 kHz sese dönüştüren dekoder (~156 MB, 5 parça)",
            bundleDirName = "codec",
            manifestUrl = "$baseRepoUrl/codec/manifest.json",
            isRequired = true,
            totalBytes = 163_050_000L,
            totalParts = 5
        ),
        ModelArtifactState(
            id = "encoder",
            displayName = "Ham Referans Kodlayıcı (İsteğe Bağlı)",
            descriptionTr = "Referans sesi ZAC-1 kod dizisine çevirerek klonlama doğruluğunu artırır (~1.50 GB, 34 parça)",
            bundleDirName = "encoder",
            manifestUrl = "$baseRepoUrl/encoder/manifest.json",
            isRequired = false,
            totalBytes = 1_575_000_000L,
            totalParts = 34
        )
    )

    private val _artifacts = MutableStateFlow(syncAllWithDisk(defaultSpecs))
    val artifacts: StateFlow<List<ModelArtifactState>> = _artifacts.asStateFlow()

    private val activeJobs = mutableMapOf<String, Job>()

    fun areRequiredBundlesReady(): Boolean {
        return _artifacts.value.filter { it.isRequired }.all { it.status == ArtifactDownloadStatus.READY }
    }

    fun isEncoderBundleReady(): Boolean {
        return _artifacts.value.firstOrNull { it.id == "encoder" }?.status == ArtifactDownloadStatus.READY
    }

    fun refreshLocalState() {
        _artifacts.value = syncAllWithDisk(_artifacts.value)
    }

    suspend fun fetchRemoteCatalogSizes() {
        val updated = _artifacts.value.toMutableList()
        for (idx in updated.indices) {
            val item = updated[idx]
            val bundleDir = File(modelsDir, item.bundleDirName)
            val localManifest = File(bundleDir, "manifest.json")
            val manifestText = if (localManifest.exists() && localManifest.length() > 10L) {
                runCatching { localManifest.readText() }.getOrNull()
            } else {
                runCatching { fetchText(item.manifestUrl) }.getOrNull()?.also { txt ->
                    bundleDir.mkdirs()
                    File(bundleDir, "manifest.json").writeText(txt)
                }
            }
            if (!manifestText.isNullOrBlank()) {
                val parsed = runCatching { parseManifestParts(manifestText) }.getOrNull()
                if (parsed != null && parsed.isNotEmpty()) {
                    val total = parsed.sumOf { it.bytes }
                    updated[idx] = item.copy(totalBytes = total, totalParts = parsed.size)
                }
            }
        }
        _artifacts.value = syncAllWithDisk(updated)
    }

    fun startOrResumeDownload(scope: CoroutineScope, artifactId: String) {
        if (activeJobs[artifactId]?.isActive == true) return
        val target = _artifacts.value.firstOrNull { it.id == artifactId } ?: return

        val job = scope.launch(Dispatchers.IO) {
            val bundleDir = File(modelsDir, target.bundleDirName).apply { mkdirs() }
            val manifestFile = File(bundleDir, "manifest.json")

            updateItem(artifactId) {
                it.copy(status = ArtifactDownloadStatus.DOWNLOADING, errorMessage = null)
            }

            try {
                val manifestText = if (manifestFile.exists() && manifestFile.length() > 10L) {
                    manifestFile.readText()
                } else {
                    val downloaded = fetchText(target.manifestUrl)
                    manifestFile.writeText(downloaded)
                    downloaded
                }

                val parts = parseManifestParts(manifestText)
                if (parts.isEmpty()) error("Manifest içinde parça bulunamadı.")

                val totalBytes = parts.sumOf { it.bytes }
                val completedInitial = parts.count { p ->
                    val f = File(bundleDir, p.relativeFile)
                    f.exists() && f.length() == p.bytes
                }
                val bytesInitial = parts.sumOf { p ->
                    val f = File(bundleDir, p.relativeFile)
                    val pf = File(bundleDir, "${p.relativeFile}.part")
                    when {
                        f.exists() && f.length() == p.bytes -> p.bytes
                        pf.exists() -> pf.length().coerceAtMost(p.bytes)
                        else -> 0L
                    }
                }

                updateItem(artifactId) {
                    it.copy(
                        downloadedBytes = bytesInitial,
                        totalBytes = totalBytes,
                        completedParts = completedInitial,
                        totalParts = parts.size,
                        status = ArtifactDownloadStatus.DOWNLOADING
                    )
                }

                var completedCount = 0
                var finishedBytes = 0L

                for (part in parts) {
                    if (!isActive) break
                    val destFile = File(bundleDir, part.relativeFile).also { it.parentFile?.mkdirs() }
                    val partFile = File(bundleDir, "${part.relativeFile}.part").also { it.parentFile?.mkdirs() }

                    if (destFile.exists() && destFile.length() == part.bytes) {
                        completedCount++
                        finishedBytes += part.bytes
                        continue
                    }
                    if (destFile.exists() && destFile.length() != part.bytes) {
                        destFile.delete()
                    }

                    val url = "$baseRepoUrl/${target.bundleDirName}/${part.relativeFile}"
                    var existing = if (partFile.exists()) partFile.length() else 0L
                    if (existing > part.bytes) {
                        partFile.delete()
                        existing = 0L
                    }

                    if (existing < part.bytes) {
                        val reqBuilder = Request.Builder().url(url)
                        if (existing > 0L) {
                            reqBuilder.addHeader("Range", "bytes=$existing-")
                        }
                        client.newCall(reqBuilder.build()).execute().use { resp ->
                            if (!resp.isSuccessful && resp.code != 206) {
                                error("HuggingFace HTTP ${resp.code} (${part.relativeFile})")
                            }
                            val append = resp.code == 206
                            if (!append) existing = 0L
                            val bodyStream = resp.body?.byteStream() ?: error("Boş veri akışı")

                            FileOutputStream(partFile, append).use { fos ->
                                val buf = ByteArray(64 * 1024)
                                var currentPartBytes = existing
                                var lastReport = System.currentTimeMillis()
                                var sinceLast = 0L

                                while (isActive) {
                                    val read = bodyStream.read(buf)
                                    if (read == -1) break
                                    fos.write(buf, 0, read)
                                    currentPartBytes += read
                                    sinceLast += read

                                    val now = System.currentTimeMillis()
                                    if (now - lastReport >= 250L) {
                                        val elapsedSec = ((now - lastReport) / 1000.0).coerceAtLeast(0.1)
                                        val speed = (sinceLast / elapsedSec).toLong()
                                        val totalProgressBytes = finishedBytes + currentPartBytes
                                        updateItem(artifactId) {
                                            it.copy(
                                                downloadedBytes = totalProgressBytes.coerceAtMost(totalBytes),
                                                totalBytes = totalBytes,
                                                completedParts = completedCount,
                                                totalParts = parts.size,
                                                speedBytesPerSec = speed,
                                                status = ArtifactDownloadStatus.DOWNLOADING
                                            )
                                        }
                                        lastReport = now
                                        sinceLast = 0L
                                    }
                                }
                            }
                        }
                    }

                    if (!isActive) break
                    if (partFile.length() != part.bytes) {
                        error("Eksik parça boyutu: ${part.relativeFile} (${partFile.length()} / ${part.bytes})")
                    }
                    if (!partFile.renameTo(destFile)) {
                        error("Dosya taşınamadı: ${part.relativeFile}")
                    }
                    completedCount++
                    finishedBytes += part.bytes
                    updateItem(artifactId) {
                        it.copy(
                            downloadedBytes = finishedBytes,
                            totalBytes = totalBytes,
                            completedParts = completedCount,
                            totalParts = parts.size
                        )
                    }
                }

                if (isActive && completedCount == parts.size) {
                    updateItem(artifactId) {
                        it.copy(
                            downloadedBytes = totalBytes,
                            totalBytes = totalBytes,
                            completedParts = parts.size,
                            totalParts = parts.size,
                            speedBytesPerSec = 0L,
                            status = ArtifactDownloadStatus.READY,
                            errorMessage = null
                        )
                    }
                }
            } catch (_: CancellationException) {
                val synced = syncBundleWithDisk(_artifacts.value.first { it.id == artifactId })
                updateItem(artifactId) {
                    synced.copy(status = ArtifactDownloadStatus.PAUSED, speedBytesPerSec = 0L)
                }
            } catch (e: Exception) {
                val synced = syncBundleWithDisk(_artifacts.value.first { it.id == artifactId })
                updateItem(artifactId) {
                    synced.copy(
                        status = ArtifactDownloadStatus.ERROR,
                        speedBytesPerSec = 0L,
                        errorMessage = e.localizedMessage ?: "İndirme hatası"
                    )
                }
            }
        }

        activeJobs[artifactId] = job
    }

    fun pauseDownload(artifactId: String) {
        activeJobs.remove(artifactId)?.cancel()
    }

    fun deleteArtifact(artifactId: String) {
        activeJobs.remove(artifactId)?.cancel()
        val item = _artifacts.value.firstOrNull { it.id == artifactId } ?: return
        runCatching {
            File(modelsDir, item.bundleDirName).deleteRecursively()
        }
        updateItem(artifactId) {
            it.copy(
                downloadedBytes = 0L,
                completedParts = 0,
                speedBytesPerSec = 0L,
                status = ArtifactDownloadStatus.NOT_DOWNLOADED,
                errorMessage = null
            )
        }
    }

    private fun fetchText(url: String): String {
        val req = Request.Builder().url(url).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            return resp.body?.string() ?: error("Boş yanıt")
        }
    }

    private fun parseManifestParts(manifestJson: String): List<BundlePartSpec> {
        val root = JSONObject(manifestJson)
        val arr = root.optJSONArray("parts") ?: return emptyList()
        val list = ArrayList<BundlePartSpec>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val file = obj.optString("file")
            val bytes = obj.optLong("bytes", 0L)
            val blake3 = obj.optString("blake3")
            if (file.isNotBlank() && bytes > 0L) {
                list.add(BundlePartSpec(file, bytes, blake3))
            }
        }
        return list
    }

    private fun syncAllWithDisk(list: List<ModelArtifactState>): List<ModelArtifactState> {
        return list.map { item ->
            if (item.status == ArtifactDownloadStatus.DOWNLOADING) item else syncBundleWithDisk(item)
        }
    }

    private fun syncBundleWithDisk(item: ModelArtifactState): ModelArtifactState {
        val bundleDir = File(modelsDir, item.bundleDirName)
        val manifestFile = File(bundleDir, "manifest.json")
        if (!manifestFile.exists() || manifestFile.length() <= 10L) {
            return item.copy(
                downloadedBytes = 0L,
                completedParts = 0,
                speedBytesPerSec = 0L,
                status = ArtifactDownloadStatus.NOT_DOWNLOADED
            )
        }

        val parts = runCatching { parseManifestParts(manifestFile.readText()) }.getOrDefault(emptyList())
        if (parts.isEmpty()) {
            return item.copy(
                downloadedBytes = 0L,
                completedParts = 0,
                status = ArtifactDownloadStatus.NOT_DOWNLOADED
            )
        }

        val totalBytes = parts.sumOf { it.bytes }
        var completed = 0
        var existingBytes = 0L
        var hasAnyPart = false

        for (p in parts) {
            val f = File(bundleDir, p.relativeFile)
            val pf = File(bundleDir, "${p.relativeFile}.part")
            when {
                f.exists() && f.length() == p.bytes -> {
                    completed++
                    existingBytes += p.bytes
                    hasAnyPart = true
                }
                pf.exists() && pf.length() > 0L -> {
                    existingBytes += pf.length().coerceAtMost(p.bytes)
                    hasAnyPart = true
                }
            }
        }

        val status = when {
            completed == parts.size -> ArtifactDownloadStatus.READY
            hasAnyPart -> ArtifactDownloadStatus.PAUSED
            else -> ArtifactDownloadStatus.NOT_DOWNLOADED
        }

        return item.copy(
            downloadedBytes = existingBytes,
            totalBytes = totalBytes,
            completedParts = completed,
            totalParts = parts.size,
            speedBytesPerSec = 0L,
            status = status
        )
    }

    private fun updateItem(id: String, transform: (ModelArtifactState) -> ModelArtifactState) {
        _artifacts.value = _artifacts.value.map { if (it.id == id) transform(it) else it }
    }
}
