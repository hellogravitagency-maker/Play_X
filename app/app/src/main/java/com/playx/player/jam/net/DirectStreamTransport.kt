package com.playx.player.jam.net

import android.util.Base64
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.crypto.JamRole
import com.playx.player.jam.crypto.JamSessionCrypto
import com.playx.player.jam.crypto.toHexString
import com.playx.player.jam.domain.DirectOfferPayload
import com.playx.player.jam.domain.JamCborCodec
import com.playx.player.jam.domain.JamConnectionKind
import com.playx.player.jam.domain.JamFrame
import com.playx.player.jam.domain.JamFrameType
import com.playx.player.jam.domain.StreamChunkDataPayload
import com.playx.player.jam.domain.UdpChunkFragmentPayload
import com.playx.player.jam.domain.UdpOfferPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * High-speed E2EE Direct TCP (LAN + UPnP) and STUN-punched E2EE UDP transport for GX Jam.
 *
 * All payloads on TCP and UDP sockets are wrapped in an independent XChaCha20-Poly1305
 * [JamSessionCrypto] channel derived from a per-offer 256-bit random secret exchanged inside
 * the authenticated `AEAD_RELAY` channel, and authenticated with a 128-bit `authTokenHex`.
 */
class DirectStreamTransport(
    private val scope: CoroutineScope,
    private val localUid: String,
    private val relayOnly: Boolean,
    private val onSendControlFrame: (peerId: String, frame: JamFrame) -> Unit,
    private val onPeerFrameReceived: (peerId: String, cborBytes: ByteArray) -> Unit,
    private val onDirectConnected: (peerId: String, kind: JamConnectionKind, label: String) -> Unit,
    private val onDirectDisconnected: (peerId: String) -> Unit = {}
) {
    companion object {
        private const val MAX_TCP_FRAME_BYTES = JamCborCodec.MAX_AEAD_FRAME_BYTES
        private const val TCP_CONNECT_TIMEOUT_MS = 1800
        private const val UDP_FRAG_BYTES = 1100
        private const val UDP_MAX_FRAG_COUNT = 2048
        private const val UDP_PACING_BURST_FRAGS = 24
        private const val UDP_MAGIC_AUTH: Byte = 0x01
        private const val UDP_MAGIC_DATA: Byte = 0x02
        private const val UDP_MAGIC_FRAG: Byte = 0x03

        fun enumerateLocalIpv4s(): List<String> {
            val lanPrimary = ArrayList<String>()
            val lanSecondary = ArrayList<String>()
            val other = ArrayList<String>()
            runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
                while (ifaces.hasMoreElements()) {
                    val nif = ifaces.nextElement()
                    if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                    val name = nif.name.lowercase()
                    if (isVpnOrCellularInterface(name)) continue
                    val preferredNic = name.startsWith("wlan") || name.startsWith("eth") ||
                        name.startsWith("en") || name.startsWith("ap") || name.startsWith("rndis")
                    val addrs = nif.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                            val ip = addr.hostAddress ?: continue
                            if (isPrivateHost(ip)) {
                                if (preferredNic) lanPrimary.add(ip) else lanSecondary.add(ip)
                            } else {
                                other.add(ip)
                            }
                        }
                    }
                }
            }
            return (lanPrimary + lanSecondary + other).distinct()
        }

        private fun isVpnOrCellularInterface(name: String): Boolean {
            return name.startsWith("tun") ||
                name.startsWith("tap") ||
                name.startsWith("ppp") ||
                name.startsWith("ipsec") ||
                name.startsWith("wg") ||
                name.startsWith("utun") ||
                name.startsWith("rmnet") ||
                name.startsWith("v4-rmnet") ||
                name.startsWith("ccmni") ||
                name.startsWith("pdp") ||
                name.startsWith("seth") ||
                name.startsWith("wwan") ||
                name.startsWith("clat")
        }

        fun isPrivateHost(host: String): Boolean {
            val parts = host.split('.')
            if (parts.size != 4) return false
            val a = parts[0].toIntOrNull() ?: return false
            val b = parts[1].toIntOrNull() ?: return false
            return a == 10 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168)
        }
    }

    private val closed = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var tcpPort: Int = 0
    private var tcpAuthTokenHex: String = ""
    private var tcpSecretBytes: ByteArray = ByteArray(0)

    private var udpSocket: DatagramSocket? = null
    private var udpPort: Int = 0
    @Volatile
    private var udpPublicEndpoint: String? = null
    private var udpAuthTokenHex: String = ""
    private var udpSecretBytes: ByteArray = ByteArray(0)
    @Volatile
    private var stunTxnId: ByteArray = ByteArray(0)

    private var acceptJob: Job? = null
    private var udpRecvJob: Job? = null

    private val tcpPeers = ConcurrentHashMap<String, TcpPeerConn>()
    private val udpPeers = ConcurrentHashMap<String, UdpPeerState>()
    private val pendingTcpOffers = ConcurrentHashMap<String, DirectOfferPayload>()
    private val pendingUdpOffers = ConcurrentHashMap<String, UdpOfferPayload>()
    private val udpOfferedPeers = ConcurrentHashMap.newKeySet<String>()
    private val udpFragAssembler = ConcurrentHashMap<String, UdpFragBuffer>()

    private class TcpPeerConn(
        val peerId: String,
        val socket: Socket,
        val out: DataOutputStream,
        val cipher: JamSessionCrypto,
        val isLan: Boolean,
        val outbound: Channel<ByteArray> = Channel(512),
        @Volatile var writerJob: Job? = null
    )

    private class UdpOutbound(
        val plainMsg: ByteArray,
        val overrideTargets: List<InetSocketAddress>? = null,
        val pacePauseMs: Long = 0L
    )

    private class UdpPeerState(
        val peerId: String,
        val sendCipher: JamSessionCrypto,
        val recvCipher: JamSessionCrypto,
        val authTokenHex: String,
        val streamSecretB64: String,
        val knownEndpoints: MutableSet<String> = ConcurrentHashMap.newKeySet(),
        val outbound: Channel<UdpOutbound> = Channel(2048),
        @Volatile var targetAddr: InetSocketAddress? = null,
        @Volatile var authenticated: Boolean = false,
        @Volatile var lastAuthReplyMs: Long = 0L,
        @Volatile var writerJob: Job? = null
    )

    private class UdpFragBuffer(val totalLen: Int, val fragCount: Int, val eof: Boolean, val createdAtMs: Long) {
        val parts = arrayOfNulls<ByteArray>(fragCount)
        var received = 0
    }

    fun startIfNeeded() {
        if (relayOnly || closed.get()) return
        startTcpListener()
        startUdpSocket()
    }

    private fun startTcpListener() {
        if (serverSocket != null) return
        val rng = SecureRandom()
        tcpAuthTokenHex = ByteArray(16).also { rng.nextBytes(it) }.toHexString()
        tcpSecretBytes = ByteArray(32).also { rng.nextBytes(it) }
        runCatching {
            val ss = ServerSocket(0)
            ss.soTimeout = 0
            serverSocket = ss
            tcpPort = ss.localPort
            acceptJob = scope.launch(Dispatchers.IO) {
                while (isActive && !closed.get()) {
                    val sock = runCatching { ss.accept() }.getOrNull() ?: break
                    launch(Dispatchers.IO) { handleIncomingTcp(sock) }
                }
            }
        }
    }

    private fun startUdpSocket() {
        if (udpSocket != null) return
        val rng = SecureRandom()
        udpAuthTokenHex = ByteArray(16).also { rng.nextBytes(it) }.toHexString()
        udpSecretBytes = ByteArray(32).also { rng.nextBytes(it) }
        runCatching {
            val ds = DatagramSocket(0)
            ds.soTimeout = 0
            ds.receiveBufferSize = 1024 * 1024
            ds.sendBufferSize = 1024 * 1024
            udpSocket = ds
            udpPort = ds.localPort
            udpRecvJob = scope.launch(Dispatchers.IO) {
                val buf = ByteArray(2048)
                val pkt = DatagramPacket(buf, buf.size)
                while (isActive && !closed.get()) {
                    pkt.length = buf.size
                    val received = runCatching {
                        ds.receive(pkt)
                        true
                    }.getOrElse {
                        if (closed.get()) return@launch
                        false
                    }
                    if (!received || pkt.address == null || pkt.length <= 0) continue
                    val data = buf.copyOf(pkt.length)
                    val sender = InetSocketAddress(pkt.address, pkt.port)
                    handleUdpPacket(sender, data)
                }
            }
            // Discover STUN public address asynchronously on the same UDP socket
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val txn = ByteArray(12).also { rng.nextBytes(it) }
                    stunTxnId = txn
                    val req = ByteBuffer.allocate(20).apply {
                        putShort(0x0001)
                        putShort(0x0000)
                        putInt(0x2112A442)
                        put(txn)
                    }.array()
                    val stunServers = listOf(
                        "stun.l.google.com" to 19302,
                        "stun.cloudflare.com" to 3478,
                        "stun1.l.google.com" to 19302
                    )
                    // Probe all STUN servers in parallel to resolve the public UDP reflexive address fast.
                    coroutineScope {
                        for ((host, port) in stunServers) {
                            launch {
                                if (closed.get() || udpPublicEndpoint != null) return@launch
                                runCatching {
                                    val addr = InetSocketAddress(InetAddress.getByName(host), port)
                                    ds.send(DatagramPacket(req, req.size, addr))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun sendOffersToPeer(peerId: String) {
        if (relayOnly || closed.get()) return
        startIfNeeded()
        sendTcpOfferToPeer(peerId)
        sendUdpOfferToPeer(peerId)
    }

    private fun sendTcpOfferToPeer(peerId: String) {
        if (tcpPort <= 0 || tcpSecretBytes.isEmpty()) return
        val endpoints = enumerateLocalIpv4s().map { "$it:$tcpPort" }
        if (endpoints.isEmpty()) return
        val payload = DirectOfferPayload(
            endpoints = endpoints,
            authTokenHex = tcpAuthTokenHex,
            streamSecretB64 = Base64.encodeToString(tcpSecretBytes, Base64.NO_WRAP)
        )
        onSendControlFrame(
            peerId,
            JamFrame(
                seq = 0L,
                type = JamFrameType.DIRECT_OFFER,
                sentAt = System.currentTimeMillis(),
                payload = JamCborCodec.encodePayload(payload)
            )
        )
    }

    private fun sendUdpOfferToPeer(peerId: String) {
        if (udpPort <= 0 || udpSecretBytes.isEmpty()) return
        udpOfferedPeers.add(peerId)
        val endpoints = ArrayList<String>()
        udpPublicEndpoint?.let { endpoints.add(it) }
        enumerateLocalIpv4s().forEach { endpoints.add("$it:$udpPort") }
        if (endpoints.isEmpty()) return
        val payload = UdpOfferPayload(
            endpoints = endpoints.distinct(),
            authTokenHex = udpAuthTokenHex,
            streamSecretB64 = Base64.encodeToString(udpSecretBytes, Base64.NO_WRAP)
        )
        onSendControlFrame(
            peerId,
            JamFrame(
                seq = 0L,
                type = JamFrameType.UDP_OFFER,
                sentAt = System.currentTimeMillis(),
                payload = JamCborCodec.encodePayload(payload)
            )
        )
    }

    fun onDirectOfferReceived(peerId: String, offer: DirectOfferPayload, isHostRole: Boolean) {
        if (relayOnly || closed.get() || offer.endpoints.isEmpty()) return
        pendingTcpOffers[peerId] = offer
        if (tcpPeers.containsKey(peerId)) return

        // Guest connects immediately; Host waits briefly (100ms) so Guest initiates first, avoiding
        // simultaneous connect races while still punching through if Guest can't connect inbound.
        scope.launch(Dispatchers.IO) {
            if (isHostRole) delay(100L)
            if (closed.get() || tcpPeers.containsKey(peerId)) return@launch
            connectTcpToOffer(peerId, offer)
        }
    }

    fun onUdpOfferReceived(peerId: String, offer: UdpOfferPayload) {
        if (relayOnly || closed.get() || offer.endpoints.isEmpty()) return
        startUdpSocket()
        pendingUdpOffers[peerId] = offer
        val secret = runCatching { Base64.decode(offer.streamSecretB64, Base64.NO_WRAP) }.getOrNull() ?: return
        if (secret.size < 16) return

        val existing = udpPeers[peerId]
        val state = if (existing != null &&
            existing.streamSecretB64 == offer.streamSecretB64 &&
            existing.authTokenHex == offer.authTokenHex
        ) {
            existing
        } else {
            existing?.let { closeUdpState(it) }
            val sendCipher = JamCrypto.newStreamCipher(JamRole.GUEST, secret)
            val recvCipher = JamCrypto.newStreamCipher(JamRole.HOST, udpSecretBytes)
            UdpPeerState(
                peerId = peerId,
                sendCipher = sendCipher,
                recvCipher = recvCipher,
                authTokenHex = offer.authTokenHex,
                streamSecretB64 = offer.streamSecretB64
            ).also { st ->
                startUdpWriter(st)
                udpPeers[peerId] = st
            }
        }

        val punchTargets = offer.endpoints
            .filter { ep -> !state.authenticated || state.knownEndpoints.add(ep) }
            .mapNotNull { parseHostPort(it) }
        offer.endpoints.forEach { state.knownEndpoints.add(it) }
        if (punchTargets.isEmpty()) return

        // Send punch packets via the single IO writer coroutine so sendCipher sequence stays ordered
        scope.launch(Dispatchers.IO) {
            val punchPayload = ByteArray(1 + offer.authTokenHex.length).apply {
                this[0] = UDP_MAGIC_AUTH
                offer.authTokenHex.encodeToByteArray().copyInto(this, 1)
            }
            repeat(10) {
                if (closed.get() || udpPeers[peerId] !== state) return@launch
                if (state.authenticated && it >= 2) return@launch
                state.outbound.trySend(UdpOutbound(punchPayload, overrideTargets = punchTargets))
                delay(180L)
            }
        }
    }

    private fun startUdpWriter(state: UdpPeerState) {
        state.writerJob = scope.launch(Dispatchers.IO) {
            val ds = udpSocket ?: return@launch
            for (item in state.outbound) {
                if (closed.get() || udpPeers[state.peerId] !== state) break
                val targets = item.overrideTargets ?: listOfNotNull(state.targetAddr)
                if (targets.isEmpty()) continue
                val enc = runCatching { state.sendCipher.encryptFrame(item.plainMsg) }.getOrNull() ?: continue
                for (addr in targets) {
                    runCatching { ds.send(DatagramPacket(enc, enc.size, addr)) }
                }
                if (item.pacePauseMs > 0L) delay(item.pacePauseMs)
            }
        }
    }

    private fun startTcpWriter(conn: TcpPeerConn) {
        conn.writerJob = scope.launch(Dispatchers.IO) {
            for (firstCbor in conn.outbound) {
                if (closed.get() || tcpPeers[conn.peerId] !== conn) break
                val ok = runCatching {
                    var next: ByteArray? = firstCbor
                    while (next != null) {
                        val enc = conn.cipher.encryptFrame(next)
                        writeTcpPacket(conn.out, enc, flush = false)
                        next = conn.outbound.tryReceive().getOrNull()
                    }
                    conn.out.flush()
                    true
                }.getOrDefault(false)
                if (!ok) {
                    closeTcpConn(conn.peerId, conn)
                    break
                }
            }
        }
    }

    private fun closeTcpConn(peerId: String, conn: TcpPeerConn) {
        tcpPeers.remove(peerId, conn)
        conn.writerJob?.cancel()
        conn.outbound.close()
        runCatching { conn.socket.close() }
    }

    private fun closeUdpState(state: UdpPeerState) {
        state.writerJob?.cancel()
        state.outbound.close()
    }

    private suspend fun connectTcpToOffer(peerId: String, offer: DirectOfferPayload) {
        val secret = runCatching { Base64.decode(offer.streamSecretB64, Base64.NO_WRAP) }.getOrNull() ?: return
        if (secret.size < 16 || offer.authTokenHex.isBlank()) return

        val orderedEndpoints = offer.endpoints
            .distinct()
            .mapNotNull { ep -> parseHostPort(ep)?.let { ep to it } }
            .sortedBy { (ep, _) ->
                val host = ep.substringBeforeLast(':')
                if (isPrivateHost(host)) 0 else 1
            }
        if (orderedEndpoints.isEmpty()) return

        coroutineScope {
            for ((_, addr) in orderedEndpoints) {
                launch {
                    if (closed.get() || tcpPeers.containsKey(peerId)) return@launch
                    val sock = Socket()
                    val connected = runCatching {
                        sock.connect(addr, TCP_CONNECT_TIMEOUT_MS)
                        sock.tcpNoDelay = true
                        sock.sendBufferSize = 512 * 1024
                        sock.receiveBufferSize = 512 * 1024
                        sock.soTimeout = 10_000
                        true
                    }.getOrDefault(false)
                    if (!connected) {
                        runCatching { sock.close() }
                        return@launch
                    }

                    if (closed.get() || tcpPeers.containsKey(peerId)) {
                        runCatching { sock.close() }
                        return@launch
                    }

                    val cipher = JamCrypto.newStreamCipher(JamRole.GUEST, secret)
                    val dos = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 262_144))
                    val dis = DataInputStream(BufferedInputStream(sock.getInputStream(), 262_144))
                    val authed = runCatching {
                        val authPayload = "$localUid|${offer.authTokenHex}".encodeToByteArray()
                        writeTcpPacket(dos, cipher.encryptFrame(authPayload))
                        val respEnc = readTcpPacket(dis) ?: return@runCatching false
                        val respDec = cipher.decryptFrame(respEnc).plaintext.decodeToString()
                        respDec == "GX_TCP_OK"
                    }.getOrDefault(false)

                    if (!authed) {
                        runCatching { sock.close() }
                        return@launch
                    }

                    runCatching { sock.soTimeout = 0 }
                    val isLan = isPrivateHost(addr.address.hostAddress ?: "")
                    val conn = TcpPeerConn(peerId, sock, dos, cipher, isLan)
                    if (tcpPeers.putIfAbsent(peerId, conn) != null) {
                        closeTcpConn(peerId, conn)
                        return@launch
                    }
                    startTcpWriter(conn)
                    onDirectConnected(
                        peerId,
                        JamConnectionKind.DIRECT,
                        if (isLan) "Direct E2EE · LAN" else "Direct E2EE · P2P"
                    )
                    readTcpLoop(conn, dis)
                }
            }
        }
    }

    private fun handleIncomingTcp(sock: Socket) {
        var peerIdForCleanup: String? = null
        try {
            sock.tcpNoDelay = true
            sock.sendBufferSize = 512 * 1024
            sock.receiveBufferSize = 512 * 1024
            sock.soTimeout = 5_000
            val dis = DataInputStream(BufferedInputStream(sock.getInputStream(), 262_144))
            val dos = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 262_144))
            val firstEnc = readTcpPacket(dis) ?: run { sock.close(); return }
            val cipher = JamCrypto.newStreamCipher(JamRole.HOST, tcpSecretBytes)
            val authStr = cipher.decryptFrame(firstEnc).plaintext.decodeToString()
            val sep = authStr.indexOf('|')
            if (sep <= 0) {
                sock.close()
                return
            }
            val peerId = authStr.substring(0, sep)
            val token = authStr.substring(sep + 1)
            if (token != tcpAuthTokenHex) {
                sock.close()
                return
            }
            writeTcpPacket(dos, cipher.encryptFrame("GX_TCP_OK".encodeToByteArray()))
            sock.soTimeout = 0
            val remoteIp = (sock.remoteSocketAddress as? InetSocketAddress)?.address?.hostAddress ?: ""
            val isLan = isPrivateHost(remoteIp)
            val conn = TcpPeerConn(peerId, sock, dos, cipher, isLan)
            val existing = tcpPeers.putIfAbsent(peerId, conn)
            if (existing != null) {
                sock.close()
                return
            }
            peerIdForCleanup = peerId
            startTcpWriter(conn)
            onDirectConnected(
                peerId,
                JamConnectionKind.DIRECT,
                if (isLan) "Direct E2EE · LAN" else "Direct E2EE · P2P"
            )
            readTcpLoop(conn, dis)
        } catch (_: Throwable) {
            runCatching { sock.close() }
            peerIdForCleanup?.let { pid ->
                tcpPeers.remove(pid)?.let { closeTcpConn(pid, it) }
                if (!isDirectConnected(pid)) onDirectDisconnected(pid)
            }
        }
    }

    private fun readTcpLoop(conn: TcpPeerConn, dis: DataInputStream) {
        try {
            while (!closed.get()) {
                val enc = readTcpPacket(dis) ?: break
                val dec = conn.cipher.decryptFrame(enc)
                onPeerFrameReceived(conn.peerId, dec.plaintext)
            }
        } catch (_: Throwable) {
        } finally {
            closeTcpConn(conn.peerId, conn)
            if (!isDirectConnected(conn.peerId)) {
                onDirectDisconnected(conn.peerId)
            }
        }
    }

    private fun handleUdpPacket(sender: InetSocketAddress, packet: ByteArray) {
        if (packet.size >= 20 && packet[0] == 0x01.toByte() && packet[1] == 0x01.toByte()) {
            val mapped = parseStunBindingResponse(packet, stunTxnId)
            if (mapped != null && mapped != udpPublicEndpoint) {
                udpPublicEndpoint = mapped
                val targets = (udpOfferedPeers + pendingUdpOffers.keys).distinct()
                for (peerId in targets) {
                    sendUdpOfferToPeer(peerId)
                }
            }
            return
        }
        for ((peerId, st) in udpPeers) {
            val dec = runCatching { st.recvCipher.decryptFrame(packet) }.getOrNull() ?: continue
            val plain = dec.plaintext
            if (plain.isEmpty()) continue
            when (plain[0]) {
                UDP_MAGIC_AUTH -> {
                    val token = plain.copyOfRange(1, plain.size).decodeToString()
                    if (token == udpAuthTokenHex) {
                        val prevAddr = st.targetAddr
                        st.targetAddr = sender
                        val now = System.currentTimeMillis()
                        val firstAuth = !st.authenticated
                        if (firstAuth || (prevAddr != sender && now - st.lastAuthReplyMs >= 250L)) {
                            st.authenticated = true
                            st.lastAuthReplyMs = now
                            // Send reverse punch confirmation through the ordered IO writer
                            val reply = ByteArray(1 + st.authTokenHex.length).apply {
                                this[0] = UDP_MAGIC_AUTH
                                st.authTokenHex.encodeToByteArray().copyInto(this, 1)
                            }
                            st.outbound.trySend(UdpOutbound(reply, overrideTargets = listOf(sender)))
                            if (firstAuth && !tcpPeers.containsKey(peerId)) {
                                onDirectConnected(peerId, JamConnectionKind.DIRECT, "Direct E2EE · UDP P2P")
                            }
                        }
                    }
                }
                UDP_MAGIC_DATA -> {
                    val firstAuth = !st.authenticated
                    st.targetAddr = sender
                    st.authenticated = true
                    if (firstAuth && !tcpPeers.containsKey(peerId)) {
                        onDirectConnected(peerId, JamConnectionKind.DIRECT, "Direct E2EE · UDP P2P")
                    }
                    onPeerFrameReceived(peerId, plain.copyOfRange(1, plain.size))
                }
                UDP_MAGIC_FRAG -> {
                    val firstAuth = !st.authenticated
                    st.targetAddr = sender
                    st.authenticated = true
                    if (firstAuth && !tcpPeers.containsKey(peerId)) {
                        onDirectConnected(peerId, JamConnectionKind.DIRECT, "Direct E2EE · UDP P2P")
                    }
                    val frag = runCatching {
                        JamCborCodec.decodePayload<UdpChunkFragmentPayload>(plain.copyOfRange(1, plain.size))
                    }.getOrNull() ?: continue
                    if (frag.fragCount !in 1..UDP_MAX_FRAG_COUNT ||
                        frag.totalLen !in 1..MAX_TCP_FRAME_BYTES ||
                        frag.fragIdx !in 0 until frag.fragCount
                    ) {
                        continue
                    }
                    val key = "$peerId|${frag.streamId}|${frag.offsetBytes}"
                    val now = System.currentTimeMillis()
                    if (udpFragAssembler.size > 512) {
                        udpFragAssembler.entries.removeIf { now - it.value.createdAtMs > 4_000L }
                    }
                    val buf = udpFragAssembler.getOrPut(key) {
                        UdpFragBuffer(frag.totalLen, frag.fragCount, frag.eof, now)
                    }
                    if (buf.parts[frag.fragIdx] == null) {
                        buf.parts[frag.fragIdx] = frag.data
                        buf.received++
                    }
                    if (buf.received >= buf.fragCount) {
                        udpFragAssembler.remove(key)
                        val assembled = ByteArray(buf.totalLen)
                        var pos = 0
                        for (p in buf.parts) {
                            val bytes = p ?: return
                            val copyLen = minOf(bytes.size, assembled.size - pos)
                            if (copyLen > 0) {
                                bytes.copyInto(assembled, pos, 0, copyLen)
                                pos += copyLen
                            }
                        }
                        val fullFrame = JamFrame(
                            seq = 0L,
                            type = JamFrameType.STREAM_DATA,
                            sentAt = now,
                            payload = JamCborCodec.encodePayload(
                                StreamChunkDataPayload(
                                    streamId = frag.streamId,
                                    offsetBytes = frag.offsetBytes,
                                    data = assembled,
                                    eof = frag.eof
                                )
                            )
                        )
                        onPeerFrameReceived(peerId, JamCborCodec.encodeFrame(fullFrame))
                    }
                }
            }
            return
        }
    }

    fun isDirectConnected(peerId: String): Boolean {
        if (tcpPeers.containsKey(peerId)) return true
        return udpPeers[peerId]?.authenticated == true
    }

    fun isTcpConnected(peerId: String): Boolean = tcpPeers.containsKey(peerId)

    fun connectionLabel(peerId: String): String? {
        tcpPeers[peerId]?.let { return if (it.isLan) "Direct E2EE · LAN" else "Direct E2EE · P2P" }
        if (udpPeers[peerId]?.authenticated == true) return "Direct E2EE · UDP P2P"
        return null
    }

    fun sendFrame(peerId: String, frame: JamFrame): Boolean {
        val cbor = JamCborCodec.encodeFrame(frame)
        val tcp = tcpPeers[peerId]
        if (tcp != null) {
            if (tcp.outbound.trySend(cbor).isSuccess) {
                return true
            }
        }
        val udp = udpPeers[peerId]
        val ds = udpSocket
        val target = udp?.targetAddr
        if (udp != null && udp.authenticated && ds != null && target != null) {
            if (frame.type == JamFrameType.STREAM_DATA) {
                val chunk = runCatching { JamCborCodec.decodePayload<StreamChunkDataPayload>(frame.payload) }.getOrNull()
                if (chunk != null && chunk.data.size > UDP_FRAG_BYTES) {
                    val fragCount = (chunk.data.size + UDP_FRAG_BYTES - 1) / UDP_FRAG_BYTES
                    for (i in 0 until fragCount) {
                        val start = i * UDP_FRAG_BYTES
                        val end = minOf(start + UDP_FRAG_BYTES, chunk.data.size)
                        val fragPayload = JamCborCodec.encodePayload(
                            UdpChunkFragmentPayload(
                                streamId = chunk.streamId,
                                offsetBytes = chunk.offsetBytes,
                                totalLen = chunk.data.size,
                                fragIdx = i,
                                fragCount = fragCount,
                                data = chunk.data.copyOfRange(start, end),
                                eof = chunk.eof
                            )
                        )
                        val msg = ByteArray(1 + fragPayload.size).apply {
                            this[0] = UDP_MAGIC_FRAG
                            fragPayload.copyInto(this, 1)
                        }
                        val pace = if ((i + 1) % UDP_PACING_BURST_FRAGS == 0) 1L else 0L
                        if (!udp.outbound.trySend(UdpOutbound(msg, pacePauseMs = pace)).isSuccess) {
                            return false
                        }
                    }
                    return true
                }
            }
            val msg = ByteArray(1 + cbor.size).apply {
                this[0] = UDP_MAGIC_DATA
                cbor.copyInto(this, 1)
            }
            return udp.outbound.trySend(UdpOutbound(msg)).isSuccess
        }
        return false
    }

    fun removePeer(peerId: String) {
        pendingTcpOffers.remove(peerId)
        pendingUdpOffers.remove(peerId)
        udpOfferedPeers.remove(peerId)
        udpPeers.remove(peerId)?.let { closeUdpState(it) }
        tcpPeers.remove(peerId)?.let { closeTcpConn(peerId, it) }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        acceptJob?.cancel()
        udpRecvJob?.cancel()
        runCatching { serverSocket?.close() }
        runCatching { udpSocket?.close() }
        for ((peerId, c) in tcpPeers) closeTcpConn(peerId, c)
        for (u in udpPeers.values) closeUdpState(u)
        tcpPeers.clear()
        udpPeers.clear()
        pendingTcpOffers.clear()
        pendingUdpOffers.clear()
        udpOfferedPeers.clear()
        udpFragAssembler.clear()
    }

    private fun writeTcpPacket(dos: DataOutputStream, bytes: ByteArray, flush: Boolean = true) {
        dos.writeInt(bytes.size)
        dos.write(bytes)
        if (flush) dos.flush()
    }

    private fun readTcpPacket(dis: DataInputStream): ByteArray? {
        val len = runCatching { dis.readInt() }.getOrNull() ?: return null
        if (len <= 0 || len > MAX_TCP_FRAME_BYTES) return null
        val buf = ByteArray(len)
        dis.readFully(buf)
        return buf
    }

    private fun parseHostPort(raw: String): InetSocketAddress? {
        val idx = raw.lastIndexOf(':')
        if (idx <= 0) return null
        val host = raw.substring(0, idx).trim()
        val port = raw.substring(idx + 1).trim().toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535) return null
        return runCatching { InetSocketAddress(InetAddress.getByName(host), port) }.getOrNull()
    }

    private fun parseStunBindingResponse(pkt: ByteArray, expectedTxn: ByteArray): String? {
        if (pkt.size < 20 || expectedTxn.size != 12) return null
        val bb = ByteBuffer.wrap(pkt)
        val msgType = bb.short.toInt() and 0xFFFF
        val msgLen = bb.short.toInt() and 0xFFFF
        val cookie = bb.int
        if (msgType != 0x0101 || cookie != 0x2112A442) return null
        val txn = ByteArray(12)
        bb.get(txn)
        if (!txn.contentEquals(expectedTxn)) return null
        val end = minOf(pkt.size, 20 + msgLen)
        var pos = 20
        while (pos + 4 <= end) {
            val attrType = ((pkt[pos].toInt() and 0xFF) shl 8) or (pkt[pos + 1].toInt() and 0xFF)
            val attrLen = ((pkt[pos + 2].toInt() and 0xFF) shl 8) or (pkt[pos + 3].toInt() and 0xFF)
            val valStart = pos + 4
            if (valStart + attrLen > end) break
            if ((attrType == 0x0020 || attrType == 0x0001) && attrLen >= 8 && pkt[valStart + 1] == 0x01.toByte()) {
                val rawPort = ((pkt[valStart + 2].toInt() and 0xFF) shl 8) or (pkt[valStart + 3].toInt() and 0xFF)
                val port = if (attrType == 0x0020) rawPort xor 0x2112 else rawPort
                val ipBytes = pkt.copyOfRange(valStart + 4, valStart + 8)
                if (attrType == 0x0020) {
                    val cookieBytes = byteArrayOf(0x21, 0x12, 0xA4.toByte(), 0x42)
                    for (i in 0..3) ipBytes[i] = (ipBytes[i].toInt() xor cookieBytes[i].toInt()).toByte()
                }
                val ip = ipBytes.joinToString(".") { (it.toInt() and 0xFF).toString() }
                if (port in 1..65535) return "$ip:$port"
            }
            val padded = (attrLen + 3) and 0xFFFC
            pos = valStart + padded
        }
        return null
    }
}
