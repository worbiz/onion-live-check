package app.onionlive.checker.core.crypto

/**
 * Base32 nach RFC 4648, Kleinbuchstaben-Alphabet (wie von Tor fuer
 * Onion-Adressen verwendet). Padding wird nicht erzeugt - v3-Adressen sind
 * mit 56 Zeichen exakt 280 Bit lang und brauchen daher kein Padding.
 */
object Base32 {

    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz234567"

    /** Umkehrzuordnung; -1 = ungueltiges Zeichen. */
    private val DECODE = IntArray(128) { -1 }.also { table ->
        ALPHABET.forEachIndexed { index, c -> table[c.code] = index }
        // Grossbuchstaben tolerant behandeln
        ALPHABET.uppercase().forEachIndexed { index, c -> table[c.code] = index }
    }

    /**
     * Dekodiert [input] (mit oder ohne Padding-Zeichen '=') zu Bytes.
     *
     * Restliche Bits am Ende muessen Null sein - das ist eine bewusste
     * Pruefung: so werden vertauschte oder falsch verlaengerte Adressen
     * erkannt, statt stillschweigend falsche Bytes zu liefern.
     *
     * @throws IllegalArgumentException bei ungueltigen Zeichen oder
     *         nicht-Null-Restbits.
     */
    fun decode(input: String): ByteArray {
        val trimmed = input.trimEnd('=')
        require(trimmed.isNotEmpty()) { "leere Eingabe" }

        val out = ByteArray(trimmed.length * 5 / 8)
        var buffer = 0L
        var bufferBits = 0
        var outIndex = 0

        for (c in trimmed) {
            val value = if (c.code < 128) DECODE[c.code] else -1
            require(value >= 0) { "ungueltiges Base32-Zeichen: '$c'" }

            buffer = (buffer shl 5) or value.toLong()
            bufferBits += 5

            if (bufferBits >= 8) {
                bufferBits -= 8
                out[outIndex++] = ((buffer ushr bufferBits) and 0xFFL).toByte()
                // Nur die noch nicht ausgegebenen Bits im Puffer halten
                buffer = buffer and ((1L shl bufferBits) - 1L)
            }
        }

        // Fuenf-Bit-Rest: nur zulaessig, wenn alle Restbits Null sind.
        // Verhindert, dass vertauschte/verlaengerte Eingaben stillschweigend
        // falsche Bytes liefern.
        require(buffer == 0L) {
            "Restbits sind nicht Null - Eingabe ist kein gueltiges Base32"
        }
        require(outIndex == out.size) { "interner Fehler bei der Dekodierung" }
        return out
    }

    /** Kodiert [bytes] ohne Padding. */
    fun encode(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 8 / 5 + 1)
        var buffer = 0
        var bufferBits = 0

        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bufferBits += 8

            while (bufferBits >= 5) {
                bufferBits -= 5
                out.append(ALPHABET[(buffer ushr bufferBits) and 0x1F])
            }
        }

        if (bufferBits > 0) {
            out.append(ALPHABET[(buffer shl (5 - bufferBits)) and 0x1F])
        }
        return out.toString()
    }
}