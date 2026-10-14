# M5-Ergebnis: Härtung und Einstellungen

**Datum:** 2026-10-14 · **Status:** abgeschlossen · **Tests:** 161 grün, Lint 0 Fehler

## Umfang

| Bereich | Umsetzung |
|---|---|
| Einstellungen | Theme (persistiert), Versuche, zwei Zeitlimits, Tor-Keep-alive, App-Lock, Zwischenablage |
| App-Lock | System-Biometrie/Gerätesperre über `androidx.biometric` |
| Export/Import | Passwortgeschützte Datei, Teilen über FileProvider, Import per Dateidialog |
| Datenschutzerklärung | In-App-Seite, erreichbar aus den Einstellungen |
| Härtung | FileProvider nur für den Exportordner, Library bleibt unberührt |

## App-Lock: Gerätesperre statt eigener Biometrie

Die App implementiert **keine eigene** Biometrie-Verwaltung. Sie fragt lediglich
die vorhandene Bildschirmsperre ab:

```kotlin
allowedAuthenticators = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
```

Begründung: Die Gerätesperre ist bereits eingerichtet, wird vom Nutzer ohne
Zusatzaufwand beherrscht und ist sicherer gepflegt als eine zweite,
selbstverwaltete PIN in einer App. Wird keine Sperre vorgefunden, bleibt die App
nutzbar – ein Gerät ohne Sperre wird nicht zur Sackgasse.

## Export: eigener Schlüssel, weil der Geräteschlüssel nicht reist

Der Keystore-Schlüssel der Bibliothek ist an **dieses Gerät** gebunden. Ein
Backup wäre damit wertlos. Deshalb nutzt der Export ein eigenes Passwort:

```
"OLCEXP" │ Version │ Salt (16 B) │ Nonce (12 B) │ AES-256-GCM(...)
                                    └────── als AAD authentifiziert ──────┘
```

- **PBKDF2-HMAC-SHA256 mit 310 000 Iterationen** (OWASP-Empfehlung), damit ein
  gutes Passwort nicht per Brute-Force zu kurz gerät.
- Eigenes Salt und eigene Nonce je Export – identische Inhalte ergeben
  unterschiedliche Dateien.
- Mindestlänge von 8 Zeichen wird erzwungen; rein aus Leerzeichen bestehende
  Passwörter ebenfalls abgelehnt.

Der Test `Gleiches Passwort auf zwei Geraeten erkennt dieselbe Datei` hält fest,
dass der Schlüssel gerade **nicht** gerätegebunden ist – sonst wäre der Export
sinnlos.

### FileProvider bewusst eng gefasst

```xml
<cache-path name="exports" path="exports/" />
```

Nur der Exportordner im Cache ist teilbar. Die eigentliche Bibliothek liegt in
`filesDir` und ist **nicht** im Provider-Pfad enthalten – sie soll das Gerät
nicht verlassen, außer der Nutzer exportiert sie bewusst.

## Befunde aus dem Testlauf

### 1. PBKDF2 lieferte keinen AES-Schlüssel

```kotlin
SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec)
```

Das Ergebnis trägt den Algorithmus-Namen `PBKDF2WithHmacSHA256` – **keinen
AES-Schlüssel**. `Cipher.getInstance("AES/GCM/NoPadding")` lehnt ihn mit
`InvalidKeyException` ab. Behoben durch `SecretKeySpec(abgeleitet.encoded, "AES")`.

Der Fehler war unsichtbar, weil ein `catch (Exception)` ihn in
`ExportResult.Failed(DAMAGED)` verwandelte – der Export wäre auf dem Gerät
gescheitert, ohne erkennbare Ursache. Die Diagnose-Tests sind entfernt, der
Fehler ist behoben und durch 15 grüne Tests abgedeckt.

### 2. JSON verlor Standardwerte

`Json { }` setzt `encodeDefaults` standardmäßig auf `false`. Eine leere
Bibliothek wurde dadurch als `{}` exportiert – ein späterer Formatwechsel wäre
kaum erkennbar. Jetzt `encodeDefaults = true`.

### 3. Lint verbietet Ressourcenzugriff über `LocalContext.current`

Fünf Verstöße gegen `LocalContextGetResourceValueCall`. Die Textsätze werden nun
einmalig über `stringResource` in der Composition gelesen und weitergereicht.

## Datenschutzerklärung als Teil des Produkts

Die Zusage steht nicht nur im Repository, sondern **in der App** – mit
Abschnitten zu Berechtigungen, Netzwerk, Datenhaltung, Tor und dem, was die App
ausdrücklich *nicht* tut. Wer die App installiert, muss die Zusage lesen können,
ohne dem Quellcode vertrauen zu müssen.

## Offen für M6

- Release-Signierung, CI-Workflow, GitHub Release
- Keystore-Erzeugung und Verteilung als Secret
- Gerätetest der neuen Oberfläche (App-Lock, Export/Import-Dialoge)
- Prüfung der R8-Regeln gegen die neue Bibliothekslogik