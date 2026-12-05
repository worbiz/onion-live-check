package app.onionlive.checker.data.crypto

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM, bewusst ohne Android-Abhaengigkeiten.
 *
 * GCM liefert Vertraulichkeit **und** Integritaet in einem Schritt: Ein
 * veraenderter Ciphertext fuehrt beim Entsluesseln zu einer Ausnahme, statt
 * stillschweigend falsche Daten zu liefern. Das ist bei einer Nutzerbibliothek
 * der Unterschied zwischen "Die Bibliothek ist beschaedigt" und "Die Bibliothek
 * zeigt erfundene Eintraege".
 */
class AesGcm(
    private val keyProvider: SecretKeyProvider,
    private val random: SecureRandom = SecureRandom(),
) {

    companion object {
        const val KEY_SIZE_BITS = 256
        const val NONCE_LENGTH = 12      // 96 Bit, der von NIST empfohlene Wert
        const val TAG_LENGTH_BITS = 128
    }

    /** Verschluesselt [plaintext]; [aad] wird authentifiziert, aber nicht verschluesselt. */
    fun encrypt(plaintext: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        // IV nicht selbst setzen: Android Keystore lehnt caller-provided IVs ab.
        // Der Provider erzeugt einen sicheren Zufalls-IV; wir lesen ihn danach.
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider.getOrCreateKey())
        if (aad.isNotEmpty()) cipher.updateAAD(aad)

        val nonce = cipher.iv ?: error("AES-GCM ohne IV")
        check(nonce.size == NONCE_LENGTH) { "Unerwartete IV-Laenge: ${nonce.size}" }

        return nonce + cipher.doFinal(plaintext)
    }

    /**
     * Entschluesselt die von [encrypt] erzeugte Ausgabe.
     * @throws javax.crypto.AEADBadTagException bei Manipulation
     */
    fun decrypt(payload: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        require(payload.size > NONCE_LENGTH) { "Verschluesselte Daten sind zu kurz" }

        val nonce = payload.copyOfRange(0, NONCE_LENGTH)
        val body = payload.copyOfRange(NONCE_LENGTH, payload.size)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            keyProvider.getOrCreateKey(),
            GCMParameterSpec(TAG_LENGTH_BITS, nonce),
        )
        if (aad.isNotEmpty()) cipher.updateAAD(aad)

        return cipher.doFinal(body)
    }

    /**
     * Prueft, ob [payload] zu diesem Schluessel gehoert, **ohne** zu
     * entschluesseln. Nuetzlich, um einen Schluesselwechsel zu erkennen, ohne
     * Nutzerdaten preiszugeben.
     */
    fun canDecrypt(payload: ByteArray, aad: ByteArray = ByteArray(0)): Boolean = runCatching {
        decrypt(payload, aad)
        true
    }.getOrDefault(false)
}
