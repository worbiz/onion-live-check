# M2-Ergebnis: Prüflogik

**Datum:** 2026-10-14 · **Status:** abgeschlossen · **Tests:** 81 grün, Lint 0 Fehler

## Umfang

| Komponente | Datei | Verantwortung |
|---|---|---|
| SHA3-256 | `core/crypto/Sha3.kt` | Prüfsumme v3-Adressen, ohne externe Krypto-Bibliothek |
| Base32 | `core/crypto/Base32.kt` | Adressdekodierung mit Restbit-Prüfung |
| Adressparser | `domain/OnionAddress.kt` | v3-Validierung, Fingerabdruck, Eingabenormalisierung |
| Statusmodell | `domain/CheckStatus.kt` | `ONLINE`/`REACHABLE`/`OFFLINE`/`UNSTABLE`/`TIMEOUT`/`TOR_UNAVAILABLE`/`INVALID`/`UNKNOWN` |
| SOCKS5-Client | `probe/Socks5Client.kt` | CONNECT mit Hostname, Auth-Isolation, Loopback-Zwang |
| HTTP/TLS | `probe/HttpProbe.kt` | Statuscode, Titel, Header, Zertifikat, Redirect-Prüfung |
| Taxonomie | `probe/ErrorTaxonomy.kt` | Zuordnung Messwerte → Status (reine Funktion) |
| Orchestrierung | `probe/ProbeEngine.kt` | Ablauf inkl. Retries und Ergebniszusammenfassung |

## Warum SHA3 selbst implementiert wurde

Android stellt SHA3-256 erst ab **API 28** bereit. Da minSdk 26 gefahren wird und
die Adressprüfung *immer* stattfinden muss (sonst könnte ein Tippfehler unerkannt
ins Netz gehen), wurde die Keccak-Permutation in reinem Kotlin umgesetzt – ohne
zusätzliche Abhängigkeit. Getestet gegen die NIST-Vektoren (FIPS 202) sowie gegen
unabhängig mit Python erzeugte Werte.

## Bugs, die die Tests gefunden haben

Vier Fehler, die ohne Mock-Server und Adresstests unentdeckt geblieben wären:

### 1. Fehlendes `NMETHODS` im SOCKS-Handshake (kritisch)

`out.write(byteArrayOf(VERSION) + methods)` – es fehlte das Zählbyte.
Gefragt wurde `VER | METHODS…` statt `VER | NMETHODS | METHODS…`.

Die Nicht-Auth-Tests waren trotzdem grün, weil das Mock die fehlerhafte Antwort
tolerierte (`05 00` wurde als „Version 5, 0 Methoden" gelesen und mit `05 00`
beantwortet). Der Auth-Test fiel durch – aber aus einem zweiten Grund. **Gegen
Tor hätte jeder Verbindungsversuch fehlgeschlagen.**

Gegenmittel: Das Mock ist jetzt strikt und lehnt fehlerhafte Handshakes ab.

### 2. CONNECT-Puffer 2 Byte zu klein (kritisch)

```
ByteArray(5 + hostBytes.size)   // richtig wäre 7 + n
```

Bei einer 62 Zeichen langen Onion-Adresse (`…onion`) bedeutet das ein
`ArrayIndexOutOfBoundsException` – **jede** echte Prüfung wäre abgestürzt.
Durch einen Unit-Test mit realistischer Adresslänge gefunden.

### 3. Auth-Antwort um ein Byte versetzt gelesen

Die Antwort auf die Benutzername/Passwort-Aushandlung ist `VER | STATUS` (2 Byte).
Gelesen wurde nur ein Byte, wodurch jede Authentifizierung als abgelehnt galt.

### 4. `www.` blieb bei Großschreibung stehen

`normalizeInput` kleinschrieb erst am Ende, verglich aber vorher gegen `"www."`.
Eingabe `HTTPS://WWW.DuckDuckGo…` wurde nicht erkannt und als ungültig abgelehnt.

Zusätzlich gefunden: Ein Nonsense-Test (`assertNotEquals(hash, hash)`), der eine
Fehlermeldung erzeugte statt einer Aussage.

## Fehlertaxonomie – die wichtigste Erkenntnis aus M1

Nicht vergebene Onion-Adressen antworten mit **SOCKS `0x01`**, nicht mit `0x04`.
Deshalb wird immer zuerst der Tor-Zustand geprüft:

| Situation | Tor bereit | SOCKS | Status |
|---|---|---|---|
| Tor bootet noch | nein | — (kein Versuch) | `TOR_UNAVAILABLE` |
| Tor nicht bereit | nein | 0x01 | `TOR_UNAVAILABLE` |
| Adresse nicht vergeben | ja | 0x01 | `OFFLINE` |
| Dienst nicht erreichbar | ja | 0x04 | `OFFLINE` |
| Dienst lehnt ab | ja | 0x05 | `REACHABLE` |
| Verbindung steht | ja | 0x00 | `REACHABLE` → HTTP |
| HTTP 2xx/3xx | ja | 0x00 | `ONLINE` |
| HTTP 4xx/5xx | ja | 0x00 | `REACHABLE` |
| TLS defekt | ja | 0x00 | `REACHABLE` |

Zusätzlich umgesetzt: **Bei nicht bereitem Tor wird gar nicht erst verbunden.**
Der Test dafür war zuerst rot – die Engine versuchte es trotzdem.

## Datenschutz in der Prüflogik

- **Kein DNS-Leak:** Der Hostname geht als Zeichenkette an Tor (`ATYP=0x03`);
  ein Test prüft, dass tatsächlich kein IP-Adresse-Typ verwendet wird.
- **Loopback-Zwang:** Der SOCKS-Proxy muss `127.0.0.1` sein.
- **Eigener HTTP-Stack:** `usesCleartextTraffic=false` bleibt scharf.
- **Kein Referer**, eigener User-Agent ohne Gerätedaten.
- **Lesebegrenzung:** maximal 64 KB Rumpf, 100 Kopfzeilen, 8 KB pro Zeile – mehr
  wird nicht gelesen und nicht gespeichert.
- **Titel-Kürzung** auf 120 Zeichen, HTML und Entities werden entfernt.
- **Redirect-Regel:** Verweise außerhalb `.onion` werden verweigert und als
  `externalRedirect` gemeldet, nicht stillschweigend befolgt.
- **Circuit-Isolation:** Jeder Versuch nutzt eigene SOCKS-Credentials
  (`IsolateSOCKSAuth`), damit Prüfungen sich nicht denselben Circuit teilen.

## Teststrategie

| Ebene | Umfang |
|---|---|
| NIST-Vektoren | SHA3-256, Base32 (RFC 4648) |
| Adresstests | echte Adresse (DuckDuckGo), synthetische, Tippfehler, Version, Länge, Normalisierung |
| Mock-SOCKS5 | alle 8 Reply-Codes, Auth, Timeout, kein Proxy, Ressourcenfreigabe |
| Mock-HTTP | Header-Parsing, Titel, Entities, Redirect-Klassifikation |
| End-to-End | komplette Kette gegen Mock, inkl. Beweis, dass ohne bereites Tor nicht verbunden wird |
| Echtes Tor | `TorBootstrapIntegrationTest` (aus M1) |

## Offen für M3/M5

- TLS-Pfade werden bisher **nicht** durch einen Test abgedeckt (kein
  Zertifikat im Test-Fixture). Auf dem Gerät prüfen.
- Zeitzone-/Locale-Fälle der Zertifikatsanzeige.
- Einstellung für „unsichere Zertifikate zulassen" pro Eintrag (bewusst nicht
  umgesetzt – Details in `docs/THREAT_MODEL.md`).