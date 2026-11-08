package com.apix.app.ui.Home.Movies.data

/** Provider enc=2 transform, isolated for fixed-vector regression checks. */
object VidyPayload {
    private const val GOLDEN = -1640531527 // 2654435769 as a signed 32-bit Int
    private const val PREFIX_0 = 109 // 'm'
    private const val PREFIX_1 = 118 // 'v'
    private const val PREFIX_2 = 109 // 'm'
    private const val PREFIX_3 = 49  // '1'

    private fun mix32(value: Int): Int {
        var x = value
        x = x xor (x ushr 16)
        x *= -2048144789 // 2246822507
        x = x xor (x ushr 13)
        x *= -1028477387 // 3266489909
        x = x xor (x ushr 16)
        return x
    }

    private fun fnv1a32(value: String): Int {
        var hash = -2128831035 // 2166136261
        value.forEach { character ->
            hash = (hash xor character.code) * 16777619
        }
        return hash
    }

    private class VidyKeyStream(seed: String, mediaId: Int) {
        private val state = IntArray(61)
        private val initialized = BooleanArray(61)
        private var accumulator: Int
        private var counter = 0

        init {
            var value = mix32(
                mix32(fnv1a32(seed)) xor mix32(mediaId xor GOLDEN)
            )
            repeat(8) { index ->
                val slot = Integer.remainderUnsigned(value, 61)
                value = Integer.rotateLeft(value + GOLDEN, 7 + (7 and index))
                state[slot] = value xor mix32(value)
                initialized[slot] = true
                value = mix32(value + slot)
            }
            accumulator = mix32(0xA5A5A5A5.toInt() xor value)
        }

        fun nextInt(): Int {
            val previous = accumulator
            val slot = Integer.remainderUnsigned(previous, 61)
            val exists = initialized[slot]
            val mask = if (exists) -1 else 0
            val current = if (exists) state[slot] else 0
            val counterMask = current xor (GOLDEN * (counter + 1))
            val mixedInput = (previous xor counterMask) or
                (previous and counterMask and mask)

            val rotatedA = Integer.rotateLeft(mixedInput + previous, 31 and slot)
            val rotatedB = Integer.rotateLeft(previous, 31 and (slot * 7))
            val next = mix32((rotatedA xor rotatedB) + GOLDEN)

            state[slot] = next
            initialized[slot] = true
            accumulator = next
            counter++
            return next
        }
    }

    fun decode(
        encodedPayload: String,
        seed: String,
        mediaId: Int,
    ): String {
        val normalized = encodedPayload.trim()
            .replace('-', '+')
            .replace('_', '/')
            .let { value -> value.padEnd((value.length + 3) / 4 * 4, '=') }
        val cipherBytes = java.util.Base64.getDecoder().decode(normalized)
        val keyStream = VidyKeyStream(seed, mediaId)
        val plainBytes = ByteArray(cipherBytes.size)

        var offset = 0
        while (offset < cipherBytes.size) {
            val value = keyStream.nextInt()
            repeat(4) { byteIndex ->
                if (offset < cipherBytes.size) {
                    val keyByte = (value ushr (byteIndex * 8)).toByte()
                    plainBytes[offset] = (cipherBytes[offset].toInt() xor keyByte.toInt()).toByte()
                    offset++
                }
            }
        }

        require(plainBytes.size >= 4 &&
            (plainBytes[0].toInt() and 0xFF) == PREFIX_0 &&
            (plainBytes[1].toInt() and 0xFF) == PREFIX_1 &&
            (plainBytes[2].toInt() and 0xFF) == PREFIX_2 &&
            (plainBytes[3].toInt() and 0xFF) == PREFIX_3
        ) { "Vidy response decode failed (invalid seed or encrypted payload)" }

        return plainBytes.copyOfRange(4, plainBytes.size).toString(Charsets.UTF_8)
    }
}
