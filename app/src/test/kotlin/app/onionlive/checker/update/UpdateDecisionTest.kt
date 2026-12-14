package app.onionlive.checker.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateDecisionTest {

    private val installed = TorVersion(0, 4, 9, 5)
    private val newer = TorVersion(0, 4, 10, 1)
    private val official = TorVersion(0, 4, 10, 1)

    private fun release(version: String) = AppRelease(
        versionName = version,
        assetName = UpdateConstants.APK_ARM64,
        downloadUrl = "https://github.com/worbiz/onion-live-check/releases/download/v$version/app-arm64-v8a-release.apk",
        sizeBytes = 12_345_678L,
    )

    @Test
    fun `kein neueres Tor bedeutet aktuell`() {
        val status = UpdateDecision.decide(
            installed = installed,
            latestAndroid = installed,
            official = official,
            currentApp = AppVersion(0, 2, 0),
            release = release("0.2.0"),
        )

        assertTrue(status is TorUpdateStatus.UpToDate)
        assertEquals(installed, (status as TorUpdateStatus.UpToDate).installed)
        assertEquals(official, status.official)
    }

    @Test
    fun `neueres Tor ohne neues App-Release wartet`() {
        val status = UpdateDecision.decide(
            installed = installed,
            latestAndroid = newer,
            official = official,
            currentApp = AppVersion(0, 2, 0),
            // Das vorhandene Release ist nicht neuer als die laufende App.
            release = release("0.2.0"),
        )

        assertTrue(status is TorUpdateStatus.WaitingForApp)
        assertEquals(newer, (status as TorUpdateStatus.WaitingForApp).latest)
    }

    @Test
    fun `neueres Tor mit neuerem App-Release ist installierbar`() {
        val status = UpdateDecision.decide(
            installed = installed,
            latestAndroid = newer,
            official = official,
            currentApp = AppVersion(0, 2, 0),
            release = release("0.3.0"),
        )

        assertTrue(status is TorUpdateStatus.UpdateAvailable)
        val update = status as TorUpdateStatus.UpdateAvailable
        assertEquals(installed, update.installed)
        assertEquals(newer, update.latest)
        assertEquals("0.3.0", update.release.versionName)
    }

    @Test
    fun `fehlende Metadaten werden als Fehler gemeldet`() {
        val status = UpdateDecision.decide(
            installed = installed,
            latestAndroid = null,
            official = null,
            currentApp = AppVersion(0, 2, 0),
            release = null,
        )

        assertTrue(status is TorUpdateStatus.Failed)
        assertEquals(
            TorUpdateStatus.Failure.METADATA,
            (status as TorUpdateStatus.Failed).reason,
        )
    }

    @Test
    fun `ungueltige installierte Version wird als interner Fehler gemeldet`() {
        val status = UpdateDecision.decide(
            installed = null,
            latestAndroid = newer,
            official = null,
            currentApp = AppVersion(0, 2, 0),
            release = release("0.3.0"),
        )

        assertTrue(status is TorUpdateStatus.Failed)
        assertEquals(
            TorUpdateStatus.Failure.INTERNAL,
            (status as TorUpdateStatus.Failed).reason,
        )
    }

    @Test
    fun `ohne Release-Daten bleibt es beim Warten`() {
        val status = UpdateDecision.decide(
            installed = installed,
            latestAndroid = newer,
            official = official,
            currentApp = AppVersion(0, 2, 0),
            release = null,
        )

        assertTrue(status is TorUpdateStatus.WaitingForApp)
    }
}
