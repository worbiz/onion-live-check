# Onion Live Check

Eine Android-App (Kotlin / Jetpack Compose), die prüft, ob ein **Tor Hidden Service**
(`.onion`) live und erreichbar ist — mit einer Oberfläche im Stil einer Suchmaschine:
Suchfeld, und statt „Suchen" der Button **„Live Check"**.

**Grundprinzip: So wenig Nutzerdaten wie möglich. Alles bleibt auf dem Endgerät.**

| | |
|---|---|
| Paketname | `app.onionlive.checker` |
| Lizenz | GPLv3 |
| Tor | Eingebettet (Tor 0.4.9.5 als Kindprozess), Ausweichweg Orbot-SOCKS |
| ABIs | `arm64-v8a`, `armeabi-v7a` |
| minSdk / targetSdk | 26 / 36 |

---

## Datenschutz auf einen Blick

- **Kein Analytics, keine Crash-Reports, keine Play Services, kein Firebase.**
- **Zwei feste Berechtigungen:** `INTERNET` und `REQUEST_INSTALL_PACKAGES` (nur für das
  signaturgeprüfte Tor-Update; die Installation bestätigt immer der Nutzer). Dazu optional
  `POST_NOTIFICATIONS`, nur wenn „Tor dauerhaft aktiv" bewusst aktiviert wird.
- **Keine Cloud-Sicherung:** `allowBackup=false`, `dataExtractionRules` schließen alles aus.
- **Keine Klartext-Anfragen:** Die App implementiert HTTP selbst über den Tor-SOCKS-Socket.
  `usesCleartextTraffic=false` bleibt scharf — ein versehentlicher Direktzugriff ist strukturell
  ausgeschlossen.
- **Bibliothek verschlüsselt:** AES-256-GCM mit nicht-exportierbarem Android-Keystore-Schlüssel,
  ausschließlich im app-privaten Speicher.
- **Kein Screenshot-Schutz vergessen:** `FLAG_SECURE` auf allen Screens.
- **Keine Suchvorschläge:** Autovervollständigung würde getippte Adressen an Dritte leaken.
- **Tor läuft nur bei Bedarf:** Start beim ersten Check, Stopp nach 5 min Idle.
  Tor-State liegt im `cacheDir` und nur im RAM (`AvoidDiskWrites`).

Details: [`docs/PRIVACY.md`](docs/PRIVACY.md) · Bedrohungsmodell: [`docs/THREAT_MODEL.md`](docs/THREAT_MODEL.md) ·
Tor-Update: [`docs/TOR_UPDATE.md`](docs/TOR_UPDATE.md)

---

## Funktionsumfang

- Prüfung von v3-`.onion`-Adressen inkl. lokaler Validierung (Prüfsumme → Tippfehler und
  Typo-Squatting werden erkannt, **ohne** dass die Adresse das Gerät verlässt)
- Statusklassifikation: `ONLINE`, `REACHABLE`, `OFFLINE`, `UNSTABLE`, `TIMEOUT`, `PROTECTED`,
  `TOR_UNAVAILABLE`, `INVALID`, `UNKNOWN`
- Metadaten je Prüfung: HTTP-Statuscode, Latenz, TLS/Zertifikat, Server-Header, Titel,
  Zeitpunkt, v3-Fingerprint (abgeleiteter Public Key)
- Lokale, verschlüsselte **Bibliothek** mit Detailansicht, Verlauf und Bulk-Recheck
- **Tor-Update-Prüfung** über einen eigenen Button: vergleicht das eingebettete Tor mit der
  neuesten Android-Tor-Version und der offiziellen Tor-Version. Ein Update wird als neue
  App-Version über Tor geladen, signaturgeprüft (gepinntes Release-Zertifikat) und dem
  System-Installer übergeben
- **Bridges (obfs4/Snowflake)** für das eingebettete Tor über mitgeliefertes `lyrebird`;
  Bridge-Zeilen manuell oder per Moat-Abruf (direkt HTTPS zum Tor-Projekt) laden
- **Entry-Guard-Auswahl** (automatisch/Land/Fingerprint, optional strikt) für das
  eingebettete Tor; bei aktiven Bridges ignoriert Tor die Guard-Auswahl
- Dark Mode (System / Hell / Dunkel), UI-Sprache Deutsch (Standard) und Englisch
- Optionaler App-Lock über Biometrie, verschlüsselter Export/Import

**Nicht** enthalten (bewusste Entscheidung): In-App-Seitenvorschau und Hintergrundprüfungen.
Beide würden Angriffsfläche bzw. Akkuverbrauch und stille Datenflüsse eröffnen.

---

## Bauen

Voraussetzungen: JDK 17, Android SDK (Platform 36, Build-Tools 36+).
Details inkl. Setup ohne Android Studio: [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md).

```bash
export JAVA_HOME="$HOME/tools/jdk17"
export ANDROID_HOME="$HOME/Android/Sdk"

./gradlew assembleDebug        # Debug-APK (arm64-v8a, armeabi-v7a, universal)
./gradlew testDebugUnitTest    # JVM-Unit-Tests
./gradlew lint                 # Android Lint
./gradlew bundleRelease        # signiertes Release (erfordert keystore.properties)
```

**Signierung:** Der Keystore wird lokal erzeugt und **niemals** eingecheckt
(siehe `.gitignore`). `keystore.properties` erwartet:

```properties
storeFile=/absoluter/pfad/zu/onion-live-check.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Release-Artefakte werden über GitHub Releases mit CI-Workflow bereitgestellt
(siehe `.github/workflows/`), Secrets ausschließlich als GitHub Secrets.
Ausführliche Anleitung: [`docs/RELEASING.md`](docs/RELEASING.md).

Aktueller Stand: 195 Tests grün, Release-APK 10 MB (arm64), signiert mit
v2/v3-Signaturschema. Enthält die Tor-Update-Prüfung (`docs/TOR_UPDATE.md`).

### Fehler, die im Geraetetest-Durchlauf gefunden und behoben wurden

1. **SOCKS5-Handshake fehlte das `NMETHODS`-Byte.** Die Greeting wurde
   `VER | METHODS…` statt `VER | NMETHODS | METHODS…` gesendet. Gegen Tor
   hätte jeder Verbindungsversuch fehlgeschlagen. Der Auth-Test deckte es
   auf, weil das Mock die fehlerhafte Antwort tolerierte – das Mock ist
   jetzt strikt.
2. **CONNECT-Puffer war 2 Byte zu klein.** `ByteArray(5 + n)` statt `7 + n`.
   Bei einer 62-Zeichen-Onion-Adresse ein `ArrayIndexOutOfBounds` – also
   Absturz bei jeder echten Prüfung.
3. **Auth-Antwort um ein Byte versetzt gelesen.** Die Antwort ist
   `VER | STATUS`, gelesen wurde nur ein Byte. Jede Authentifizierung galt
   als abgelehnt.
4. **Die gebundene Adresse blieb im Puffer.** `sendConnect` las nur
   `VER` und `REP`, die folgenden `BND.ADDR + BND.PORT` blieben stehen und
   verfälschten die HTTP-Antwort auf derselben Verbindung – ein
   HTTP-Prüfung, die nie funktioniert hätte.
5. **`www.` blieb bei Großschreibung stehen.** `normalizeInput` kleinschrieb
   erst am Ende.
6. **`activeSource` war keine echte Flow.** Die Schnittstelle gab bei jedem
   Zugriff eine neue `MutableStateFlow` zurück – die Anzeige hätte nie
   aktualisiert.
7. **Doppeltipp startet Tor zweimal.** Der Schutz prüfte `_state`, das erst
   der Beobachter im nächsten Dispatcher-Durchlauf setzte.
8. **Einstellungen wirken jetzt wirklich.** Vorher nur Anzeige, jetzt
   pro Prüfung gelesen und in `ProbeConfig` übernommen.

---

## Entwicklungsstand

| Meilenstein | Inhalt | Stand |
|---|---|---|
| M0 | Projektgerüst, Compose-Shell, Datenschutz-Härtung | fertig |
| M1 | Tor eingebettet, Gate bestanden | fertig |
| M2 | Adressprüfung, SOCKS5, HTTP-Probe, Fehlertaxonomie | fertig |
| M3 | Oberfläche, Tor-Statusleiste | fertig |
| M4 | Verschlüsselte Bibliothek, Verlauf, Bulk-Recheck | fertig |
| M5 | Einstellungen, App-Lock, verschlüsselter Export | fertig |
| M6 | Einstellungen verdrahtet, Release, Signierung, CI | fertig |
| M7 | Orbot-Ausweichweg für zensierte Netze | fertig |
| — | **Gerätetest** | **offen** |

Dokumentation je Meilenstein in [`docs/`](docs/), jeweils mit den Befunden aus
den Tests und den bewussten Abweichungen von der ursprünglichen Planung.

## Lizenz

GPLv3 — siehe [`LICENSE`](LICENSE). Die App bindet Tor ein (Tor ist GPL); die
`--enable-gpl`-Variante der Tor-Builds wird verwendet.