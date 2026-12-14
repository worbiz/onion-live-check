package app.onionlive.checker.hardening

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regressionstests fuer die Datenschutz-Haertung.
 *
 * Diese Tests schuetzen Invarianten, die beim Umbau des Manifests oder der
 * Ressourcen leicht versehentlich verloren gehen. Sie lesen die Dateien direkt
 * aus `src/main`, da Unit-Tests ohne Android-Geraet laufen (Instrumented-Tests
 * waeren hierfuer nicht noetig).
 */
class SecurityPolicyTest {

    private fun resource(name: String): String =
        File("src/main/res/xml/$name").readText()

    @Test
    fun `Klartextverkehr ist global verboten`() {
        val nsc = resource("network_security_config.xml")
        assertTrue(
            "cleartextTrafficPermitted muss false sein",
            nsc.contains("cleartextTrafficPermitted=\"false\""),
        )
    }

    @Test
    fun `Keine benutzerdefinierten Trust-Anchor-Store`() {
        val nsc = resource("network_security_config.xml")
        assertTrue(
            "Es darf keinen section/domain-Trust-Store geben",
            !nsc.contains("<domain-config") && !nsc.contains("<domain"),
        )
        assertTrue(
            "Nur System-Certificates als Anker",
            nsc.contains("<certificates src=\"system\" />"),
        )
    }

    @Test
    fun `Cloud-Backup und Geraeteuebertragung schliessen alles aus`() {
        val rules = resource("data_extraction_rules.xml")
        val cloud = rules.substringAfter("<cloud-backup>").substringBefore("</cloud-backup>")
        val transfer = rules.substringAfter("<device-transfer>").substringBefore("</device-transfer>")

        for (domain in listOf("root", "database", "sharedpref", "external", "file")) {
            assertTrue(
                "cloud-backup muss $domain ausschliessen",
                cloud.contains("<exclude domain=\"$domain\" />"),
            )
            assertTrue(
                "device-transfer muss $domain ausschliessen",
                transfer.contains("<exclude domain=\"$domain\" />"),
            )
        }
    }

    @Test
    fun `Manifest erlaubt nur INTERNET, Selbst-Update und keine Backups`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()

        assertTrue("usesCleartextTraffic=false fehlt",
            manifest.contains("android:usesCleartextTraffic=\"false\""))
        assertTrue("allowBackup=false fehlt",
            manifest.contains("android:allowBackup=\"false\""))
        assertTrue("fullBackupContent=false fehlt",
            manifest.contains("android:fullBackupContent=\"false\""))

        val permissions = Regex("""uses-permission android:name="([^"]+)"""")
            .findAll(manifest)
            .map { it.groupValues[1] }
            .toList()

        // REQUEST_INSTALL_PACKAGES ist ausschliesslich fuer das signaturgepruefte
        // Selbst-Update noetig; jede weitere Berechtigung waere eine Regression.
        assertEquals(
            "Es sind genau INTERNET und REQUEST_INSTALL_PACKAGES erlaubt",
            listOf(
                "android.permission.INTERNET",
                "android.permission.REQUEST_INSTALL_PACKAGES",
            ),
            permissions,
        )
    }

    @Test
    fun `Signiermaterial kann nicht versehentlich eingecheckt werden`() {
        // Ausgehend vom Modul-Verzeichnis (Arbeitsverzeichnis der Unit-Tests) nach oben suchen.
        val gitignore = generateSequence(File(".").absoluteFile) { it.parentFile }
            .map { File(it, ".gitignore") }
            .firstOrNull { it.isFile }
            ?.readText()
            ?: error("Keine .gitignore gefunden")

        for (pattern in listOf("*.jks", "*.keystore", "keystore.properties")) {
            assertTrue(
                "$pattern muss ignoriert werden",
                gitignore.lines().any { it.trim() == pattern },
            )
        }
    }
}