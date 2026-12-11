package br.com.universalremote.hardware

import android.content.Context
import android.hardware.ConsumerIrManager

/**
 * Controller for devices with built-in Infrared (IR) emitter (e.g., Xiaomi, Poco, Redmi).
 * Implements the standard Samsung TV 32-bit infrared protocol (NEC-based with Samsung framing)
 * modulated on a 38kHz carrier.
 */
class SamsungIrController(context: Context) {
    private val irManager: ConsumerIrManager? = try {
        context.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager
    } catch (_: Exception) {
        null
    }

    val hasEmitter: Boolean
        get() = runCatching { irManager?.hasIrEmitter() == true }.getOrDefault(false)

    companion object {
        const val CARRIER_FREQUENCY = 38000 // 38 kHz carrier

        // Official 32-bit hex codes for Samsung TV / Anynet+ remote protocol
        // Format: Address (0xE0E0) + Command + Inverted Command
        const val CODE_POWER_TOGGLE = 0xE0E040BFL
        const val CODE_VOLUME_UP = 0xE0E0E01FL
        const val CODE_VOLUME_DOWN = 0xE0E0D02FL
        const val CODE_MUTE = 0xE0E0F00FL
        const val CODE_SOURCE_INPUT = 0xE0E0807FL

        /**
         * Builds an alternating array of ON and OFF pulse durations in microseconds.
         * Samsung IR Protocol Timing:
         * - Header pulse: 4500µs HIGH, 4500µs LOW
         * - Bit '0': 560µs HIGH, 560µs LOW
         * - Bit '1': 560µs HIGH, 1690µs LOW
         * - Stop bit: 560µs HIGH
         */
        fun buildPattern(hexCode: Long): IntArray {
            val pattern = ArrayList<Int>(68)
            // Header
            pattern.add(4500)
            pattern.add(4500)
            // 32 Bits (MSB first)
            for (i in 31 downTo 0) {
                val bit = ((hexCode shr i) and 1L) == 1L
                pattern.add(560)
                pattern.add(if (bit) 1690 else 560)
            }
            // Stop bit
            pattern.add(560)
            return pattern.toIntArray()
        }
    }

    fun sendVolumeUp(): Boolean = transmit(CODE_VOLUME_UP)
    fun sendVolumeDown(): Boolean = transmit(CODE_VOLUME_DOWN)
    fun sendMute(): Boolean = transmit(CODE_MUTE)
    fun sendPower(): Boolean = transmit(CODE_POWER_TOGGLE)
    fun sendSource(): Boolean = transmit(CODE_SOURCE_INPUT)

    private fun transmit(hexCode: Long): Boolean {
        if (!hasEmitter) return false
        return runCatching {
            val pattern = buildPattern(hexCode)
            irManager?.transmit(CARRIER_FREQUENCY, pattern)
            true
        }.getOrDefault(false)
    }
}
