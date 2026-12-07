package com.playx.player.jam.net

import com.playx.player.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.broadcast
import io.github.jan.supabase.realtime.broadcastFlow
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.realtime
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class AllocateNameplateResponse(
    val nameplate: String,
    val expiresAt: String,
    val ttlSeconds: Int = 600
)

@Serializable
data class JoinNameplateResponse(
    val nameplate: String,
    val hostUid: String,
    val expiresAt: String
)

@Serializable
data class ReportFailureResponse(
    val failures: Int,
    val closed: Boolean
)

@Serializable
data class TurnIceServer(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null
)

@Serializable
data class TurnCredentialsResponse(
    val iceServers: List<TurnIceServer> = emptyList(),
    val turnConfigured: Boolean = false
)

@Serializable
data class RegisterMailboxResponse(
    val mailboxId: String,
    val registered: Boolean = true
)

@Serializable
data class SendInviteResponse(
    val inviteId: String,
    val expiresAt: String,
    val ttlSeconds: Int = 300,
    val pushSent: Boolean = false
)

@Serializable
data class FetchedInviteItem(
    val inviteId: String,
    val ciphertext: String,
    val expiresAt: String
)

@Serializable
data class FetchInviteResponse(
    val invite: FetchedInviteItem? = null
)

@Serializable
data class SignalingPacket(
    val kind: String, // PAKE_HELLO, PAKE_CONFIRM, PAKE_FAIL, AEAD_SIGNAL, AEAD_RELAY, HOST_BYE
    val fromUid: String,
    val toUid: String = "",
    val dataB64: String = ""
)

class SupabaseException(val statusCode: Int, message: String) : Exception(message)

class JamRoomChannel(
    val nameplate: String,
    private val channel: RealtimeChannel
) {
    val packets: Flow<SignalingPacket> = channel
        .broadcastFlow<SignalingPacket>(event = "sig")
        .mapNotNull { it }

    suspend fun subscribe() {
        channel.subscribe(blockUntilSubscribed = true)
    }

    suspend fun send(packet: SignalingPacket) {
        channel.broadcast(event = "sig", message = packet)
    }

    suspend fun close() {
        runCatching { channel.unsubscribe() }
    }
}

class SupabaseSignaling(
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL,
    private val supabaseKey: String = BuildConfig.SUPABASE_ANON_KEY,
    private val customHttpEngine: HttpClientEngine? = null,
    private val useInMemorySession: Boolean = false
) {
    private val json = Json { ignoreUnknownKeys = true }

    val isConfigured: Boolean
        get() = supabaseUrl.isNotBlank() && supabaseKey.isNotBlank()

    private val client: SupabaseClient by lazy {
        check(isConfigured) { "Supabase URL/Key not configured" }
        createSupabaseClient(
            supabaseUrl = supabaseUrl,
            supabaseKey = supabaseKey
        ) {
            if (customHttpEngine != null) {
                httpEngine = customHttpEngine
            }
            install(Auth) {
                if (useInMemorySession) {
                    sessionManager = MemorySessionManager()
                    codeVerifierCache = MemoryCodeVerifierCache()
                }
            }
            install(Functions)
            install(Realtime)
        }
    }

    suspend fun ensureSignedIn(): String {
        val auth = client.auth
        auth.awaitInitialization()
        var session = auth.currentSessionOrNull()
        if (session == null) {
            auth.signInAnonymously()
            session = auth.currentSessionOrNull()
        }
        return auth.currentUserOrNull()?.id
            ?: session?.user?.id
            ?: error("Anonymous authentication failed")
    }

    suspend fun allocateNameplate(): AllocateNameplateResponse {
        ensureSignedIn()
        val resp = client.functions.invoke("allocate-nameplate")
        val text = resp.bodyAsText()
        if (!resp.status.isSuccess()) {
            throw SupabaseException(resp.status.value, extractError(text, resp.status.value))
        }
        return json.decodeFromString(text)
    }

    suspend fun joinNameplate(nameplate: String): JoinNameplateResponse {
        ensureSignedIn()
        val resp = client.functions.invoke(
            function = "join-nameplate",
            body = buildJsonObject { put("nameplate", nameplate) }
        )
        val text = resp.bodyAsText()
        if (!resp.status.isSuccess()) {
            throw SupabaseException(resp.status.value, extractError(text, resp.status.value))
        }
        return json.decodeFromString(text)
    }

    suspend fun reportFailure(nameplate: String): ReportFailureResponse {
        ensureSignedIn()
        val resp = client.functions.invoke(
            function = "report-failure",
            body = buildJsonObject { put("nameplate", nameplate) }
        )
        val text = resp.bodyAsText()
        if (!resp.status.isSuccess()) {
            throw SupabaseException(resp.status.value, extractError(text, resp.status.value))
        }
        return json.decodeFromString(text)
    }

    suspend fun fetchTurnCredentials(): TurnCredentialsResponse {
        ensureSignedIn()
        val resp = client.functions.invoke("turn-credentials")
        val text = resp.bodyAsText()
        if (!resp.status.isSuccess()) {
            throw SupabaseException(resp.status.value, extractError(text, resp.status.value))
        }
        return json.decodeFromString(text)
    }

    suspend fun registerMailbox(
        mailboxId: String,
        edPubHex: String,
        fcmToken: String,
        signatureHex: String,
        timestampMs: Long
    ): RegisterMailboxResponse {
        ensureSignedIn()
        val resp = client.functions.invoke(
            function = "register-mailbox",
            body = buildJsonObject {
                put("mailboxId", mailboxId)
                put("edPubHex", edPubHex)
                put("fcmToken", fcmToken)
                put("signatureHex", signatureHex)
                put("timestampMs", timestampMs)
            }
        )
        val text = resp.bodyAsText()
        if (!resp.status.isSuccess()) {
            throw SupabaseException(resp.status.value, extractError(text, resp.status.value))
        }
        return json.decodeFromString(text)
    }

    suspend fun sendInvite(toMailbox: String, ciphertextB64: String): SendInviteResponse {
        ensureSignedIn()
        val resp = client.functions.invoke(
            function = "send-invite",
            body = buildJsonObject {
                put("toMailbox", toMailbox)
                put("ciphertext", ciphertextB64)
            }
        )
        val text = resp.bodyAsText()
        if (!resp.status.isSuccess()) {
            throw SupabaseException(resp.status.value, extractError(text, resp.status.value))
        }
        return json.decodeFromString(text)
    }

    suspend fun fetchInvite(inviteId: String? = null): FetchedInviteItem? {
        ensureSignedIn()
        val resp = client.functions.invoke(
            function = "fetch-invite",
            body = buildJsonObject {
                if (!inviteId.isNullOrBlank()) put("inviteId", inviteId)
            }
        )
        val text = resp.bodyAsText()
        if (!resp.status.isSuccess()) {
            throw SupabaseException(resp.status.value, extractError(text, resp.status.value))
        }
        return json.decodeFromString<FetchInviteResponse>(text).invite
    }

    fun openRoomChannel(nameplate: String): JamRoomChannel {
        val ch = client.realtime.channel("jam:$nameplate") {
            isPrivate = true
        }
        return JamRoomChannel(nameplate = nameplate, channel = ch)
    }

    fun signOutIfNeeded(scope: CoroutineScope) {
        scope.launch {
            runCatching { client.realtime.disconnect() }
        }
    }

    private fun extractError(body: String, status: Int): String {
        return runCatching {
            val map = json.decodeFromString<Map<String, String>>(body)
            map["error"] ?: "HTTP $status"
        }.getOrDefault("HTTP $status")
    }
}
