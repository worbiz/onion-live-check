# M6-Ergebnis: Verdrahtung, Release und Signierung

**Datum:** 2026-10-14 · **Status:** abgeschlossen · **Tests:** 167 grün, Lint 0 Fehler

## Teil 1: Einstellungen wirklich verdrahtet

Vor M6 zeigten die Einstellungen Werte an, ohne das Verhalten zu beeinflussen.
`ProbeEngine` benutzte seine eigenen Standardwerte. Jetzt:

```
SettingsRepository (DataStore) → Flow<AppSettings> → DefaultLiveChecker
                                                      ↓ liest pro Prüfung
                                                ProbeConfig → ProbeEngine
```

Der Checker liest die Einstellungen **bei jeder Prüfung** neu. Eine Änderung
wirkt sofort und nicht erst nach einem Neustart – bei einer App, die über Tor
arbeitet, wäre ein Neustart keine akzeptable Voraussetzung.

### Doppelte Grenzprüfung – mit Absicht

Die Wertebereiche werden zweimal begrenzt: einmal beim Schreiben der
Einstellung, einmal in `ProbeConfig.from()`. Der zweite Durchbruch ist Absicht –
die `ProbeConfig` ist die Stelle, an der die Werte tatsächlich verwendet werden.
Ein zu kurzes Zeitlimit würde jede Prüfung unbrauchbar machen, ein zu langes
lässt die App hängen.

### Beweis statt Hoffnung

`SettingsWiringTest` macht sichtbar, dass die Einstellungen wirken:

| Test | Aussage |
|---|---|
| `Versuche aus den Einstellungen bestimmen die Anzahl der Verbindungen` | maxAttempts = 1 → genau 1 Anfrage am Proxy |
| `Mehrere Versuche werden bei Bedarf durchgeführt` | maxAttempts = 3 → genau 3 Anfragen |
| `Ändern der Einstellungen wirkt ohne Neustart` | 1 → 4 Versuche im Lauf, ohne Neustart |
| `Zeitlimit aus den Einstellungen erreicht den SOCKS-Client` | kurzes Zeitlimit → schneller Fehlschlag |

Ohne diese Tests wäre die Einstellungsseite eine Attrappe, und niemand hätte es
bemerkt.

### Ebenfalls verdrahtet

- **Tor-Keep-alive**: `TorSession.setKeepAlive()` deaktiviert den Idle-Stopp.
- **Zwischenablage**: kopierte Onion-Adressen werden nach 60 Sekunden entfernt,
  abschaltbar in den Einstellungen.

## Teil 2: Release

### R8 brauchte eine ausdrückliche Ausnahme

```
Missing class java.lang.management.ManagementFactory
  (referenced from io.matthewnelson.kmp.process.internal.PID)
```

kmp-process ermittelt die Prozess-ID über `java.lang.management`. Diese Klassen
gibt es auf Android nicht. Der Codezweig wird nie ausgeführt, der Verweis
existiert aber in der gemeinsamen Implementierung. **Ohne die Regel bricht der
Release-Build ab, obwohl zur Laufzeit nichts fehlt.**

`-dontwarn java.lang.management.**` mit Begründung im Kommentar – damit die
Regel nicht irgendwann „aufgeräumt" wird.

### Größen

| Build | arm64 | armv7 | universal |
|---|---|---|---|
| Debug | 29 MB | 29 MB | 41 MB |
| Release | **10 MB** | **9,9 MB** | **21 MB** |

R8 hat rund 18 MB pro ABI entfernt. Verifiziert, dass Tor das Shrinken
unbeschadet übersteht:

```
lib/arm64-v8a/libtor.so   8,62 MB   → Version 0.4.9.5 im Binary gefunden
lib/arm64-v8a/libtorexec.so 14 KB
```

### Signierung

Keystore liegt **außerhalb** des Repositories unter
`~/.onionlive-check/keystore/`, `keystore.properties` ist per `.gitignore`
ausgeschlossen. Verifiziert:

```
Verified using v2 scheme: true
Verified using v3 scheme: true
Signer #1 certificate DN: CN=Onion Live Check, O=Onion Live Check, C=DE
```

v2 genügt für minSdk 26, v3 erlaubt später einen Schlüsselwechsel ohne
Paketkennungsänderung.

**Ohne** `keystore.properties` baut der Release-Build bewusst nicht signiert –
kein stilles Debug-Signieren.

### CI-Workflow

`.github/workflows/release.yml` bei Tag-Push oder manuell:

1. Quellcode, JDK 17, Android SDK
2. Tests (`testDebugUnitTest`)
3. Lint (`lintDebug`)
4. `assembleRelease` mit R8
5. **Signaturprüfung** per `apksigner` – der Schritt, der sicherstellt, dass
   keine unsignierte oder falsch signierte APK ins Release gerät
6. Veröffentlichung von drei APKs (arm64, armv7, universal)

Der Keystore kommt ausschließlich aus Repository-Secrets. Ein kompromittiertes
Repository darf keine kompromittierten Apps produzieren.

## Projektstand

| | |
|---|---|
| Commits | 8 |
| Tests | 167, alle grün |
| Lint | 0 Fehler |
| Code | Kotlin, Compose, Material 3 |
| Tor | 0.4.9.5 eingebettet, Exec-Modus |
| Zeilen Kotlin | ~5 200 (Hauptcode), ~2 100 (Tests) |

## Was nicht erledigt ist

**Es gibt keinen Gerätetest.** Alles hier ist auf der JVM und per APK-Analyse
geprüft:

- der Exec-Modus von Tor auf Android/Bionic
- die TLS-Schnittstelle (kein Zertifikat im Test-Fixture)
- App-Lock, Export-/Import-Dialoge
- Bildschirmgrößen und Bedienung

Vor einer öffentlichen Veröffentlichung sollte die App installiert und der
komplette Ablauf durchgespielt werden. Die Testschritte stehen in
`docs/RELEASING.md`.

**Bridges fehlen.** In stark zensierten Netzen kann Tor nicht bootstrappen. Die
`OrbotSocksProvider`-Alternative aus der Planung ist noch nicht umgesetzt – sie
wäre der wirksamste Hebel gegen diesen blinden Fleck.