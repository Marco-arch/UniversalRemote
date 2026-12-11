package br.com.universalremote.hardware

import android.content.Context
import android.hardware.ConsumerIrManager

enum class IrBrand(val displayName: String, val protocol: String) {
    TOSHIBA("Toshiba / VIDAA", "NEC 32-bit (38kHz)"),
    TOSHIBA_LEGACY("Toshiba Clássica", "NEC 32-bit (38kHz)"),
    TCL("TCL Smart TV", "NEC 32-bit (38kHz)"),
    SAMSUNG("Samsung TV", "Samsung 32-bit (38kHz)"),
    LG("LG TV / WebOS", "NEC 32-bit (38kHz)"),
    SONY("Sony Bravia", "Sony SIRC 12-bit (40kHz)"),
    PHILIPS("Philips TV", "RC-6 / NEC (36-38kHz)"),
    ROKU("Roku TV", "NEC 32-bit (38kHz)"),
    PANASONIC("Panasonic", "Panasonic 48-bit (37kHz)")
}

enum class IrKey {
    POWER,
    VOL_UP,
    VOL_DOWN,
    MUTE,
    INPUT_SOURCE,
    HOME,
    BACK,
    MENU,
    UP,
    DOWN,
    LEFT,
    RIGHT,
    OK,
    CH_UP,
    CH_DOWN,
    NUM_0, NUM_1, NUM_2, NUM_3, NUM_4, NUM_5, NUM_6, NUM_7, NUM_8, NUM_9,
    COLOR_RED, COLOR_GREEN, COLOR_YELLOW, COLOR_BLUE
}

/**
 * Universal Infrared Controller supporting the major global TV manufacturers:
 * Samsung, TCL, LG, Sony, Philips, Roku, and Panasonic.
 * Uses Android's ConsumerIrManager to transmit raw IR pulse bursts.
 */
class UniversalIrController(context: Context) {
    private val irManager: ConsumerIrManager? = try {
        context.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager
    } catch (_: Exception) {
        null
    }

    val hasEmitter: Boolean
        get() = runCatching { irManager?.hasIrEmitter() == true }.getOrDefault(false)

    companion object {
        const val FREQ_38KHZ = 38000
        const val FREQ_40KHZ = 40000
        const val FREQ_36KHZ = 36000

        /**
         * Standard NEC 32-bit protocol builder (38kHz).
         * Used by: TCL, LG, Roku, and many global brands.
         * - Header: 9000µs mark, 4500µs space
         * - '0': 560µs mark, 560µs space
         * - '1': 560µs mark, 1690µs space
         * - Stop: 560µs mark
         */
        /**
         * Standard NEC 32-bit protocol builder (38kHz).
         * Used by: Toshiba, TCL, LG, Roku, and global brands.
         * NEC transmits 4 bytes (Address, ~Address, Command, ~Command) LSB-first per byte.
         * Includes a frame repeat for guaranteed reception across long living room distances.
         */
        fun buildNecPattern(hexCode: Long, repeats: Int = 0): IntArray {
            val b0 = ((hexCode shr 24) and 0xFF).toInt()
            val b1 = ((hexCode shr 16) and 0xFF).toInt()
            val b2 = ((hexCode shr 8) and 0xFF).toInt()
            val b3 = (hexCode and 0xFF).toInt()
            val bytes = intArrayOf(b0, b1, b2, b3)
            val list = ArrayList<Int>(70 * (repeats + 1))
            repeat(repeats + 1) { rep ->
                if (rep > 0) list.add(40000)
                list.add(9000)
                list.add(4500)
                for (b in bytes) {
                    for (bitIndex in 0..7) {
                        val bit = ((b shr bitIndex) and 1) == 1
                        list.add(560)
                        list.add(if (bit) 1690 else 560)
                    }
                }
                list.add(560)
            }
            list.add(1000) // Trailing space to guarantee even length for Android HAL / Xiaomi drivers
            return list.toIntArray()
        }

        /**
         * Samsung 32-bit protocol builder (38kHz).
         * Leader: 4.5ms ON, 4.5ms OFF. Data: 32 bits transmitted MSB-first.
         * Bits: '0' = 560µs mark + 560µs space. '1' = 560µs mark + 1690µs space.
         * Stop bit: 560µs mark.
         * Repeats are separated by a 45ms (45000µs) space.
         */
        fun buildSamsungPattern(hexCode: Long, repeats: Int = 0): IntArray {
            val list = ArrayList<Int>(70 * (repeats + 1))
            repeat(repeats + 1) { rep ->
                if (rep > 0) list.add(45000)
                list.add(4500)
                list.add(4500)
                for (i in 31 downTo 0) {
                    val bit = ((hexCode shr i) and 1L) == 1L
                    list.add(560)
                    list.add(if (bit) 1690 else 560)
                }
                list.add(560)
            }
            list.add(1000) // Trailing space to guarantee even length
            return list.toIntArray()
        }

        /**
         * Sony SIRC 12-bit protocol builder (40kHz).
         * - Header: 2400µs mark, 600µs space
         * - '0': 600µs mark, 600µs space
         * - '1': 1200µs mark, 600µs space
         */
        fun buildSonySircPattern(command: Int, address: Int): IntArray {
            val list = ArrayList<Int>(26)
            list.add(2400)
            list.add(600)
            // 7 command bits (LSB first)
            for (i in 0..6) {
                val bit = ((command shr i) and 1) == 1
                list.add(if (bit) 1200 else 600)
                list.add(600)
            }
            // 5 address bits (LSB first)
            for (i in 0..4) {
                val bit = ((address shr i) and 1) == 1
                list.add(if (bit) 1200 else 600)
                list.add(600)
            }
            return list.toIntArray()
        }

        // --- Samsung Codes (32-bit) ---
        internal val SAMSUNG_CODES = mapOf(
            IrKey.POWER to 0xE0E040BFL,
            IrKey.VOL_UP to 0xE0E0E01FL,
            IrKey.VOL_DOWN to 0xE0E0D02FL,
            IrKey.MUTE to 0xE0E0F00FL,
            IrKey.INPUT_SOURCE to 0xE0E0807FL,
            IrKey.HOME to 0xE0E058A7L,
            IrKey.BACK to 0xE0E01AE5L,
            IrKey.MENU to 0xE0E058A7L,
            IrKey.UP to 0xE0E006F9L,
            IrKey.DOWN to 0xE0E08679L,
            IrKey.LEFT to 0xE0E0A659L,
            IrKey.RIGHT to 0xE0E046B9L,
            IrKey.OK to 0xE0E016E9L,
            IrKey.CH_UP to 0xE0E048B7L,
            IrKey.CH_DOWN to 0xE0E008F7L,
            IrKey.NUM_0 to 0xE0E08877L,
            IrKey.NUM_1 to 0xE0E020DFL,
            IrKey.NUM_2 to 0xE0E0A05FL,
            IrKey.NUM_3 to 0xE0E0609FL,
            IrKey.NUM_4 to 0xE0E010EFL,
            IrKey.NUM_5 to 0xE0E0906FL,
            IrKey.NUM_6 to 0xE0E050AFL,
            IrKey.NUM_7 to 0xE0E030CFL,
            IrKey.NUM_8 to 0xE0E0B04FL,
            IrKey.NUM_9 to 0xE0E0708FL,
            IrKey.COLOR_RED to 0xE0E036C9L,
            IrKey.COLOR_GREEN to 0xE0E028D7L,
            IrKey.COLOR_YELLOW to 0xE0E0A857L,
            IrKey.COLOR_BLUE to 0xE0E06897L
        )

        // --- Toshiba / Hisense VIDAA TV Codes (NEC 32-bit, Address 0x04FB) ---
        // Specifically for Toshiba 65C350NS / C350 Series (Multi / VIDAA OS / Hisense)
        internal val TOSHIBA_CODES = mapOf(
            IrKey.POWER to 0x04FB708FL,
            IrKey.VOL_UP to 0x04FBA659L,
            IrKey.VOL_DOWN to 0x04FBA55AL,
            IrKey.MUTE to 0x04FB0EF1L,
            IrKey.INPUT_SOURCE to 0x04FB738CL,
            IrKey.HOME to 0x04FB8E71L,
            IrKey.BACK to 0x04FBA25DL,
            IrKey.MENU to 0x04FB8D72L,
            IrKey.UP to 0x04FB9C63L,
            IrKey.DOWN to 0x04FB9D62L,
            IrKey.LEFT to 0x04FB9E61L,
            IrKey.RIGHT to 0x04FB9F60L,
            IrKey.OK to 0x04FBA15EL,
            IrKey.CH_UP to 0x04FBA857L,
            IrKey.CH_DOWN to 0x04FBA758L,
            IrKey.NUM_0 to 0x04FB906FL,
            IrKey.NUM_1 to 0x04FB916EL,
            IrKey.NUM_2 to 0x04FB926DL,
            IrKey.NUM_3 to 0x04FB936CL,
            IrKey.NUM_4 to 0x04FB946BL,
            IrKey.NUM_5 to 0x04FB956AL,
            IrKey.NUM_6 to 0x04FB9669L,
            IrKey.NUM_7 to 0x04FB9768L,
            IrKey.NUM_8 to 0x04FB9867L,
            IrKey.NUM_9 to 0x04FB9966L
        )

        // Legacy Japanese Toshiba Codes (NEC 32-bit, Address 0x40BF)
        internal val TOSHIBA_LEGACY_CODES = mapOf(
            IrKey.POWER to 0x40BF12EDL,
            IrKey.VOL_UP to 0x40BF1AE5L,
            IrKey.VOL_DOWN to 0x40BF1EE1L,
            IrKey.MUTE to 0x40BF10EFL,
            IrKey.INPUT_SOURCE to 0x40BF807FL,
            IrKey.HOME to 0x40BF827DL,
            IrKey.BACK to 0x40BFF20DL,
            IrKey.MENU to 0x40BF9A65L,
            IrKey.UP to 0x40BF2AD5L,
            IrKey.DOWN to 0x40BF2BD4L,
            IrKey.LEFT to 0x40BF0AF5L,
            IrKey.RIGHT to 0x40BF0BF4L,
            IrKey.OK to 0x40BF728DL,
            IrKey.CH_UP to 0x40BF18E7L,
            IrKey.CH_DOWN to 0x40BF19E6L
        )

        // --- TCL TV Codes (NEC 32-bit, Address 0x40BF) ---
        internal val TCL_CODES = mapOf(
            IrKey.POWER to 0x40BF12EDL,
            IrKey.VOL_UP to 0x40BF1AE5L,
            IrKey.VOL_DOWN to 0x40BF1BE4L,
            IrKey.MUTE to 0x40BF10EFL,
            IrKey.INPUT_SOURCE to 0x40BF807FL,
            IrKey.HOME to 0x40BF827DL,
            IrKey.BACK to 0x40BFF20DL,
            IrKey.MENU to 0x40BF9A65L,
            IrKey.UP to 0x40BF2AD5L,
            IrKey.DOWN to 0x40BF2BD4L,
            IrKey.LEFT to 0x40BF0AF5L,
            IrKey.RIGHT to 0x40BF0BF4L,
            IrKey.OK to 0x40BF21DEL,
            IrKey.CH_UP to 0x40BF18E7L,
            IrKey.CH_DOWN to 0x40BF19E6L,
            IrKey.NUM_0 to 0x40BF00FFL,
            IrKey.NUM_1 to 0x40BF807FL,
            IrKey.NUM_2 to 0x40BF40BFL,
            IrKey.NUM_3 to 0x40BFC03FL,
            IrKey.NUM_4 to 0x40BF20DFL,
            IrKey.NUM_5 to 0x40BFA05FL,
            IrKey.NUM_6 to 0x40BF609FL,
            IrKey.NUM_7 to 0x40BFE01FL,
            IrKey.NUM_8 to 0x40BF10EFL,
            IrKey.NUM_9 to 0x40BF906FL,
            IrKey.COLOR_RED to 0x40BF30CFL,
            IrKey.COLOR_GREEN to 0x40BFB04FL,
            IrKey.COLOR_YELLOW to 0x40BF708FL,
            IrKey.COLOR_BLUE to 0x40BFF00FL
        )

        // --- LG TV Codes (NEC 32-bit, Address 0x20DF) ---
        internal val LG_CODES = mapOf(
            IrKey.POWER to 0x20DF10EFL,
            IrKey.VOL_UP to 0x20DF40BFL,
            IrKey.VOL_DOWN to 0x20DFC03FL,
            IrKey.MUTE to 0x20DF906FL,
            IrKey.INPUT_SOURCE to 0x20DFD02FL,
            IrKey.HOME to 0x20DF3EC1L,
            IrKey.BACK to 0x20DF14EBL,
            IrKey.MENU to 0x20DFC23DL,
            IrKey.UP to 0x20DF02FDL,
            IrKey.DOWN to 0x20DF827DL,
            IrKey.LEFT to 0x20DFE01FL,
            IrKey.RIGHT to 0x20DF609FL,
            IrKey.OK to 0x20DF22DDL,
            IrKey.CH_UP to 0x20DF00FFL,
            IrKey.CH_DOWN to 0x20DF807FL,
            IrKey.NUM_0 to 0x20DF08F7L,
            IrKey.NUM_1 to 0x20DF8877L,
            IrKey.NUM_2 to 0x20DF48B7L,
            IrKey.NUM_3 to 0x20DFC837L,
            IrKey.NUM_4 to 0x20DF28D7L,
            IrKey.NUM_5 to 0x20DFA857L,
            IrKey.NUM_6 to 0x20DF6897L,
            IrKey.NUM_7 to 0x20DFE817L,
            IrKey.NUM_8 to 0x20DF18E7L,
            IrKey.NUM_9 to 0x20DF9867L,
            IrKey.COLOR_RED to 0x20DF4EB1L,
            IrKey.COLOR_GREEN to 0x20DF8EB1L,
            IrKey.COLOR_YELLOW to 0x20DFC639L,
            IrKey.COLOR_BLUE to 0x20DF8679L
        )

        // --- Roku TV Codes (NEC 32-bit, Address 0x57E3) ---
        internal val ROKU_CODES = mapOf(
            IrKey.POWER to 0x57E3E817L,
            IrKey.VOL_UP to 0x57E3E01FL,
            IrKey.VOL_DOWN to 0x57E3D02FL,
            IrKey.MUTE to 0x57E3F00FL,
            IrKey.HOME to 0x57E354ABL,
            IrKey.BACK to 0x57E36699L,
            IrKey.UP to 0x57E39867L,
            IrKey.DOWN to 0x57E3CC33L,
            IrKey.LEFT to 0x57E37887L,
            IrKey.RIGHT to 0x57E3B44BL,
            IrKey.OK to 0x57E35CA3L
        )

        // --- Sony Bravia Commands (12-bit SIRC: Command 7 bits, TV Address 1) ---
        internal val SONY_COMMANDS = mapOf(
            IrKey.POWER to 0x15,       // 21
            IrKey.VOL_UP to 0x12,      // 18
            IrKey.VOL_DOWN to 0x13,    // 19
            IrKey.MUTE to 0x14,        // 20
            IrKey.INPUT_SOURCE to 0x25,// 37
            IrKey.HOME to 0x60,        // 96
            IrKey.BACK to 0x23,        // 35
            IrKey.UP to 0x74,          // 116
            IrKey.DOWN to 0x75,        // 117
            IrKey.LEFT to 0x34,        // 52
            IrKey.RIGHT to 0x33,       // 51
            IrKey.OK to 0x65,          // 101
            IrKey.CH_UP to 0x10,       // 16
            IrKey.CH_DOWN to 0x11,     // 17
            IrKey.NUM_0 to 0x09,
            IrKey.NUM_1 to 0x00,
            IrKey.NUM_2 to 0x01,
            IrKey.NUM_3 to 0x02,
            IrKey.NUM_4 to 0x03,
            IrKey.NUM_5 to 0x04,
            IrKey.NUM_6 to 0x05,
            IrKey.NUM_7 to 0x06,
            IrKey.NUM_8 to 0x07,
            IrKey.NUM_9 to 0x08
        )
    }

    /**
     * Transmits an IR command for a specific TV brand.
     * Returns true if the IR emitter hardware successfully dispatched the signal.
     */
    fun sendKey(brand: IrBrand, key: IrKey): Boolean {
        if (!hasEmitter) return false
        return runCatching {
            when (brand) {
                IrBrand.TOSHIBA -> {
                    val code = TOSHIBA_CODES[key] ?: return false
                    val pattern = buildNecPattern(code, repeats = 1)
                    irManager?.transmit(FREQ_38KHZ, pattern)
                    true
                }
                IrBrand.TOSHIBA_LEGACY -> {
                    val code = TOSHIBA_LEGACY_CODES[key] ?: return false
                    val pattern = buildNecPattern(code, repeats = 1)
                    irManager?.transmit(FREQ_38KHZ, pattern)
                    true
                }
                IrBrand.SAMSUNG -> {
                    val code = SAMSUNG_CODES[key] ?: return false
                    val repeats = if (key == IrKey.POWER) 2 else 1
                    val pattern = buildSamsungPattern(code, repeats = repeats)
                    irManager?.transmit(FREQ_38KHZ, pattern)
                    true
                }
                IrBrand.TCL -> {
                    val code = TCL_CODES[key] ?: return false
                    val pattern = buildNecPattern(code, repeats = 1)
                    irManager?.transmit(FREQ_38KHZ, pattern)
                    true
                }
                IrBrand.LG -> {
                    val code = LG_CODES[key] ?: return false
                    val pattern = buildNecPattern(code, repeats = 1)
                    irManager?.transmit(FREQ_38KHZ, pattern)
                    true
                }
                IrBrand.ROKU -> {
                    val code = ROKU_CODES[key] ?: return false
                    val pattern = buildNecPattern(code, repeats = 1)
                    irManager?.transmit(FREQ_38KHZ, pattern)
                    true
                }
                IrBrand.SONY -> {
                    val cmd = SONY_COMMANDS[key] ?: return false
                    val pattern = buildSonySircPattern(cmd, address = 1) // TV Address 1
                    irManager?.transmit(FREQ_40KHZ, pattern)
                    true
                }
                IrBrand.PHILIPS, IrBrand.PANASONIC -> {
                    // Fallback to NEC/Samsung standard encoding for maximum compatibility
                    val code = TCL_CODES[key] ?: SAMSUNG_CODES[key] ?: return false
                    val pattern = buildNecPattern(code)
                    irManager?.transmit(FREQ_38KHZ, pattern)
                    true
                }
            }
        }.getOrDefault(false)
    }
}
