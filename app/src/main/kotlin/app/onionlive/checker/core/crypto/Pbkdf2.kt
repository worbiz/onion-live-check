package app.onionlive.checker.core.crypto

import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Leitet einen AES-Schluessel aus einer Passphrase ab (PBKDF2-HMAC-SHA256).
 *
 * Warum nicht der Geraeteschluessel? Ein Backup der Bibliothek waere sonst
 * unbrauchbar: Der Keystore-Schluessel ist an **dieses** Geraet gebunden.
 * Beim Export wird deshalb bewusst ein eigenes Passwort verlangt - unabhaengig
 * vom Geraet und wiederherstellbar.
 */
object Pbkdf2 {

    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val KEY_BITS = 256

    /**
     * Iterationen. 310 000 entspricht den OWASP-Empfehlungen fuer PBKDF2-HMAC-SHA256
     * (Stand 2023) und dauert auf einem modernen Geraet unter einer Sekunde.
     */
    const val DEFAULT_ITERATIONS = 310_000

    /** Mindestlaenge, damit ein Passwort nicht versehentlich leer bleibt. */
    const val MIN_PASSPHRASE_LENGTH = 8

    class WeakPassphraseException(message: String) : IllegalArgumentException(message)

    fun deriveKey(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int = DEFAULT_ITERATIONS,
    ): javax.crypto.SecretKey {
        require(iterations > 0) { "Iterationen muessen positiv sein" }
        require(salt.isNotEmpty()) { "Salt darf nicht leer sein" }

        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
        return try {
            val abgeleitet = SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec)
            // Wichtig: die PBKDF2-Ausgabe traegt den Algorithmus-Namen
            // "PBKDF2WithHmacSHA256" und damit **keinen** AES-Schluessel.
            // Cipher wuerde sie mit InvalidKeyException ablehnen.
            javax.crypto.spec.SecretKeySpec(abgeleitet.encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun newSalt(length: Int = SALT_LENGTH): ByteArray =
        ByteArray(length).also { SecureRandom().nextBytes(it) }

    /**
     * Prueft eine Passphrase, bevor sie verwendet wird.
     * @throws WeakPassphraseException
     */
    fun requireStrongEnough(passphrase: String) {
        if (passphrase.length < MIN_PASSPHRASE_LENGTH) {
            throw WeakPassphraseException(
                "Passwort muss mindestens $MIN_PASSPHRASE_LENGTH Zeichen haben",
            )
        }
        if (passphrase.all { it.isWhitespace() }) {
            throw WeakPassphraseException("Passwort darf nicht nur aus Leerzeichen bestehen")
        }
    }

    /** Wischen eines Passworts aus dem Speicher (Java kann String-Internierung nicht erzwingen). */
    fun wipe(chars: CharArray) {
        chars.fill('\u0000')
    }

    const val SALT_LENGTH = 16
}
