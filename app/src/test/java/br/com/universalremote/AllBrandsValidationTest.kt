package br.com.universalremote

import br.com.universalremote.core.Advertisement
import br.com.universalremote.core.DiscoveryParser
import org.junit.Assert.*
import org.junit.Test

class AllBrandsValidationTest {

    private fun createAd(host: String = "192.168.0.50", port: Int = 8080) =
        Advertisement(host, "http://$host:$port/description.xml")

    @Test
    fun `validate Toshiba VIDAA TV detection`() {
        // Real descriptor snippet from Toshiba 65C350NS
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
                <device>
                    <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
                    <friendlyName>Toshiba Smart TV</friendlyName>
                    <manufacturer>Toshiba</manufacturer>
                    <modelName>65C350NS</modelName>
                    <UDN>uuid:toshiba-c350-vidaa</UDN>
                    <customConfig transport_protocol="3290" brand="tos" macWifi="e03ecbe64314" macEthernet="c408269de948" />
                </device>
            </root>
        """.trimIndent()

        val device = DiscoveryParser.device(createAd("192.168.0.102", 18400), xml)
        assertNotNull("Toshiba TV must be parsed", device)
        assertEquals("Toshiba Smart TV", device!!.name)
        assertEquals("65C350NS", device.model)
        assertEquals("vidaa", device.system)
        assertEquals("tos", device.brand)
        assertEquals("e0:3e:cb:e6:43:14", device.mac)
    }

    @Test
    fun `validate Hisense VIDAA TV detection`() {
        val xml = """
            <root>
                <device>
                    <friendlyName>Hisense 4K TV</friendlyName>
                    <manufacturer>Hisense</manufacturer>
                    <modelName>55U7G</modelName>
                    <UDN>uuid:hisense-vidaa-1</UDN>
                    <customConfig transport_protocol="3290" brand="his" macWifi="f0123456789a" />
                </device>
            </root>
        """.trimIndent()

        val device = DiscoveryParser.device(createAd("192.168.0.105", 18400), xml)
        assertNotNull(device)
        assertEquals("Hisense 4K TV", device!!.name)
        assertEquals("55U7G", device.model)
        assertEquals("vidaa", device.system)
        assertEquals("his", device.brand)
        assertEquals("f0:12:34:56:78:9a", device.mac)
    }

    @Test
    fun `validate Samsung Tizen TV detection`() {
        val xml = """
            <root>
                <device>
                    <friendlyName>[TV] Samsung QLED 65</friendlyName>
                    <manufacturer>Samsung Electronics</manufacturer>
                    <modelName>QN65Q60A</modelName>
                    <modelDescription>Samsung TV SEC_HHP_TV</modelDescription>
                    <UDN>uuid:samsung-qled-1234</UDN>
                </device>
            </root>
        """.trimIndent()

        val device = DiscoveryParser.device(createAd("192.168.0.110", 8001), xml)
        assertNotNull(device)
        assertEquals("[TV] Samsung QLED 65", device!!.name)
        assertEquals("QN65Q60A", device.model)
        assertEquals("samsung", device.system)
        assertEquals("samsung", device.brand)
    }

    @Test
    fun `validate LG webOS TV detection`() {
        val xml = """
            <root>
                <device>
                    <friendlyName>LG OLED C1</friendlyName>
                    <manufacturer>LG Electronics</manufacturer>
                    <modelName>OLED55C1PUB</modelName>
                    <modelDescription>LG webOS TV</modelDescription>
                    <UDN>uuid:lg-webos-5678</UDN>
                </device>
            </root>
        """.trimIndent()

        val device = DiscoveryParser.device(createAd("192.168.0.115", 3000), xml)
        assertNotNull(device)
        assertEquals("LG OLED C1", device!!.name)
        assertEquals("OLED55C1PUB", device.model)
        assertEquals("lg", device.system)
        assertEquals("lg", device.brand)
    }

    @Test
    fun `validate Roku TV detection`() {
        val xml = """
            <root>
                <device>
                    <friendlyName>TCL Roku TV Sala</friendlyName>
                    <manufacturer>Roku</manufacturer>
                    <modelName>50S425</modelName>
                    <UDN>uuid:roku-ecp-999</UDN>
                </device>
            </root>
        """.trimIndent()

        val device = DiscoveryParser.device(createAd("192.168.0.120", 8060), xml)
        assertNotNull(device)
        assertEquals("TCL Roku TV Sala", device!!.name)
        assertEquals("50S425", device.model)
        assertEquals("roku", device.system)
        assertEquals("roku", device.brand)
    }

    @Test
    fun `validate TCL Android TV detection`() {
        val xml = """
            <root>
                <device>
                    <friendlyName>TCL Smart TV</friendlyName>
                    <manufacturer>TCL</manufacturer>
                    <modelName>55P715</modelName>
                    <UDN>uuid:tcl-android-333</UDN>
                </device>
            </root>
        """.trimIndent()

        val device = DiscoveryParser.device(createAd("192.168.0.125"), xml)
        assertNotNull(device)
        assertEquals("TCL Smart TV", device!!.name)
        assertEquals("55P715", device.model)
        assertEquals("tcl", device.system)
        assertEquals("tcl", device.brand)
    }

    @Test
    fun `validate Sony Bravia TV detection`() {
        val xml = """
            <root>
                <device>
                    <friendlyName>BRAVIA 4K VH2</friendlyName>
                    <manufacturer>Sony Corporation</manufacturer>
                    <modelName>KD-55X80J</modelName>
                    <UDN>uuid:sony-bravia-777</UDN>
                </device>
            </root>
        """.trimIndent()

        val device = DiscoveryParser.device(createAd("192.168.0.130"), xml)
        assertNotNull(device)
        assertEquals("BRAVIA 4K VH2", device!!.name)
        assertEquals("KD-55X80J", device.model)
        assertEquals("sony", device.system)
        assertEquals("sony", device.brand)
    }

    @Test
    fun `validate Philips TV detection`() {
        val xml = """
            <root>
                <device>
                    <friendlyName>Philips Ambilight TV</friendlyName>
                    <manufacturer>TP Vision Philips</manufacturer>
                    <modelName>55PUS8807</modelName>
                    <UDN>uuid:philips-ambilight-888</UDN>
                </device>
            </root>
        """.trimIndent()

        val device = DiscoveryParser.device(createAd("192.168.0.135"), xml)
        assertNotNull(device)
        assertEquals("Philips Ambilight TV", device!!.name)
        assertEquals("55PUS8807", device.model)
        assertEquals("philips", device.system)
        assertEquals("philips", device.brand)
    }

    @Test
    fun `validate Panasonic TV detection`() {
        val xml = """
            <root>
                <device>
                    <friendlyName>VIERA Panasonic</friendlyName>
                    <manufacturer>Panasonic</manufacturer>
                    <modelName>TH-55JZ1000</modelName>
                    <UDN>uuid:panasonic-viera-444</UDN>
                </device>
            </root>
        """.trimIndent()

        val device = DiscoveryParser.device(createAd("192.168.0.140"), xml)
        assertNotNull(device)
        assertEquals("VIERA Panasonic", device!!.name)
        assertEquals("TH-55JZ1000", device.model)
        assertEquals("panasonic", device.system)
        assertEquals("panasonic", device.brand)
    }

    @Test
    fun `validate Amazon Fire TV detection`() {
        val xml = """
            <root>
                <device>
                    <friendlyName>Fire TV Sala</friendlyName>
                    <manufacturer>Amazon</manufacturer>
                    <modelName>AFTMM</modelName>
                    <UDN>uuid:amazon-aftmm-111</UDN>
                </device>
            </root>
        """.trimIndent()

        val device = DiscoveryParser.device(createAd("192.168.0.145"), xml)
        assertNotNull(device)
        assertEquals("Fire TV Sala", device!!.name)
        assertEquals("AFTMM", device.model)
        assertEquals("firetv", device.system)
        assertEquals("amazon", device.brand)
    }
}
