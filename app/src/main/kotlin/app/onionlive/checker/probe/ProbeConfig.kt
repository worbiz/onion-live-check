package app.onionlive.checker.probe

/**
 * Verhalten einer Pruefung, wie der Nutzer es in den Einstellungen waehlt hat.
 *
 * Bewusst getrennt von [app.onionlive.checker.data.settings.AppSettings]:
 * Diese Werte werden pro Pruefung uebernommen, nicht einmal beim Start
 * gelesen - sonst wuerden Aenderungen erst nach einem Neustart wirken.
 */
data class ProbeConfig(
    /** Anzahl der SOCKS-Versuche je Pruefung. */
    val maxAttempts: Int = 3,
    /** Wartezeit zwischen zwei Versuchen. */
    val retryDelayMs: Long = 1_000,
    /** Zeitlimit fuer den Verbindungsaufbau. */
    val connectTimeoutMs: Long = 10_000,
    /** Zeitlimit fuer die Antwort. */
    val readTimeoutMs: Long = 60_000,
) {
    companion object {
        /** Erlaubte Wertebereiche - eine Quelle fuer die Oberflaeche und die Absicherung. */
        const val ATTEMPTS_MIN = 1
        const val ATTEMPTS_MAX = 5
        const val TIMEOUT_MIN_SECONDS = 5
        const val TIMEOUT_MAX_SECONDS = 180

        /**
         * Uebernimmt die Nutzereinstellungen.
         *
         * Die Grenzen werden **zweimal** geprueft: einmal beim Schreiben der
         * Einstellung, einmal hier. Der zweite Durchbruch ist Absicht - die
         * ProbeConfig ist die Stelle, an der die Werte tatsaechlich verwendet
         * werden. Ein zu kurzes Zeitlimit wuerde jede Pruefung unbrauchbar
         * machen, ein zu langes laesst die App haengen.
         */
        fun from(settings: app.onionlive.checker.data.settings.AppSettings): ProbeConfig = ProbeConfig(
            maxAttempts = settings.maxAttempts.coerceIn(ATTEMPTS_MIN, ATTEMPTS_MAX),
            retryDelayMs = DEFAULT_RETRY_DELAY_MS,
            connectTimeoutMs = (settings.connectTimeoutSeconds * 1000L)
                .coerceIn(TIMEOUT_MIN_SECONDS * 1000L, TIMEOUT_MAX_SECONDS * 1000L),
            readTimeoutMs = (settings.readTimeoutSeconds * 1000L)
                .coerceIn(TIMEOUT_MIN_SECONDS * 1000L, TIMEOUT_MAX_SECONDS * 1000L),
        )

        const val DEFAULT_RETRY_DELAY_MS = 1_000L
    }
}
