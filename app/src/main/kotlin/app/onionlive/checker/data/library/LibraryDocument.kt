package app.onionlive.checker.data.library

import kotlinx.serialization.Serializable

/**
 * Ein gespeicherter Hidden Service mit seinem Pruefverlauf.
 *
 * Adressen und Ergebnisse werden nie im Klartext abgelegt – der gesamte
 * Container ist mit AES-256-GCM verschluesselt (siehe `EncryptedLibraryStore`).
 */
@Serializable
data class LibraryEntry(
    /** Kanonische Onion-Adresse (56 Zeichen + .onion). */
    val address: String,
    /** Base32-Public-Key, damit ein Wechsel der Adresse auffaellt. */
    val publicKey: String,
    /** Zeitpunkt der letzten Pruefung (Epoch-Millisekunden). */
    val lastCheckedAt: Long = 0L,
    /** Zuletzt bekannter Status als Name (siehe `CheckStatus`). */
    val lastStatus: String? = null,
    /** Pruefverlauf, neuestes zuerst, begrenzt auf [MAX_HISTORY]. */
    val history: List<CheckRecord> = emptyList(),
) {
    val isNeverChecked: Boolean get() = lastCheckedAt == 0L

    companion object {
        const val MAX_HISTORY = 30
    }
}

/** Ein einzelner Pruefergebnis-Eintrag im Verlauf. */
@Serializable
data class CheckRecord(
    val timestamp: Long,
    val status: String,
    val httpStatus: Int? = null,
    val elapsedMs: Long = 0,
    val title: String? = null,
    val attempts: Int = 1,
)

/**
 * Gesamtformat der Bibliothek.
 *
 * [version] erlaubt spaetere Formatwechsel: Eine alte Datei wird erkannt und
 * kontrolliert migriert, statt dass sie als "unlesbar" endet.
 */
@Serializable
data class LibraryDocument(
    val version: Int = CURRENT_VERSION,
    val entries: List<LibraryEntry> = emptyList(),
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}
