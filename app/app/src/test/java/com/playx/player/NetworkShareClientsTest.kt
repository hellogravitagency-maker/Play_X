package com.playx.player

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.playx.player.network.NetworkCredentialStore
import com.playx.player.network.NetworkDiscoveryClient
import com.playx.player.network.NetworkProtocol
import com.playx.player.network.NetworkServerConfig
import com.playx.player.network.NetworkServerRepository
import com.playx.player.network.NetworkShareClients
import com.playx.player.network.buildBasicAuthHeader
import com.playx.player.network.buildSmbStreamUri
import com.playx.player.network.buildWebDavUrl
import com.playx.player.network.parseSmbStreamUri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NetworkShareClientsTest {

    @Test
    fun credentialStoreEncryptsWithAesGcmAndServerRepoStoresNoPlaintext() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keyProvider = NetworkCredentialStore.createSoftwareKeyForTest()
        val id = "srv_test_unit_1"
        val secret = "HiddenPass#2026"
        val cfg = NetworkServerConfig(
            id = id,
            name = "Home SMB",
            protocol = NetworkProtocol.SMB,
            host = "192.168.1.50",
            port = 445,
            share = "Movies",
            username = "alex"
        )
        NetworkServerRepository.saveServer(context, cfg)
        NetworkCredentialStore.storeCredential(context, id, "alex", secret, keyProvider)

        val serverJson = context.getSharedPreferences("gx_network_servers_v1", Context.MODE_PRIVATE)
            .getString("servers_json", "") ?: ""
        assertTrue(serverJson.contains("Home SMB"))
        assertFalse(serverJson.contains(secret))

        val credCipher = context.getSharedPreferences("gx_network_share_creds_v1", Context.MODE_PRIVATE)
            .getString(id, "") ?: ""
        assertFalse(credCipher.isBlank())
        assertFalse(credCipher.contains(secret))

        val loaded = NetworkCredentialStore.loadCredential(context, id, keyProvider)
        assertNotNull(loaded)
        assertEquals("alex", loaded!!.first)
        assertEquals(secret, loaded.second)

        NetworkServerRepository.deleteServer(context, id)
        assertNull(NetworkCredentialStore.loadCredential(context, id, keyProvider))
    }

    @Test
    fun webdavPropfindXmlParserExtractsDirectoriesAndVideos() {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
<d:multistatus xmlns:d="DAV:">
  <d:response>
    <d:href>/dav/</d:href>
    <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat>
  </d:response>
  <d:response>
    <d:href>/dav/Series/</d:href>
    <d:propstat><d:prop><d:displayname>Series</d:displayname><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat>
  </d:response>
  <d:response>
    <d:href>/dav/Movie%20Sample.mp4</d:href>
    <d:propstat><d:prop><d:getcontentlength>8192</d:getcontentlength><d:resourcetype/></d:prop></d:propstat>
  </d:response>
  <d:response>
    <d:href>/dav/readme.txt</d:href>
    <d:propstat><d:prop><d:getcontentlength>12</d:getcontentlength><d:resourcetype/></d:prop></d:propstat>
  </d:response>
</d:multistatus>"""

        val entries = NetworkShareClients.parseWebDavPropfindXml(
            xml = xml,
            requestUrl = "https://nas.local/dav/",
            rootUrl = "https://nas.local/dav"
        )
        assertEquals(2, entries.size)
        assertTrue(entries[0].isDir)
        assertEquals("Series", entries[0].name)
        assertFalse(entries[1].isDir)
        assertEquals("Movie Sample.mp4", entries[1].name)
        assertEquals(8192L, entries[1].sizeBytes)
        assertEquals("https://nas.local/dav/Movie%20Sample.mp4", entries[1].streamUrl)
    }

    @Test
    fun dlnaSsdpDeviceAndDidlParsersWork() {
        val ssdp = "HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.25:8200/root.xml\r\nST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n"
        val loc = NetworkDiscoveryClient.parseSsdpLocation(ssdp)
        assertEquals("http://192.168.1.25:8200/root.xml", loc)

        val devXml = """<root><device>
            <friendlyName>NAS Media DLNA</friendlyName>
            <serviceList><service>
                <serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
                <controlURL>/ctl/ContentDir</controlURL>
            </service></serviceList>
        </device></root>"""
        val srv = NetworkDiscoveryClient.parseUpnpDeviceXml(devXml, loc!!)
        assertNotNull(srv)
        assertEquals("NAS Media DLNA", srv!!.name)
        assertEquals(NetworkProtocol.DLNA, srv.protocol)
        assertEquals("http://192.168.1.25:8200/ctl/ContentDir", srv.share)

        val didl = """<DIDL-Lite>
            <container id="1" parentID="0"><dc:title>Movies</dc:title></container>
            <item id="20" parentID="0">
                <dc:title>Feature Film</dc:title>
                <upnp:class>object.item.videoItem</upnp:class>
                <res protocolInfo="http-get:*:video/x-matroska:*" size="2097152">http://192.168.1.25:8200/item/20.mkv</res>
            </item>
        </DIDL-Lite>"""
        val items = NetworkShareClients.parseDidlLiteXml(didl)
        assertEquals(2, items.size)
        assertTrue(items[0].isDir)
        assertEquals("Movies", items[0].name)
        assertEquals("http://192.168.1.25:8200/item/20.mkv", items[1].streamUrl)
    }

    @Test
    fun mdnsResponseParserExtractsSmbAndWebDav() {
        val inst = NetworkDiscoveryClient.encodeDnsName("StudioNas._smb._tcp.local")
        val target = NetworkDiscoveryClient.encodeDnsName("studionas.local")
        val rr1Name = NetworkDiscoveryClient.encodeDnsName("_smb._tcp.local")
        val pkt = mutableListOf<Byte>()
        pkt.addAll(listOf(0, 0, 0x84.toByte(), 0, 0, 0, 0, 3, 0, 0, 0, 0))
        // PTR
        pkt.addAll(rr1Name.toList())
        pkt.addAll(listOf(0, 12, 0, 1, 0, 0, 0, 120))
        pkt.add(((inst.size shr 8) and 0xFF).toByte()); pkt.add((inst.size and 0xFF).toByte())
        pkt.addAll(inst.toList())
        // SRV
        pkt.addAll(inst.toList())
        pkt.addAll(listOf(0, 33, 0, 1, 0, 0, 0, 120))
        val srvLen = 6 + target.size
        pkt.add(((srvLen shr 8) and 0xFF).toByte()); pkt.add((srvLen and 0xFF).toByte())
        pkt.addAll(listOf(0, 0, 0, 0, 0x01, 0xBD.toByte())) // port 445
        pkt.addAll(target.toList())
        // A
        pkt.addAll(target.toList())
        pkt.addAll(listOf(0, 1, 0, 1, 0, 0, 0, 120, 0, 4, 192.toByte(), 168.toByte(), 1, 88))

        val servers = NetworkDiscoveryClient.parseMdnsResponse(pkt.toByteArray())
        assertEquals(1, servers.size)
        assertEquals(NetworkProtocol.SMB, servers[0].protocol)
        assertEquals("StudioNas", servers[0].name)
        assertEquals("192.168.1.88", servers[0].host)
        assertEquals(445, servers[0].port)
    }

    @Test
    fun smbUriAndWebDavHelpersRoundtripCleanly() {
        val rawUri = buildSmbStreamUri("srv_1", "Media Share", "Sci-Fi/Arrival (2016).mkv")
        val parsed = parseSmbStreamUri(Uri.parse(rawUri))
        assertEquals(Triple("srv_1", "Media Share", "Sci-Fi\\Arrival (2016).mkv"), parsed)

        val davUrl = buildWebDavUrl(
            NetworkServerConfig("d1", "Dav", NetworkProtocol.WEBDAV, "nas.local", 8443, "/videos", true, "u"),
            "clips/demo.mp4"
        )
        assertEquals("https://nas.local:8443/videos/clips/demo.mp4", davUrl)
        assertTrue(buildBasicAuthHeader("alex", "pw")!!.startsWith("Basic "))
    }
}
