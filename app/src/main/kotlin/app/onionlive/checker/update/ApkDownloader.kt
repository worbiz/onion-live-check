package app.onionlive.checker.update

import app.onionlive.checker.probe.TorHttpClient
import app.onionlive.checker.tor.TorController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Schnittstelle des APK-Downloads. Die Oberflaeche haengt nur davon ab,
 * damit Erfolgs- und Fehlerpfade ohne Netz getestet werden koennen.
 */
interface ApkDownload {
    suspend fun download(
        release: AppRelease,
        onProgress: (bytesRead: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    ): ApkDownloader.Result
}

/**
 * Laedt eine Release-APK ueber Tor und prueft sie anschliessend mit
 * [ApkVerifier].
 *
 * Es gibt genau einen Ablageort (`cacheDir/updates/update.apk`). Alte Dateien
 * werden vor jedem Download entfernt, damit keine fremde oder veraltete APK
 * liegen bleibt.
 */
class ApkDownloader(
    private val client: TorHttpClient,
    private val verifier: ApkVerifier,
    private val tor: TorController,
    private val cacheDir: File,
) : ApkDownload {

    sealed interface Result {
        data class Ready(val apk: ApkVerifier.Verified) : Result

        data class Failed(val reason: Reason, val detail: String? = null) : Result
    }

    enum class Reason { TOR_UNAVAILABLE, DOWNLOAD, VERIFY, INTERNAL }

    override suspend fun download(
        release: AppRelease,
        onProgress: (bytesRead: Long, totalBytes: Long?) -> Unit,
    ): Result = withContext(Dispatchers.IO) {
        tor.acquireUse()
        try {
            if (!tor.ensureReady() || tor.socksPort.value <= 0) {
                return@withContext Result.Failed(Reason.TOR_UNAVAILABLE)
            }

            val directory = File(cacheDir, UpdateConstants.APK_CACHE_DIR).apply { mkdirs() }
            directory.listFiles()?.forEach { runCatching { it.delete() } }
            val destination = File(directory, APK_FILE_NAME)

            try {
                client.download(
                    proxyPort = tor.socksPort.value,
                    url = release.downloadUrl,
                    destination = destination,
                    allowedHosts = UpdateConstants.DOWNLOAD_HOSTS,
                    onProgress = onProgress,
                )
            } catch (t: Throwable) {
                runCatching { destination.delete() }
                if (t is CancellationException) throw t
                return@withContext Result.Failed(Reason.DOWNLOAD, safeDetail(t))
            }

            when (val result = verifier.verify(destination)) {
                is ApkVerifier.Result.Valid -> Result.Ready(result.apk)

                is ApkVerifier.Result.Invalid -> {
                    runCatching { destination.delete() }
                    Result.Failed(Reason.VERIFY, result.reason)
                }
            }
        } finally {
            tor.releaseUse()
        }
    }

    private fun safeDetail(t: Throwable): String {
        val message = t.message?.take(160)?.replace('\n', ' ')
        return if (message.isNullOrBlank()) t.javaClass.simpleName else "${t.javaClass.simpleName}: $message"
    }

    companion object {
        const val APK_FILE_NAME = "update.apk"
    }
}
