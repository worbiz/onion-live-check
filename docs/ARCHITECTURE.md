# Architektur

## Schichten

```
┌──────────────────────────────────────────────────────────────┐
│ ui/          search · library · detail · settings · theme    │  Compose, M3
│              Statusdarstellung, keine Netzlogik              │
├──────────────────────────────────────────────────────────────┤
│ domain/      OnionService · CheckStatus · ProbeResult        │  reine Datenklassen,
│              UseCases                                        │  keine Android-Abhängigkeit
├──────────────────────────────────────────────────────────────┤
│ probe/       ProbeEngine · Socks5Client · HttpProbe          │  Prüflogik, Fehlertaxonomie
│              TlsProbe                                         │
├──────────────────────────────────────────────────────────────┤
│ tor/         OnionAddress (v3-Parser) · TorRuntimeManager    │  Tor-Lebenszyklus
│              TorProvider: EmbeddedTor | OrbotSocks            │
├──────────────────────────────────────────────────────────────┤
│ data/        Room + KeystoreCrypto · DataStore                │  Persistenz
├──────────────────────────────────────────────────────────────┤
│ core/        KeystoreCrypto · RedactingLogger · Formatter     │  Infrastructure
└──────────────────────────────────────────────────────────────┘
```

## Prüfablauf

```
Nutzer tippt Adresse
   │
   ├─► OnionAddress.parse()  ── ungültig? ──► INVALID (kein Netzwerkzugriff!)
   │        └─ base32-decode → 35 Bytes → Version 0x03 → Prüfsumme → Public Key
   │
   ├─► TorRuntimeManager.borrow()  ── Tor bereit? ──► sonst: Bootstrap starten,
   │                                                            ggf. TOR_UNAVAILABLE
   │
   ├─► Socks5Client.connect(onion, port)      ← ATYP=0x03, unaufgelöster Hostname
   │        ├─ 0x00 → erreichbar
   │        ├─ 0x01 (sofort) → Tor nicht bereit
   │        ├─ 0x03/0x04 → kein Descriptor → OFFLINE
   │        └─ Timeout → TIMEOUT
   │        bei Bedarf 2–3 Retries mit frischen Circuits → widersprüchlich? UNSTABLE
   │
   └─► HttpProbe (TLS + GET /)  ──► ONLINE / REACHABLE + Metadaten
```

## TorRuntimeManager

- `TorProvider`-Interface mit zwei Implementierungen:
  - `EmbeddedTorProvider` — kmp-tor, `exec`-Modus, Tor als Kindprozess
  - `OrbotSocksProvider` — SOCKS auf `127.0.0.1:9050 / 9150 / 8118` (für Netze ohne Bridge)
- Referenzzählung: Tor läuft nur, solange mindestens eine Prüfung aktiv ist (plus Idle-Timeout).
- `torrc` wird zur Laufzeit minimal erzeugt:
  `ClientOnly 1`, `DataDirectory <cacheDir>/tor`, `AvoidDiskWrites 1`, `SafeLogging 1`,
  `SocksPort 127.0.0.1:<zufällig>`, `IsolateSOCKSAuth`.

## Fehlertaxonomie

Jede Prüfung liefert genau einen `CheckStatus` plus strukturierte Fehlerursachen, damit die UI nie
zwischen „nicht erreichbar" und „unbekannt" raten muss. Die Zuordnung ist in
`probe/ErrorTaxonomy.kt` zentral und vollständig durch Unit-Tests abgedeckt.

## Datenhaltung

- Room-Datenbank im app-privaten Speicher, **ohne** unverschlüsselte Onion-Adressen:
  Adressen und Ergebnisse werden als AES-256-GCM-Blobs abgelegt, Schlüssel im Android Keystore
  (nicht exportierbar, hardwaregebunden, sofern verfügbar).
- Kein SQLCipher: der Kryptographiebedarf ist klein und lässt sich mit Keystore-AES-GCM
  abdecken, ohne zusätzliche Native-Abhängigkeit.
- DataStore nur für UI-Optionen (Theme, Zeitlimits, Retries), die ohnehin nicht sensibel sind.

## Tests

| Ebene | Inhalt |
|---|---|
| JVM-Unit | `OnionAddress` (Vektoren, Prüfsumme, Tippfehler), Eingabe-Normalisierung, SOCKS-Reply→Status, Fehlertaxonomie, Krypto-Roundtrip, HTML-Titel-Extraktion, Log-Redaktion |
| Mock-SOCKS5-Server | Test-Fixture in `src/test`, konfigurierbare Antworten (Erfolg / Refused / Timeout) → end-to-End-Test von `Socks5Client` und `HttpProbe` gegen eine Fake-Onion |
| Integration | Echter Tor über `resource-android-unit-test-tor` (Desktop-Binaries) im JVM-Test: Bootstrap, Live- und Offline-Prüfung |
| Gerät | Manuelle Checkliste (Bootstrap, Onion-Prüfung, Dark Mode, Rotation, Bibliothek, App-Lock) |