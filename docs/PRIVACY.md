# Datenschutzerklärung (PRIVACY.md)

**Onion Live Check** ist eine Android-Anwendung, die ausschließlich auf dem Endgerät läuft.
Diese Erklärung ist so kurz wie möglich gehalten, weil die App absichtlich wenig Daten verarbeitet.

## Kurzfassung

- Die App **überträgt keine personenbezogenen Daten an Dritte.**
- Die App hat **keine Analyse-, Tracking- oder Absturzberichtungsfunktion**.
- Geprüfte Adressen und die Bibliothek **bleiben auf dem Gerät**.
- Der gesamte Netzwerkverkehr läuft **ausschließlich durch Tor**.

## Welche Berechtigungen werden verwendet?

| Berechtigung | Zweck | Ohne sie |
|---|---|---|
| `INTERNET` | Verbindung zum Tor-Netzwerk und zum Hidden Service | Keine Prüfung möglich |
| `REQUEST_INSTALL_PACKAGES` | Nur für das signaturgeprüfte Selbst-Update: Die App übergibt die geladene APK dem System-Installer. Die Installation bestätigt immer der Nutzer. | Tor-Update muss über die Release-Seite heruntergeladen werden |
| `POST_NOTIFICATIONS` (optional) | Nur für die bewusst aktivierte Option „Tor dauerhaft aktiv" | Kein Einfluss auf Datenschutz, nur Bedienung |

Es werden **keine** Standort-, Kontakt-, Telefon-, Speicher- oder Geräte-ID-Berechtigungen angefordert.
Es findet **keine** Werbe-ID-, Android-ID- oder Account-Anmeldung statt.

## Welche Daten werden verarbeitet?

| Datum | Zweck | Speicherort | Lebensdauer |
|---|---|---|---|
| Eingegebene `.onion`-Adresse | Prüfung | Arbeitsspeicher | Wird beim Verlassen der Ansicht bzw. beim Hintergrundgehen verworfen |
| Prüfergebnis (Status, Code, Latenz, TLS, Titel, Server, Zeitpunkt) | Anzeige | Arbeitsspeicher; bei „Speichern" verschlüsselt | Bis zum Löschen durch den Nutzer |
| Bibliothekseinträge | Sammlung gespeicherter Dienste | App-interner Speicher, **AES-256-GCM-verschlüsselt** (Android Keystore) | Bis zum Löschen durch den Nutzer |
| Bridge-Konfiguration (obfs4/Snowflake) | Zensurumgehung für eingebettetes Tor | App-interner Speicher, **AES-256-GCM-verschlüsselt** (eigener Keystore-Alias) | Bis zum Löschen durch den Nutzer |
| Entry-Guard-Auswahl (Auto/Land/Fingerprint) | Tor-Verbindungsaufbau | App-interner Speicher (Einstellungen) | Bis zum Ändern/Zurücksetzen |
| Tor-Zustand (Circuits, Guards, Bootstrap) | Tor-Betrieb | `cacheDir` des Apps, überwiegend nur im RAM (`AvoidDiskWrites`) | Wird von Android oder beim Beenden räumbar |
| Einstellungen (Theme, Zeitlimits, App-Lock) | Bedienung | App-interner Speicher, unverschlüsselt | Bis zum Zurücksetzen |

## Welche Daten verlassen das Gerät?

- **Keine personenbezogenen Daten.** Es gibt keine Kennung, die eine Prüfung einer Person zuordenbar macht.
- **Nur der Tor-Verkehr.** Jede Prüfung erzeugt ausschließlich Tor-Kryptographie: Guard → Middle →
  Rendezvous-Punkt → Hidden Service. Der Inhalt dieser Verbindung ist für einen Beobachter zwischen
  Client und Dienst nicht lesbar.
- **Moat-Bridge-Abruf (optional).** Beim manuellen Laden von Built-in-Bridges kontaktiert die App
  direkt `bridges.torproject.org` per HTTPS (nicht über Tor). Dabei ist die eigene IP-Adresse für
  das Tor-Projekt sichtbar. Es werden keine Bridge-Zeilen oder Nutzerdaten hochgeladen.
- **Keine Suchvorschläge.** Die App hat bewusst **keine** Autovervollständigung, da dabei
  eingegebene Adressen an Dritte preisgegeben würden.

## Drittanbieter

Die App bindet **keine** Analyse-, Werbe- oder Absturzberichtungsdienste ein und überträgt keine
Daten an Drittanbieter. Die einzige eingebundene externe Software ist die Laufzeitumgebung von
Tor selbst; diese baut Verbindungen zu Tor-Knoten auf, wie es Tor vorgesehen ist.

Wenn die Option „Orbot verwenden" aktiviert ist, wird ausschließlich der lokale SOCKS-Port
`127.0.0.1` angesprochen. Es werden keine Daten an Orbot oder Dritte übertragen.

## Aufbewahrung und Löschung

- Löschen eines Bibliothekseintrags entfernt dessen Daten unwiderruflich.
- „Daten löschen" in den Einstellungen entfernt die gesamte Bibliothek.
- Deinstallation der App entfernt alle zugehörigen Daten.
- Es gibt keine Kopie der Daten außerhalb des Geräts — weil es keine gibt, gibt es auch nichts,
was synchronisiert oder wiederhergestellt werden müsste.

## Ihre Rechte

Sie können alle Daten jederzeit selbst löschen (Eintrag löschen, „Daten löschen", App deinstallieren).
Da keine Daten bei Dritten gespeichert werden, gibt es darüber hinaus nichts zu berichtigen oder zu
löschen. Die App setzt keine Cookies, keine Tracker und keine eindeutigen Geräte-IDs.

## Kontakt

`dev@onionlive.checker` (siehe Repository-README).

## Änderungen

Änderungen an dieser Erklärung werden im Repository-Historium offengelegt.