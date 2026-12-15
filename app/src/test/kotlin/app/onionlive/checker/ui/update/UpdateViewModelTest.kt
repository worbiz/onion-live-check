package app.onionlive.checker.ui.update

import app.onionlive.checker.update.ApkDownload
import app.onionlive.checker.update.ApkDownloader
import app.onionlive.checker.update.ApkVerifier
import app.onionlive.checker.update.AppRelease
import app.onionlive.checker.update.CheckStep
import app.onionlive.checker.update.TorUpdateCheck
import app.onionlive.checker.update.TorUpdateStatus
import app.onionlive.checker.update.TorVersion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Tests der Update-Oberflaeche ohne Tor und ohne Netz.
 *
 * Wichtig sind die Fehlerpfade: Ein Abbruch oder eine Ausnahme darf die
 * Oberflaeche nicht in "laeuft" haengen lassen, und ein fehlgeschlagener
 * Download muss als solcher sichtbar werden.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private lateinit var checker: FakeChecker
    private lateinit var downloader: FakeDownloader
    private lateinit var viewModel: UpdateViewModel

    private val release = AppRelease(
        versionName = "0.4.0",
        assetName = "app-arm64-v8a-release.apk",
        downloadUrl = "https://github.com/worbiz/onion-live-check/releases/download/v0.4.0/app-arm64-v8a-release.apk",
        sizeBytes = 17_000_000L,
    )

    private val updateAvailable = TorUpdateStatus.UpdateAvailable(
        installed = TorVersion(0, 4, 9, 5),
        latest = TorVersion(0, 5, 0, 0),
        official = TorVersion(0, 5, 0, 0),
        release = release,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        checker = FakeChecker()
        downloader = FakeDownloader()
        viewModel = UpdateViewModel(checker, downloader, selfUpdateSupported = true)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `Erfolgreiche Pruefung setzt das Ergebnis`() = runTest(dispatcher) {
        checker.result = updateAvailable

        viewModel.check()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.checking)
        assertEquals(updateAvailable, state.status)
        assertTrue(state.hasResult)
    }

    @Test
    fun `Schritte werden waehrend der Pruefung gemeldet`() = runTest(dispatcher) {
        checker.gate = CompletableDeferred()

        viewModel.check()
        runCurrent()

        assertEquals(CheckStep.ANDROID_TOR, viewModel.uiState.value.step)
        assertTrue(viewModel.uiState.value.checking)

        checker.gate?.complete(Unit)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.checking)
    }

    @Test
    fun `Ausnahme in der Pruefung wird als Fehler angezeigt`() = runTest(dispatcher) {
        checker.error = IllegalStateException("kaputt")

        viewModel.check()
        advanceUntilIdle()

        val status = viewModel.uiState.value.status
        assertTrue(status is TorUpdateStatus.Failed)
        assertEquals(TorUpdateStatus.Failure.INTERNAL, (status as TorUpdateStatus.Failed).reason)
        assertTrue(status.detail.orEmpty().contains("kaputt"))
        assertFalse(viewModel.uiState.value.checking)
    }

    @Test
    fun `Doppelter Start waehrend der Pruefung prueft nur einmal`() = runTest(dispatcher) {
        checker.gate = CompletableDeferred()

        viewModel.check()
        runCurrent()
        viewModel.check()
        viewModel.check()

        assertEquals(1, checker.calls)

        checker.gate?.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, checker.calls)
    }

    @Test
    fun `Download ohne verfuegbares Update startet nicht`() = runTest(dispatcher) {
        viewModel.download()
        advanceUntilIdle()

        assertEquals(0, downloader.calls)
        assertTrue(viewModel.uiState.value.download is DownloadPhase.None)
    }

    @Test
    fun `Erfolgreicher Download ist bereit fuer den Installer`() = runTest(dispatcher) {
        checker.result = updateAvailable
        viewModel.check()
        advanceUntilIdle()

        val apk = ApkVerifier.Verified(
            file = File("/tmp/update.apk"),
            versionCode = 7,
            versionName = "0.4.0",
            torVersion = TorVersion(0, 5, 0, 0),
        )
        downloader.result = ApkDownloader.Result.Ready(apk)

        viewModel.download()
        advanceUntilIdle()

        val phase = viewModel.uiState.value.download
        assertTrue(phase is DownloadPhase.Prepared)
        val prepared = phase as DownloadPhase.Prepared
        assertEquals("0.4.0", prepared.appVersion)
        assertEquals(apk, prepared.apk)
    }

    @Test
    fun `Download-Fehler wird mit Grund und Detail angezeigt`() = runTest(dispatcher) {
        checker.result = updateAvailable
        viewModel.check()
        advanceUntilIdle()

        downloader.result = ApkDownloader.Result.Failed(
            reason = ApkDownloader.Reason.VERIFY,
            detail = "Signatur passt nicht zum Release-Schluessel",
        )

        viewModel.download()
        advanceUntilIdle()

        val phase = viewModel.uiState.value.download
        assertTrue(phase is DownloadPhase.Failed)
        val failed = phase as DownloadPhase.Failed
        assertEquals(ApkDownloader.Reason.VERIFY, failed.reason)
        assertEquals("Signatur passt nicht zum Release-Schluessel", failed.detail)
    }

    @Test
    fun `Ausnahme im Download wird als interner Fehler angezeigt`() = runTest(dispatcher) {
        checker.result = updateAvailable
        viewModel.check()
        advanceUntilIdle()

        downloader.error = IllegalStateException("abgebrochen")

        viewModel.download()
        advanceUntilIdle()

        val phase = viewModel.uiState.value.download
        assertTrue(phase is DownloadPhase.Failed)
        val failed = phase as DownloadPhase.Failed
        assertEquals(ApkDownloader.Reason.INTERNAL, failed.reason)
        assertTrue(failed.detail.orEmpty().contains("abgebrochen"))
    }

    @Test
    fun `Zuruecksetzen entfernt einen Fehler`() = runTest(dispatcher) {
        checker.result = updateAvailable
        viewModel.check()
        advanceUntilIdle()
        downloader.result = ApkDownloader.Result.Failed(ApkDownloader.Reason.DOWNLOAD)

        viewModel.download()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.download is DownloadPhase.Failed)

        viewModel.resetDownload()

        assertTrue(viewModel.uiState.value.download is DownloadPhase.None)
    }

    private class FakeChecker : TorUpdateCheck {
        var calls: Int = 0
            private set
        var gate: CompletableDeferred<Unit>? = null
        var result: TorUpdateStatus = TorUpdateStatus.Idle
        var error: Throwable? = null

        override suspend fun check(onStep: (CheckStep) -> Unit): TorUpdateStatus {
            calls++
            onStep(CheckStep.STARTING_TOR)
            onStep(CheckStep.ANDROID_TOR)
            gate?.await()
            error?.let { throw it }
            return result
        }
    }

    private class FakeDownloader : ApkDownload {
        var calls: Int = 0
            private set
        var result: ApkDownloader.Result = ApkDownloader.Result.Failed(ApkDownloader.Reason.INTERNAL)
        var error: Throwable? = null

        override suspend fun download(
            release: AppRelease,
            onProgress: (bytesRead: Long, totalBytes: Long?) -> Unit,
        ): ApkDownloader.Result {
            calls++
            error?.let { throw it }
            return result
        }
    }
}
