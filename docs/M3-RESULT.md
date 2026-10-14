# M3-Ergebnis: Oberfläche

**Datum:** 2026-10-14 · **Status:** abgeschlossen · **Tests:** 96 grün, Lint 0 Fehler

## Bedienkonzept

Die Startseite folgt der Idee einer Suchmaschine: großes Eingabefeld, Button
**„Live Check"**, darunter direkt das Ergebnis. Die Tor-Statusleiste liegt
unten am Bildschirmrand.

```
┌─────────────────────────────────────┐
│ Onion Live Check              [◐]   │  ← Theme-Umschalter
├─────────────────────────────────────┤
│                                     │
│      Hidden Service prüfen          │
│                                     │
│   ┌─────────────────────────────┐   │
│   │ …onion                  [×] │   │  ← Live-Hinweis: Prüfsumme/Fingerprint
│   └─────────────────────────────┘   │
│   ┌─────────────────────────────┐   │
│   │ 🔍  Live Check              │   │  ← nur aktiv bei gültiger Adresse
│   └─────────────────────────────┘   │
│                                     │
│   ┌─────────────────────────────┐   │
│   │ ✓  Online            [📋]   │   │  ← Ergebniskarte
│   │ duckduckgogg42…onion        │   │
│   │ ─────────────────────────── │   │
│   │ HTTP-Status     200          │   │
│   │ Antwortzeit     842 ms       │   │
│   │ Server          nginx        │   │
│   │ [Details]  [Schließen]       │   │
│   └─────────────────────────────┘   │
├─────────────────────────────────────┤
│ ⚡ Tor verbindet… 63 %               │  ← echter Bootstrap-Fortschritt
└─────────────────────────────────────┘
```

## Bildschirme

| Screen | Inhalt |
|---|---|
| **Suche** | Eingabe mit Live-Fingerabdruck bzw. Fehlergrund, Button, Ergebniskarte, Tor-Statusleiste |
| **Details** | Alle Metadaten gruppiert: Verbindung, Webserver, TLS, Hinweise |

## Tor-Zustände in der Oberfläche

Der Nutzer unterscheidet vier Situationen – nicht nur „Tor läuft/nicht":

| Zustand | Anzeige |
|---|---|
| `Idle` | „Tor nicht gestartet" |
| `Starting` / `Bootstrapping(n)` | Spinner + **„Tor verbindet… n %"** |
| `Ready` | „Tor bereit" |
| `Failed(START_FAILED)` | „Tor konnte nicht gestartet werden" + Wiederholen |
| `Failed(NETWORK_UNREACHABLE)` | „Tor erreicht das Netzwerk nicht" |
| `Failed(BOOTSTRAP_TIMEOUT)` | „Tor-Zeitüberschreitung" |
| `Failed(DAEMON_CRASHED)` | „Tor wurde beendet" |

Der Netzwerk-Fehlerfall ist wichtig: In zensierten Netzen ist das die
realistische Fehlerursache, und der Nutzer soll nicht ein minutes währendes
Warten als „Dienst offline" missverstehen.

## Tor-Lebenszyklus

`TorSession` kapselt den Daemon:

- Tor startet **erst beim ersten Check**, nicht beim App-Start
- Nach 5 Minuten ohne Aktivität wird der Daemon beendet (`IDLE_TIMEOUT_MS`)
- `Mutex` schützt parallele Starts aus mehreren Coroutines
- `AppContainer` beendet alles sauber in `onTerminate`

Damit bleibt der „Tor läuft nicht dauerhaft im Hintergrund"-Grundsatz aus der
Spezifikation tatsächlich eingehalten – im Gegensatz zu den meisten Tor-Apps.

## Testbarkeit der Oberfläche

Die UI-Logik hängt nur an zwei Interfaces:

```kotlin
interface TorController { val state; val socksPort; suspend fun ensureReady(); fun stop() }
interface LiveChecker { suspend fun check(input: String): ProbeOutcome }
```

`SearchViewModelTest` (11 Tests) prüft damit ohne Gerät und ohne Netz:
Zustandsübergänge, Sperren des Buttons während der Prüfung, Verwerfen eines
Ergebnisses bei geänderter Eingabe, Spiegelung des Tor-Zustands.

`DefaultLiveCheckerTest` (4 Tests) sichert die Übersetzung ab: nicht bereites
Tor → `TOR_UNAVAILABLE` mit konkretem Grund, **nicht** `OFFLINE`.

## Befunde aus dem Testlauf

### 1. `canCheck` prüfte die Gültigkeit nicht

Der Button war bei beliebigem Text aktiv und lieferte dann `INVALID`. Getrennt
in zwei Eigenschaften:

- `canCheck` (UI): gültig **und** nicht beschäftigt → steuert den Button
- `canPress` (Logik): nicht leer **und** nicht beschäftigt → schützt das ViewModel

So bleibt der `INVALID`-Pfad im ViewModel erreichbar, falls sich der Text
zwischen Tastendruck und Auswertung ändert – ohne dem Nutzer einen Klick zu
erlauben, der nie etwas Gutes bewirkt.

### 2. Falsche Testschicht

Ein Test prüfte, ob der Tor-Start durch die ViewModel-Logik ausgelöst wird.
Richtig ist das `DefaultLiveCheckerTest` – die ViewModel kennt den Checker nur
als Interface. Test wurde dorthin verschoben, statt die Schichten zu verbiegen.

### 3. Hängender Test durch virtuelle Zeit

Ein Test wollte den Zustand „Prüfung läuft" beobachten und blockierte den
Attrappen-Checker mit `while (block) delay(10)`. Unter `runTest` läuft die
virtuelle Zeit sofort weiter – Endlosschleife. Ersetzt durch
`CompletableDeferred` plus `runCurrent()`.

## Bewusste Entscheidungen

- **Keine Navigation-Compose-Bibliothek**: zwei Bildschirme rechtfertigen keine
  zusätzliche Abhängigkeit. Der Zustand liegt in `MainActivity`.
- **Kein Hilt in M3**: Der Service-Locator (`AppContainer`) ist ~20 Zeilen.
  Hilt kommt mit Room in M4, wo ohnehin ein Annotationsprozessor nötig wird.
- **Keine Seitenvorschau**: Die Detailansicht zeigt ausschließlich Metadaten
  und den Hinweis, dass keine Inhalte gespeichert werden. Das ist eine
  Datenschutzentscheidung, keine Sparmaßnahme.
- **Status nicht nur farbig**: Jeder Zustand hat Symbol **und** Text, damit die
  Information auch ohne Farbunterscheidung und für Screenreader-Nutzende
  vorhanden ist.

## Offen für M4/M5

- Theme-Auswahl wird gespeichert (aktuell nur im Arbeitsspeicher)
- Bibliothek mit Speichern/Löschen/Bulk-Recheck
- App-Lock, Einstellungen, verschlüsselter Export