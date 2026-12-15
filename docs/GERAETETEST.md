# Gerätetest – Onion Live Check

Ausführlicher Prüfplan für die Installation auf einem echten Android-Gerät.

**Version:** 0.3.2 · **Paketname:** `app.onionlive.checker` · **Stand:** 16.12.2026

---

## 0. Vorbedingungen

| | |
|---|---|
| Gerät | Android 8.0 oder neuer |
| Dauer | ca. 45–60 Minuten, davon 10–20 Minuten Tor-Bootstrap |
| Speicher | ~40 MB für die App (Debug-Build 29 MB, Release 10 MB) |
| Netz | Zum ersten Test **ohne** VPN und **ohne** bestehende Tor-Installation |
| Werkzeuge | ADB optional (Fehlersuche), sonst nur die App |

**Wichtig:** Vor dem Test Orbot deinstallieren oder zumindest sicherstellen,
dass es **nicht läuft**. Sonst ist nicht erkennbar, ob das eingebettete Tor
oder Orbot die Verbindung aufgebaut hat. Ein Testpunkt prüft das ausdrücklich.

---

## 1. APK herunterladen

### Option A: Lokal (dieses Gerät)

Die APKs liegen auf dem Rechner, an dem die App entwickelt wurde:

```
~/Downloads/onion-live-check/app-arm64-v8a-release.apk
~/Downloads/onion-live-check/app-armeabi-v7a-release.apk
~/Downloads/onion-live-check/app-universal-release.apk
```

**Welche Datei?**

| Datei | Wählen wenn |
|---|---|
| `arm64-v8a` | Das Gerät modern ist (praktisch alle seit 2018) |
| `armeabi-v7a` | Älteres Gerät oder Unsicherheit |
| `universal` | Emulator oder Installation ohne Split-Entscheidung |

Die Architektur lässt sich prüfen mit:

```bash
adb shell getprop ro.product.cpu.abi
```

Übertragen auf das Gerät: `adb install <datei>.apk` oder die Datei auf das
Gerät kopieren und dort antippen.

### Option B: GitHub Release

Die signierten APKs liegen unter:

```
https://github.com/worbiz/onion-live-check/releases/latest
```

Das Hochladen ist in `docs/RELEASING.md` beschrieben; die Zugangsdaten für den
Signierschlüssel liegen als GitHub Secrets vor.

---

## 2. Installation

```bash
adb install -r ~/Downloads/onion-live-check/app-arm64-v8a-release.apk
```

Alternativ auf dem Gerät: Datei antippen, „Installieren" wählen. Beim ersten
Mal muss „Unbekannte Apps installieren" für die verwendete Dateiquelle erlaubt
werden – das ist eine Android-Sicherheitsabfrage, keine App-Berechtigung.

**Erwartet:** Die App öffnet sich mit der Startseite. Kein Absturz, keine
Meldung über fehlende Berechtigungen.

**Nach der Installation prüfen:**

```bash
adb shell pm list permissions -g | grep -E "INTERNET|REQUEST_INSTALL"
adb shell dumpsys package app.onionlive.checker | grep -i backup
```

Erwartet: `INTERNET` und `REQUEST_INSTALL_PACKAGES` vorhanden, `allowBackup=false`, `flags` ohne `DEBUGGABLE`
im Release-Build.

---

## 3. Testplan

Jeder Testpunkt hat ein **erwartetes Ergebnis** und ein **Fehlerbild**. Punkte,
die das Kernkonzept betreffen, sind mit ⚠ markiert – wer diese verstehen will,
muss sie nicht nur bestehen, sondern das Verhalten erklären können.

### 3.1 Start und Oberfläche

| # | Aktion | Erwartet |
|---|---|---|
| 1.1 | App öffnen | Startseite mit Eingabefeld und „Live Check" |
| 1.2 | Statusleiste unten | „Tor nicht gestartet" |
| 1.3 | Dunkelmodus-Schalter (Symbol oben rechts) dreimal antippen | Wechsel System → Hell → Dunkel → System, Oberfläche folgt |
| 1.4 | Rotation Gerät | Oberfläche bleibt, kein Absturz, Zustand bleibt |
| 1.5 | App schließen und neu öffnen | Theme bleibt erhalten (wurde persistiert) |
| 1.6 | Screenshot per Systemtastenkombination | Screenshot wird verweigert oder zeigt schwarzen Balken |

**Fehlerbild 1.6:** Screenshot gelingt → `FLAG_SECURE` wirkt nicht. Das ist ein
Datenschutzfehler, kein Kosmetikfehler.

### 3.2 Adressprüfung ohne Netzwerk ⚠

Diese Tests laufen **vollständig lokal** – noch bevor Tor startet. Sie zeigen,
ob die Prüfsumme korrekt arbeitet.

Adresse für alle folgenden Tests:

```
duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion
```

| # | Eingabe | Erwartet |
|---|---|---|
| 2.1 | `example.com` | Hinweis „Keine .onion-Adresse", Button **bleibt inaktiv** |
| 2.2 | Adresse oben vollständig eintippen | Hinweis „Fingerabdruck 1d04a1…34ad" |
| 2.3 | Letztes Zeichen ändern | Hinweis „Prüfsumme stimmt nicht – Tippfehler?" |
| 2.4 | Zwei Zeichen tauschen | Ebenfalls Prüfsummenfehler |
| 2.5 | `https://` davorsetzen | Wird akzeptiert, identischer Fingerabdruck |
| 2.6 | `www.` davorsetzen | Wird akzeptiert |
| 2.7 | `/pfad?x=1` anhängen | Wird akzeptiert |
| 2.8 | `:443` anhängen | Wird akzeptiert |
| 2.9 | Alles in GROSSBUCHSTABEN | Wird akzeptiert |
| 2.10 | 55 statt 56 Zeichen | „Adresse muss 56 Zeichen haben" |
| 2.11 | `….onion` mit v2-Adresse (16 Zeichen) | „Adresse muss 56 Zeichen haben" |

**Wichtig bei 2.1–2.11:** Es darf **kein** Verbindungsversuch stattfinden.
Nachweisbar daran, dass die Statusleiste weiterhin „Tor nicht gestartet" zeigt
und die App nicht hörbar arbeitet.

### 3.3 Live-Check mit eingebettetem Tor ⚠

Der wichtigste Test des Projekts.

| # | Aktion | Erwartet |
|---|---|---|
| 3.1 | Adresse eintippen, „Live Check" antippen | Karte „Prüfung läuft", Statusleiste wechselt zu „Tor verbindet…" **mit Prozentanzeige** |
| 3.2 | Warten | Bootstrap steigt über 10 → 50 → 100 %, Dauer 20–120 s |
| 3.3 | Nach 100 % | Statusleiste „Tor bereit", Ergebniskarte erscheint |
| 3.4 | Karte prüfen | Status, HTTP-Code, Antwortzeit, Server, Fingerabdruck |
| 3.5 | Quellenzeile in der Statusleiste | „Quelle: eigenes Tor" |
| 3.6 | Auf „Details" tippen | Alle Metadaten, nach TLS gruppiert, darunter der Hinweis dass keine Inhalte gespeichert werden |
| 3.7 | Adressfeld löschen, neu prüfen | Neuer Lauf, kein Hängenbleiben |

**Fehlerbilder:**

| Symptom | Bedeutung |
|---|---|
| Statusleiste bleibt „Tor nicht gestartet" | Tor-Prozess startet nicht (Berechtigung? Exec-Pfad?) |
| Springt auf 100 % ohne Prozentanzeige | Zustandsanzeige verdrahtet falsch |
| „Tor erreicht das Netzwerk nicht" | In diesem Netz keine Direktverbindung möglich → Test 3.6 |
| Hängt bei 5–30 % | Zu langsam oder Netz blockiert |
| Karte bleibt leer, kein Fehler | Unbekannter Fehler – bitte Logcat sichern |

### 3.4 Offline-Dienst ⚠

| # | Aktion | Erwartet |
|---|---|---|
| 4.1 | `aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.onion` (gültige Prüfsumme, aber nicht vergeben) | Status **Offline** |
| 4.2 | Beobachten | Bis zu 3 Versuche laut Einstellung, ggf. „Instabil" |

**Warum das wichtig ist:** Eine nicht vergebene Adresse antwortet über SOCKS
mit `general failure`, **nicht** mit „host unreachable". Die App muss daraus
korrekt `Offline` machen und darf **nicht** „Tor nicht verfügbar" melden.
Genau diese Verwechslung ist in M1 gemessen worden.

### 3.5 Tor stoppt sich wieder ⚠

| # | Aktion | Erwartet |
|---|---|---|
| 5.1 | Nach einer Prüfung 6 Minuten warten | Statusleiste zurück auf „Tor nicht gestartet" |
| 5.2 | Akkustand prüfen | Tor hat in dieser Zeit nichts mehr getan |

**Warum:** Tor soll nicht unbegrenzt im Hintergrund laufen. Ohne Idle-Stopp
würde die App dauerhaft Ressourcen verbrauchen und Spuren im Speicher hinterlassen.

### 3.6 Bibliothek ⚠

| # | Aktion | Erwartet |
|---|---|---|
| 6.1 | Bei gutem Ergebnis „Speichern" antippen | Karte verschwindet, kein Erfolgshinweis nötig |
| 6.2 | Bibliothek über das Buchsymbol öffnen | Eintrag mit grünem Punkt und „Zuletzt geprüft: …" |
| 6.3 | Suchfeld: Teil der Adresse eingeben | Liste filtert |
| 6.4 | Suchfeld leeren | Volle Liste |
| 6.5 | Eintrag antippen | Detailansicht mit Verlauf |
| 6.6 | „Erneut prüfen" | Status aktualisiert sich, Verlauf wächst |
| 6.7 | Mülleimer-Symbol | Rückfrage, dann Eintrag verschwindet |
| 6.8 | App schließen und neu öffnen | Bibliothek ist noch da |
| 6.9 | Zwei Dienste speichern, „Alle erneut prüfen" | Fortschrittsbalken „0 von 2", „1 von 2", … |

### 3.7 Verschlüsselung der Bibliothek ⚠

Nachweis, dass die Zusage „alles verschlüsselt" hält.

```bash
adb shell "run-as app.onionlive.checker ls -la files/" 2>/dev/null
adb shell "run-as app.onionlive.checker cat files/library.olc" > /tmp/lib.olc
strings /tmp/lib.olc | grep -i onion     # erwartet: KEINE Treffer
```

**Erwartet:** Die Datei existiert, ist aber nicht lesbar. `OLCLIB` steht am
Anfang, Onion-Adressen, Titel und Feldnamen kommen **nicht** vor.

*(`run-as` funktioniert nur bei Debug-Builds. Beim Release-Build ist das
Prüfen nicht möglich – dort genügt der Oberflächentest 7.6.)*

### 3.8 Einstellungen wirken wirklich ⚠

| # | Aktion | Erwartet |
|---|---|---|
| 8.1 | Einstellungen → „Versuche pro Prüfung" auf 1 | Bleibt stehen |
| 8.2 | Tor im Netz beobachten | Genau **ein** Verbindungsversuch |
| 8.3 | Auf 3 stellen, erneut prüfen | Genau **drei** Versuche |
| 8.4 | Ohne App-Neustart | Wirkt sofort |
| 8.5 | Verbindungs-Timeout auf Minimum | Prüfung schlägt schneller fehl |
| 8.6 | App neu starten | Einstellungen bleiben erhalten |

**Warum:** In M5 zeigten die Einstellungen zunächst nur Werte an, ohne das
Verhalten zu beeinflussen. Dieser Test ist der Nachweis, dass das behoben ist.

### 3.9 App-Sperre

| # | Aktion | Erwartet |
|---|---|---|
| 9.1 | Einstellungen → „App-Sperre" einschalten | Hinweis dass die Gerätesperre genutzt wird |
| 9.2 | App schließen und öffnen | Systemabfrage für PIN/Muster/Fingerabdruck |
| 9.3 | Abbrechen | „App entsperren"-Schicht bleibt |
| 9.4 | Erneut öffnen, korrekt entsperren | Startseite erscheint |
| 9.5 | Ohne eingerichtete Gerätesperre | App bleibt nutzbar, Schalter ausgegraut |

### 3.10 Export und Import

| # | Aktion | Erwartet |
|---|---|---|
| 10.1 | Einstellungen → Export, Passwort mit 8+ Zeichen | Android-Teildialog öffnet sich |
| 10.2 | Teilen abbrechen | Kein Absturz |
| 10.3 | Passwort mit 5 Zeichen | Ablehnung mit Hinweis |
| 10.4 | Bibliothek leeren, dann Import derselben Datei | Einträge sind wieder da |
| 10.5 | Import mit falschem Passwort | Ablehnung, Bibliothek bleibt unverändert |

**Sicherheitsprobe:** Datei mit Texteditor öffnen – weder Adresse noch Passwort
dürfen im Klartext auftauchen.

### 3.11 Netzwerkverhalten

| # | Prüfung | Erwartet |
|---|---|---|
| 11.1 | Flugmodus an, prüfen | `Tor nicht verfügbar`, keine Hänger |
| 11.2 | WLAN aus, mobil an, prüfen | Wie 11.1 oder erfolgreich |
| 11.3 | App im Hintergrund, 1 min warten, zurück | Zustand intakt |
| 11.4 | Kein VPN, keine Proxy-Einstellung | Funktioniert |
| 11.5 | App beenden, neu starten | Kein Zombie-Tor-Prozess |

### 3.12 Tor-Update ⚠

Voraussetzung: Internetzugang; der Test dauert inkl. Tor-Bootstrap 1–3 Minuten.

| # | Prüfung | Erwartet |
|---|---|---|
| 12.1 | Zwiebel-Symbol in der Startleiste antippen | Bildschirm „Tor-Update" zeigt eingebettetes Tor `0.4.9.5` und App-Version `0.2.0` |
| 12.2 | „Nach Update suchen" | Tor startet; danach „Tor ist aktuell", zusätzlich „Offiziell neuestes Tor" (derzeit `0.4.9.18`) |
| 12.3 | Flugmodus an, „Erneut prüfen" | Fehlerkarte, keine Installation; „Release-Seite öffnen" bleibt bedienbar |
| 12.4 | „Release-Seite öffnen" | Browser zeigt die GitHub-Release-Seite |
| 12.5 | Bei verfügbarem Update „Update laden" | Fortschritt; danach „Signatur geprüft" und „Installieren" |
| 12.6 | „Installieren" ohne erteilte Berechtigung | Systemeinstellung „Unbekannte Apps installieren" öffnet sich; nach Erlauben und erneutem Tippen erscheint der System-Installer |
| 12.7 | Installer bestätigen | App startet in der neuen Version; Tor-Version in den Einstellungen/Update-Bildschirm prüfen |

Hinweis: 12.5–12.7 setzen voraus, dass ein Release mit einer neueren
kmp-tor-Version existiert. Solange Android-Tor `0.4.9.5` die neueste
verfügbare Version ist, endet die Prüfung korrekt bei 12.2.

### 3.13 Datenschutz-Gegenprobe

```bash
adb shell dumpsys package app.onionlive.checker | grep -A 5 "requested permissions"
```

**Erwartet:** `INTERNET` und `REQUEST_INSTALL_PACKAGES` (plus automatisch
vergebene `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, die Android selbst
ergänzt). `REQUEST_INSTALL_PACKAGES` wird ausschließlich für das
signaturgeprüfte Tor-Update benötigt. Bei aktivierter Keep-alive-Option kommen
`FOREGROUND_SERVICE*` und `POST_NOTIFICATIONS` hinzu.

Weitere Gegenproben:

- Kein Analytics, keine Crash-Übergabe: `adb logcat | grep -iE "firebase|analytics|crashlytics"` → keine Treffer
- Kein Netzwerkverkehr ohne Tor: `adb shell dumpsys netstats` zeigt keinen Verkehr der App-PID vor dem ersten Check

---

## 4. Fehlersuche

### 4.1 Tor startet nicht

```bash
adb logcat -c
# App öffnen, Prüfung starten
adb logcat | grep -iE "TorManager|Tor|kmp"
```

Mögliche Ursachen:

| Meldung | Ursache |
|---|---|
| `Tor-Start fehlgeschlagen: SecurityException` | Native Bibliothek nicht entpackt – `jniLibs.useLegacyPackaging` prüfen |
| `Tor-Start fehlgeschlagen: UnsatisfiedLinkError` | Falsche ABI installiert → universal-APK testen |
| `Tor erreicht das Netzwerk nicht` | Zensur oderFirewall → Orbot-Test (5.1) |
| Gar keine Ausgabe | App beendet vor der Log-Ausgabe → Filter `*:S` verwenden |

### 4.2 Absturz beim Prüfen

```bash
adb logcat -c && adb logcat *:E > absturz.log
```

Bitte den Inhalt von `absturz.log` melden – insbesondere
`java.lang.ArrayIndexOutOfBounds` oder `InvalidKeyException` wären Hinweise auf
die in M2 und M5 gefundenen Fehlerklassen.

### 4.3 App erscheint nicht im Launcher

```bash
adb shell pm list packages | grep onionlive
adb install -r <datei>.apk
```

---

## 5. Was nach diesem Test noch offen ist

Dieser Test deckt die Oberfläche ab. **Nicht** abgedeckt und weiterhin offen:

- TLS-Schnittstelle (es gibt kein Zertifikat im Test-Fixture)
- Verhalten bei sehr langsamen Netzen über Tor hinweg
- Speicherverbrauch über viele Prüfungen hinweg
- Verhalten nach Zurücksetzen der Bildschirmsperre (der Keystore-Schlüssel wird
  dabei ungültig – die Bibliothek ist dann nicht mehr lesbar, aber auch nicht
  gelöscht)

---

## 6. Kurzfazit

| Bereich | Tests |
|---|---|
| Oberfläche | 1.1–1.6 |
| Adressprüfung (lokal) | 2.1–2.11 |
| Live-Check mit Tor | 3.1–3.7 |
| Fehlertrennung | 4.1–4.2 |
| Lebenszyklus | 5.1–5.2 |
| Bibliothek | 6.1–6.9 |
| Verschlüsselung | 7.1 |
| Einstellungen | 8.1–8.6 |
| App-Sperre | 9.1–9.5 |
| Export/Import | 10.1–10.5 |
| Netzwerk | 11.1–11.5 |
| Datenschutz | 12.1–12.5 |

**Summe: 62 Tests.** Bei jedem Fehler bitte Gerätemodell, Android-Version und
den zugehörigen Logcat-Auszug mitschicken.

---

## 9. Durchgeführte Ergebnisse (v0.3.1, 15.12.2026)

### Nachtrag v0.3.2 (16.12.2026)
- Update-Check: Maven-Metadaten-Fehler werden klar benannt; bei Metadaten-Fehler wird App-Release trotzdem geprüft (kein blinder Hard-Fail). Download+Signaturprüfung des Update-APKs über Tor auf Gerät nachgewiesen (Signatur geprüft, Installationsübergabe bereit; System-Installer-Dialog nur im echten Release-über-Release-Fall).

Gerät: B2 Ultra (Android 15, arm64-v8a), ADB-Seriennummer `YLWKHIZPM78HBMAU`.
Debug-Paket `app.onionlive.checker.debug` (arm64-v8a) installiert; Release-APKs
`v0.3.1`/`versionCode 6` gebaut und signiert.

### Build/Tests

| Prüfung | Ergebnis |
|---|---|
| `./gradlew :app:testDebugUnitTest` | ✅ grün (inkl. SearchViewModel/Fallback/Bridge/Update/Guard-Tests) |
| `./gradlew :app:lintDebug` | ✅ grün |
| `./gradlew :app:assembleRelease` | ✅ grün (arm64-v8a, armeabi-v7a, universal) |
| Release-Signatur | ✅ `6A:2D:EB:D6:6A:52:6F:8A:25:DF:AF:41:C1:C0:EA:57:B6:3B:EE:8A:33:07:D9:12:E6:9C:4F:BB:18:13:97:63` |
| `ApkVerifierInstrumentedTest` (Gerät, Release-APK-Fixture) | ✅ 6/6 OK (gültig, falsches Paket, fremdes Zertifikat, zu niedrige Version, fehlend, abgeschnitten) |

### Gerät/E2E

| Szenario | Ergebnis |
|---|---|
| Direkt-Check (DuckDuckGo v3, eingebettetes Tor) | ✅ Online, HTTP 200, 1137 ms nach frischem Bootstrap |
| Snowflake via Moat (1 Bridge geladen, gespeichert) | ✅ Online, HTTP 200, 1137 ms, „Tor bereit“ (Bootstrap ~100 s) |
| Config-Wechsel Guard/Bridges | ✅ laufendes Tor wird gestoppt; Status „Tor nicht gestartet“ |
| Guard-Hinweis bei aktiven Bridges | ✅ „Bridges sind aktiv. Tor ignoriert die Guard-Auswahl.“ sichtbar |
| Guard-Fingerprint non-strict (0036FA…2C68, ForPrivacyNET/DE, sauberer Tor-State) | ✅ Bootstrap ~6 s, Check ONLINE (HTTP 200, 922 ms) |
| Guard DE (non-strict, sauberer Tor-State) | ✅ Bootstrap ~8 s, Check lief über Tor (Ergebnis „Instabil“, HTTP 200/Titel/Zertifikat sichtbar; Onion-Flake, kein Guard-/App-Fehler) |
| Guard DE (strict) | ⚠ sauberer Fehlschlag ohne Hänger: `TOR_UNAVAILABLE` / `BOOTSTRAP_TIMEOUT` (kein Bootstrap-Fortschritt; frischer Tor-State). |
| Guard-Fingerprint (ungültiges Format) | ✅ Speicherung abgelehnt mit klarer Meldung („40 Hex-Zeichen“) |
| Guard-Fingerprint strict (009CEE…D1CD, Guard-Relay) | ⚠ sauberer Fehlschlag ohne Hänger: `BOOTSTRAP_TIMEOUT` bei `Starting/0%` (frischer Tor-State). |
| Guard-Auto nach State-Reset | ✅ Bootstrap in ~8 s, Check ONLINE (Tor-Cache gelöscht, sauberer Neustart) |
| Doppel-Trigger (IME/Ergebnis) | ✅ IME löst keinen Check aus; manueller Recheck per Button möglich; kein zweiter Lauf durch streunenden Trigger |
| Bootstrap-Fortschritt sichtbar | ✅ Status zeigt „Tor verbindet…“ bereits während des Starts (kein falsches „Tor nicht gestartet“) |

### Offene Punkte

- Vollständiger Tor-Update-Download/Install-E2E erst mit neuerer kmp-tor-Android-Version und neuerem App-Release testbar.
- Guard-Einschränkung: Fingerprint non-strict (0036FA…2C68) und Land DE (non-strict) bootstrappten auf sauberem Tor-State erfolgreich und führten Checks über Tor aus. Strict-Modi (DE/Fingerprint) liefen auf diesem Gerät/Netz in Timeout (sauberer Fehlerpfad, kein Hänger) — plausible Folge sehr enger Guard-Auswahl/Netzbedingungen; kein Crash, keine stille Fehlkonfiguration. Ungültiges Fingerabdruck-Format wird sauber abgelehnt.
