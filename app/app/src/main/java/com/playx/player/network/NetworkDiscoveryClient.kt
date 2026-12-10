package com.playx.player.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Discovers LAN SMB, WebDAV, and DLNA/UPnP servers using SSDP (UPnP MediaServer),
 * UDP mDNS PTR queries (`_smb._tcp.local`, `_webdav._tcp.local`, `_webdavs._tcp.local`),
 * and Android [NsdManager].
 */
object NetworkDiscoveryClient {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .build()

    suspend fun discoverLanServers(
        context: Context,
        timeoutMs: Long = 2_200L
    ): List<DiscoveredServer> = withContext(Dispatchers.IO) {
        val found = ConcurrentHashMap<String, DiscoveredServer>()
        fun addServer(srv: DiscoveredServer) {
            found["${srv.protocol.name}|${srv.host.lowercase()}|${srv.port}"] = srv
        }

        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = runCatching { wifi?.createMulticastLock("gx_lan_discover") }.getOrNull()
        runCatching { lock?.setReferenceCounted(false); lock?.acquire() }

        val nsd = runCatching {
            context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
        }.getOrNull()
        val listeners = mutableListOf<NsdManager.DiscoveryListener>()
        if (nsd != null) {
            listOf("_smb._tcp.", "_webdav._tcp.", "_webdavs._tcp.").forEach { svcType ->
                val l = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(regType: String?) {}
                    override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                        val proto = if (svcType.contains("webdav")) NetworkProtocol.WEBDAV else NetworkProtocol.SMB
                        val tls = svcType.contains("webdavs")
                        runCatching {
                            @Suppress("DEPRECATION")
                            nsd.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                                override fun onResolveFailed(si: NsdServiceInfo?, err: Int) {}
                                override fun onServiceResolved(resolved: NsdServiceInfo) {
                                    @Suppress("DEPRECATION")
                                    val host = resolved.host?.hostAddress ?: return
                                    val port = if (resolved.port > 0) resolved.port else proto.resolvedDefaultPort(tls)
                                    addServer(
                                        DiscoveredServer(
                                            name = resolved.serviceName.ifBlank { host },
                                            protocol = proto,
                                            host = host,
                                            port = port,
                                            useTls = tls
                                        )
                                    )
                                }
                            })
                        }
                    }
                    override fun onServiceLost(serviceInfo: NsdServiceInfo?) {}
                    override fun onDiscoveryStopped(serviceType: String?) {}
                    override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {}
                    override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
                }
                if (runCatching { nsd.discoverServices(svcType, NsdManager.PROTOCOL_DNS_SD, l) }.isSuccess) {
                    listeners.add(l)
                }
            }
        }

        try {
            discoverSsdp(timeoutMs / 2).forEach(::addServer)
            discoverMdnsUdp(timeoutMs / 2).forEach(::addServer)
        } finally {
            listeners.forEach { l -> runCatching { nsd?.stopServiceDiscovery(l) } }
            runCatching { if (lock?.isHeld == true) lock.release() }
        }
        found.values.sortedWith(compareBy({ it.protocol.ordinal }, { it.name.lowercase() }))
    }

    private fun discoverSsdp(windowMs: Long): List<DiscoveredServer> {
        val locations = LinkedHashSet<String>()
        runCatching {
            DatagramSocket().use { sock ->
                sock.soTimeout = 250
                val payload = (
                    "M-SEARCH * HTTP/1.1\r\n" +
                        "HOST: 239.255.255.250:1900\r\n" +
                        "MAN: \"ssdp:discover\"\r\n" +
                        "MX: 2\r\n" +
                        "ST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n"
                    ).toByteArray(Charsets.UTF_8)
                val dest = InetAddress.getByName("239.255.255.250")
                sock.send(DatagramPacket(payload, payload.size, dest, 1900))
                val buf = ByteArray(4096)
                val deadline = System.currentTimeMillis() + windowMs.coerceAtLeast(300L)
                while (System.currentTimeMillis() < deadline) {
                    val pkt = DatagramPacket(buf, buf.size)
                    val got = runCatching { sock.receive(pkt); true }.getOrDefault(false)
                    if (!got) break
                    val raw = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                    parseSsdpLocation(raw)?.let { locations.add(it) }
                }
            }
        }
        return locations.mapNotNull { loc ->
            runCatching {
                val req = Request.Builder().url(loc).get().build()
                httpClient.newCall(req).execute().use { resp ->
                    val xml = resp.body?.string() ?: return@use null
                    parseUpnpDeviceXml(xml, loc)
                }
            }.getOrNull()
        }
    }

    private fun discoverMdnsUdp(windowMs: Long): List<DiscoveredServer> {
        val out = mutableListOf<DiscoveredServer>()
        runCatching {
            DatagramSocket().use { sock ->
                sock.soTimeout = 250
                val mdnsAddr = InetAddress.getByName("224.0.0.251")
                listOf("_smb._tcp.local", "_webdav._tcp.local", "_webdavs._tcp.local").forEach { svc ->
                    val query = buildMdnsPtrQuery(svc)
                    sock.send(DatagramPacket(query, query.size, mdnsAddr, 5353))
                }
                val buf = ByteArray(4096)
                val deadline = System.currentTimeMillis() + windowMs.coerceAtLeast(300L)
                while (System.currentTimeMillis() < deadline) {
                    val pkt = DatagramPacket(buf, buf.size)
                    val got = runCatching { sock.receive(pkt); true }.getOrDefault(false)
                    if (!got) break
                    val bytes = pkt.data.copyOf(pkt.length)
                    parseMdnsResponse(bytes).forEach { srv ->
                        val resolved = if (srv.host.isBlank()) {
                            srv.copy(host = pkt.address?.hostAddress.orEmpty())
                        } else {
                            srv
                        }
                        if (resolved.host.isNotBlank()) out.add(resolved)
                    }
                }
            }
        }
        return out
    }

    fun parseSsdpLocation(raw: String): String? {
        var mediaServer = false
        var location: String? = null
        for (line in raw.lineSequence()) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val key = line.substring(0, idx).trim().lowercase()
            val value = line.substring(idx + 1).trim()
            when (key) {
                "location" -> location = value
                "st", "nt", "usn" -> {
                    if (value.contains("MediaServer") || value.contains("ContentDirectory")) {
                        mediaServer = true
                    }
                }
            }
        }
        return if (mediaServer) location else null
    }

    fun parseUpnpDeviceXml(xml: String, locationUrl: String): DiscoveredServer? {
        val name = extractXmlBlocks(xml, "friendlyName").firstOrNull()
            ?.let(::xmlUnescape)?.trim()?.takeIf { it.isNotEmpty() } ?: "DLNA Media Server"
        val origin = originOfUrl(locationUrl)
        val baseDir = locationUrl.substringBeforeLast('/', origin)
        var controlUrl = ""
        for (svc in extractXmlBlocks(xml, "service")) {
            val st = extractXmlBlocks(svc, "serviceType").firstOrNull().orEmpty()
            if (st.contains("ContentDirectory")) {
                val ctrl = extractXmlBlocks(svc, "controlURL").firstOrNull()?.let(::xmlUnescape)?.trim().orEmpty()
                if (ctrl.isNotEmpty()) {
                    controlUrl = when {
                        ctrl.startsWith("http://") || ctrl.startsWith("https://") -> ctrl
                        ctrl.startsWith("/") -> "$origin$ctrl"
                        else -> "$baseDir/$ctrl"
                    }
                    break
                }
            }
        }
        if (controlUrl.isEmpty()) return null
        val (host, port) = parseHostAndPort(locationUrl, 1900)
        return DiscoveredServer(
            name = name,
            protocol = NetworkProtocol.DLNA,
            host = host,
            port = port,
            share = controlUrl,
            useTls = locationUrl.startsWith("https://")
        )
    }

    fun buildMdnsPtrQuery(service: String): ByteArray {
        val nameBytes = encodeDnsName(service)
        return byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0) +
            nameBytes +
            byteArrayOf(0, 0x0C, 0, 0x01)
    }

    fun encodeDnsName(name: String): ByteArray {
        val out = mutableListOf<Byte>()
        for (label in name.split('.').filter { it.isNotEmpty() }) {
            val bytes = label.toByteArray(Charsets.UTF_8)
            out.add(bytes.size.toByte())
            bytes.forEach { out.add(it) }
        }
        out.add(0)
        return out.toByteArray()
    }

    fun parseMdnsResponse(pkt: ByteArray): List<DiscoveredServer> {
        if (pkt.size < 12) return emptyList()
        val qdCount = u16(pkt, 4)
        val totalRr = u16(pkt, 6) + u16(pkt, 8) + u16(pkt, 10)
        val cursor = intArrayOf(12)
        repeat(qdCount) {
            if (readDnsName(pkt, cursor) == null || cursor[0] + 4 > pkt.size) return emptyList()
            cursor[0] += 4
        }

        val ptrs = mutableListOf<Pair<String, String>>()
        val srvs = mutableMapOf<String, Pair<Int, String>>()
        val addrs = mutableMapOf<String, String>()

        repeat(totalRr) {
            val name = readDnsName(pkt, cursor) ?: return@repeat
            val pos = cursor[0]
            if (pos + 10 > pkt.size) return@repeat
            val rtype = u16(pkt, pos)
            val rdlen = u16(pkt, pos + 8)
            cursor[0] = pos + 10
            val rdataStart = cursor[0]
            if (rdataStart + rdlen > pkt.size) return@repeat
            when (rtype) {
                12 -> {
                    val rpos = intArrayOf(rdataStart)
                    val inst = readDnsName(pkt, rpos)
                    if (inst != null) ptrs.add(name.lowercase() to inst)
                }
                33 -> if (rdlen >= 6) {
                    val port = u16(pkt, rdataStart + 4)
                    val rpos = intArrayOf(rdataStart + 6)
                    val target = readDnsName(pkt, rpos)
                    if (target != null) srvs[name.lowercase()] = port to target
                }
                1 -> if (rdlen == 4) {
                    val ip = (0 until 4).joinToString(".") { (pkt[rdataStart + it].toInt() and 0xFF).toString() }
                    addrs[name.lowercase()] = ip
                }
            }
            cursor[0] = rdataStart + rdlen
        }

        return ptrs.mapNotNull { (svcType, inst) ->
            val (proto, tls) = when {
                svcType.startsWith("_smb._tcp") -> NetworkProtocol.SMB to false
                svcType.startsWith("_webdavs._tcp") -> NetworkProtocol.WEBDAV to true
                svcType.startsWith("_webdav._tcp") -> NetworkProtocol.WEBDAV to false
                else -> return@mapNotNull null
            }
            val srv = srvs[inst.lowercase()]
            val port = srv?.first ?: proto.resolvedDefaultPort(tls)
            val target = srv?.second ?: inst
            val host = addrs[target.lowercase()] ?: target.trimEnd('.')
            DiscoveredServer(
                name = inst.substringBefore("._").ifBlank { host },
                protocol = proto,
                host = host,
                port = port,
                useTls = tls
            )
        }
    }

    private fun readDnsName(pkt: ByteArray, cursor: IntArray): String? {
        val labels = mutableListOf<String>()
        var pos = cursor[0]
        var jumped = false
        var jumps = 0
        while (pos < pkt.size && jumps < 16) {
            val len = pkt[pos].toInt() and 0xFF
            if (len == 0) {
                if (!jumped) cursor[0] = pos + 1
                return labels.joinToString(".")
            }
            if ((len and 0xC0) == 0xC0) {
                if (pos + 1 >= pkt.size) return null
                val ptr = ((len and 0x3F) shl 8) or (pkt[pos + 1].toInt() and 0xFF)
                if (!jumped) cursor[0] = pos + 2
                pos = ptr
                jumped = true
                jumps++
            } else {
                if (pos + 1 + len > pkt.size) return null
                labels.add(String(pkt, pos + 1, len, Charsets.UTF_8))
                pos += 1 + len
                if (!jumped) cursor[0] = pos
            }
        }
        return null
    }

    private fun u16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)
}
