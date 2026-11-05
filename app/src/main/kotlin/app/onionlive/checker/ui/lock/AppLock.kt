package app.onionlive.checker.ui.lock

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Ergebnis einer Geraetesperre.
 */
sealed interface LockResult {
    data object Unlocked : LockResult

    /** Kein Sensor/keine Bildschirmsperre vorhanden - App bleibt nutzbar. */
    data object NotAvailable : LockResult

    /** Falsche PIN, abgebrochen oder zu viele Versuche. */
    data class Failed(val message: String?) : LockResult
}

/**
 * App-Lock ueber die Geraetesperre (Biometrie, PIN, Muster).
 *
 * Es wird bewusst **keine eigene** Biometrie-Verwaltung in der App
 * implementiert: Die Geraetesperre ist bereits vorhanden, sicherer gepflegt und
 * vom Nutzer ohne Zusatzaufwand beherrschbar. Die App fragt sie nur ab.
 */
class AppLock(private val activity: FragmentActivity) {

    private val allowedAuthenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL

    /**
     * Ist auf diesem Geraet ueberhaupt eine Sperre moeglich?
     *
     * `BiometricManager.canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)` gibt
     * auf einigen Geraeten (besonders API 26-28) faelschlicherweise
     * `BIOMETRIC_ERROR_NONE_ENROLLED` zurueck, obwohl eine PIN gesetzt ist.
     * Deshalb zusaetzlich `KeyguardManager.isDeviceSecure()`, das auf allen
     * API-Stufen zuverlaessig ist.
     */
    fun isAvailable(): Boolean {
        val keyguard = activity.getSystemService(android.app.KeyguardManager::class.java)
        if (keyguard?.isDeviceSecure == true) return true

        return BiometricManager.from(activity).canAuthenticate(allowedAuthenticators) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    /**
     * Zeigt die Systemabfrage. Der Aufruf muss aus einer Activity kommen,
     * waehrend sie im Vordergrund ist.
     */
    fun request(
        title: String,
        subtitle: String? = null,
        onResult: (LockResult) -> Unit,
    ) {
        if (!isAvailable()) {
            onResult(LockResult.NotAvailable)
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)

        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onResult(LockResult.Unlocked)
                }

                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    // Abbruch durch den Nutzer ist kein Fehler, sondern eine Entscheidung
                    if (code == BiometricPrompt.ERROR_USER_CANCELED ||
                        code == BiometricPrompt.ERROR_NEGATIVE_BUTTON
                    ) {
                        onResult(LockResult.Failed(null))
                    } else {
                        onResult(LockResult.Failed(message.toString()))
                    }
                }

                override fun onAuthenticationFailed() {
                    // Wird bei jedem einzelnen Fehlversuch aufgerufen, der Dialog
                    // bleibt aber offen - erst onAuthenticationError beendet ihn.
                }
            },
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .apply { subtitle?.let { setSubtitle(it) } }
            .setAllowedAuthenticators(allowedAuthenticators)
            .build()

        try {
            prompt.authenticate(info)
        } catch (e: Exception) {
            // Manche Geraete kombinieren DEVICE_CREDENTIAL nicht mit
            // negativen Buttons - der Aufruf kann dort scheitern.
            onResult(LockResult.Failed(e.javaClass.simpleName))
        }
    }
}
