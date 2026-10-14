package app.onionlive.checker.data.crypto

import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Reiner AES-256-GCM-Baustein.
 *
 * [AesGcm] erzeugt die Nonce selbst (Normalfall: Schluessel kommt aus dem
 * Keystore). Beim Dateiexport liegt die Nonce dagegen im Header, weil dort ein
 * Passwort statt eines Keystore-Schluessels verwendet wird – dafür braucht es
 * diese Variante.
 */
object GcmCipher {

    const val NONCE_LENGTH = 12
    const val TAG_LENGTH_BITS = 128

    fun encrypt(
        key: SecretKey,
        nonce: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray {
        require(nonce.size == NONCE_LENGTH) { "Nonce muss $NONCE_LENGTH Byte lang sein" }

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, nonce))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(plaintext)
    }

    fun decrypt(
        key: SecretKey,
        nonce: ByteArray,
        body: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray {
        require(nonce.size == NONCE_LENGTH) { "Nonce muss $NONCE_LENGTH Byte lang sein" }

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, nonce))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(body)
    }
}
