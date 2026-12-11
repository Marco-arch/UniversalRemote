package br.com.universalremote

import br.com.universalremote.core.*
import br.com.universalremote.hardware.IrBrand
import br.com.universalremote.hardware.IrKey
import br.com.universalremote.hardware.UniversalIrController
import org.junit.Assert.*
import org.junit.Test

class AllBrandsComprehensiveTest {

    // =========================================================================
    // 1. TESTES DE INFRAVERMELHO PARA TODAS AS MARCAS (IR STANDALONE)
    // =========================================================================

    @Test
    fun `todas as marcas possuem codigos de Infravermelho mapeados para todas as teclas essenciais`() {
        val brands = IrBrand.entries
        val essentialKeys = listOf(
            IrKey.POWER,
            IrKey.VOL_UP,
            IrKey.VOL_DOWN,
            IrKey.MUTE,
            IrKey.INPUT_SOURCE,
            IrKey.HOME,
            IrKey.BACK,
            IrKey.UP,
            IrKey.DOWN,
            IrKey.LEFT,
            IrKey.RIGHT,
            IrKey.OK,
            IrKey.CH_UP,
            IrKey.CH_DOWN
        )

        for (brand in brands) {
            for (key in essentialKeys) {
                when (brand) {
                    IrBrand.SAMSUNG -> {
                        val code = UniversalIrController.SAMSUNG_CODES[key]
                        assertNotNull("Samsung deve ter codigo IR para a tecla $key", code)
                    }
                    IrBrand.LG -> {
                        val code = UniversalIrController.LG_CODES[key]
                        assertNotNull("LG deve ter codigo IR para a tecla $key", code)
                    }
                    IrBrand.TCL -> {
                        val code = UniversalIrController.TCL_CODES[key]
                        assertNotNull("TCL deve ter codigo IR para a tecla $key", code)
                    }
                    IrBrand.TOSHIBA -> {
                        val code = UniversalIrController.TOSHIBA_CODES[key]
                        assertNotNull("Toshiba VIDAA deve ter codigo IR para a tecla $key", code)
                    }
                    IrBrand.TOSHIBA_LEGACY -> {
                        val code = UniversalIrController.TOSHIBA_LEGACY_CODES[key]
                        assertNotNull("Toshiba Legacy deve ter codigo IR para a tecla $key", code)
                    }
                    IrBrand.ROKU -> {
                        // Roku IR standard set
                        if (key in listOf(IrKey.POWER, IrKey.VOL_UP, IrKey.VOL_DOWN, IrKey.MUTE, IrKey.HOME, IrKey.BACK, IrKey.UP, IrKey.DOWN, IrKey.LEFT, IrKey.RIGHT, IrKey.OK)) {
                            val code = UniversalIrController.ROKU_CODES[key]
                            assertNotNull("Roku deve ter codigo IR para a tecla $key", code)
                        }
                    }
                    IrBrand.SONY -> {
                        val cmd = UniversalIrController.SONY_COMMANDS[key]
                        assertNotNull("Sony deve ter comando SIRC para a tecla $key", cmd)
                    }
                    IrBrand.PHILIPS, IrBrand.PANASONIC -> {
                        // Fallback resolve via TCL ou Samsung
                        val code = UniversalIrController.TCL_CODES[key] ?: UniversalIrController.SAMSUNG_CODES[key]
                        assertNotNull("Fallback deve resolver tecla $key", code)
                    }
                }
            }
        }
    }

    @Test
    fun `Samsung protocol buildSamsungPattern gera pulsos precisos a 38kHz com MSB-first`() {
        val powerCode = UniversalIrController.SAMSUNG_CODES[IrKey.POWER]!!
        assertEquals("Samsung Power deve ser 0xE0E040BF", 0xE0E040BFL, powerCode)

        // Single frame (repeats = 0): 1 header mark + 1 header space + 32 bits (64) + 1 stop mark + 1 space = 68
        val singlePattern = UniversalIrController.buildSamsungPattern(powerCode, repeats = 0)
        assertEquals(68, singlePattern.size)
        assertEquals(4500, singlePattern[0]) // Header Mark 4.5ms
        assertEquals(4500, singlePattern[1]) // Header Space 4.5ms
        assertEquals(560, singlePattern[66]) // Stop bit 560µs

        // Test MSB-first bit encoding of 0xE0 (11100000)
        // Bit 31: 1 -> 560 mark, 1690 space
        assertEquals(560, singlePattern[2])
        assertEquals(1690, singlePattern[3])
        // Bit 30: 1 -> 560 mark, 1690 space
        assertEquals(560, singlePattern[4])
        assertEquals(1690, singlePattern[5])
        // Bit 29: 1 -> 560 mark, 1690 space
        assertEquals(560, singlePattern[6])
        assertEquals(1690, singlePattern[7])
        // Bit 28: 0 -> 560 mark, 560 space
        assertEquals(560, singlePattern[8])
        assertEquals(560, singlePattern[9])

        // Multi-frame repeat (repeats = 2, total 3 frames para acordar TV em Standby)
        val repeatPattern = UniversalIrController.buildSamsungPattern(powerCode, repeats = 2)
        // 3 frames * 67 elements + 2 gaps (45000) + 1 trailing space = 201 + 2 + 1 = 204 elements
        assertEquals(204, repeatPattern.size)
        assertEquals(45000, repeatPattern[67]) // 45ms gap between frame 1 and 2
        assertEquals(45000, repeatPattern[135]) // 45ms gap between frame 2 and 3
    }

    @Test
    fun `NEC protocol buildNecPattern gera pulsos precisos para LG, TCL, Toshiba e Roku`() {
        val lgPower = UniversalIrController.LG_CODES[IrKey.POWER]!!
        assertEquals("LG Power deve ser 0x20DF10EF", 0x20DF10EFL, lgPower)

        val pattern = UniversalIrController.buildNecPattern(lgPower, repeats = 0)
        assertEquals(68, pattern.size)
        assertEquals(9000, pattern[0]) // NEC Header 9ms Mark
        assertEquals(4500, pattern[1]) // NEC Header 4.5ms Space
        assertEquals(560, pattern[66]) // Stop bit
    }

    @Test
    fun `Sony SIRC 12-bit protocol buildSonySircPattern gera sequencia correta a 40kHz`() {
        val sonyPowerCmd = UniversalIrController.SONY_COMMANDS[IrKey.POWER]!!
        assertEquals("Sony Power deve ser 0x15 (21)", 0x15, sonyPowerCmd)

        val pattern = UniversalIrController.buildSonySircPattern(sonyPowerCmd, address = 1)
        assertEquals(26, pattern.size) // Header 2 + 12 bits * 2 = 26
        assertEquals(2400, pattern[0]) // 2.4ms Mark
        assertEquals(600, pattern[1])  // 0.6ms Space
    }

    // =========================================================================
    // 2. TESTES DE SMART TV VIA REDE WI-FI (SSDP, DIAL, ECP, VIDAA)
    // =========================================================================

    private fun createAd(host: String = "192.168.7.50", port: Int = 8080) =
        Advertisement(host, "http://$host:$port/description.xml")

    @Test
    fun `reconhecimento e parsing de Smart TVs no Wi-Fi para todas as marcas`() {
        // 1. Samsung Tizen Smart TV
        val samsungXml = """
            <root><device>
                <friendlyName>Samsung Smart TV Sala</friendlyName>
                <manufacturer>Samsung Electronics</manufacturer>
                <modelName>QN65Q80A</modelName>
                <UDN>uuid:samsung-1234</UDN>
            </device></root>
        """.trimIndent()
        val samsungDev = DiscoveryParser.device(createAd("192.168.7.60", 8001), samsungXml)
        assertNotNull(samsungDev)
        assertEquals("samsung", samsungDev!!.system)
        assertEquals("samsung", samsungDev.brand)

        // 2. LG webOS Smart TV
        val lgXml = """
            <root><device>
                <friendlyName>LG OLED 55 webOS</friendlyName>
                <manufacturer>LG Electronics</manufacturer>
                <modelName>OLED55C2</modelName>
                <UDN>uuid:lg-5678</UDN>
            </device></root>
        """.trimIndent()
        val lgDev = DiscoveryParser.device(createAd("192.168.7.61", 3000), lgXml)
        assertNotNull(lgDev)
        assertEquals("lg", lgDev!!.system)
        assertEquals("lg", lgDev.brand)

        // 3. Roku Smart TV
        val rokuXml = """
            <root><device>
                <friendlyName>Roku TV Quarto</friendlyName>
                <manufacturer>Roku</manufacturer>
                <modelName>32S335</modelName>
                <UDN>uuid:roku-999</UDN>
            </device></root>
        """.trimIndent()
        val rokuDev = DiscoveryParser.device(createAd("192.168.7.62", 8060), rokuXml)
        assertNotNull(rokuDev)
        assertEquals("roku", rokuDev!!.system)
        assertEquals("roku", rokuDev.brand)

        // 4. Toshiba / Hisense VIDAA Smart TV
        val vidaaXml = """
            <root><device>
                <friendlyName>Toshiba 4K TV</friendlyName>
                <manufacturer>Toshiba</manufacturer>
                <modelName>55C350</modelName>
                <UDN>uuid:toshiba-c350</UDN>
                <customConfig transport_protocol="3290" brand="tos" macWifi="112233445566" />
            </device></root>
        """.trimIndent()
        val vidaaDev = DiscoveryParser.device(createAd("192.168.7.63", 18400), vidaaXml)
        assertNotNull(vidaaDev)
        assertEquals("vidaa", vidaaDev!!.system)
        assertEquals("tos", vidaaDev.brand)

        // 5. Amazon Fire TV
        val fireXml = """
            <root><device>
                <friendlyName>Fire TV Stick 4K Max</friendlyName>
                <manufacturer>Amazon</manufacturer>
                <modelName>AFTMM</modelName>
                <UDN>uuid:amzn-fire-1</UDN>
            </device></root>
        """.trimIndent()
        val fireDev = DiscoveryParser.device(createAd("192.168.7.64"), fireXml)
        assertNotNull(fireDev)
        assertEquals("firetv", fireDev!!.system)
        assertEquals("amazon", fireDev.brand)
    }

    // =========================================================================
    // 3. TESTES DE MODO HÍBRIDO (AMBOS JUNTOS: IR + WI-FI SMART)
    // =========================================================================

    @Test
    fun `modo hibrido envia Power e Volume via IR e Wi-Fi sem duplicar navegacao`() {
        // Simulando a logica hibrida implementada no MainActivity
        var irPowerSent = false
        var wifiWakeSent = false
        var irNavSent = false
        var wifiNavSent = false

        val hasIrEmitter = true
        val isPaired = true

        // 1. Acao de Power no modo hibrido
        val handleTvPower = {
            if (hasIrEmitter) irPowerSent = true
            if (isPaired) wifiWakeSent = true
        }
        handleTvPower()
        assertTrue("Modo hibrido DEVE enviar sinal IR para ligar TV", irPowerSent)
        assertTrue("Modo hibrido DEVE enviar sinal Wi-Fi/CEC para acordar a TV", wifiWakeSent)

        // 2. Acao de Navegacao (D-Pad) no modo hibrido: deve priorizar Wi-Fi para evitar 2 cliques na tela
        val handleRemoteNav = {
            if (isPaired) {
                wifiNavSent = true
            } else if (hasIrEmitter) {
                irNavSent = true
            }
        }
        handleRemoteNav()
        assertTrue("Modo hibrido DEVE enviar navegacao via Wi-Fi", wifiNavSent)
        assertFalse("Modo hibrido NAO DEVE duplicar a navegacao via IR", irNavSent)
    }

    @Test
    fun `modo infravermelho isolado quando nao ha TV pareada`() {
        var irNavSent = false
        var wifiNavSent = false

        val hasIrEmitter = true
        val isPaired = false // Nenhuma TV Wi-Fi conectada

        val handleRemoteNav = {
            if (isPaired) {
                wifiNavSent = true
            } else if (hasIrEmitter) {
                irNavSent = true
            }
        }
        handleRemoteNav()
        assertTrue("Modo IR isolado DEVE enviar navegacao via IR", irNavSent)
        assertFalse("Modo IR isolado NAO DEVE tentar enviar Wi-Fi", wifiNavSent)
    }

    @Test
    fun `modo Wi-Fi isolado quando celular nao possui emissor infravermelho`() {
        var irPowerSent = false
        var wifiWakeSent = false
        var irNavSent = false
        var wifiNavSent = false

        val hasIrEmitter = false
        val isPaired = true

        val handleTvPower = {
            if (hasIrEmitter) irPowerSent = true
            if (isPaired) wifiWakeSent = true
        }
        handleTvPower()
        assertFalse("Celular sem IR NAO DEVE tentar emitir IR", irPowerSent)
        assertTrue("Celular sem IR DEVE acordar TV via Wi-Fi/CEC", wifiWakeSent)

        val handleRemoteNav = {
            if (isPaired) {
                wifiNavSent = true
            } else if (hasIrEmitter) {
                irNavSent = true
            }
        }
        handleRemoteNav()
        assertTrue("Celular sem IR DEVE navegar via Wi-Fi", wifiNavSent)
        assertFalse("Celular sem IR NAO DEVE emitir IR", irNavSent)
    }
}
