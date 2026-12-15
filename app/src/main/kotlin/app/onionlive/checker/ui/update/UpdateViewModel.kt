package app.onionlive.checker.ui.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.onionlive.checker.update.ApkDownload
import app.onionlive.checker.update.ApkDownloader
import app.onionlive.checker.update.ApkVerifier
import app.onionlive.checker.update.CheckStep
import app.onionlive.checker.update.TorUpdateCheck
import app.onionlive.checker.update.TorUpdateStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Fortschritt des APK-Downloads. */
sealed interface DownloadPhase {
    data object None : DownloadPhase

    data class Running(val bytesRead: Long, val totalBytes: Long?) : DownloadPhase

    /** Datei geladen und signaturgeprueft - bereit fuer den System-Installer. */
    data class Prepared(
        val apk: ApkVerifier.Verified,
        val appVersion: String,
    ) : DownloadPhase

    data class Failed(
        val reason: ApkDownloader.Reason,
        val detail: String? = null,
    ) : DownloadPhase
}

data class UpdateUiState(
    val checking: Boolean = false,
    val step: CheckStep? = null,
    val status: TorUpdateStatus = TorUpdateStatus.Idle,
    val download: DownloadPhase = DownloadPhase.None,
) {
    val busy: Boolean get() = checking || download is DownloadPhase.Running

    val hasResult: Boolean get() = status !is TorUpdateStatus.Idle
}

/**
 * ViewModel des Tor-Update-Bildschirms.
 *
 * Die Versionspruefung und der Download laufen vollstaendig ueber Tor. Die
 * Installation selbst kann nur das System nach ausdruecklicher Bestaetigung
 * durchfuehren; hier wird lediglich die geprueft Datei bereitgestellt.
 */
class UpdateViewModel(
    private val checker: TorUpdateCheck,
    private val downloader: ApkDownload,
    /** Nur der Release-Build kann sich selbst ersetzen (gleiche Signatur). */
    val selfUpdateSupported: Boolean,
) : ViewModel() {

    private val _uiState = MutableStateFlow(UpdateUiState())
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    fun check() {
        if (_uiState.value.busy) return

        _uiState.update {
            it.copy(
                checking = true,
                step = CheckStep.STARTING_TOR,
                status = TorUpdateStatus.Idle,
                download = DownloadPhase.None,
            )
        }

        viewModelScope.launch {
            val status = try {
                checker.check { step ->
                    _uiState.update { state -> state.copy(step = step) }
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                TorUpdateStatus.Failed(
                    reason = TorUpdateStatus.Failure.INTERNAL,
                    detail = "${t.javaClass.simpleName}: ${t.message ?: "(keine Nachricht)"}",
                )
            }

            _uiState.update { it.copy(checking = false, step = null, status = status) }
        }
    }

    fun download() {
        val state = _uiState.value
        if (state.busy) return
        val status = state.status as? TorUpdateStatus.UpdateAvailable ?: return

        _uiState.update {
            it.copy(
                download = DownloadPhase.Running(
                    bytesRead = 0,
                    totalBytes = status.release.sizeBytes,
                ),
            )
        }

        viewModelScope.launch {
            val result = try {
                downloader.download(status.release) { read, total ->
                    _uiState.update { current ->
                        if (current.download !is DownloadPhase.Running) {
                            current
                        } else {
                            current.copy(
                                download = DownloadPhase.Running(
                                    bytesRead = read,
                                    totalBytes = total ?: status.release.sizeBytes,
                                ),
                            )
                        }
                    }
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                ApkDownloader.Result.Failed(
                    reason = ApkDownloader.Reason.INTERNAL,
                    detail = "${t.javaClass.simpleName}: ${t.message ?: "(keine Nachricht)"}",
                )
            }

            _uiState.update { current ->
                when (result) {
                    is ApkDownloader.Result.Ready -> current.copy(
                        download = DownloadPhase.Prepared(
                            apk = result.apk,
                            appVersion = status.release.versionName,
                        ),
                    )

                    is ApkDownloader.Result.Failed -> current.copy(
                        download = DownloadPhase.Failed(result.reason, result.detail),
                    )
                }
            }
        }
    }

    fun resetDownload() {
        if (_uiState.value.download is DownloadPhase.Running) return
        _uiState.update { it.copy(download = DownloadPhase.None) }
    }
}
