package app.onionlive.checker.tor

import io.matthewnelson.kmp.tor.runtime.core.config.TorOption
import io.matthewnelson.kmp.tor.runtime.core.config.TorSetting
import java.lang.reflect.Method

/**
 * Erzeugt rohe Tor-Optionen, die kmp-tor 2.6.0 nicht oeffentlich anbietet.
 *
 * Hintergrund: kmp-tor deckt Bridges, Pluggable Transports und Entry-Guards
 * nicht mit einem typisierten Kontrakt ab (Upstream-Issue #626). Die
 * Tor-Optionen selbst existieren aber in [TorOption], und [TorSetting] laesst
 * sich ueber die internen Konvertierungsfunktionen bauen. Diese Funktionen
 * heissen auf der JVM `toLineItem$<modul>` / `toSetting$<modul>`; der
 * Modulsuffix unterscheidet sich zwischen JVM und Android.
 *
 * Deshalb wird bewusst **nach Praefix** gesucht und die Signatur geprueft.
 * Schlaegt das fehl (API-Drift), gibt es eine klare [TorConfigException] -
 * lieber kein Start als eine still falsch konfigurierte Verbindung.
 *
 * Der Zugriff ist auf diese eine Klasse begrenzt. Bridge-Zeilen tauchen weder
 * in Fehlermeldungen noch in Logs auf.
 */
internal object TorRawSettings {

    /**
     * Baut die zusaetzlichen Einstellungen.
     *
     * @param bridges aktive Bridges (nur aufrufen, wenn [BridgeConfig.isActive])
     * @param guard Guard-Auswahl (wird bei aktiven Bridges ignoriert)
     * @param transportExecutable absoluter Pfad zu `liblyrebird.so`
     */
    fun build(
        bridges: app.onionlive.checker.tor.bridge.BridgeConfig,
        guard: app.onionlive.checker.tor.guard.EntryGuard,
        transportExecutable: String?,
    ): List<TorSetting> = try {
        if (bridges.isActive) {
            buildBridges(bridges, transportExecutable)
        } else {
            buildGuard(guard)
        }
    } catch (t: TorConfigException) {
        throw t
    } catch (t: Throwable) {
        throw TorConfigException(TorConfigReason.RAW_OPTIONS, t)
    }

    private fun buildBridges(
        bridges: app.onionlive.checker.tor.bridge.BridgeConfig,
        transportExecutable: String?,
    ): List<TorSetting> {
        if (bridges.lines.isEmpty()) throw TorConfigException(TorConfigReason.BRIDGE_CONFIG)
        val executable = transportExecutable
            ?: throw TorConfigException(TorConfigReason.PT_MISSING)

        val transports = bridges.transports
        if (transports.isEmpty()) throw TorConfigException(TorConfigReason.BRIDGE_CONFIG)

        // Nur Transports nennen, die in den Zeilen wirklich vorkommen.
        // lyrebird beherrscht mehr, aber Tor startet nur die angeforderten.
        val plugin = transports.joinToString(",") { it.torName } +
            " exec " + quote(executable)

        val bridgeItems = bridges.lines.map { line ->
            lineItem(TorOption.Bridge, line)
        }

        return listOf(
            settingOf(TorOption.ClientTransportPlugin, plugin),
            settingOfItems(bridgeItems),
            settingOf(TorOption.UseBridges, "1"),
        )
    }

    private fun buildGuard(guard: app.onionlive.checker.tor.guard.EntryGuard): List<TorSetting> {
        if (guard.isAutomatic) return emptyList()

        val normalized = when (val result = guard.validate()) {
            is app.onionlive.checker.tor.guard.EntryGuard.Result.Valid -> result.guard
            is app.onionlive.checker.tor.guard.EntryGuard.Result.Invalid ->
                throw TorConfigException(TorConfigReason.GUARD_CONFIG)
        }

        val entryNodes = normalized.entryNodes
            ?: throw TorConfigException(TorConfigReason.GUARD_CONFIG)

        val settings = mutableListOf(settingOf(TorOption.EntryNodes, entryNodes))
        if (normalized.strictNodes) {
            settings += settingOf(TorOption.StrictNodes, "1")
        }
        return settings
    }

    /**
     * Tor-Konfiguration ist zeilenbasiert. Ein Pfad mit Leerzeichen muss
     * deshalb in Anfuehrungszeichen stehen; Steuerzeichen sind unzulaessig.
     */
    private fun quote(value: String): String {
        require(value.none { it.isISOControl() }) { "Pfad mit Steuerzeichen" }
        if (value.none { it.isWhitespace() }) return value
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }

    private fun settingOf(option: TorOption, value: String): TorSetting =
        settingOfItems(listOf(lineItem(option, value)))

    private fun settingOfItems(items: List<Any>): TorSetting {
        val set = LinkedHashSet<Any>(items)
        val method = toSettingMethod
        return method.invoke(settingCompanion, set, emptyMap<String, Any>()) as? TorSetting
            ?: throw TorConfigException(TorConfigReason.RAW_OPTIONS)
    }

    private fun lineItem(option: TorOption, value: String): Any {
        val method = toLineItemMethod
        return method.invoke(lineItemCompanion, option, value, emptySet<String>())
            ?: throw TorConfigException(TorConfigReason.RAW_OPTIONS)
    }

    // --- Reflexion, bewusst defensiv ------------------------------------------

    private val lineItemCompanion: Any by lazy {
        val lineItemClass = Class.forName(
            "io.matthewnelson.kmp.tor.runtime.core.config.TorSetting\$LineItem",
        )
        lineItemClass.getField("Companion").get(null)
            ?: throw TorConfigException(TorConfigReason.RAW_OPTIONS)
    }

    private val settingCompanion: Any by lazy {
        TorSetting::class.java.getField("Companion").get(null)
            ?: throw TorConfigException(TorConfigReason.RAW_OPTIONS)
    }

    private val toLineItemMethod: Method by lazy {
        lineItemCompanion.javaClass.methods.firstOrNull { method ->
            method.name.startsWith("toLineItem\$") &&
                method.parameterTypes.size == 3 &&
                method.parameterTypes[0] == TorOption::class.java &&
                method.parameterTypes[1] == String::class.java &&
                Set::class.java.isAssignableFrom(method.parameterTypes[2])
        } ?: throw TorConfigException(TorConfigReason.RAW_OPTIONS)
    }

    private val toSettingMethod: Method by lazy {
        settingCompanion.javaClass.methods.firstOrNull { method ->
            method.name.startsWith("toSetting\$") &&
                method.parameterTypes.size == 2 &&
                Set::class.java.isAssignableFrom(method.parameterTypes[0]) &&
                Map::class.java.isAssignableFrom(method.parameterTypes[1])
        } ?: throw TorConfigException(TorConfigReason.RAW_OPTIONS)
    }
}
