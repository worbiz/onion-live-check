package app.onionlive.checker.tor.bridge

/**
 * Persistenz der Bridge-Konfiguration.
 *
 * Bewusst als Interface: [BridgeRepository] ist dadurch ohne Android-Keystore
 * und ohne Dateisystem in JVM-Tests pruefbar. Die produktive Implementierung
 * ist [EncryptedBridgeStore].
 */
interface BridgeStore {

    /** Blockierend; der Aufrufer sorgt fuer einen Hintergrund-Dispatcher. */
    fun load(): EncryptedBridgeStore.LoadResult

    fun save(document: BridgeDocument)

    fun delete()
}
