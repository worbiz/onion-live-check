package app.onionlive.checker.tor

import app.onionlive.checker.tor.bridge.BridgeConfig
import app.onionlive.checker.tor.guard.EntryGuard

/**
 * Alles, was beim Start des eingebetteten Tors aus den Nutzereinstellungen
 * kommt. Bewusst eine Momentaufnahme: Aendert der Nutzer die Einstellungen,
 * wird Tor gestoppt und beim naechsten Check mit dieser neuen Aufnahme
 * gestartet.
 */
data class TorLaunchConfig(
    val bridges: BridgeConfig = BridgeConfig.Disabled,
    val guard: EntryGuard = EntryGuard(),
) {
    /** Bridges haben Vorrang; Guard-Optionen waeren dann wirkungslos. */
    val guardActive: Boolean get() = !bridges.isActive && !guard.isAutomatic
}

/**
 * Muss der laufende Daemon fuer [next] neu gestartet werden?
 *
 * Reine Entscheidung, damit die Regel ohne Android und ohne laufendes Tor
 * geprueft werden kann. Ein unbekannter (null) Stand gilt als "neu starten":
 * Lieber einmal zu viel als mit einer veralteten Bridge-/Guard-Konfiguration
 * weiterarbeiten.
 */
internal fun restartRequired(applied: TorLaunchConfig?, next: TorLaunchConfig): Boolean =
    applied != next

/** Sichere, nutzeranzeigbare Gruende fuer eine ungueltige Tor-Konfiguration. */
enum class TorConfigReason {
    /** Bridges aktiv, aber keine gueltige Zeile vorhanden. */
    BRIDGE_CONFIG,

    /** Guard-Einstellung ist ungueltig. */
    GUARD_CONFIG,

    /** PT-Binary fehlt oder ist fuer diese ABI nicht ausfuehrbar. */
    PT_MISSING,

    /** Die benoetigten Tor-Optionen liessen sich nicht erzeugen (API-Drift). */
    RAW_OPTIONS,
}

/**
 * Fehler beim Zusammenbauen der Tor-Konfiguration.
 *
 * Die Nachricht enthaelt **keine** Bridge-Zeilen und keine Fingerabdruecke -
 * nur den Grund. Sie kann deshalb gefahrlos in Status und Logs erscheinen.
 */
class TorConfigException(
    val reason: TorConfigReason,
    cause: Throwable? = null,
) : Exception(reason.name, cause)
