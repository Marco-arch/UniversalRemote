package br.com.universalremote

import br.com.universalremote.core.*
import org.junit.Assert.*
import org.junit.Test

class DiscoveryTest {
    private val host = "192.168.1.30"
    private val ad = Advertisement(host, "http://$host:8009/description.xml")
    private fun packet(location: String = ad.location) = "HTTP/1.1 200 OK\r\nST: ${DiscoveryParser.DIAL}\r\nLOCATION: $location\r\n\r\n"
    private fun xml(model: String = "<modelName>Fire TV Stick 4K</modelName>", manufacturer: String = "Amazon", name: String = "Sala") =
        "<root><device><manufacturer>$manufacturer</manufacturer><friendlyName>$name</friendlyName>$model<UDN>uuid:fire-1</UDN></device></root>"

    @Test fun `accepts DIAL case insensitive headers`() {
        assertEquals(ad, DiscoveryParser.advertisement(packet().replace("LOCATION", "location"), host))
    }
    @Test fun `rejects location on another host or outside LAN`() {
        listOf("http://8.8.8.8/x", "http://192.168.1.31/x", "https://$host/x", "http://user@$host/x", "http://$host:0/x", "http://$host:65536/x").forEach {
            assertNull(DiscoveryParser.advertisement(packet(it), host))
        }
        assertNull(DiscoveryParser.advertisement(packet(), "8.8.8.8"))
    }
    @Test fun `ignores malformed packet but accepts ssdp and dial`() {
        assertNull(DiscoveryParser.advertisement("garbage", host))
        assertNotNull(DiscoveryParser.advertisement(packet().replace(DiscoveryParser.DIAL, "ssdp:all"), host))
    }
    @Test fun `extracts advertised model without inventing OS`() {
        val device = DiscoveryParser.device(ad, xml())!!
        assertEquals("Fire TV Stick 4K", device.model)
        assertEquals("Sala", device.name)
        assertEquals("firetv", device.system)
    }
    @Test fun `missing model has explicit fallback`() {
        val device = DiscoveryParser.device(ad, xml(model = "", name = "Fire TV"))!!
        assertEquals("Smart TV — modelo não identificado", device.modelLabel)
    }
    @Test fun `accepts TCL and other TV vendors`() {
        val tcl = DiscoveryParser.device(ad, xml(manufacturer = "TCL", model = "<modelName>55P715</modelName>", name = "Smart TV TCL"))!!
        assertEquals("Smart TV TCL", tcl.name)
        assertEquals("55P715", tcl.model)
        assertEquals("tcl", tcl.system)

        val samsung = DiscoveryParser.device(ad, xml(manufacturer = "Samsung", model = "<modelName>QLED</modelName>", name = "TV Sala"))!!
        assertEquals("TV Sala", samsung.name)
    }
    @Test fun `accepts Amazon AFT model and supplies ID fallback`() {
        val device = DiscoveryParser.device(ad, xml("<modelName>AFTMM</modelName>").replace("<UDN>uuid:fire-1</UDN>", ""))!!
        assertEquals("tv:$host", device.id)
    }
    @Test fun `rejects XML external entity payload and oversized descriptions`() {
        assertNull(DiscoveryParser.device(ad, "<!DOCTYPE root [<!ENTITY file SYSTEM 'file:///secret'>]>" + xml()))
        assertNull(DiscoveryParser.device(ad, " ".repeat(131073)))
    }
    @Test fun `deduplicates by stable ID and host retaining metadata`() {
        val original = FireDevice("uuid:1", host, "Sala", "Fire TV")
        val moved = original.copy(host = "192.168.1.31", model = null)
        val duplicate = moved.copy(id = "other")
        val devices = deduplicate(listOf(original, moved, duplicate))
        assertEquals(1, devices.size)
        assertEquals("Fire TV", devices.single().model)
        assertEquals(moved.host, devices.single().host)
    }
    @Test fun `rejects malformed and public addresses`() {
        listOf("127.0.0.1", "192.168.1.256", "hostname", "10.0.1", "172.32.1.1", "192.168.1.-1").forEach { assertFalse(DiscoveryParser.isLocalIpv4(it)) }
        listOf("10.1.2.3", "172.16.2.3", "192.168.1.1").forEach { assertTrue(DiscoveryParser.isLocalIpv4(it)) }
    }
}
