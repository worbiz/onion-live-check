# Release

## Signierschlüssel

Der Keystore liegt **außerhalb** des Repositories:

```
~/.onionlive-check/keystore/onion-live-check.jks
```

Erzeugt mit:

```bash
keytool -genkeypair -v \
  -keystore onion-live-check.jks -storetype PKCS12 \
  -alias onionlive -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass "<passwort>" -keypass "<passwort>" \
  -dname "CN=Onion Live Check, O=Onion Live Check, C=DE"
```

`keystore.properties` im Projektwurzelverzeichnis verweist darauf und wird von
`.gitignore` ausgeschlossen. **Ohne diese Datei baut der Release-Build nicht
signiert** – das ist Absicht, kein Fehler.

Aktueller Fingerabdruck (SHA-256):

```
6A:2D:EB:D6:6A:52:6F:8A:25:DF:AF:41:C1:C0:EA:57:B6:3B:EE:
8A:33:07:D9:12:E6:9C:4F:BB:18:13:97:63
```

> **Wichtig:** Diesen Keystore getrennt vom Rechner sichern. Geht er verloren,
> sind keine Updates der installierten App mehr möglich – Android weist eine
> andere Signatur zurück, der Nutzer muss deinstallieren und neu installieren,
> wobei seine lokalen Daten verloren gehen.

## GitHub Secrets

Für den CI-Workflow werden vier Secrets benötigt
(*Settings → Secrets and variables → Actions*):

| Secret | Inhalt |
|---|---|
| `KEYSTORE_BASE64` | `base64 -w0 ~/.onionlive-check/keystore/onion-live-check.jks` |
| `KEYSTORE_PASSWORD` | Passwort des Keystores |
| `KEY_ALIAS` | `onionlive` |
| `KEY_PASSWORD` | Schlüsselpasswort (bei PKCS12 identisch mit dem Store-Passwort) |

## Release veröffentlichen

```bash
git tag v0.1.0
git push origin v0.1.0
```

Der Workflow `.github/workflows/release.yml` baut, testet, prüft die Signatur
und hängt drei APKs an das Release an:

| Datei | Zweck |
|---|---|
| `app-arm64-v8a-release.apk` | moderne Geräte (ab Android 7) |
| `app-armeabi-v7a-release.apk` | ältere Geräte |
| `app-universal-release.apk` | alle ABIs, auch für Emulator |

## Lokal prüfen

```bash
./gradlew assembleRelease
$ANDROID_SDK_ROOT/build-tools/36.0.0/apksigner verify --print-certs \
  app/build/outputs/apk/release/app-arm64-v8a-release.apk
```

## Was der Release-Build prüft

1. `testDebugUnitTest` – alle 167 Tests
2. `lintDebug` – keine Fehler
3. `assembleRelease` – R8-Minifizierung und Ressourcen-Shrinking
4. `apksigner verify` – die APK ist mit dem erwarteten Schlüssel signiert

R8 braucht eine ausdrückliche Ausnahme für `java.lang.management`: kmp-process
ermittelt dort die Prozess-ID, diese Klassen gibt es auf Android aber nicht. Der
Codezweig wird nie ausgeführt, der Verweis existiert in der gemeinsamen
Implementierung. Ohne die Regel bricht der Release-Build ab, obwohl zur
Laufzeit nichts fehlt.

## Größen

| Build | arm64 | armv7 | universal |
|---|---|---|---|
| Debug | 27 MB | 27 MB | 38 MB |
| Release | 10 MB | 9,9 MB | 21 MB |

Differenz: R8 entfernt ungenutzten Code und schrumpft Ressourcen. Der Tor-Anteil
davon sind rund 8,6 MB pro ABI.

## Noch nicht erledigt

- **Gerätetest**: App-Lock, Export/Import-Dialoge und der Exec-Modus von Tor
  sind nur auf der JVM geprüft. Vor der ersten öffentlichen Veröffentlichung
  sollte die App auf einem echten Gerät installiert werden.
- **Reproduzierbarkeit**: Der CI-Build läuft auf `ubuntu-latest`; die
  Abhängigkeiten werden nicht gepinnt reproduziert. Für ein F-Droid-artiges
  Build wäre das nachzuziehen.
