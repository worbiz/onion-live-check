package app.onionlive.checker.update

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.onionlive.checker.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Prueft [ApkVerifier] gegen eine echte, mit dem Release-Schluessel signierte
 * APK auf dem Geraet.
 *
 * Die Fixture wird nicht mitgeliefert (sie ist ~17 MB). Vor dem Lauf:
 *
 * ```
 * adb push app-arm64-v8a-release.apk \
 *   /sdcard/Android/data/app.onionlive.checker.debug/files/release.apk
 * ```
 *
 * Fehlt die Datei, wird der Test uebersprungen statt falsch zu bestehen.
 * Die erwartete Ausgangsversion wird injiziert, damit der Test unabhaengig
 * vom versionCode des installierten Debug-Builds ist.
 */
@RunWith(AndroidJUnit4::class)
class ApkVerifierInstrumentedTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private val releaseApk: File
        get() = File(context.getExternalFilesDir(null), FIXTURE_NAME)

    @Before
    fun requireFixture() {
        assumeTrue(
            "Fixture fehlt: $FIXTURE_NAME in ${context.getExternalFilesDir(null)}",
            releaseApk.isFile && releaseApk.length() > 0L,
        )
    }

    private fun verifier(
        expectedCert: String = UpdateConstants.RELEASE_CERT_SHA256,
        expectedPackage: String = UpdateConstants.RELEASE_PACKAGE,
        currentVersionCode: Long = 0L,
    ) = ApkVerifier(
        context = context,
        expectedCertSha256 = expectedCert,
        expectedPackage = expectedPackage,
        installedVersionCodeProvider = { currentVersionCode },
    )

    @Test
    fun releaseApkMitReleaseZertifikatIstGueltig() {
        val result = verifier(currentVersionCode = 0L).verify(releaseApk)

        assertTrue("Erwartet gueltig, war: $result", result is ApkVerifier.Result.Valid)
        val apk = (result as ApkVerifier.Result.Valid).apk
        assertTrue("versionCode muss positiv sein", apk.versionCode > 0L)
        assertEquals(
            "Tor-Version muss aus dem Manifest gelesen werden",
            TorVersion.parse(BuildConfig.TOR_VERSION),
            apk.torVersion,
        )
        assertEquals(releaseApk.absolutePath, apk.file.absolutePath)
    }

    @Test
    fun falschesPaketWirdAbgelehnt() {
        val result = verifier(expectedPackage = "app.example.other").verify(releaseApk)

        assertInvalid(result, "Falsches Paket")
    }

    @Test
    fun fremdesZertifikatWirdAbgelehnt() {
        val result = verifier(expectedCert = "00".repeat(32)).verify(releaseApk)

        assertInvalid(result, "Signatur")
    }

    @Test
    fun gleicheOderAeltereVersionWirdAbgelehnt() {
        // Bewusst hoeher als jede reale Version: Der Vergleich muss greifen,
        // bevor Signatur und Manifest ausgewertet werden.
        val result = verifier(currentVersionCode = 999_999L).verify(releaseApk)

        assertInvalid(result, "Keine neuere Version")
    }

    @Test
    fun fehlendeDateiWirdAbgelehnt() {
        val result = verifier().verify(File(releaseApk.parentFile, "fehlt.apk"))

        assertInvalid(result, "Datei fehlt")
    }

    @Test
    fun abgeschnitteneDateiWirdAbgelehnt() {
        val truncated = File(releaseApk.parentFile, "truncated.apk")
        releaseApk.inputStream().use { input ->
            truncated.outputStream().use { output ->
                val buffer = ByteArray(4096)
                val read = input.read(buffer)
                if (read > 0) output.write(buffer, 0, read)
            }
        }

        try {
            val result = verifier().verify(truncated)

            assertInvalid(result, "APK")
        } finally {
            truncated.delete()
        }
    }

    private fun assertInvalid(result: ApkVerifier.Result, expectedText: String) {
        assertTrue("Erwartet ungueltig, war: $result", result is ApkVerifier.Result.Invalid)
        val reason = (result as ApkVerifier.Result.Invalid).reason
        assertTrue("Grund '$reason' enthaelt nicht '$expectedText'", reason.contains(expectedText))
    }

    private companion object {
        const val FIXTURE_NAME = "release.apk"
    }
}
