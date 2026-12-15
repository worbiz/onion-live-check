# Bedrohungsmodell (THREAT_MODEL)

Stand: Planungsphase. Dieses Dokument beschreibt, **wogegen** Onion Live Check schützt —
und ausdrücklich auch, wogegen **nicht**.

## 1. Was die App tut

Die App beantwortet eine einzige Frage: *Ist ein Tor Hidden Service unter dieser v3-`.onion`-Adresse
aktuell erreichbar?* Dazu verbindet sie sich über den eingebetteten Tor-Client per SOCKS5 mit dem
Dienst und wertet SOCKS-Antwort, TLS-Ergebnis und HTTP-Status aus.

## 2. Schutzziele

| # | Schutzziel | Maßnahme |
|---|---|---|
| S1 | **Keine Metadaten über Nutzerverhalten** verlassen das Gerät | Kein Analytics/Crash-Reporting/Services; Prüfungen laufen ausschließlich über Tor |
| S2 | **Keine Klartext-/Direktverbindungen** aus der App | Eigener HTTP-Stack über SOCKS; `usesCleartextTraffic=false`; kein `NetworkSecurityConfig`-Trust-Store |
| S3 | **Kein DNS-Leak** der geprüften Adresse | SOCKS5 mit `ATYP=0x03` und unaufgelöstem Hostnamen; keine lokale Namensauflösung |
| S4 | **Bibliothek bleibt lokal und verschlüsselt** | App-interner Speicher, AES-256-GCM (Android Keystore, nicht exportierbar), kein Backup |
| S5 | **Keine visuelle Datenabfluss** | `FLAG_SECURE` (Screenshots, Task-Switcher-Vorschau, Bildschirmaufnahme) |
| S6 | **Tor-Zustand hinterlässt wenig Spuren** | `DataDirectory` im `cacheDir`, `AvoidDiskWrites 1`, `SafeLogging 1` |
| S7 | **Circuit-Isolation** zwischen Prüfungen | `IsolateSOCKSAuth` + zufällige SOCKS-Auth → frischer Circuit pro Prüfung |
| S8 | **Proxy nur auf Loopback** | SOCKS-Port wird zufällig gewählt und auf `127.0.0.1` gebunden; Konfiguration auf entfernte Proxies wird abgelehnt |
| S9 | **Integrität der Prüfergebnisse** | v3-Prüfsumme lokal verifiziert; kein Drittanbieter-Lookup, der die Adresse sehen würde |
| S10 | **Reproduzierbarkeit des Releases** | signierte APK, Quellcode öffentlich, Keystore offline |

## 3. Angreifer und Annahmen

| Akteur | Annahme |
|---|---|
| **Netzwerkbetreiber / ISP** | Sieht nur Tor-Relais-Traffic. Kein Rückschluss auf geprüfte Adressen, da der Datenverkehr im Onion-Service-Tunnel verschlüsselt ist. |
| **Lokaler Angreifer mit Zugriff auf das Gerät** | **Nicht** geschützt. Solange das Gerät entsperrt ist, kann auf den app-privaten Speicher zugegriffen werden. Mitigation: App-Lock (Biometrie), `FLAG_SECURE`. |
| **Malware auf dem Gerät mit Root** | **Nicht** geschützt. |
| **Beobachtung der Bildschirmtätigkeit** (Over Shoulder) | Teilweise geschützt durch `FLAG_SECURE`, vollständig nur durch physische Kontrolle. |
| **Tor-Guards / Relais-Betreiber** | Ein Guard sieht die verschlüsselte Verbindung zum Onion-Service, nicht den Inhalt. Onion-Services sind generell nicht gegen kompromittierte Guards geschützt. |
| **Der Onion-Service selbst** | Wird vom Tor-Netzwerk als nicht vertrauenswürdig behandelt. Die App weist auf Zertifikatsprobleme hin, erzwingt aber **kein** serverseitiges Vertrauen. |
| **Kompromittierter Entwickler / CI** | Nicht abgedeckt. Release-Signatur und Quellcode-Transparenz sind die einzige Absicherung. |

## 4. Bewusste Nicht-Ziele

- **Kein Schutz vor einem bösartigen Onion-Service.** Die App zeigt Metadaten, keinen Inhalt.
  Es gibt keinen Inhaltsfilter und keine Reputation-Datenbank (beides würde Drittanbieter
  erfordern und damit das Grundprinzip brechen).
- **Keine Anonymität gegenüber lokalen Behörden / Gerätebesitzern.**
- **Kein Schutz gegen kompromittierte Guard-Knoten.** Onion-Service-Verkehr ist Ende-zu-Ende
  zwischen Client und Service verschlüsselt, aber nicht gegen einen bösen Guard.
- **Kein Schutz vor Phishing durch Homoglyph-Adressen.** v3-Prüfsumme schützt gegen Tippfehler,
  nicht gegen bewusst gefälschte Adressen. Der angezeigte Fingerabdruck (Public Key) ist das
  Vergleichsmedium, kein automatischer Blockfilter.
- **Kein Anti-Forensik-Versprechen.** Die App reduziert Datenmengen, garantiert aber nicht,
  dass ein forensisch gründlicher Zugriff auf ein entsperrtes Gerät nichts findet.

## 5. Restrisiken

| Risiko | Bewertung | Umgang |
|---|---|---|
| Tor kann in zensierten Netzen nicht bootstrappen | hoch in betroffenen Regionen | Eingebettetes Tor unterstützt obfs4/Snowflake über gebündeltes lyrebird; Moat-/manuelle Bridge-Konfiguration in den Einstellungen. Orbot bleibt Ausweichweg. |
| Bridge-Zeilen/Guard-Auswahl kompromittieren Privatsphäre bei falscher Nutzung | mittel | Bridge-Zeilen verschlüsselt gespeichert, niemals geloggt; Guard-Einstellungen mit Warnhinweis; bei aktiven Bridges ignoriert Tor Guard-Optionen. |
| Moat-Abruf verrät IP gegenüber Tor-Projekt | mittel | Nur auf explizite Nutzeraktion, direkter HTTPS-Abruf ohne Bridge-/Nutzerdaten; manueller Import als Alternative. |
| Onion-Service antwortet sporadisch | normal | Retries; widersprüchliche Ergebnisse → `UNSTABLE`, keine Falschmeldung |
| Falsch-negative Prüfung durch Circuit-Problem | mittel | mehrere Circuits, Status `UNSTABLE`, Hinweis im UI |
| API-Drift in kmp-tor (Raw-Optionen) | mittel | `TorRawSettings` kapselt Reflection; bei Fehler kontrollierter Abbruch mit sicherem Grund, keine stille Fehlkonfiguration. |
| Screen-Recording über externe Geräte (HDMI etc.) | gering | außerhalb der Kontrolle der App |

## 6. Prüfpflicht vor jedem Release

- [ ] `INTERNET` und `REQUEST_INSTALL_PACKAGES` sind die einzigen festen Berechtigungen
      (`REQUEST_INSTALL_PACKAGES` ausschließlich für das signaturgeprüfte Selbst-Update;
      ggf. `POST_NOTIFICATIONS` bei aktivem Keep-alive)
- [ ] Kein Analytics-/Crash-Reporting-SDK in der Abhängigkeitsliste
- [ ] `allowBackup=false`, `dataExtractionRules` schließt alles aus
- [ ] `FLAG_SECURE` in allen Screens
- [ ] `usesCleartextTraffic=false`, kein globales Trust-Anchor-Set
- [ ] Keine Logs enthalten Onion-Adressen (RedactingLogger, nur Debug-Builds)
- [ ] SOCKS-Bindung ausschließlich auf Loopback
- [ ] Keystore und `keystore.properties` nicht im Repository