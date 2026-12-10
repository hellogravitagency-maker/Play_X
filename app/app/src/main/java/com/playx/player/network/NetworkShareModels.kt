package com.playx.player.network

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class NetworkProtocol(
    val label: String,
    val defaultPort: Int,
    val tlsDefaultPort: Int = defaultPort
) {
    SMB("SMB (v2/v3)", 445),
    WEBDAV("WebDAV", 80, 443),
    DLNA("DLNA / UPnP", 1900);

    fun resolvedDefaultPort(useTls: Boolean): Int = if (useTls) tlsDefaultPort else defaultPort
}

/**
 * Non-secret saved network server metadata. Passwords are NEVER serialized here;
 * they are stored encrypted via [NetworkCredentialStore] in Android Keystore.
 */
data class NetworkServerConfig(
    val id: String,
    val name: String,
    val protocol: NetworkProtocol,
    val host: String,
    val port: Int,
    val share: String = "",
    val useTls: Boolean = false,
    val username: String = ""
) {
    fun displayAddress(): String = when (protocol) {
        NetworkProtocol.SMB -> {
            val cleanHost = host.trim().trimStart('\\', '/')
            val cleanShare = share.trim().trim('\\', '/')
            if (cleanShare.isEmpty()) "smb://$cleanHost" else "smb://$cleanHost/$cleanShare"
        }
        NetworkProtocol.WEBDAV -> buildWebDavUrl(this, "")
        NetworkProtocol.DLNA -> {
            if (share.isNotBlank()) share.trim() else "http://${host.trim()}:$port"
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("protocol", protocol.name)
        put("host", host)
        put("port", port)
        put("share", share)
        put("useTls", useTls)
        put("username", username)
    }

    companion object {
        fun newId(): String = "srv_" + UUID.randomUUID().toString().replace("-", "").take(12)

        fun fromJson(obj: JSONObject): NetworkServerConfig? {
            val id = obj.optString("id").trim()
            val host = obj.optString("host").trim()
            if (id.isEmpty() || host.isEmpty()) return null
            val proto = runCatching {
                NetworkProtocol.valueOf(obj.optString("protocol", "SMB"))
            }.getOrDefault(NetworkProtocol.SMB)
            val useTls = obj.optBoolean("useTls", false)
            return NetworkServerConfig(
                id = id,
                name = obj.optString("name").ifBlank { host },
                protocol = proto,
                host = host,
                port = obj.optInt("port", proto.resolvedDefaultPort(useTls)),
                share = obj.optString("share", ""),
                useTls = useTls,
                username = obj.optString("username", "")
            )
        }
    }
}

data class DiscoveredServer(
    val name: String,
    val protocol: NetworkProtocol,
    val host: String,
    val port: Int,
    val share: String = "",
    val useTls: Boolean = false
)

data class NetworkEntry(
    val name: String,
    val pathOrId: String,
    val isDir: Boolean,
    val sizeBytes: Long,
    val streamUrl: String
)

object NetworkServerRepository {
    private const val PREFS = "gx_network_servers_v1"
    private const val KEY_SERVERS = "servers_json"

    fun listServers(context: Context): List<NetworkServerConfig> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SERVERS, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                NetworkServerConfig.fromJson(obj)?.let { add(it) }
            }
        }
    }

    fun saveServer(context: Context, config: NetworkServerConfig): List<NetworkServerConfig> {
        val updated = listServers(context).filterNot { it.id == config.id } + config
        persist(context, updated)
        return updated
    }

    fun deleteServer(context: Context, serverId: String): List<NetworkServerConfig> {
        val updated = listServers(context).filterNot { it.id == serverId }
        persist(context, updated)
        NetworkCredentialStore.deleteCredential(context, serverId)
        return updated
    }

    fun findById(context: Context, serverId: String): NetworkServerConfig? =
        listServers(context).firstOrNull { it.id == serverId }

    fun findMatchingWebDavForUri(context: Context, uri: Uri): NetworkServerConfig? {
        val host = uri.host?.trim()?.lowercase() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val uriPort = if (uri.port > 0) uri.port else if (scheme == "https") 443 else 80
        return listServers(context).firstOrNull { srv ->
            if (srv.protocol != NetworkProtocol.WEBDAV) return@firstOrNull false
            val base = Uri.parse(buildWebDavUrl(srv, ""))
            val srvHost = base.host?.trim()?.lowercase() ?: return@firstOrNull false
            val srvScheme = base.scheme?.lowercase() ?: "http"
            val srvPort = if (base.port > 0) base.port else if (srvScheme == "https") 443 else 80
            srvHost == host && srvPort == uriPort
        }
    }

    private fun persist(context: Context, list: List<NetworkServerConfig>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SERVERS, arr.toString())
            .apply()
    }
}
