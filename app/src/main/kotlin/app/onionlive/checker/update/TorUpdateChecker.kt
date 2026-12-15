package app.onionlive.checker.update

import app.onionlive.checker.BuildConfig
import app.onionlive.checker.probe.reasonName
import app.onionlive.checker.tor.TorController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Ergebnis einer Tor-Update-Pruefung.
 */
sealed interface TorUpdateStatus {

    data object Idle : TorUpdateStatus

    /** Fuer Android gibt es keine neuere Tor-Version. */
    data class UpToDate(
        val installed: TorVersion,
        val official: TorVersion?,
    ) : TorUpdateStatus

    /** Neuere Android-Tor-Version vorhanden, aber noch kein App-Release damit. */
    data class WaitingForApp(
        val installed: TorVersion,
        val latest: TorVersion,
        val official: TorVersion?,
    ) : TorUpdateStatus

    /** Neuere App-Version inklusive neuerem Tor kann installiert werden. */
    data class UpdateAvailable(
        val installed: TorVersion,
        val latest: TorVersion,
        val official: TorVersion?,
        val release: AppRelease,
    ) : TorUpdateStatus

    data class Failed(
        val reason: Failure,
        val detail: String? = null,
    ) : TorUpdateStatus

    enum class Failure { TOR_UNAVAILABLE, METADATA, NETWORK, INTERNAL }
}

/** Fortschrittsschritte waehrend der Pruefung (fuer die Anzeige). */
enum class CheckStep { STARTING_TOR, ANDROID_TOR, OFFICIAL_TOR, APP_RELEASE }

/**
 * Reine Entscheidungslogik, bewusst ohne Netzwerk und ohne Android.
 * Dadurch vollstaendig in JVM-Tests pruefbar.
 */
object UpdateDecision {

    fun decide(
        installed: TorVersion?,
        latestAndroid: TorVersion?,
        official: TorVersion?,
        currentApp: AppVersion?,
        release: AppRelease?,
    ): TorUpdateStatus {
        if (installed == null) {
            return TorUpdateStatus.Failed(TorUpdateStatus.Failure.INTERNAL, "Ungueltige Tor-Version im Build")
        }
        if (latestAndroid == null) {
            return TorUpdateStatus.Failed(TorUpdateStatus.Failure.METADATA, "Keine Tor-Version gefunden")
        }

        if (latestAndroid <= installed) {
            return TorUpdateStatus.UpToDate(installed = installed, official = official)
        }

        val releaseVersion = release?.let { AppVersion.parse(it.versionName) }
        val newerApp = release != null &&
            releaseVersion != null &&
            currentApp != null &&
            releaseVersion > currentApp

        return if (newerApp) {
            TorUpdateStatus.UpdateAvailable(
                installed = installed,
                latest = latestAndroid,
                official = official,
                release = release,
            )
        } else {
            TorUpdateStatus.WaitingForApp(
                installed = installed,
                latest = latestAndroid,
                official = official,
            )
        }
    }
}

/**
 * Schnittstelle der Update-Pruefung. Die Oberflaeche haengt nur davon ab,
 * damit Fehlerpfade ohne Netz und ohne Tor getestet werden koennen.
 */
interface TorUpdateCheck {
    suspend fun check(onStep: (CheckStep) -> Unit = {}): TorUpdateStatus
}

/**
 * Prueft, ob eine neuere Tor-Version fuer Android verfuegbar ist und ob es dazu
 * ein installierbares App-Release gibt.
 *
 * Alle Abfragen laufen ueber den lokalen Tor-SOCKS-Port. Es werden nur
 * oeffentliche Versionsangaben geladen - keine Kennungen, keine Konten.
 */
class TorUpdateChecker(
    private val tor: TorController,
    private val androidTor: AndroidTorReleaseSource,
    private val officialTor: OfficialTorReleaseSource,
    private val appReleases: AppReleaseSource,
    private val installedTor: TorVersion? = TorVersion.parse(BuildConfig.TOR_VERSION),
    private val currentApp: AppVersion? = AppVersion.parse(BuildConfig.VERSION_NAME),
) : TorUpdateCheck {

    override suspend fun check(onStep: (CheckStep) -> Unit): TorUpdateStatus = withContext(Dispatchers.IO) {
        tor.acquireUse()
        try {
            onStep(CheckStep.STARTING_TOR)
            if (!tor.ensureReady() || tor.socksPort.value <= 0) {
                return@withContext TorUpdateStatus.Failed(
                    reason = TorUpdateStatus.Failure.TOR_UNAVAILABLE,
                    detail = tor.state.value.reasonName(),
                )
            }

            val port = tor.socksPort.value

            onStep(CheckStep.ANDROID_TOR)
            var androidTorError: String? = null
            val latestAndroid = try {
                androidTor.latest(port)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                androidTorError = safeDetail(t)
                null
            }

            onStep(CheckStep.OFFICIAL_TOR)
            val official = try {
                officialTor.latest(port)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                null
            }

            if (androidTorError != null) {
                // Ohne Android-Tor-Metadaten keine belastbare Aussage. Trotzdem
                // App-Release prüfen, damit der Nutzer die Info sieht.
                onStep(CheckStep.APP_RELEASE)
                val release = try {
                    appReleases.latest(port)
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    null
                }
                val releaseHint = release?.versionName?.let { "; App-Release: $it" }.orEmpty()
                return@withContext TorUpdateStatus.Failed(
                    reason = TorUpdateStatus.Failure.NETWORK,
                    detail = "$androidTorError (Tor-Exit ggf. blockiert – erneut versuchen)$releaseHint",
                )
            }

            if (installedTor != null && latestAndroid != null && latestAndroid <= installedTor) {
                return@withContext UpdateDecision.decide(installedTor, latestAndroid, official, currentApp, null)
            }

            onStep(CheckStep.APP_RELEASE)
            val release = try {
                appReleases.latest(port)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                null
            }

            UpdateDecision.decide(installedTor, latestAndroid, official, currentApp, release)
        } finally {
            tor.releaseUse()
        }
    }

    private fun safeDetail(t: Throwable): String {
        val message = t.message?.take(160)?.replace('\n', ' ')
        return if (message.isNullOrBlank()) t.javaClass.simpleName else "${t.javaClass.simpleName}: $message"
    }
}
