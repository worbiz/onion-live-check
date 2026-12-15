package app.onionlive.checker.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * Prueft eine heruntergeladene APK, **bevor** sie dem System-Installer
 * uebergeben wird.
 *
 * Drei Bedingungen muessen gleichzeitig erfuellt sein:
 * 1. Paketname ist der Release-Paketname.
 * 2. Die Signatur entspricht dem gepinnten Release-Zertifikat.
 * 3. Der Versionscode ist hoeher als der der laufenden App.
 *
 * Der Signatur-Vergleich ist der eigentliche Schutz gegen eine manipulierten
 * Download: Selbst wenn ein Angreifer den Netzwerkverkehr kontrollierte, kann er
 * keine APK erzeugen, die mit dem Release-Schluessel signiert ist.
 *
 * Android installiert nur, wenn auch das System die Signatur akzeptiert - diese
 * Pruefung ist eine Vorabkontrolle mit klarer Fehlermeldung, kein Ersatz.
 */
class ApkVerifier(
    private val context: Context,
    private val expectedCertSha256: String = UpdateConstants.RELEASE_CERT_SHA256,
    private val expectedPackage: String = UpdateConstants.RELEASE_PACKAGE,
    /**
     * Installierter Versionscode. Als Funktion hereingereicht, damit die
     * Pruefung in einem Instrumentationstest mit einer festen Ausgangsversion
     * laufen kann - die Produktion liest weiterhin die echte App.
     */
    private val installedVersionCodeProvider: () -> Long? = { installedVersionCode(context) },
) {

    data class Verified(
        val file: File,
        val versionCode: Long,
        val versionName: String?,
        val torVersion: TorVersion?,
    )

    sealed interface Result {
        data class Valid(val apk: Verified) : Result

        data class Invalid(val reason: String) : Result
    }

    fun verify(file: File): Result {
        if (!file.isFile || file.length() <= 0L) {
            return Result.Invalid("Datei fehlt oder ist leer")
        }

        val manager = context.packageManager
        val flags = PackageManager.GET_META_DATA or signatureFlag()
        val info: PackageInfo = try {
            manager.getPackageArchiveInfo(file.absolutePath, flags)
        } catch (t: Throwable) {
            return Result.Invalid("APK nicht lesbar: ${t.javaClass.simpleName}")
        } ?: return Result.Invalid("Keine gueltige APK")

        // Manche Android-Versionen brauchen diese Angabe, um Ressourcen aus
        // einer APK ausserhalb des installierten Pakets zu lesen.
        info.applicationInfo?.apply {
            sourceDir = file.absolutePath
            publicSourceDir = file.absolutePath
        }

        if (info.packageName != expectedPackage) {
            return Result.Invalid("Falsches Paket: ${info.packageName}")
        }

        val newCode = versionCode(info)
        val currentCode = installedVersionCodeProvider()
            ?: return Result.Invalid("Installierte App-Version nicht lesbar")
        if (newCode <= currentCode) {
            return Result.Invalid("Keine neuere Version ($newCode <= $currentCode)")
        }

        val expected = normalize(expectedCertSha256)
        val signerDigests = signerDigests(info)
        if (signerDigests.isEmpty()) {
            return Result.Invalid("APK ohne Signatur")
        }
        if (signerDigests.none { it == expected }) {
            return Result.Invalid("Signatur passt nicht zum Release-Schluessel")
        }

        val torVersion = info.applicationInfo?.metaData
            ?.getString(UpdateConstants.TOR_VERSION_META)
            ?.let { TorVersion.parse(it) }

        return Result.Valid(
            Verified(
                file = file,
                versionCode = newCode,
                versionName = info.versionName,
                torVersion = torVersion,
            ),
        )
    }

    private fun versionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    private fun signatureFlag(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    private fun signerDigests(info: PackageInfo): List<String> {
        val digest = MessageDigest.getInstance("SHA-256")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signers = info.signingInfo?.apkContentsSigners ?: return emptyList()
            return signers.map { signature ->
                digest.update(signature.toByteArray())
                normalize(digest.digest().toHex())
            }
        }

        @Suppress("DEPRECATION")
        val signatures = info.signatures ?: return emptyList()
        return signatures.map { signature ->
            digest.update(signature.toByteArray())
            normalize(digest.digest().toHex())
        }
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02X".format(it) }

    private fun normalize(value: String): String =
        value.replace(":", "").replace(" ", "").uppercase(Locale.ROOT)
}

/** Versionscode der laufenden App; null, wenn nicht lesbar. */
private fun installedVersionCode(context: Context): Long? = try {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        info.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        info.versionCode.toLong()
    }
} catch (t: Throwable) {
    null
}
