package br.com.universalremote

import br.com.universalremote.hardware.SamsungIrController
import org.junit.Assert.*
import org.junit.Test

class SamsungIrTest {
    @Test
    fun `buildPattern generates valid 67-burst Samsung IR sequence`() {
        // Test Volume Up code
        val pattern = SamsungIrController.buildPattern(SamsungIrController.CODE_VOLUME_UP)

        // 1 header mark + 1 header space + 32 bits * 2 (mark + space) + 1 stop mark = 2 + 64 + 1 = 67 elements
        assertEquals(67, pattern.size)

        // Check header (4500µs on, 4500µs off)
        assertEquals(4500, pattern[0])
        assertEquals(4500, pattern[1])

        // Check stop bit (560µs on)
        assertEquals(560, pattern[66])

        // Verify that all marks are 560µs
        for (i in 2 until 66 step 2) {
            assertEquals("Mark at index $i should be 560µs", 560, pattern[i])
        }

        // Verify that all spaces are either 560µs (bit 0) or 1690µs (bit 1)
        for (i in 3 until 66 step 2) {
            val space = pattern[i]
            assertTrue("Space at index $i should be 560 or 1690, was $space", space == 560 || space == 1690)
        }
    }

    @Test
    fun `Samsung IR codes match official specifications`() {
        assertEquals(0xE0E040BFL, SamsungIrController.CODE_POWER_TOGGLE)
        assertEquals(0xE0E0E01FL, SamsungIrController.CODE_VOLUME_UP)
        assertEquals(0xE0E0D02FL, SamsungIrController.CODE_VOLUME_DOWN)
        assertEquals(0xE0E0F00FL, SamsungIrController.CODE_MUTE)
        assertEquals(38000, SamsungIrController.CARRIER_FREQUENCY)
    }
}
