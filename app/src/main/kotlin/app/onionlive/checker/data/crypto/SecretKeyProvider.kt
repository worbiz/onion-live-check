package app.onionlive.checker.data.crypto

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Liefert den symmetrischen Schluessel fuer die Bibliothek.
 *
 * Als Interface, damit die Verschluesselung auch **ohne Geraet** testbar ist
 * (JVM-Tests nutzen [InMemorySecretKeyProvider]).
 */
interface SecretKeyProvider {
    /** Gibt den Schluessel zurueck und erzeugt ihn beim ersten Aufruf. */
    fun getOrCreateKey(): SecretKey
}

/**
 * Schluessel im Android Keystore.
 *
 * Eigenschaften:
 * - **nicht exportierbar** – der Schluessel kann das Gerät nie verlassen
 * - **hardwaregebunden**, sofern das Gerät das anbietet
 * - nur waehrend entsperrtem Geraet verwendbar (`setUnlockedDeviceRequired`),
 *   damit ein ausgeraubtes, gesperrtes Geraet keine Daten preisgibt
 */
class KeystoreSecretKeyProvider(
    private val alias: String = DEFAULT_ALIAS,
) : SecretKeyProvider {

    override fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AesGcm.KEY_SIZE_BITS)
            // Erst ab API 28 verfuegbar; davor bleibt der Schluessel unveraendert nutzbar.
            .also { builder ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    builder.setUnlockedDeviceRequired(true)
                }
            }
            .build()

        generator.init(spec)
        return generator.generateKey()
    }

    /** Loescht den Schluessel – die verschluesselten Daten sind danach unlesbar. */
    fun deleteKey() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
    }

    companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"

        /** App-spezifischer Alias; "onionlive" ist der Paketname-Anfang. */
        const val DEFAULT_ALIAS = "app.onionlive.checker.library.v1"
    }
}

/**
 * Schluessel nur im Arbeitsspeicher – ausschliesslich fuer Tests.
 * Damit laesst sich beweisen, dass die Verschluesselung wirklich greift,
 * ohne ein Geraet zu benoetigen.
 */
class InMemorySecretKeyProvider(
    private val key: SecretKey = generateKey(),
) : SecretKeyProvider {

    override fun getOrCreateKey(): SecretKey = key

    companion object {
        fun generateKey(): SecretKey =
            KeyGenerator.getInstance("AES").apply { init(AesGcm.KEY_SIZE_BITS) }.generateKey()
    }
}
