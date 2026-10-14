# M4-Ergebnis: Verschlüsselte Bibliothek

**Datum:** 2026-10-14 · **Status:** abgeschlossen · **Tests:** 146 grün, Lint 0 Fehler

## Abweichung von der Planung – und warum

Der Plan sah **Room + spaltenweise Verschlüsselung** vor. Umgesetzt ist eine
**vollständig verschlüsselte Datei**. Zwei Gründe:

### 1. Technische Blockade (KSP)

Room braucht KSP. Die verfügbaren KSP-Versionen enden bei `2.3.12`, das Projekt
nutzt Kotlin `2.3.21` – es gibt keine belastbare Paarung. Kompilieren ließe
sich das, aber ohne Abhängigkeit von der KSP-Zuordnung will ich hier nicht
arbeiten.

### 2. Sicherheitsgewinn (der wichtigere Grund)

Bei Room müssten die sensiblen Felder **einzeln** verschlüsselt werden:

```
library.db          ← unverschlüsselt: Spaltennamen, Länge, Zeitstempel
library.db-wal      ← unverschlüsselt: gerade geschriebene Datensätze
library.db-journal  ← unverschlüsselt: Rollback-Journal
```

Adressen, Verlauf und Titel blieben so zwar verschlüsselt, aber die
**Metadaten der Datei** nicht. Bei einer AES-GCM-Datei ist alles verschlüsselt,
ohne Ausnahme.

Die Datenmenge ist klein (eine Nutzerbibliothek), deshalb entsteht durch
„alles im Speicher halten und bei jeder Änderung neu schreiben“ kein spürbarer
Nachteil. Die Entscheidung ist in `docs/ARCHITECTURE.md` festgehalten.

## Aufbau der Datei

```
"OLCLIB" (6 B) │ Version (1 B) │ Nonce (12 B) │ Ciphertext + Tag
└────────────────────── als AAD authentifiziert ───────────────────┘
```

- **GCM statt CBC**: authenticated encryption. Ein verändertes Byte führt zu
  einem Fehler, statt stillschweigend falsche Daten zu liefern.
- **Frische Nonce** aus `SecureRandom` bei jedem Schreiben.
- **AAD** bindet Kopf und Version an die Authentifizierung – ein Umformatieren
  der Datei fällt auf.
- **Atomares Schreiben**: erst in `*.tmp`, dann `rename()`. Bricht der Vorgang
  ab, bleibt die alte Bibliothek unbeschädigt.
- **Schlüssel im Android Keystore**: nicht exportierbar, hardwaregebunden, und
  ab API 28 nur bei entsperrtem Gerät verwendbar.

## Kein stiller Datenverlust

Der wichtigste Entwurfsentscheid: Ein Lesefehler führt **nicht** zum Löschen.

```
Bibliothek nicht lesbar
┌────────────────────────────────────┐
│ Der Schlüssel passt nicht. Das      │
│ passiert, wenn die Bildschirmsperre │
│ zurückgesetzt wurde. Deine Daten    │
│ sind nicht verloren – aber mit      │
│ diesem Schlüssel nicht mehr zu      │
│ öffnen.                            │
│ [Erneut versuchen]  [Alles löschen] │
└────────────────────────────────────┘
```

Zurückgesetzte Bildschirmsperre invalidiert Keystore-Schlüssel. Ein
automatischer Reset hätte dem Nutzer stillschweigend seine Bibliothek genommen –
genau die Art Datenverlust, gegen die sich dieses Projekt richtet. Die Datei
bleibt liegen, die Entscheidung liegt beim Nutzer.

## Fehlerklassifikation

| Grund | Bedeutung |
|---|---|
| `WRONG_KEY` | Anderer Schluessel (Bildschirmsperre zurueckgesetzt) |
| `DAMAGED` | Bitfehler, Manipulation, falsche Kennung |
| `TRUNCATED` | Datei zu kurz zur Ueberpruefung |

`WRONG_KEY` und `DAMAGED` sind bei GCM technisch nicht unterscheidbar (beide
scheitern an der Authentifizierung). Für den Nutzer ist der Unterschied
irrelevant: Die Bibliothek ist in beiden Fällen nicht lesbar.

## Oberfläche

| Bildschirm | Inhalt |
|---|---|
| Bibliothek | Liste mit Statuspunkt, Alter der letzten Prüfung, Suche, „Alle erneut prüfen“ mit Fortschritt |
| Bibliotheks-Detail | Status, Verlauf (bis 30 Einträge), Einzelprüfung, Löschen |
| Unlesbar | Erklärung + erneuter Versuch + bewusstes Löschen |

**Speichern** erscheint nur bei einem brauchbaren Ergebnis – bei `OFFLINE` oder
`INVALID` gibt es nichts zu speichern, das man später sinnvoll nutzen könnte.

**Bulk-Recheck läuft sequenziell.** Parallele Prüfungen würden Circuits und
Bootstrap des Clients überlasten; das Risiko ist, dass alles als `UNSTABLE`
gemeldet wird, weil der Client sich selbst behindert.

## Tests

| Klasse | Tests | Was abgesichert wird |
|---|---|---|
| `AesGcmTest` | 12 | Klartext nicht lesbar, eigene Nonce, GCM erkennt Manipulation (Ciphertext, Nonce, AAD), fremder Schlüssel scheitert, Randfälle |
| `EncryptedLibraryStoreTest` | 12 | **Auf der Platte steht kein lesbarer Inhalt**, fremder Schlüssel, Manipulation, Abschneiden, falsche Kennung, keine `.tmp`-Reste |
| `LibraryRepositoryTest` | 13 | Anlegen, Aktualisieren statt Duplizieren, Verlauf begrenzt auf 30, Sortierung, Überleben eines Neustarts, kein Löschen bei Lesefehler |
| `LibraryViewModelTest` | 13 | Filter, Bulk-Recheck sequenziell, Fortschritt, Abbruch, Einträge bleiben während des Rechecks erhalten |

Der wichtigste Test ist der ausdrückliche: `Auf der Platte steht kein lesbarer
Inhalt` – er liest die geschriebene Datei als Text und stellt sicher, dass weder
Adresse, noch Titel, noch Status, noch Feldnamen auftauchen. Nur `"OLCLIB"` ist
erkennbar. Das ist der direkte Nachweis, dass die Zusage „alles bleibt
verschlüsselt auf dem Gerät“ hält.

## Befunde aus dem Testlauf

### 1. Schreibpfad zerstörte die Datei

```kotlin
temp.writeBytes(payload)
runCatching { temp.outputStream().fd.sync() }   // ← kürzt temp auf 0 Byte!
if (!temp.renameTo(file)) { ... }
```

`outputStream()` öffnet die Datei **truncating** – die gerade geschriebenen Daten
waren weg, und die leere Datei wurde umbenannt. Ohne den Test „auf der Platte
steht kein lesbarer Inhalt" wäre das erst auf dem Gerät aufgefallen, beim ersten
Speichern einer Bibliothek. Behoben: ein einziger Strom für Schreiben und
Synchronisieren.

### 2. `Dispatchers.IO` war nicht kontrollierbar

Der Repository-Test blieb im Zustand `Loading` hängen, weil `withContext(Dispatchers.IO)`
unter `runTest` nicht von der Testuhr gesteuert wird. Der Dispatcher wird jetzt
injiziert – ohne das wäre die Persistenzschicht prinzipiell nicht testbar.

### 3. Wertsatzloser Test

Ein Test prüfte `listOf(0, 1, 2, 2).distinct().size == 2` – er testete die
Standardbibliothek, nicht die Anwendung. Ersetzt durch zwei Tests, die echte
Aussagen über den Fortschritt treffen.

## Offen für M5

- Theme-Auswahl dauerhaft speichern (DataStore)
- App-Lock (Biometrie) als Zugangsschutz zur Bibliothek
- Verschlüsselter Export/Import
- Der Keystore-Schlüssel ist an das Gerät gebunden: ein Backup der Bibliothek
  wäre nutzlos, solange es keinen Export gibt. Genau deshalb ist der Export in M5
  vorgesehen – mit eigenem Passwort, nicht mit dem Geräteschlüssel.