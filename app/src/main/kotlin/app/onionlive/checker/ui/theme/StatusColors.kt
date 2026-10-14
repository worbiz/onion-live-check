package app.onionlive.checker.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.onionlive.checker.domain.CheckStatus

/**
 * Farben fuer die Statussymbole.
 *
 * Bewusst zusaetzliche, klar unterscheidbare Toene statt reiner Rot/Gruen-
 * Semantik: Farbe allein ist fuer manche Nutzerinnen und Nutzer nicht
 * ausreichend - jede Anzeige traegt zusaetzlich ein Symbol und einen Text.
 */
data class StatusColors(
    val online: Color,
    val reachable: Color,
    val offline: Color,
    val unstable: Color,
    val unknown: Color,
    val invalid: Color,
) {
    fun of(status: CheckStatus): Color = when (status) {
        CheckStatus.ONLINE -> online
        CheckStatus.REACHABLE -> reachable
        CheckStatus.OFFLINE -> offline
        CheckStatus.UNSTABLE -> unstable
        CheckStatus.TIMEOUT, CheckStatus.TOR_UNAVAILABLE -> unstable
        CheckStatus.INVALID -> invalid
        CheckStatus.UNKNOWN -> unknown
    }
}

private val LightStatusColors = StatusColors(
    online = Color(0xFF2E7D32),
    reachable = Color(0xFFB26A00),
    offline = Color(0xFFC62828),
    unstable = Color(0xFFEF6C00),
    unknown = Color(0xFF616161),
    invalid = Color(0xFF616161),
)

private val DarkStatusColors = StatusColors(
    online = Color(0xFF81C784),
    reachable = Color(0xFFFFCA28),
    offline = Color(0xFFEF5350),
    unstable = Color(0xFFFFB74D),
    unknown = Color(0xFFBDBDBD),
    invalid = Color(0xFFBDBDBD),
)

/** Statusfarben passend zum aktuellen Schema. */
@Composable
fun statusColors(dark: Boolean): StatusColors =
    if (dark) DarkStatusColors else LightStatusColors
