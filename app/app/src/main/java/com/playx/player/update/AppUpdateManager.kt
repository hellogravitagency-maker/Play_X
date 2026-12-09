package com.playx.player.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException
import androidx.compose.runtime.Immutable

@Immutable
data class UpdateInfo(
    val versionCode: Long = 0L,
    val versionName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val apkSize: Long = 0L,
    val publishedAt: String = "",
    val isMandatory: Boolean = false,
    val sha256: String = ""
)

@Immutable
sealed class UpdateDownloadResult {
    @Immutable
    data class Success(val file: File) : UpdateDownloadResult()
    @Immutable
    data class Failure(val message: String, val allowBrowserFallback: Boolean = true) : UpdateDownloadResult()
}

internal enum class ApkVerificationResult {
    VALID,
    INVALID_ARCHIVE,
    PACKAGE_MISMATCH,
    DOWNGRADE_REJECTED,
    SIGNATURE_MISMATCH
}

private class HttpStatusException(val statusCode: Int, message: String) : IOException(message)

object AppUpdateManager {

    private const val TAG = "PlayXUpdateManager"
    private const val PREFS_NAME = "playx_ota_updates"
    private const val KEY_LAST_CHECK = "last_check_timestamp"
    private const val KEY_DISMISSED_CODE = "dismissed_version_code"
    private const val KEY_DISMISSED_NAME = "dismissed_version_name"
    private const val KEY_CACHED_VERSION_CODE = "cached_update_code"
    private const val KEY_CACHED_VERSION_NAME = "cached_update_name"
    private const val KEY_CACHED_TITLE = "cached_update_title"
    private const val KEY_CACHED_NOTES = "cached_update_notes"
    private const val KEY_CACHED_URL = "cached_update_url"
    private const val KEY_CACHED_SIZE = "cached_update_size"
    private const val KEY_CACHED_SHA = "cached_update_sha"
    private const val KEY_CACHED_PUBLISHED = "cached_update_published"
    private const val KEY_CACHED_MANDATORY = "cached_update_mandatory"
    private const val CHECK_INTERVAL_MS = 60 * 60 * 1000L
    private const val MIN_VALID_APK_BYTES = 1_000_000L

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    var githubOwner: String = "hellogravitagency-maker"
    var githubRepo: String = "Play_X"

    /**
     * The entry URL must be a release asset of OUR repo. Host-only checks would
     * accept any github.com/raw.githubusercontent.com path from any account.
     * Redirect hops are still checked by host in [downloadApkDetailed].
     */
    fun isOwnReleaseAsset(url: String?): Boolean {
        val prefix = "https://github.com/$githubOwner/$githubRepo/releases/download/"
        return url != null && url.trim().startsWith(prefix, ignoreCase = true) &&
            !url.contains("/../") && NetworkSecurity.isTrustedUpdateUrl(url)
    }

    fun getInstalledVersionName(context: Context): String {
        return try {
            val pInfo = getPackageInfo(context)
            pInfo.versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    fun getInstalledVersionCode(context: Context): Long {
        return try {
            PackageInfoCompat.getLongVersionCode(getPackageInfo(context))
        } catch (_: Exception) {
            1L
        }
    }

    fun getBundledCurrentRelease(context: Context): UpdateInfo {
        val installedCode = getInstalledVersionCode(context)
        val installedName = getInstalledVersionName(context)
        return UpdateInfo(
            versionCode = installedCode,
            versionName = installedName,
            releaseTitle = "GX Player v$installedName",
            releaseNotes = "• Live GX Jam playback card & interactive scrubber inside Watch Together sheets\n" +
                "• Instant first-pong clock sync, Force Resync, and smoother hard-seek cooldowns\n" +
                "• Mid-Jam subtitle sharing, playlist/URL video switching, and host kick/pause-on-buffer controls\n" +
                "• Hourly mobile OTA popup checks with SHA-256 and signing verification",
            downloadUrl = "https://github.com/$githubOwner/$githubRepo/releases/tag/v$installedName"
        )
    }

    @Suppress("DEPRECATION")
    private fun getPackageInfo(context: Context) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(0L)
        )
    } else {
        context.packageManager.getPackageInfo(context.packageName, 0)
    }

    suspend fun checkForUpdates(currentVersion: String): Result<UpdateInfo?> =
        checkForUpdates(context = null, currentVersion = currentVersion, forceCheck = false)

    suspend fun checkForUpdates(
        context: Context? = null,
        currentVersion: String = "1.0.0",
        forceCheck: Boolean = false
    ): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        val cleanCurrent = currentVersion.removePrefix("v").removePrefix("V").trim()
        val currentCode = context?.let { getInstalledVersionCode(it) } ?: -1L
        val timestamp = System.currentTimeMillis()
        var hadManifestResponse = false
        var lastError: Exception? = null

        // Strategy 1: Direct raw version.json from GitHub (bypasses jsDelivr's long edge cache).
        try {
            currentCoroutineContext().ensureActive()
            val rawUrl = "https://raw.githubusercontent.com/$githubOwner/$githubRepo/main/version.json?t=$timestamp"
            val rawOutcome = fetchVersionFromJson(rawUrl, cleanCurrent, currentCode)
            if (rawOutcome != null) {
                hadManifestResponse = true
                if (rawOutcome.update != null) {
                    Log.d(TAG, "Checked via raw GitHub: update=${rawOutcome.update.versionName}")
                    context?.let { onCheckSucceeded(it, rawOutcome.update) }
                    return@withContext Result.success(rawOutcome.update)
                }
                if (!forceCheck) {
                    Log.d(TAG, "Checked via raw GitHub: up-to-date")
                    context?.let { onCheckSucceeded(it, null) }
                    return@withContext Result.success(null)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e
            Log.d(TAG, "Raw version.json check failed: ${e.message}")
        }

        // Strategy 2: Global Edge CDN (jsDelivr) fallback when raw GitHub is unreachable.
        var cdnReturnedNull = false
        if (!hadManifestResponse) {
            try {
                currentCoroutineContext().ensureActive()
                val cdnUrl = "https://cdn.jsdelivr.net/gh/$githubOwner/$githubRepo@main/version.json?t=$timestamp"
                val cdnOutcome = fetchVersionFromJson(cdnUrl, cleanCurrent, currentCode)
                if (cdnOutcome != null) {
                    hadManifestResponse = true
                    if (cdnOutcome.update != null) {
                        Log.d(TAG, "Checked via jsDelivr CDN: update=${cdnOutcome.update.versionName}")
                        context?.let { onCheckSucceeded(it, cdnOutcome.update) }
                        return@withContext Result.success(cdnOutcome.update)
                    }
                    // Do not short-circuit on a CDN "no update" because @main edge caches can lag behind releases.
                    cdnReturnedNull = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                Log.d(TAG, "jsDelivr CDN check failed: ${e.message}")
            }
        }

        // Strategy 3: Authoritative GitHub Releases API (always consulted on manual forceCheck or stale CDN uncertainty).
        var connection: HttpURLConnection? = null
        try {
            currentCoroutineContext().ensureActive()
            val apiUrl = "https://api.github.com/repos/$githubOwner/$githubRepo/releases/latest"
            connection = openTrustedUpdateConnection(
                startUrl = apiUrl,
                connectTimeoutMs = 8000,
                readTimeoutMs = 10000,
                headers = mapOf(
                    "Accept" to "application/vnd.github.v3+json",
                    "User-Agent" to "GXPlayer-Android-Updater",
                    "Cache-Control" to "no-cache"
                ),
                allowCdnRedirects = false,
                useCaches = false
            )

            val responseCode = connection.responseCode
            if (responseCode == HttpURLConnection.HTTP_NOT_FOUND) {
                Log.d(TAG, "No GitHub releases found yet for $githubOwner/$githubRepo")
                context?.let { onCheckSucceeded(it, null) }
                return@withContext Result.success(null)
            }
            if (responseCode != HttpURLConnection.HTTP_OK) {
                if (hadManifestResponse && !cdnReturnedNull) {
                    context?.let { onCheckSucceeded(it, null) }
                    return@withContext Result.success(null)
                }
                if (hadManifestResponse && responseCode == HttpURLConnection.HTTP_FORBIDDEN) {
                    context?.let { recordUpdateCheck(it) }
                    return@withContext Result.success(null)
                }
                return@withContext Result.failure(
                    HttpStatusException(responseCode, "GitHub API error: HTTP $responseCode")
                )
            }

            val responseBody = connection.inputStream.use { NetworkSecurity.readBoundedText(it) }
            val releaseUpdate = parseGitHubReleaseJson(responseBody, cleanCurrent, currentCode)
            context?.let { onCheckSucceeded(it, releaseUpdate) }
            Result.success(releaseUpdate)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (hadManifestResponse) {
                Log.d(TAG, "Releases fallback failed after clean manifest check: ${e.message}")
                context?.let { recordUpdateCheck(it) }
                return@withContext Result.success(null)
            }
            val finalErr = lastError ?: e
            Log.e(TAG, "Update check failed: ${finalErr.message}", finalErr)
            Result.failure(finalErr)
        } finally {
            connection?.disconnect()
        }
    }

    private fun onCheckSucceeded(context: Context, update: UpdateInfo?) {
        recordUpdateCheck(context)
        if (update != null) {
            saveCachedAvailableUpdate(context, update)
        } else {
            clearCachedAvailableUpdate(context)
        }
    }

    internal data class JsonCheckOutcome(val update: UpdateInfo?)

    private fun JsonObject.safeString(key: String, fallback: String = ""): String {
        val element = this[key] ?: return fallback
        if (element is JsonNull) return fallback
        val value = runCatching { element.jsonPrimitive.contentOrNull }.getOrNull()?.trim().orEmpty()
        return if (value.isEmpty() || value.equals("null", ignoreCase = true)) fallback else value
    }

    private fun JsonObject.safeLong(key: String, fallback: Long = 0L): Long {
        val element = this[key] ?: return fallback
        if (element is JsonNull) return fallback
        return runCatching { element.jsonPrimitive.longOrNull }.getOrNull() ?: fallback
    }

    private fun JsonObject.safeBoolean(key: String, fallback: Boolean = false): Boolean {
        val element = this[key] ?: return fallback
        if (element is JsonNull) return fallback
        return runCatching { element.jsonPrimitive.booleanOrNull }.getOrNull() ?: fallback
    }

    private fun openTrustedUpdateConnection(
        startUrl: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        headers: Map<String, String>,
        allowCdnRedirects: Boolean,
        useCaches: Boolean = true
    ): HttpURLConnection {
        var currentUrl = startUrl
        var redirectCount = 0
        val maxRedirects = 6
        while (redirectCount < maxRedirects) {
            if (!NetworkSecurity.isTrustedUpdateUrl(currentUrl, allowCdnRedirects = allowCdnRedirects)) {
                throw SecurityException("Blocked untrusted host or non-HTTPS scheme")
            }
            val url = URL(currentUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                this.useCaches = useCaches
                defaultUseCaches = useCaches
                requestMethod = "GET"
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                val status = conn.responseCode
                if (status == HttpURLConnection.HTTP_MOVED_TEMP ||
                    status == HttpURLConnection.HTTP_MOVED_PERM ||
                    status == HttpURLConnection.HTTP_SEE_OTHER ||
                    status == 307 || status == 308
                ) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (!location.isNullOrBlank()) {
                        val nextUrl = if (location.startsWith("http", ignoreCase = true)) {
                            location
                        } else {
                            URL(url, location).toString()
                        }
                        if (!NetworkSecurity.isTrustedUpdateUrl(nextUrl, allowCdnRedirects = allowCdnRedirects)) {
                            throw SecurityException("Blocked redirect to untrusted update host")
                        }
                        currentUrl = nextUrl
                        redirectCount++
                        continue
                    }
                }
                return conn
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
        }
        throw IOException("Too many redirects")
    }

    private fun fetchVersionFromJson(
        rawUrl: String,
        currentVersion: String,
        currentCode: Long = -1L
    ): JsonCheckOutcome? {
        val connection = openTrustedUpdateConnection(
            startUrl = rawUrl,
            connectTimeoutMs = 7000,
            readTimeoutMs = 7000,
            headers = mapOf(
                "User-Agent" to "GXPlayer-Android-Updater",
                "Cache-Control" to "no-cache, no-store, must-revalidate",
                "Pragma" to "no-cache"
            ),
            allowCdnRedirects = false,
            useCaches = false
        )

        try {
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                throw HttpStatusException(status, "Manifest request returned HTTP $status")
            }
            val response = connection.inputStream.use { NetworkSecurity.readBoundedText(it) }
            return parseVersionJson(response, currentVersion, currentCode)
        } finally {
            connection.disconnect()
        }
    }

    internal fun defaultSupportedAbis(): List<String> =
        runCatching { Build.SUPPORTED_ABIS?.toList().orEmpty() }.getOrDefault(emptyList())

    internal fun parseVersionJson(
        response: String,
        currentVersion: String,
        currentCode: Long = -1L,
        supportedAbis: List<String> = defaultSupportedAbis()
    ): JsonCheckOutcome {
        val json = jsonParser.parseToJsonElement(response).jsonObject

        val remoteVersion = json.safeString("versionName").removePrefix("v").removePrefix("V").trim()
        val remoteCode = json.safeLong("versionCode", 0L)
        val title = json.safeString("releaseTitle", "GX Player v$remoteVersion Update")
        val notes = json.safeString("releaseNotes", "Bug fixes and performance improvements.")
        var downloadUrl = json.safeString("downloadUrl")
        var size = json.safeLong("apkSize", 0L)
        val mandatory = json.safeBoolean("mandatory", false)
        var sha256 = json.safeString("sha256").lowercase(Locale.US)
        val publishedAt = json.safeString("publishedAt")

        val abiMap = runCatching { json["apkAbis"]?.jsonObject }.getOrNull()
        if (abiMap != null && supportedAbis.isNotEmpty()) {
            for (abi in supportedAbis) {
                val entry = runCatching { abiMap[abi]?.jsonObject }.getOrNull() ?: continue
                val abiUrl = entry.safeString("downloadUrl")
                if (isOwnReleaseAsset(abiUrl)) {
                    downloadUrl = abiUrl
                    size = entry.safeLong("apkSize", size)
                    val abiSha = entry.safeString("sha256").lowercase(Locale.US)
                    if (abiSha.isNotBlank()) sha256 = abiSha
                    break
                }
            }
        }

        val isCodeNewer = currentCode > 0L && remoteCode > currentCode
        val isNameNewer = isNewerVersion(remoteVersion, currentVersion)
        val codeNotDowngrade = currentCode <= 0L || remoteCode <= 0L || remoteCode >= currentCode

        val update = if ((isCodeNewer || isNameNewer) && codeNotDowngrade && isOwnReleaseAsset(downloadUrl)) {
            UpdateInfo(
                versionCode = remoteCode,
                versionName = remoteVersion,
                releaseTitle = title,
                releaseNotes = notes,
                downloadUrl = downloadUrl,
                apkSize = size,
                publishedAt = publishedAt,
                isMandatory = mandatory,
                sha256 = sha256
            )
        } else {
            null
        }
        return JsonCheckOutcome(update)
    }

    internal fun parseGitHubReleaseJson(
        responseBody: String,
        cleanCurrent: String,
        currentCode: Long = -1L,
        supportedAbis: List<String> = defaultSupportedAbis()
    ): UpdateInfo? {
        val json = jsonParser.parseToJsonElement(responseBody).jsonObject
        val rawTagName = json.safeString("tag_name")
        val releaseTitle = json.safeString("name", rawTagName)
        val releaseNotes = json.safeString("body", "Bug fixes and performance improvements.")
        val publishedAt = json.safeString("published_at")
        val remoteVersion = rawTagName.removePrefix("v").removePrefix("V").trim()

        val validApks = ArrayList<Triple<String, String, Long>>()
        val assets = runCatching { json["assets"]?.jsonArray }.getOrNull()
        if (assets != null) {
            for (element in assets) {
                val asset = runCatching { element.jsonObject }.getOrNull() ?: continue
                val name = asset.safeString("name")
                if (!name.endsWith(".apk", ignoreCase = true)) continue
                val candidateUrl = asset.safeString("browser_download_url")
                if (!isOwnReleaseAsset(candidateUrl)) continue
                val candidateSize = asset.safeLong("size", 0L)
                validApks.add(Triple(name, candidateUrl, candidateSize))
            }
        }

        var selectedApk: Triple<String, String, Long>? = null
        for (abi in supportedAbis) {
            selectedApk = validApks.firstOrNull { (name, _, _) ->
                name.equals("GX-Player-$abi.apk", ignoreCase = true) ||
                    name.contains("-$abi-", ignoreCase = true)
            }
            if (selectedApk != null) break
        }
        if (selectedApk == null) {
            selectedApk = validApks.firstOrNull { (name, _, _) ->
                name.equals("GX-Player.apk", ignoreCase = true)
            } ?: validApks.firstOrNull()
        }

        val apkDownloadUrl = selectedApk?.second.orEmpty()
        val apkSize = selectedApk?.third ?: 0L

        if (!isNewerVersion(remoteVersion, cleanCurrent) || !isOwnReleaseAsset(apkDownloadUrl)) {
            return null
        }
        val parsedCode = Regex("""Build\s+(\d+)""", RegexOption.IGNORE_CASE)
            .find(releaseTitle)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        if (currentCode > 0L && parsedCode in 1 until currentCode) {
            return null
        }

        return UpdateInfo(
            versionCode = parsedCode,
            versionName = remoteVersion,
            releaseTitle = releaseTitle.ifBlank { "GX Player v$remoteVersion" },
            releaseNotes = releaseNotes,
            downloadUrl = apkDownloadUrl,
            apkSize = apkSize,
            publishedAt = publishedAt,
            isMandatory = false
        )
    }

    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        expectedSha256: String = "",
        onProgress: (Float) -> Unit
    ): File? {
        val result = downloadApkDetailed(
            context = context,
            downloadUrl = downloadUrl,
            expectedSha256 = expectedSha256
        ) { downloaded, total ->
            if (total > 0L) {
                onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
            }
        }
        return (result as? UpdateDownloadResult.Success)?.file
    }

    /**
     * Downloads (or reuses a verified cached copy of) the APK file into private internal cache
     * (`cacheDir/updates/GX-Player.apk`) with strict HTTPS host verification on every redirect
     * and package/version/signature validation.
     */
    suspend fun downloadApkDetailed(
        context: Context,
        downloadUrl: String,
        expectedSha256: String = "",
        expectedVersionCode: Long = 0L,
        expectedSizeBytes: Long = 0L,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): UpdateDownloadResult = withContext(Dispatchers.IO) {
        if (!isOwnReleaseAsset(downloadUrl)) {
            Log.e(TAG, "Blocked untrusted OTA download URL")
            return@withContext UpdateDownloadResult.Failure(
                message = "Update source is not an official GX Player release.",
                allowBrowserFallback = false
            )
        }

        val appContext = context.applicationContext
        val updatesDir = File(appContext.cacheDir, "updates").apply { if (!exists()) mkdirs() }
        val destinationFile = File(updatesDir, "GX-Player.apk")
        val normalizedExpectedSha = expectedSha256.trim().lowercase(Locale.US)

        // Reuse an already-downloaded verified installer if it unmistakably matches this update.
        if (destinationFile.exists() && destinationFile.length() > MIN_VALID_APK_BYTES) {
            val cachedSize = destinationFile.length()
            val shaMatches = normalizedExpectedSha.isEmpty() ||
                verifyDownloadedFileSha256(destinationFile, normalizedExpectedSha)
            val versionMatches = expectedVersionCode > 0L &&
                getArchiveVersionCode(appContext, destinationFile) == expectedVersionCode
            if (((normalizedExpectedSha.isNotEmpty() && shaMatches) ||
                    (normalizedExpectedSha.isEmpty() && versionMatches)) &&
                verifyApkArchiveDetailed(appContext, destinationFile, expectedVersionCode) == ApkVerificationResult.VALID
            ) {
                val total = if (expectedSizeBytes > 0L) expectedSizeBytes else cachedSize
                withContext(Dispatchers.Main) { onProgress(cachedSize, total) }
                return@withContext UpdateDownloadResult.Success(destinationFile)
            }
        }

        var finalConnection: HttpURLConnection? = null
        var tempFile: File? = null
        try {
            var currentUrl = downloadUrl
            var redirectCount = 0
            val maxRedirects = 6

            while (redirectCount < maxRedirects) {
                currentCoroutineContext().ensureActive()
                if (!NetworkSecurity.isTrustedUpdateUrl(currentUrl, allowCdnRedirects = true)) {
                    throw SecurityException("Blocked untrusted redirect host or non-HTTPS scheme")
                }

                val url = URL(currentUrl)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 60000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "GXPlayer-Android-Updater")
                    setRequestProperty("Accept", "*/*")
                }

                try {
                    val status = conn.responseCode
                    if (status == HttpURLConnection.HTTP_MOVED_TEMP ||
                        status == HttpURLConnection.HTTP_MOVED_PERM ||
                        status == HttpURLConnection.HTTP_SEE_OTHER ||
                        status == 307 || status == 308
                    ) {
                        val location = conn.getHeaderField("Location")
                        conn.disconnect()
                        if (!location.isNullOrBlank()) {
                            val nextUrl = if (location.startsWith("http", ignoreCase = true)) {
                                location
                            } else {
                                URL(url, location).toString()
                            }
                            if (!NetworkSecurity.isTrustedUpdateUrl(nextUrl, allowCdnRedirects = true)) {
                                throw SecurityException("Blocked redirect to untrusted update host")
                            }
                            currentUrl = nextUrl
                            redirectCount++
                            continue
                        }
                    }

                    if (status == HttpURLConnection.HTTP_OK) {
                        finalConnection = conn
                        break
                    } else {
                        conn.disconnect()
                        throw HttpStatusException(status, "Download failed with HTTP $status")
                    }
                } catch (e: Exception) {
                    if (finalConnection !== conn) conn.disconnect()
                    throw e
                }
            }

            val conn = finalConnection ?: throw IOException("Failed to follow download redirects")
            val contentLen = conn.contentLengthLong
            val effectiveTotal = when {
                contentLen > 0L -> contentLen
                expectedSizeBytes > 0L -> expectedSizeBytes
                else -> -1L
            }
            val stagingFile = File(updatesDir, "GX-Player.apk.tmp").also { tempFile = it }
            if (stagingFile.exists()) stagingFile.delete()

            var lastReportAt = 0L
            conn.inputStream.use { input ->
                FileOutputStream(stagingFile).use { output ->
                    val buffer = ByteArray(32768)
                    var bytesRead: Int
                    var totalRead = 0L

                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        currentCoroutineContext().ensureActive()
                        output.write(buffer, 0, bytesRead)
                        totalRead += bytesRead
                        val now = System.currentTimeMillis()
                        if (now - lastReportAt >= 65L) {
                            lastReportAt = now
                            withContext(Dispatchers.Main) {
                                onProgress(totalRead, effectiveTotal)
                            }
                        }
                    }
                    output.flush()
                    withContext(Dispatchers.Main) {
                        onProgress(totalRead, if (effectiveTotal > 0L) effectiveTotal else totalRead)
                    }
                }
            }

            if (!stagingFile.exists() || stagingFile.length() <= MIN_VALID_APK_BYTES) {
                val len = stagingFile.length()
                stagingFile.delete()
                Log.e(TAG, "Downloaded APK too small (size=$len)")
                return@withContext UpdateDownloadResult.Failure("Downloaded installer was incomplete.")
            }

            if (normalizedExpectedSha.isNotEmpty() &&
                !verifyDownloadedFileSha256(stagingFile, normalizedExpectedSha)
            ) {
                stagingFile.delete()
                Log.e(TAG, "Downloaded APK rejected due to SHA-256 mismatch")
                return@withContext UpdateDownloadResult.Failure(
                    "Integrity check (SHA-256) failed. Try again or download directly."
                )
            }

            val verification = verifyApkArchiveDetailed(appContext, stagingFile, expectedVersionCode)
            if (verification != ApkVerificationResult.VALID) {
                stagingFile.delete()
                val msg = when (verification) {
                    ApkVerificationResult.SIGNATURE_MISMATCH ->
                        "Installer signature does not match this app."
                    ApkVerificationResult.DOWNGRADE_REJECTED ->
                        "Update build is older than your installed version."
                    ApkVerificationResult.PACKAGE_MISMATCH ->
                        "Downloaded package ID does not match GX Player."
                    ApkVerificationResult.INVALID_ARCHIVE,
                    ApkVerificationResult.VALID ->
                        "Downloaded installer package is corrupted."
                }
                Log.e(TAG, "Downloaded APK rejected ($verification)")
                return@withContext UpdateDownloadResult.Failure(msg)
            }

            if (destinationFile.exists()) destinationFile.delete()
            if (!stagingFile.renameTo(destinationFile)) {
                stagingFile.copyTo(destinationFile, overwrite = true)
                stagingFile.delete()
            }
            UpdateDownloadResult.Success(destinationFile)
        } catch (e: CancellationException) {
            tempFile?.let { if (it.exists()) it.delete() }
            throw e
        } catch (e: Exception) {
            tempFile?.let { if (it.exists()) it.delete() }
            Log.e(TAG, "Download failed: ${e.message}", e)
            UpdateDownloadResult.Failure(describeCheckError(e, isDownload = true))
        } finally {
            finalConnection?.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun getArchiveVersionCode(context: Context, apkFile: File): Long {
        return try {
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
            } ?: return -1L
            PackageInfoCompat.getLongVersionCode(archiveInfo)
        } catch (_: Exception) {
            -1L
        }
    }

    /**
     * Verifies the downloaded file is a signed APK matching this app's package name, version order, and certificate.
     */
    @Suppress("DEPRECATION")
    internal fun verifyDownloadedFileSha256(file: File, expectedSha256: String): Boolean {
        val cleanExpected = expectedSha256.trim().lowercase(Locale.US)
        if (cleanExpected.length != 64 || !file.isFile) return false
        return NetworkSecurity.sha256Hex(file).equals(cleanExpected, ignoreCase = true)
    }

    internal fun verifyArchiveMetadata(
        archivePackageName: String?,
        expectedPackageName: String,
        archiveVersionCode: Long,
        installedVersionCode: Long,
        expectedVersionCode: Long,
        archiveCerts: List<ByteArray>,
        installedCerts: List<ByteArray>
    ): ApkVerificationResult {
        if (archivePackageName != expectedPackageName) {
            return ApkVerificationResult.PACKAGE_MISMATCH
        }
        val minAcceptedCode = if (expectedVersionCode > installedVersionCode) {
            expectedVersionCode
        } else {
            installedVersionCode
        }
        if (archiveVersionCode < installedVersionCode ||
            (expectedVersionCode > 0L && archiveVersionCode < minAcceptedCode)
        ) {
            return ApkVerificationResult.DOWNGRADE_REJECTED
        }
        val matched = archiveCerts.isNotEmpty() && archiveCerts.any { candidate ->
            installedCerts.any { trusted -> candidate.contentEquals(trusted) }
        }
        return if (matched) ApkVerificationResult.VALID else ApkVerificationResult.SIGNATURE_MISMATCH
    }

    private fun verifyApkArchiveDetailed(
        context: Context,
        apkFile: File,
        expectedVersionCode: Long = 0L
    ): ApkVerificationResult {
        return try {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
                ?: return ApkVerificationResult.INVALID_ARCHIVE

            val installed = pm.getPackageInfo(context.packageName, flags)
            val installedCode = PackageInfoCompat.getLongVersionCode(installed)
            val archiveCode = PackageInfoCompat.getLongVersionCode(archiveInfo)

            val (archiveCerts, installedCerts) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val a = archiveInfo.signingInfo ?: return ApkVerificationResult.SIGNATURE_MISMATCH
                val i = installed.signingInfo ?: return ApkVerificationResult.SIGNATURE_MISMATCH
                val history = i.signingCertificateHistory?.toList() ?: emptyList()
                val current = i.apkContentsSigners?.toList() ?: emptyList()
                (a.apkContentsSigners?.toList() ?: emptyList()).map { it.toByteArray() } to
                    (history + current).map { it.toByteArray() }
            } else {
                (archiveInfo.signatures?.toList() ?: emptyList()).map { it.toByteArray() } to
                    (installed.signatures?.toList() ?: emptyList()).map { it.toByteArray() }
            }
            verifyArchiveMetadata(
                archivePackageName = archiveInfo.packageName,
                expectedPackageName = context.packageName,
                archiveVersionCode = archiveCode,
                installedVersionCode = installedCode,
                expectedVersionCode = expectedVersionCode,
                archiveCerts = archiveCerts,
                installedCerts = installedCerts
            )
        } catch (e: Exception) {
            Log.e(TAG, "APK verification error: ${e.message}")
            ApkVerificationResult.INVALID_ARCHIVE
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun openInstallPermissionSettings(context: Context) {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open install settings: ${e.message}")
        }
    }

    /**
     * Launches the Android PackageInstaller via FileProvider to install the downloaded APK.
     */
    fun installApk(context: Context, apkFile: File): Boolean {
        return try {
            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )

            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            }
            context.startActivity(installIntent)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch package installer: ${e.message}", e)
            openBrowserDownload(context, "https://github.com/$githubOwner/$githubRepo/releases/latest")
            false
        }
    }

    fun openBrowserDownload(context: Context, url: String) {
        if (!NetworkSecurity.isTrustedUpdateUrl(url, allowCdnRedirects = true)) {
            Log.e(TAG, "Blocked untrusted browser download URL")
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open browser download: ${e.message}")
        }
    }

    fun shouldCheckAutomatically(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)
        return (System.currentTimeMillis() - lastCheck) > CHECK_INTERVAL_MS
    }

    fun recordUpdateCheck(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
    }

    fun markVersionDismissed(context: Context, update: UpdateInfo) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong(KEY_DISMISSED_CODE, update.versionCode)
            .putString(KEY_DISMISSED_NAME, update.versionName.trim())
            .apply()
    }

    fun isVersionDismissed(context: Context, update: UpdateInfo): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val dismissedCode = prefs.getLong(KEY_DISMISSED_CODE, 0L)
        val dismissedName = prefs.getString(KEY_DISMISSED_NAME, "").orEmpty().trim()
        return when {
            update.versionCode > 0L && dismissedCode > 0L -> update.versionCode == dismissedCode
            update.versionName.isNotBlank() && dismissedName.isNotBlank() ->
                update.versionName.trim().equals(dismissedName, ignoreCase = true)
            else -> false
        }
    }

    private fun saveCachedAvailableUpdate(context: Context, update: UpdateInfo) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong(KEY_CACHED_VERSION_CODE, update.versionCode)
            .putString(KEY_CACHED_VERSION_NAME, update.versionName)
            .putString(KEY_CACHED_TITLE, update.releaseTitle)
            .putString(KEY_CACHED_NOTES, update.releaseNotes)
            .putString(KEY_CACHED_URL, update.downloadUrl)
            .putLong(KEY_CACHED_SIZE, update.apkSize)
            .putString(KEY_CACHED_SHA, update.sha256)
            .putString(KEY_CACHED_PUBLISHED, update.publishedAt)
            .putBoolean(KEY_CACHED_MANDATORY, update.isMandatory)
            .apply()
    }

    fun clearCachedAvailableUpdate(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .remove(KEY_CACHED_VERSION_CODE)
            .remove(KEY_CACHED_VERSION_NAME)
            .remove(KEY_CACHED_TITLE)
            .remove(KEY_CACHED_NOTES)
            .remove(KEY_CACHED_URL)
            .remove(KEY_CACHED_SIZE)
            .remove(KEY_CACHED_SHA)
            .remove(KEY_CACHED_PUBLISHED)
            .remove(KEY_CACHED_MANDATORY)
            .apply()
    }

    fun getCachedAvailableUpdate(context: Context): UpdateInfo? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val versionName = prefs.getString(KEY_CACHED_VERSION_NAME, "").orEmpty().trim()
        val downloadUrl = prefs.getString(KEY_CACHED_URL, "").orEmpty().trim()
        if (versionName.isBlank() || !isOwnReleaseAsset(downloadUrl)) return null

        val cachedCode = prefs.getLong(KEY_CACHED_VERSION_CODE, 0L)
        val installedCode = getInstalledVersionCode(context)
        val installedName = getInstalledVersionName(context).removePrefix("v").removePrefix("V").trim()
        val isStillNewer = (cachedCode > 0L && cachedCode > installedCode) ||
            (isNewerVersion(versionName, installedName) && (cachedCode <= 0L || cachedCode >= installedCode))
        if (!isStillNewer) {
            clearCachedAvailableUpdate(context)
            return null
        }

        return UpdateInfo(
            versionCode = cachedCode,
            versionName = versionName,
            releaseTitle = prefs.getString(KEY_CACHED_TITLE, "GX Player v$versionName").orEmpty(),
            releaseNotes = prefs.getString(KEY_CACHED_NOTES, "Bug fixes and performance improvements.").orEmpty(),
            downloadUrl = downloadUrl,
            apkSize = prefs.getLong(KEY_CACHED_SIZE, 0L),
            publishedAt = prefs.getString(KEY_CACHED_PUBLISHED, "").orEmpty(),
            isMandatory = prefs.getBoolean(KEY_CACHED_MANDATORY, false),
            sha256 = prefs.getString(KEY_CACHED_SHA, "").orEmpty()
        )
    }

    fun describeCheckError(error: Throwable?, isDownload: Boolean = false): String {
        return when (error) {
            is UnknownHostException -> "No internet connection."
            is SocketTimeoutException -> if (isDownload) "Download timed out. Try again." else "Update check timed out."
            is SSLException -> "Secure TLS connection failed."
            is SecurityException -> "Blocked untrusted update source."
            is HttpStatusException -> when (error.statusCode) {
                HttpURLConnection.HTTP_FORBIDDEN -> "GitHub rate limit reached. Try again later."
                HttpURLConnection.HTTP_NOT_FOUND -> if (isDownload) "Installer asset not found on GitHub." else "Release manifest not found."
                in 500..599 -> "GitHub servers are temporarily unavailable."
                else -> "Server returned HTTP ${error.statusCode}."
            }
            else -> if (isDownload) {
                "Couldn't finish download. Check connection or download directly."
            } else {
                "Unable to check updates right now."
            }
        }
    }

    fun formatByteCount(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }

    /**
     * Semantic version comparator: returns true if remote > current.
     * Supports optional `v` prefix, `+build` metadata, and `-prerelease` suffixes.
     */
    fun isNewerVersion(remote: String, current: String): Boolean {
        if (remote.isBlank() || current.isBlank()) return false
        val digitRegex = Regex("^\\d+")
        fun parse(raw: String): Pair<List<Int>, List<String>>? {
            val clean = raw.trim().removePrefix("v").removePrefix("V").substringBefore("+")
            if (clean.isBlank()) return null
            val coreStr = clean.substringBefore("-")
            val preStr = clean.substringAfter("-", "").takeIf { it.isNotBlank() }
            val parts = coreStr.split(".").mapNotNull { digitRegex.find(it.trim())?.value?.toIntOrNull() }
            if (parts.isEmpty()) return null
            val preParts = preStr?.split(".")?.filter { it.isNotBlank() }.orEmpty()
            return parts to preParts
        }

        val (rParts, rPre) = parse(remote) ?: return false
        val (cParts, cPre) = parse(current) ?: return false

        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }

        if (rPre.isEmpty() && cPre.isNotEmpty()) return true
        if (rPre.isNotEmpty() && cPre.isEmpty()) return false
        if (rPre.isEmpty() && cPre.isEmpty()) return false

        val maxPre = maxOf(rPre.size, cPre.size)
        for (i in 0 until maxPre) {
            if (i >= rPre.size) return false
            if (i >= cPre.size) return true
            val rp = rPre[i]
            val cp = cPre[i]
            val rn = rp.toIntOrNull()
            val cn = cp.toIntOrNull()
            val cmp = when {
                rn != null && cn != null -> rn.compareTo(cn)
                rn != null -> -1
                cn != null -> 1
                else -> rp.compareTo(cp)
            }
            if (cmp != 0) return cmp > 0
        }
        return false
    }
}
