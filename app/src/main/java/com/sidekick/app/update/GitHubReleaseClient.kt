package com.sidekick.app.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name")
    val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url")
    val htmlUrl: String = "",
    val assets: List<GitHubAssetDto> = emptyList()
)

@Serializable
data class GitHubAssetDto(
    val name: String = "",
    val size: Long = 0L,
    @SerialName("browser_download_url")
    val browserDownloadUrl: String = ""
)

data class ReleaseInfo(
    val tagName: String,
    val releaseNotes: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val sha256DownloadUrl: String?,
    val htmlUrl: String
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateCheckResult()
    data object UpToDate : UpdateCheckResult()
    data object Failed : UpdateCheckResult()
}

sealed class DownloadResult {
    data class Success(val apkFile: File) : DownloadResult()
    data object ChecksumMismatch : DownloadResult()
    data object Cancelled : DownloadResult()
    data class Failed(val message: String) : DownloadResult()
}

/**
 * Unauthenticated GitHub Releases update client (no GitHub token ever stored in the app).
 * Enforces HTTPS-only downloads, follows GitHub redirects, and optionally verifies `.sha256`.
 */
class GitHubReleaseClient(
    private val httpClient: OkHttpClient = defaultHttpClient()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    suspend fun checkLatestRelease(
        repoSlug: String,
        installedVersionName: String
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanedRepo = normalizeRepoSlug(repoSlug) ?: return@withContext UpdateCheckResult.Failed
        val apiUrl = "https://api.github.com/repos/$cleanedRepo/releases/latest"

        val request = Request.Builder()
            .url(apiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Sidekick-Android")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext UpdateCheckResult.Failed
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return@withContext UpdateCheckResult.Failed

                val dto = json.decodeFromString<GitHubReleaseDto>(body)
                if (dto.tagName.isBlank()) return@withContext UpdateCheckResult.Failed

                if (!SemanticVersion.isNewer(dto.tagName, installedVersionName)) {
                    return@withContext UpdateCheckResult.UpToDate
                }

                val apkAsset = dto.assets.firstOrNull {
                    it.name.endsWith(".apk", ignoreCase = true) &&
                        it.browserDownloadUrl.startsWith("https://", ignoreCase = true)
                } ?: return@withContext UpdateCheckResult.Failed

                val shaAsset = dto.assets.firstOrNull {
                    it.name.endsWith(".sha256", ignoreCase = true) &&
                        it.browserDownloadUrl.startsWith("https://", ignoreCase = true)
                }

                val notes = dto.body.trim().ifEmpty { "Bug fixes and improvements." }
                UpdateCheckResult.UpdateAvailable(
                    ReleaseInfo(
                        tagName = dto.tagName.trim(),
                        releaseNotes = notes,
                        apkName = apkAsset.name,
                        apkDownloadUrl = apkAsset.browserDownloadUrl,
                        apkSizeBytes = apkAsset.size,
                        sha256DownloadUrl = shaAsset?.browserDownloadUrl,
                        htmlUrl = dto.htmlUrl.ifBlank { "https://github.com/$cleanedRepo/releases" }
                    )
                )
            }
        } catch (_: Exception) {
            UpdateCheckResult.Failed
        }
    }

    /**
     * Downloads the release APK over HTTPS into [targetDir] (the app's private cache directory),
     * reporting percentage progress (0..100). If [release.sha256DownloadUrl] is present,
     * verifies the SHA-256 digest and deletes the APK on mismatch.
     */
    suspend fun downloadAndVerify(
        release: ReleaseInfo,
        targetDir: File,
        onProgress: (percent: Int) -> Unit,
        onVerifyingChecksum: () -> Unit = {}
    ): DownloadResult = withContext(Dispatchers.IO) {
        if (!release.apkDownloadUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext DownloadResult.Failed("Update URL must use HTTPS.")
        }

        if (!targetDir.exists()) {
            targetDir.mkdirs()
        }
        val safeName = release.apkName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val destFile = File(targetDir, safeName.ifBlank { "sidekick-update.apk" })
        if (destFile.exists()) {
            destFile.delete()
        }

        val request = Request.Builder()
            .url(release.apkDownloadUrl)
            .header("User-Agent", "Sidekick-Android")
            .get()
            .build()

        val call = httpClient.newCall(request)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext DownloadResult.Failed("Download failed (HTTP ${response.code}).")
                }
                // Ensure any redirect destination is still HTTPS
                if (!response.request.url.isHttps) {
                    return@withContext DownloadResult.Failed("Blocked non-HTTPS redirect.")
                }

                val body = response.body ?: return@withContext DownloadResult.Failed("Empty download.")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes

                var downloaded = 0L
                var lastReportedPercent = -1

                body.byteStream().use { input ->
                    FileOutputStream(destFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            if (totalBytes > 0L) {
                                val percent = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (percent != lastReportedPercent) {
                                    lastReportedPercent = percent
                                    onProgress(percent)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            onProgress(100)

            // Verify optional .sha256 file if provided in the release
            val shaUrl = release.sha256DownloadUrl
            if (!shaUrl.isNullOrBlank()) {
                onVerifyingChecksum()
                val shaContent = fetchTextHttps(shaUrl)
                if (shaContent == null || !Sha256Verifier.verify(destFile, shaContent)) {
                    destFile.delete()
                    return@withContext DownloadResult.ChecksumMismatch
                }
            }

            DownloadResult.Success(destFile)
        } catch (_: kotlinx.coroutines.CancellationException) {
            call.cancel()
            destFile.delete()
            DownloadResult.Cancelled
        } catch (e: Exception) {
            destFile.delete()
            DownloadResult.Failed(e.message ?: "Download failed.")
        }
    }

    private fun fetchTextHttps(url: String): String? {
        if (!url.startsWith("https://", ignoreCase = true)) return null
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Sidekick-Android")
            .get()
            .build()
        return try {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful || !resp.request.url.isHttps) null
                else resp.body?.string()
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        fun normalizeRepoSlug(raw: String): String? {
            val cleaned = raw.trim()
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removeSuffix(".git")
                .trim('/')
            val parts = cleaned.split('/')
            if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) return null
            return "${parts[0]}/${parts[1]}"
        }

        fun repoWebUrl(repoSlug: String): String {
            val cleaned = normalizeRepoSlug(repoSlug) ?: com.sidekick.app.BuildConfig.GITHUB_REPO
            return "https://github.com/$cleaned"
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
