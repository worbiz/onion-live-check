# M8 – Tor-Update

**Datum:** 2026-12-14 · **Status:** abgeschlossen · **Tests:** 195 grün, Lint 0 Fehler

## Ziel

Ein Button in der Startleiste (Zwiebel mit Pfeil nach oben) prüft, ob das
eingebettete Tor aktuell ist, und aktualisiert die App über Tor, wenn eine
neuere Android-Tor-Version verfügbar ist.

## Warum ein App-Update?

Tor ist als `libtorexec.so` Teil des APK. Android führt keine native Bibliothek
aus, die nicht zur installierten APK gehört. Ein Tor-Update ist deshalb immer
eine neue App-Version. Details: [`TOR_UPDATE.md`](TOR_UPDATE.md).

## Umgesetzt

| Baustein | Datei |
|---|---|
| Versionsvergleich, Maven-/Tarball-Parsing | `update/TorVersion.kt` |
| Quellen (kmp-tor, dist.torproject.org, GitHub-Release-Seite) | `update/UpdateSources.kt` |
| Entscheidungslogik, Prüfablauf | `update/TorUpdateChecker.kt` |
| HTTPS ausschließlich über Tor-SOCKS, inkl. chunked | `probe/TorHttpClient.kt` |
| Download + Signaturprüfung | `update/ApkDownloader.kt`, `update/ApkVerifier.kt` |
| UI, Downloadfortschritt, Installationshinweise | `ui/update/` |
| Installer-Intent, Berechtigungsfluss | `ui/MainActivity.kt` |

Sicherheitsentscheidungen:

- **Gepinntes Release-Zertifikat** (SHA-256) statt Vertrauen in die Download-Quelle.
- Zusätzlich Paketname und höherer Versionscode; Tor-Version wird aus den
  Manifest-Metadaten der neuen APK gelesen und angezeigt.
- Download nur HTTPS über Tor, Hostnamen-Prüfung, Host-Allowlist für
  GitHub-Assets, Größenlimit, keine Cookies, kein Klartext.
- GitHub-API bewusst gemieden (anonymes Limit pro Tor-Exit-IP); die
  Release-Seite liefert den Tag über ihre Weiterleitung.
- Debug-Builds installieren nicht selbst (andere Signatur), sondern verweisen
  auf die Release-Seite.

## Gerätetest

- v0.2.0 (`versionCode 4`) über v0.1.2 installiert (gleiche Signatur).
- Update-Bildschirm: eingebettetes Tor `0.4.9.5`, App `0.2.0`.
- Prüfung über Tor: **„Tor ist aktuell“**, offiziell neuestes Tor `0.4.9.18`
  (kmp-tor 409.5.0 ist die neueste Android-Ressource).
- Fehlerpfad (Flugmodus) und Release-Seite im Testplan ergänzt.

## Offen

- Download-/Installationspfad kann erst mit einem Release getestet werden, das
  eine neuere kmp-tor-Version enthält (siehe Testplan 12.5–12.7).
