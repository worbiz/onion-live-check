package app.onionlive.checker.core.crypto

/**
 * SHA3-256 (FIPS 202) in reinem Kotlin.
 *
 * Warum nicht `MessageDigest.getInstance("SHA3-256")`?
 * Android stellt SHA3 erst ab API 28 bereit. Da die App minSdk 26 fahren soll
 * und die v3-Adresspruefung **immer** gebraucht wird (sonst koennte ein
 * Tippfehler unerkannt ins Netzwerk gehen), wird die Permutation hier
 * selbst implementiert - ohne zusaetzliche Krypto-Abhaengigkeit.
 *
 * Getestet gegen die NIST-Vektoren (siehe `Sha3Test`).
 */
object Sha3 {

    private const val RATE_BYTES = 136        // (1600 - 2*256) / 8
    private const val HASH_BYTES = 32
    private const val DOMAIN = 0x06            // SHA-3 (nicht Keccak: 0x01)

    private val ROUND_CONSTANTS = longArrayOf(
        0x0000000000000001uL.toLong(), 0x0000000000008082uL.toLong(),
        0x800000000000808AuL.toLong(), 0x8000000080008000uL.toLong(),
        0x000000000000808BuL.toLong(), 0x0000000080000001uL.toLong(),
        0x8000000080008081uL.toLong(), 0x8000000000008009uL.toLong(),
        0x000000000000008AuL.toLong(), 0x0000000000000088uL.toLong(),
        0x0000000080008009uL.toLong(), 0x000000008000000AuL.toLong(),
        0x000000008000808BuL.toLong(), 0x800000000000008BuL.toLong(),
        0x8000000000008089uL.toLong(), 0x8000000000008003uL.toLong(),
        0x8000000000008002uL.toLong(), 0x8000000000000080uL.toLong(),
        0x000000000000800AuL.toLong(), 0x800000008000000AuL.toLong(),
        0x8000000080008081uL.toLong(), 0x8000000000008080uL.toLong(),
        0x0000000080000001uL.toLong(), 0x8000000080008008uL.toLong(),
    )

    /** Rho-Offsets, indiziert als x + 5*y. */
    private val RHO = intArrayOf(
        0, 1, 62, 28, 27,
        36, 44, 6, 55, 20,
        3, 10, 43, 25, 39,
        41, 45, 15, 21, 8,
        18, 2, 61, 56, 14,
    )

    fun sha3_256(message: ByteArray): ByteArray {
        val padded = pad(message)
        val state = LongArray(25)

        var offset = 0
        while (offset < padded.size) {
            for (i in 0 until RATE_BYTES / 8) {
                state[i] = state[i] xor readLane(padded, offset + i * 8)
            }
            keccakF1600(state)
            offset += RATE_BYTES
        }

        val out = ByteArray(HASH_BYTES)
        for (i in 0 until HASH_BYTES / 8) {
            writeLane(out, i * 8, state[i])
        }
        return out
    }

    /** Kurzer, grossbuchstaben-freier Hex-String (64 Zeichen). */
    fun sha3_256Hex(message: ByteArray): String =
        sha3_256(message).toHex()

    private fun pad(message: ByteArray): ByteArray {
        val padLength = RATE_BYTES - (message.size % RATE_BYTES)
        val out = ByteArray(message.size + padLength)
        message.copyInto(out)
        out[message.size] = DOMAIN.toByte()
        out[out.size - 1] = (out[out.size - 1].toInt() or 0x80).toByte()
        return out
    }

    private fun readLane(bytes: ByteArray, offset: Int): Long {
        var lane = 0L
        for (i in 7 downTo 0) {
            lane = (lane shl 8) or (bytes[offset + i].toLong() and 0xFF)
        }
        return lane
    }

    private fun writeLane(bytes: ByteArray, offset: Int, lane: Long) {
        for (i in 0 until 8) {
            bytes[offset + i] = ((lane ushr (8 * i)) and 0xFFL).toByte()
        }
    }

    private fun keccakF1600(a: LongArray) {
        val c = LongArray(5)
        val d = LongArray(5)
        val b = LongArray(25)

        for (round in 0 until 24) {
            // Theta
            for (x in 0 until 5) {
                c[x] = a[x] xor a[x + 5] xor a[x + 10] xor a[x + 15] xor a[x + 20]
            }
            for (x in 0 until 5) {
                d[x] = c[(x + 4) % 5] xor java.lang.Long.rotateLeft(c[(x + 1) % 5], 1)
            }
            for (x in 0 until 5) {
                for (y in 0 until 5) {
                    a[x + 5 * y] = a[x + 5 * y] xor d[x]
                }
            }

            // Rho + Pi
            for (x in 0 until 5) {
                for (y in 0 until 5) {
                    val target = y + 5 * ((2 * x + 3 * y) % 5)
                    b[target] = java.lang.Long.rotateLeft(a[x + 5 * y], RHO[x + 5 * y])
                }
            }

            // Chi
            for (x in 0 until 5) {
                for (y in 0 until 5) {
                    a[x + 5 * y] = b[x + 5 * y] xor
                        ((b[(x + 1) % 5 + 5 * y].inv()) and b[(x + 2) % 5 + 5 * y])
                }
            }

            // Iota
            a[0] = a[0] xor ROUND_CONSTANTS[round]
        }
    }
}

/** Kleiner Hex-Helfer (kein eigener Import noetig). */
internal fun ByteArray.toHex(): String {
    val out = CharArray(size * 2)
    for (i in indices) {
        val v = this[i].toInt() and 0xFF
        out[i * 2] = HEX[v ushr 4]
        out[i * 2 + 1] = HEX[v and 0x0F]
    }
    return String(out)
}

private const val HEX = "0123456789abcdef"