# Tor-Update

## Warum ein App-Update nötig ist

Das eingebettete Tor liegt als `libtorexec.so` im APK und wird als Kindprozess
gestartet. Android erlaubt nicht, eine native Bibliothek aus dem App-Verzeichnis
auszuführen, die nicht Teil der installierten APK ist (W^X, `nativeLibraryDir`).
Ein „Austausch der Tor-Binary" zur Laufzeit ist deshalb nicht möglich – ein
Tor-Update ist immer eine **neue App-Version** mit neuer kmp-tor-Ressource.

Der Button **Tor-Update** prüft genau das und bietet die neue Version an.

## Quellen (alle über Tor)

| Quelle | Zweck |
|---|---|
| `repo1.maven.org/.../resource-exec-tor-gpl/maven-metadata.xml` | Neueste **Android**-Tor-Version (kmp-tor). Sie entscheidet, ob ein Update technisch verfügbar ist. |
| `dist.torproject.org/` | Neueste offizielle stabile Tor-Version – nur zur Einordnung. |
| `github.com/worbiz/onion-live-check/releases/latest` | Neueste App-Version. Die Weiterleitung auf den Tag liefert die Versionsnummer; die APK-Adresse folgt dem stabilen Muster `releases/download/<tag>/<abi>.apk`. |

Die GitHub-API wird bewusst **nicht** verwendet: Ihr anonymes Limit von 60
Anfragen pro Stunde gilt pro Exit-IP und ist bei Tor-Exits häufig erschöpft.
Die Release-Seite ist auch über Tor erreichbar.

## Entscheidung

```
installiertes Tor >= neueste Android-Tor-Version
    -> „Tor ist aktuell" (offizielle Version wird nur angezeigt)

neuere Android-Tor-Version, aber kein neueres App-Release
    -> „Update noch nicht verfügbar"

neuere Android-Tor-Version und neueres App-Release
    -> „Tor-Update verfügbar" -> Download -> Prüfung -> Installation
```

Die reine Entscheidungslogik liegt in `update/TorVersion.kt`
(`TorVersion`, `UpdateDecision`) und ist ohne Netzwerk testbar.

## Download und Prüfung

1. `TorHttpClient.download` lädt die APK über den lokalen Tor-SOCKS-Port.
   Nur HTTPS, Hostname-Prüfung ist aktiv, es sind ausschließlich
   GitHub-Download-Hosts erlaubt (auch nach Weiterleitungen), Obergrenze 128 MB.
2. `ApkVerifier` prüft **vor** der Übergabe an den Installer:
   - Paketname `app.onionlive.checker`
   - Versionscode höher als der der laufenden App
   - Signaturzertifikat entspricht dem gepinnten SHA-256
     (`6A:2D:…:97:63`, Release-Keystore)
   - liest die Tor-Version aus den Manifest-Metadaten der APK
3. Erst dann öffnet sich der System-Installer (`ACTION_VIEW` über den
   `FileProvider`). Android prüft die Signatur erneut; die Installation
   bestätigt der Nutzer.

Ist die Berechtigung „Unbekannte Apps installieren" nicht erteilt, öffnet die
App direkt die passende Systemeinstellung. Ein zweiter Tipp auf „Installieren"
startet den Installer.

Im Debug-Build ist die Selbst-Installation deaktiviert (andere Signatur). Dort
führt der Weg über die Release-Seite.

## Grenzen

- Die App kann nur Tor-Versionen erhalten, die kmp-tor als Android-Ressource
  veröffentlicht. Die offizielle Tor-Version kann voraus sein (Stand 14.12.2026:
  offiziell 0.4.9.18, kmp-tor 409.5.0 = Tor 0.4.9.5).
- Ohne Netzwerk oder ohne Tor-Verbindung bleibt nur die Release-Seite.
- Pluggable Transports (obfs4/snowflake) sind weiterhin nicht enthalten.
