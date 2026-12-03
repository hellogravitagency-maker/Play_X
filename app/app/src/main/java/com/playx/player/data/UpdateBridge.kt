package com.playx.player.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.security.MessageDigest

data class BridgeUpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val sizeBytes: Long,
    val sha256: String,
    val apkUrl: String,
    val notes: String
)

object UpdateBridge {
    private const val PREFS = "playx_bridge"
    private const val KEY_URL = "bridge_url"
    private const val DEFAULT_URL = "http://127.0.0.1:8765"

    fun savedBridgeUrl(context: Context): String {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return sp.getString(KEY_URL, DEFAULT_URL)?.trim().orEmpty().ifBlank { DEFAULT_URL }
    }

    fun saveBridgeUrl(context: Context, url: String) {
        val clean = normalizeBaseUrl(url)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_URL, clean)
            .apply()
    }

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return DEFAULT_URL
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    fun currentAppVersion(context: Context): Pair<Long, String> {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(
                context.packageName,
                android.content.pm.PackageManager.PackageInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, 0)
        }
        val code = PackageInfoCompat.getLongVersionCode(info)
        val name = info.versionName ?: "1.0.0"
        return code to name
    }

    suspend fun checkForUpdate(rawBaseUrl: String): BridgeUpdateInfo = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(rawBaseUrl)
        val conn = (URL("$base/version.json").openConnection() as HttpURLConnection).apply {
            connectTimeout = 3500
            readTimeout = 6000
            requestMethod = "GET"
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                error("Bridge returned HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val apkPath = json.optString("apkUrl", "/playx.apk")
            val fullApkUrl = if (apkPath.startsWith("http://") || apkPath.startsWith("https://")) {
                apkPath
            } else {
                "$base/${apkPath.trimStart('/')}"
            }
            BridgeUpdateInfo(
                versionCode = json.optLong("versionCode", 1L),
                versionName = json.optString("versionName", "1.0.0"),
                sizeBytes = json.optLong("sizeBytes", 0L),
                sha256 = json.optString("sha256", ""),
                apkUrl = fullApkUrl,
                notes = json.optString("notes", "")
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun discoverBridgeOnLan(port: Int = 8765): String? = withContext(Dispatchers.IO) {
        val localIps = runCatching {
            val list = mutableListOf<String>()
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching emptyList()
            for (iface in ifaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        addr.hostAddress?.let { list.add(it) }
                    }
                }
            }
            list
        }.getOrDefault(emptyList())

        val ownSet = localIps.toHashSet()
        val prefixes = localIps.mapNotNull { ip ->
            val lastDot = ip.lastIndexOf('.')
            if (lastDot > 0) ip.substring(0, lastDot) else null
        }.distinct()

        for (prefix in prefixes) {
            val sem = Semaphore(32)
            val found = coroutineScope {
                (1..254).mapNotNull { host ->
                    val candidate = "$prefix.$host"
                    if (candidate in ownSet) null
                    else async {
                        sem.withPermit {
                            val open = runCatching {
                                Socket().use { sock ->
                                    sock.connect(InetSocketAddress(candidate, port), 260)
                                }
                                true
                            }.getOrDefault(false)
                            if (!open) return@withPermit null
                            val url = "http://$candidate:$port"
                            val valid = runCatching {
                                val conn = (URL("$url/version.json").openConnection() as HttpURLConnection).apply {
                                    connectTimeout = 900
                                    readTimeout = 1200
                                    requestMethod = "GET"
                                }
                                try {
                                    if (conn.responseCode !in 200..299) false
                                    else {
                                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                                        JSONObject(body).optString("packageId") == "com.playx.player"
                                    }
                                } finally {
                                    conn.disconnect()
                                }
                            }.getOrDefault(false)
                            if (valid) url else null
                        }
                    }
                }.awaitAll().firstOrNull { it != null }
            }
            if (found != null) return@withContext found
        }
        null
    }

    suspend fun checkForUpdateWithAutoDiscovery(
        context: Context,
        rawBaseUrl: String
    ): Pair<String, BridgeUpdateInfo> {
        val cleanUrl = normalizeBaseUrl(rawBaseUrl)
        return try {
            cleanUrl to checkForUpdate(cleanUrl)
        } catch (primaryErr: Throwable) {
            val isLocalhost = cleanUrl.contains("127.0.0.1") || cleanUrl.contains("localhost")
            val discovered = discoverBridgeOnLan(8765)
            if (discovered != null) {
                saveBridgeUrl(context, discovered)
                discovered to checkForUpdate(discovered)
            } else if (isLocalhost) {
                error("USB bridge not connected on 127.0.0.1:8765 and no PC bridge found on Wi-Fi. Start GX Player bridge on PC and enter http://<PC-IP>:8765.")
            } else {
                throw primaryErr
            }
        }
    }

    suspend fun downloadAndPrepareApk(
        context: Context,
        info: BridgeUpdateInfo,
        onProgress: (Float) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val targetApk = File(updatesDir, "playx.apk")
        val tempApk = File(updatesDir, "playx.apk.part")
        if (tempApk.exists()) tempApk.delete()

        val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 7000
            readTimeout = 30000
            requestMethod = "GET"
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                error("Download failed with HTTP $code")
            }
            val total = conn.contentLengthLong.takeIf { it > 0L } ?: info.sizeBytes
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            conn.inputStream.use { input ->
                FileOutputStream(tempApk).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        downloaded += read
                        if (total > 0L) {
                            onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    output.flush()
                }
            }
            if (info.sha256.isNotBlank()) {
                val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualHash.equals(info.sha256, ignoreCase = true)) {
                    tempApk.delete()
                    error("APK checksum mismatch")
                }
            }
            if (targetApk.exists()) targetApk.delete()
            if (!tempApk.renameTo(targetApk)) {
                tempApk.copyTo(targetApk, overwrite = true)
                tempApk.delete()
            }
            onProgress(1f)
            targetApk
        } finally {
            conn.disconnect()
        }
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }
}
