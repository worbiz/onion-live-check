# M7-Ergebnis: Orbot-Ausweichweg für zensierte Netze

**Datum:** 2026-10-14 · **Status:** abgeschlossen · **Tests:** 177 grün, Lint 0 Fehler

## Das Problem

Der Tor-Build in der App enthält **keine Pluggable Transports** – verifiziert in
M1 durch null Treffer für `obfs4` und `meek` im Binary. In Netzen, die
Direktverbindungen blockieren (China, Iran, Teile Russlands), kann das
eingebettete Tor deshalb gar nicht erst bootstrappen. Die App meldet dann
`NETWORK_UNREACHABLE` – ehrlich, aber nutzlos.

Orbot bringt Snowflake und obfs4 mit und löst genau dieses Problem.

## Die Lösung: zwei Quellen unter einer Schnittstelle

```
TorController (Schnittstelle, unverändert)
├── FallbackTorController        ← wählt die Quelle
│   ├── TorSession               ← eingebettetes Tor (exec, eigener Prozess)
│   └── OrbotSocksClient         ← SOCKS auf 127.0.0.1:9050/9150
└── DefaultLiveChecker           ← merkt nichts davon
```

Die Prüflogik blieb unverändert. Das war das Ziel: die Ausweichlogik darf kein
Wissen in `DefaultLiveChecker` oder `ProbeEngine` hineinragen.

### Reihenfolge

| Modus | Verhalten |
|---|---|
| `AUTO` (Standard) | eigenes Tor → bei Netzwerkfehler Orbot |
| `EMBEDDED` | ausschließlich eigenes Tor |
| `ORBOT` | ausschließlich Orbot |

## Zwei Entscheidungen, die wichtig sind

### Der Wechsel ist sichtbar

Die Statusleiste zeigt „Quelle: eigenes Tor" bzw. „Quelle: Orbot". Ein stiller
Umschalten wäre unhinweisend – gerade weil Orbot eine **Fremd-App** ist, muss
der Nutzer sehen, wenn sie ins Spiel kommt. Es werden keine Daten an Orbot
übertragen: Nur der lokale SOCKS-Port wird angesprochen.

### Die Erkennung passiert ausschließlich auf Loopback

`OrbotSocksClient` scannt 9050 und 9150 und prüft per SOCKS5-Handshake, ob
dort tatsächlich ein Proxy antwortet. Installiert wird nichts, gestartet wird
nichts, abgefragt wird nichts. Der Test `Ein beliebiger TCP-Dienst gilt nicht
als SOCKS5` stellt sicher, dass ein Webserver auf Port 9050 nicht fälschlich
als Orbot durchgeht.

## Befund aus dem Testlauf

**Doppeltipp auf „Live Check" hätte Tor zweimal gestartet.**

```kotlin
if (_state.value == Ready && _socksPort.value > 0) return true   // Schutz
...
startEmbedded()   // setzt _activeSource, aber _state erst über den Beobachter
```

Der Beobachter läuft erst beim nächsten Dispatcher-Durchlauf. In diesem Fenster
war `_state` noch `Idle`, also griff der Schutz nicht – und ein zweiter
`ensureReady()` startete den Tor-Daemon erneut.

Behoben: Zustand und Port werden **synchron** beim Start übernommen, der
Beobachter hält sie danach nur noch aktuell.

Der Fehler wäre auf einem schnellen Gerät kaum aufgefallen, auf einem langsamen
Gerät mitten im Tor-Bootstrap jedoch als zweiter, konkurrierender Tor-Prozess.

## Testabdeckung

| Klasse | Tests | Aussage |
|---|---|---|
| `FallbackTorControllerTest` | 7 | Bevorzugung des eigenen Tors, Ausweichen bei Netzwerkfehler, erzwungene Quellen, keine Quelle, Reset beim Stoppen, kein Neustart bei laufender Sitzung |
| `OrbotSocksClientTest` | 3 | Kein Port ohne Proxy, SOCKS5 wird erkannt, beliebiger TCP-Dienst zählt nicht |

## Stand

| Build | arm64 | armv7 | universal |
|---|---|---|---|
| Release | 10 MB | 9,9 MB | 21 MB |

Unverändert – die Orbot-Anbindung ist reines Kotlin, kein zusätzlicher Code im
APK.

## Was bleibt

Die Erkennung ist implementiert, die **Verbindungsqualität von Orbot auf einem
echten Gerät** ist es nicht: Es gibt hier keinen Emulator. Zu prüfen wäre, ob
ein laufendes Orbot erkannt wird und ob die Statusleiste korrekt wechselt.

Bleibt der wichtigste offene Punkt des Projekts: **es gibt bis heute keinen
Gerätetest.**