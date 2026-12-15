package app.onionlive.checker.tor.bridge

import kotlinx.serialization.Serializable

/**
 * Ein von der App unterstuetzter Pluggable Transport.
 *
 * Bewusst nur diese beiden: Sie sind im Tor-Netz die verbreitetsten und
 * werden von lyrebird zuverlaessig bedient. Weitere Transports (meek,
 * WebTunnel) werden abgelehnt, statt eine Funktion anzubieten, die wir nicht
 * testen koennen.
 */
enum class BridgeTransport(val torName: String) {
    OBFS4("obfs4"),
    SNOWFLAKE("snowflake"),
}

/**
 * Vom Nutzer konfigurierte Bridges.
 *
 * Die Zeilen sind **sensibel**: Sie verraten, welche Bruecken der Nutzer
 * benutzt, und koennen in zensierten Netzen ein Ziel sein. Deshalb werden sie
 * ausschliesslich verschluesselt gespeichert (siehe [EncryptedBridgeStore])
 * und niemals geloggt. [toString] ist absichtlich redigiert.
 */
data class BridgeConfig(
    /** Bridges aktiv? Die Zeilen bleiben beim Ausschalten erhalten. */
    val enabled: Boolean = false,
    /** Bereits normalisierte und validierte Bridge-Zeilen. */
    val lines: List<String> = emptyList(),
) {
    /** Werden Bridges tatsaechlich fuer den Tor-Start verwendet? */
    val isActive: Boolean get() = enabled && lines.isNotEmpty()

    val transports: Set<BridgeTransport>
        get() = lines.mapNotNullTo(linkedSetOf()) { line ->
            BridgeTransport.entries.firstOrNull { line.startsWith(it.torName + " ") }
        }

    /** Fuer Logs und Debug-Ausgaben: niemals die Zeilen selbst. */
    override fun toString(): String =
        "BridgeConfig(enabled=$enabled, lines=${lines.size}, transports=${transports.map { it.torName }})"

    companion object {
        val Disabled = BridgeConfig()
    }
}

/** Persistiertes Format der Bridge-Datei (Inhalt ist verschluesselt). */
@Serializable
data class BridgeDocument(
    val version: Int = CURRENT_VERSION,
    val enabled: Boolean = false,
    val lines: List<String> = emptyList(),
) {
    fun toConfig(): BridgeConfig = BridgeConfig(enabled = enabled, lines = lines)

    companion object {
        const val CURRENT_VERSION = 1

        fun from(config: BridgeConfig): BridgeDocument =
            BridgeDocument(enabled = config.enabled, lines = config.lines)
    }
}
