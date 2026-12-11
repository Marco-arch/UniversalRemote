package br.com.universalremote

import br.com.universalremote.hardware.IrBrand
import br.com.universalremote.hardware.IrKey
import br.com.universalremote.hardware.UniversalIrController
import org.junit.Assert.*
import org.junit.Test

class UniversalIrTest {

    @Test
    fun `NEC protocol generates valid 68-burst sequence for TCL and LG`() {
        // TCL Power code: 0x2FD48B7L
        val pattern = UniversalIrController.buildNecPattern(0x2FD48B7L)

        // 1 header mark + 1 header space + 32 bits * 2 (mark + space) + 1 stop mark + 1 trailing space = 68 elements
        assertEquals(68, pattern.size)

        // NEC Header (9000µs mark, 4500µs space)
        assertEquals(9000, pattern[0])
        assertEquals(4500, pattern[1])

        // Stop mark (560µs)
        assertEquals(560, pattern[66])
        assertEquals(1000, pattern[67])

        // Verify all bit marks are 560µs
        for (i in 2 until 66 step 2) {
            assertEquals("NEC Mark at index $i should be 560µs", 560, pattern[i])
        }

        // Verify all bit spaces are 560µs (bit 0) or 1690µs (bit 1)
        for (i in 3 until 66 step 2) {
            val space = pattern[i]
            assertTrue("NEC Space at index $i should be 560 or 1690, was $space", space == 560 || space == 1690)
        }
    }

    @Test
    fun `Samsung protocol generates valid 68-burst sequence`() {
        // Samsung Volume Up: 0xE0E0E01FL
        val pattern = UniversalIrController.buildSamsungPattern(0xE0E0E01FL)
        assertEquals(68, pattern.size)

        // Samsung Header (4500µs mark, 4500µs space)
        assertEquals(4500, pattern[0])
        assertEquals(4500, pattern[1])

        // Verify MSB-first bit encoding for 0xE0 (bits 31..24: 1, 1, 1, 0, 0, 0, 0, 0)
        assertEquals(1690, pattern[3]) // bit 31 = 1
        assertEquals(1690, pattern[5]) // bit 30 = 1
        assertEquals(1690, pattern[7]) // bit 29 = 1
        assertEquals(560, pattern[9])  // bit 28 = 0
        assertEquals(560, pattern[11]) // bit 27 = 0
        assertEquals(560, pattern[13]) // bit 26 = 0
        assertEquals(560, pattern[15]) // bit 25 = 0
        assertEquals(560, pattern[17]) // bit 24 = 0

        // Stop mark (560µs)
        assertEquals(560, pattern[66])
        assertEquals(1000, pattern[67])
    }

    @Test
    fun `Sony SIRC 12-bit protocol generates valid pulse sequence`() {
        // Sony Power: command 0x15 (21), device 0x01 (1) -> 12 bits total
        val pattern = UniversalIrController.buildSonySircPattern(0x15, 0x01)

        // Header (mark + space) = 2, 12 bits * 2 = 24 -> total 26 elements
        assertEquals(26, pattern.size)

        // Sony Header (2400µs mark, 600µs space)
        assertEquals(2400, pattern[0])
        assertEquals(600, pattern[1])

        // Sony spaces are all 600µs
        for (i in 3 until 26 step 2) {
            assertEquals("Sony Space at index $i should be 600µs", 600, pattern[i])
        }

        // Sony marks are 1200µs (bit 1) or 600µs (bit 0)
        for (i in 2 until 26 step 2) {
            val mark = pattern[i]
            assertTrue("Sony Mark at index $i should be 600 or 1200, was $mark", mark == 600 || mark == 1200)
        }
    }

    @Test
    fun `All major brands support essential TV keys`() {
        val brands = IrBrand.values()
        val essentialKeys = listOf(
            IrKey.POWER,
            IrKey.VOL_UP,
            IrKey.VOL_DOWN,
            IrKey.MUTE,
            IrKey.INPUT_SOURCE,
            IrKey.CH_UP,
            IrKey.CH_DOWN
        )

        for (brand in brands) {
            for (key in essentialKeys) {
                // Verify that every brand resolves essential TV controls without exception
                // Toshiba uses NEC 38kHz
                if (brand == IrBrand.TOSHIBA) {
                    val code = UniversalIrController.TOSHIBA_CODES[key]
                    assertNotNull("Toshiba must have code for key $key", code)
                }
                if (brand == IrBrand.TOSHIBA_LEGACY) {
                    val code = UniversalIrController.TOSHIBA_LEGACY_CODES[key]
                    assertNotNull("Toshiba Legacy must have code for key $key", code)
                }
                // TCL uses NEC 38kHz
                if (brand == IrBrand.TCL) {
                    val code = UniversalIrController.TCL_CODES[key]
                    assertNotNull("TCL must have code for key $key", code)
                }
                // LG uses NEC 38kHz
                if (brand == IrBrand.LG) {
                    val code = UniversalIrController.LG_CODES[key]
                    assertNotNull("LG must have code for key $key", code)
                }
                // Samsung uses Samsung 38kHz
                if (brand == IrBrand.SAMSUNG) {
                    val code = UniversalIrController.SAMSUNG_CODES[key]
                    assertNotNull("Samsung must have code for key $key", code)
                }
                // Sony uses Sony SIRC 40kHz
                if (brand == IrBrand.SONY) {
                    val code = UniversalIrController.SONY_COMMANDS[key]
                    assertNotNull("Sony must have code for key $key", code)
                }
            }
        }
    }

    @Test
    fun `IrBrand metadata is properly configured`() {
        assertEquals("Toshiba / VIDAA", IrBrand.TOSHIBA.displayName)
        assertEquals("Toshiba Clássica", IrBrand.TOSHIBA_LEGACY.displayName)
        assertEquals("TCL Smart TV", IrBrand.TCL.displayName)
        assertEquals("Samsung TV", IrBrand.SAMSUNG.displayName)
        assertEquals("LG TV / WebOS", IrBrand.LG.displayName)
        assertEquals("Sony Bravia", IrBrand.SONY.displayName)
        assertEquals("Roku TV", IrBrand.ROKU.displayName)
    }
}
