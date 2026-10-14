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
   ├─► Tor bereit?  ── nein ──► TOR_UNAVAILABLE, **kein Verbindungsversuch**
   │
   ├─► Socks5Client.connect(onion, 443)     ← ATYP=0x03, unaufgelöster Hostname
   │        ├─ eigene Credentials je Versuch → eigener Circuit (IsolateSOCKSAuth)
   │        ├─ 0x00 → erreichbar   ├─ 0x05 → REACHABLE
   │        ├─ 0x01/0x03/0x04 → OFFLINE
   │        └─ Timeout → TIMEOUT
   │        1–3 Versuche → widersprüchliche Ergebnisse → UNSTABLE
   │
   └─► HttpProbe (TLS + GET /)  ──► 2xx/3xx: ONLINE · 4xx/5xx/TLS-Fehler: REACHABLE
           Statuscode · Titel · Server · TLS-Protokoll/Zertifikat · Latenz
           Redirect außerhalb .onion → verweigert und gemeldet
```

### Implementierung

| Schritt | Klasse |
|---|---|
| Adressprüfung | `domain/OnionAddress` |
| Tor-Lebenszyklus | `tor/TorRuntimeManager` |
| Verbindung | `probe/Socks5Client` |
| HTTP/TLS | `probe/HttpProbe` |
| Einordnung | `probe/ErrorTaxonomy` |
| Ablauf | `probe/ProbeEngine` |

## TorRuntimeManager

- `TorProvider`-Interface mit zwei Implementierungen:
  - `EmbeddedTorProvider` — kmp-tor, `exec`-Modus, Tor als Kindprozess
  - `OrbotSocksProvider` — SOCKS auf `127.0.0.1:9050 / 9150 / 8118` (für Netze ohne Bridge)
- Referenzzählung: Tor läuft nur, solange mindestens eine Prüfung aktiv ist (plus Idle-Timeout).
- `torrc` wird zur Laufzeit minimal erzeugt:
  `ClientOnly 1`, `DataDirectory <cacheDir>/tor`, `AvoidDiskWrites 1`, `SafeLogging 1`,
  `SocksPort 127.0.0.1:<zufällig>`, `IsolateSOCKSAuth`.

## Fehlertaxonomie

Jede Prüfung liefert genau einen `CheckStatus` plus strukturbare Fehlerursachen, damit die UI nie
zwischen „nicht erreichbar" und „unbekannt" raten muss. Die Zuordnung ist in
`probe/ErrorTaxonomy.kt` zentral und vollständig durch Unit-Tests abgedeckt.

**Wichtig (aus M1 gemessen):** Eine nicht vergebene Onion-Adresse liefert über SOCKS
`rep=0x01 (general failure)`, **nicht** `0x04 (host unreachable)`. Die Zuordnung
muss daher zwingend den Tor-Zustand mit auswerten:

| Situation | Tor bereit? | SOCKS-Reply | Status |
|---|---|---|---|
| Tor nicht geboostrappt | nein | 0x01 (sofort) | `TOR_UNAVAILABLE` |
| Onion-Adresse nicht vergeben | ja | 0x01 | `OFFLINE` |
| Dienst nicht erreichbar | ja | 0x04 | `OFFLINE` |
| Verbindung erfolgreich | ja | 0x00 | `ONLINE` / `REACHABLE` |

Zweiter Stolperstein: `TorState.Daemon.isOn` ist während `Starting` ebenfalls
`false` – nur `isOff && !isStarting` bedeutet „Daemon beendet".

Siehe [`M1-RESULT.md`](M1-RESULT.md).

## Datenhaltung

Die Bibliothek liegt als **eine vollständig verschlüsselte Datei** im app-privaten
Speicher – nicht als SQLite-Datenbank.

```
"OLCLIB" │ Version │ Nonce (12 B) │ AES-256-GCM(Ciphertext + Tag)
└────────────── als AAD authentifiziert ──────────────┘
```

Begründung: Bei Room müssten die sensiblen Felder einzeln verschlüsselt werden;
Datenbank, WAL und Journal blieben ansonsten unverschlüsselt und würden
Metadaten preisgeben. Bei einer GCM-Datei ist alles verschlüsselt.

- **Schlüssel**: Android Keystore, nicht exportierbar, hardwaregebunden,
  ab API 28 nur bei entsperrtem Gerät verwendbar.
- **Atomar**: Schreiben in `*.tmp`, dann `rename()`.
- **Kein stiller Datenverlust**: Ein Lesefehler (z. B. nach Zurücksetzen der
  Bildschirmsperre, das den Keystore-Schlüssel invalidiert) löscht nichts. Der
  Nutzer entscheidet.
- **Kein SQLCipher**, keine Native-Abhängigkeit.
- **Kein KSP/Room**: Die verfügbaren KSP-Versionen decken Kotlin 2.3.21 nicht ab.
  Details in [`M4-RESULT.md`](M4-RESULT.md).

DataStore ist für die UI-Optionen (Theme, Zeitlimits) vorgesehen – die sind nicht sensibel.

## Tests

| Ebene | Inhalt |
|---|---|
| JVM-Unit | `OnionAddress` (Vektoren, Prüfsumme, Tippfehler), Eingabe-Normalisierung, SOCKS-Reply→Status, Fehlertaxonomie, Krypto-Roundtrip, HTML-Titel-Extraktion, Log-Redaktion |
| Mock-SOCKS5-Server | Test-Fixture in `src/test`, konfigurierbare Antworten (Erfolg / Refused / Timeout) → end-to-End-Test von `Socks5Client` und `HttpProbe` gegen eine Fake-Onion |
| Integration | Echter Tor über `resource-android-unit-test-tor` (Desktop-Binaries) im JVM-Test: Bootstrap, Live- und Offline-Prüfung |
| Gerät | Manuelle Checkliste (Bootstrap, Onion-Prüfung, Dark Mode, Rotation, Bibliothek, App-Lock) |