# Bridges (obfs4 / Snowflake)

Onion Live Check kann das eingebettete Tor über **Pluggable Transports** starten,
wenn direkte Tor-Verbindungen blockiert werden. Unterstützt werden:

- **obfs4** – verschleierter Transport, gut wenn obfs4-Bridges erreichbar sind.
- **Snowflake** – nutzt kurzlebige Proxies; oft hilfreich, wenn obfs4 blockiert ist.

Die Einstellung gilt nur für das **eingebaute Tor**. Orbot verwaltet eigene Bridges.

## Einrichtung

1. Einstellungen → **Tor-Verbindung** öffnen.
2. „Bridges verwenden“ einschalten.
3. Bridges beziehen:
   - **obfs4/Snowflake vom Tor-Projekt laden** (Moat-Built-ins), oder
   - manuell Bridge-Zeilen einfügen (eine pro Zeile).
4. **Bridges speichern**. Tor wird neu gestartet und nutzt die neue Konfiguration
   beim nächsten Live Check.

## Datenschutz

- Bridge-Zeilen werden **verschlüsselt** im App-Speicher abgelegt
  (`filesDir/bridges.olc`, AES-256-GCM, Android Keystore).
- Bridge-Zeilen werden nicht geloggt.
- Der Moat-Abruf geht **direkt per HTTPS** zum Tor-Projekt (nicht über Tor),
  damit er auch bei blockiertem Tor funktioniert. Dabei ist die eigene IP-Adresse
  für `bridges.torproject.org` sichtbar. Es werden keine Bridge-/Nutzerdaten gesendet.

## Sicherheit / Grenzen

- Nur `obfs4`- und `snowflake`-Zeilen werden akzeptiert. Tor-Optionen/andere
  Transporte (`meek`, `webtunnel`) werden abgelehnt.
- Maximal 8 Bridge-Zeilen.
- Die PT-Komponente ist **lyrebird** (Tor Project) und wird als signiertes Binary
  im APK ausgeliefert. Siehe `docs/PT_BUILD.md`.
- Bei aktiven Bridges ignoriert Tor die Entry-Guard-Auswahl.
- Auf x86-Emulatoren ohne passendes PT-Binary schlägt der Start mit einer klaren
  Fehlermeldung fehl; nutze dort ein arm64/armv7-Gerät oder Orbot.

## Manuelle Quellen

- Offizielle Tor-Bridge-Seite: `https://bridges.torproject.org/options`
- Telegram: `@GetBridgesBot`

Nur vertrauenswürdige Quellen verwenden. Füge keine unbekannten Tor-Optionen ein.
