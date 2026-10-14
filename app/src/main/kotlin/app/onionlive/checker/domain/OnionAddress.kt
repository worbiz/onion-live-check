package app.onionlive.checker.domain

import app.onionlive.checker.core.crypto.Base32
import app.onionlive.checker.core.crypto.Sha3
import app.onionlive.checker.core.crypto.toHex

/**
 * Eine validierte Tor-v3-Onion-Adresse.
 *
 * Format: `<56 Zeichen base32>.onion`, dekodiert 35 Byte:
 * ```
 * 32 Byte  Ed25519-Public-Key (die Identitaet des Dienstes)
 *  2 Byte  Pruefsumme = SHA3-256(".onion checksum" || pubkey || version)[0..1]
 *  1 Byte  Version (0x03)
 * ```
 *
 * Die Pruefung erfolgt **vollstaendig lokal**: eine falsche Adresse erreicht
 * das Netzwerk nie. Das schuetzt vor Tippfehlern und liefert gleichzeitig den
 * Public Key als Fingerabdruck - damit laesst sich spaeter ein gespeicherter
 * Dienst gegen eine vermeintlich "gleiche" Adresse abgleichen.
 */
class OnionAddress private constructor(
    /** Kanonische Form: `<56 Zeichen>.onion`. */
    val host: String,
    /** Rohdaten (35 Byte). */
    private val raw: ByteArray,
) {

    /** 32 Byte Ed25519-Public-Key = Identitaet des Hidden Service. */
    val publicKey: ByteArray = raw.copyOfRange(0, 32)

    /** 2 Byte Pruefsumme. */
    val checksum: ByteArray = raw.copyOfRange(32, 34)

    /** Adressversion, immer 3. */
    val version: Int = raw[34].toInt() and 0xFF

    /** Fingerabdruck des Public Keys, hexadezimal (64 Zeichen). */
    val fingerprint: String = publicKey.toHex()

    /** Gekuerzte Form fuer die Anzeige, z. B. `a1b2c3…9f0e`. */
    val fingerprintShort: String
        get() = fingerprint.take(6) + "…" + fingerprint.takeLast(4)

    /** Base32-Form des Public Keys - von Tor auch als `onion:`-ID verwendet. */
    val publicKeyBase32: String = Base32.encode(publicKey)

    override fun equals(other: Any?): Boolean =
        other is OnionAddress && other.raw.contentEquals(raw)

    override fun hashCode(): Int = raw.contentHashCode()

    override fun toString(): String = host

    companion object {
        const val SUFFIX = ".onion"
        const val ADDRESS_LENGTH = 56
        private const val TOTAL_LENGTH = ADDRESS_LENGTH + SUFFIX.length
        private const val VERSION = 0x03

        private val CHECKSUM_PREFIX = ".onion checksum".toByteArray()

        /** Ergebnis der Adresspruefung. */
        sealed interface Result {
            data class Valid(val address: OnionAddress) : Result
            data class Invalid(val reason: Reason) : Result
        }

        /** Grunde fuer eine Ablehnung - fuer die Fehlermeldung im UI. */
        enum class Reason {
            LEER,
            KEIN_ONION,
            LAENGE_FALSCH,
            ZEICHEN_UNGUELTIG,
            DEKODIERUNG_FEHLGESCHLAGEN,
            VERSION_UNBEKANNT,
            PRUEFSUMME_FALSCH,
        }

        /**
         * Prueft eine Eingabe. Akzeptiert auch, was Nutzer typischerweise
         * einfuegen: Schema (`https://`), `www.`, Pfad, Port, Grossschreibung.
         *
         * Sendet **nichts** ins Netzwerk.
         */
        fun parse(input: String): Result {
            val cleaned = normalizeInput(input)

            if (cleaned.isEmpty()) return Result.Invalid(Reason.LEER)
            if (!cleaned.endsWith(SUFFIX)) return Result.Invalid(Reason.KEIN_ONION)

            val body = cleaned.removeSuffix(SUFFIX)
            if (body.length != ADDRESS_LENGTH) return Result.Invalid(Reason.LAENGE_FALSCH)

            val lower = body.lowercase()
            if (!lower.all { it in 'a'..'z' || it in '2'..'7' }) {
                return Result.Invalid(Reason.ZEICHEN_UNGUELTIG)
            }

            val raw = try {
                Base32.decode(lower)
            } catch (_: IllegalArgumentException) {
                return Result.Invalid(Reason.DEKODIERUNG_FEHLGESCHLAGEN)
            }

            if (raw.size != 35) return Result.Invalid(Reason.LAENGE_FALSCH)

            val version = raw[34].toInt() and 0xFF
            if (version != VERSION) return Result.Invalid(Reason.VERSION_UNBEKANNT)

            val expected = checksumFor(raw.copyOfRange(0, 32), version)
            val actual = raw.copyOfRange(32, 34)
            if (!expected.contentEquals(actual)) return Result.Invalid(Reason.PRUEFSUMME_FALSCH)

            return Result.Valid(OnionAddress(cleaned, raw))
        }

        /** `true`, wenn die Eingabe eine gueltige v3-Adresse ist. */
        fun isValid(input: String): Boolean = parse(input) is Result.Valid

        /** Die 2 Byte Pruefsumme fuer Public Key und Version. */
        fun checksumFor(publicKey: ByteArray, version: Int): ByteArray {
            val input = ByteArray(CHECKSUM_PREFIX.size + publicKey.size + 1)
            CHECKSUM_PREFIX.copyInto(input)
            publicKey.copyInto(input, CHECKSUM_PREFIX.size)
            input[input.size - 1] = version.toByte()
            return Sha3.sha3_256(input).copyOfRange(0, 2)
        }

        /**
         * Bringt beliebige Nutzereingaben in die zu pruefende Form.
         * Oeffnet keine Netzwerkressource - reine String-Bearbeitung.
         */
        internal fun normalizeInput(input: String): String {
            // Erst kleinschreiben, damit Schema und "www." unabhaengig von der
            // Eingabegroesse erkannt werden.
            var s = input.trim().lowercase()

            s = s.substringAfter("://", s)          // https:// oder http:// entfernen
            s = s.substringBefore('/')               // Pfad entfernen
            s = s.substringBefore('?')               // Query entfernen
            s = s.substringBefore('#')               // Fragment entfernen
            s = s.substringBeforeLast(':')          // Port entfernen
            s = s.removePrefix("www.")               // Subdomain entfernen

            return s.trim()
        }
    }
}