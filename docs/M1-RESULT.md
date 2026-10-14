# M1-Ergebnis: Tor-Integration (Spike mit Gate)

**Datum:** 2026-10-14 · **Status:** Gate bestanden

## Fragestellung

Kann Tor in der App **gebündelt** werden, sodass kein Orbot und kein Fremd-Code
nötig ist? Entscheidende offene Frage war, ob die Tor-Binaries tatsächlich im
APK landen.

## Ergebnis

| Gate-Kriterium | Ergebnis | Nachweis |
|---|---|---|
| Tor-Binaries im APK | ✅ | `lib/arm64-v8a/libtor.so` = 9,04 MB, `lib/arm64-v8a/libtorexec.so` = 14 KB |
| Tor-Version | ✅ | `0.4.9.5` (Strings im Binary) |
| Start als Kindprozess (Exec) | ✅ | `TorState.Daemon.Starting → On{100%}` |
| Bootstrap bis 100 % | ✅ | 0 → 14 → 30 → … → 100 % in ~19 s |
| SOCKS5-Handshake | ✅ | `version=0x05, method=0x00` |
| Erreichbarer v3-Dienst | ✅ | DuckDuckGo: `rep=0x00 succeeded` |
| Nicht existierender Dienst | ✅ | `rep=0x01` → korrekt nicht erreichbar |
| Pluggable Transports (obfs4/Snowflake) | ❌ | 0 Treffer in `libtor.so` – **nicht enthalten** |

**Gate-Entscheid:** Weg 1 der Fallback-Leiter ist nicht nötig, der Plan bleibt
(`EmbeddedTorProvider`).

## Wie die Binaries funktionieren

Die Architektur von kmp-tor ist auf den ersten Blick überraschend:

```
libtor.so      9,04 MB   Tor als gemeinsam genutzte Bibliothek
                          exportiert tor_main / tor_run_main, hat KEIN main()
                          enthält undefined symbol: execve
libtorexec.so  14 KB     kleiner PIE-Launcher (Kindprozess)
```

Beim Start legt kmp-tor beide Dateien ins Arbeitsverzeichnis und lässt den
Launcher den Tor-Code ausführen. Deshalb heißt der Modus „exec": Tor läuft in
einem **eigenen Prozess**, nicht im App-Prozess. Das ist auch die vom
Bibliotheksautor empfohlene Variante (die JNI-Alternative `libtorjni.so` ist
weniger sicher).

## Konfigurierte torrc-Werte

```kotlin
config {
    TorOption.ClientOnly.configure(true)      // reine Client-Nutzung
    TorOption.AvoidDiskWrites.configure(true) // Guards/State nur im RAM
    TorOption.SocksPort.configure {
        port(socksPort.toPortEphemeral())     // zufälliger Port
        flagsIsolation { IsolateSOCKSAuth = true }  // eigener Circuit pro Prüfung
    }
}
```

`SafeLogging` hat keinen typisierten Kontrakt in der API, ist aber in Tor
standardmäßig `1` (IP-Adressen werden in Logs redigiert) – kein Handlungsbedarf.

## Wichtige Erkenntnisse für M2

### 1. SOCKS-Reply-Codes ≠ HTTP-Status

Eine **nicht vergebene** Onion-Adresse liefert `rep=0x01 (general SOCKS failure)`,
**nicht** `0x04 (host unreachable)`. Die Fehlertaxonomie muss daher zwingend den
Tor-Zustand mit auswerten:

| Situation | Tor bereit? | Reply | Status |
|---|---|---|---|
| Tor noch nicht geboostrappt | nein | 0x01 (sofort) | `TOR_UNAVAILABLE` |
| Onion-Adresse nicht vergeben | ja | 0x01 | `OFFLINE` |
| Dienst nicht erreichbar | ja | 0x04 | `OFFLINE` |
| Verbindung erfolgreich | ja | 0x00 | `ONLINE` / `REACHABLE` |

Andernfalls würde ein nicht gebootstraptes Tor fälschlich als „Dienst offline"
gemeldet – genau die Verwechslung, die das Bedrohungsmodell vermeiden will.

### 2. `TorState.Daemon.isOn` ist während `Starting` `false`

Nur `isOff` (und `!isStarting`) bedeutet „Daemon beendet". Ein naives
`if (!state.isOn) → Fehler` bricht den Bootstrap sofort ab. Diesen Fehler hat der
Integrationstest zunächst gemacht und wurde dadurch als „Bootstrap fehlgeschlagen"
fehlklassifiziert.

### 3. Bootstrap ist in Container-Umgebungen flaky

Ohne persistentes Datenverzeichmal schwankte der Bootstrap zwischen 17 s und
Zeitüberschreitung (>150 s). Ursache ist der frische Download des
Microdescriptor-Consensus von den Directory Authorities. Für Tests wird deshalb
ein fester Ordner unter `build/` verwendet.

Auf einem echten Android-Gerät ist das Verhalten nicht übertragbar – dort bleibt
ein Gerätetest nötig.

## Test

```bash
./gradlew :app:testDebugUnitTest --tests "*TorBootstrapIntegrationTest*"
```

Läuft auf der JVM mit den Desktop-Tor-Builds
(`kmp-tor:resource-android-unit-test-tor`), **nicht** auf einem Android-Gerät.
Kann Tor in der Umgebung nicht bootstrappen, wird der Test übersprungen
(`assumeTrue`) statt fehlschlagend.

## Offen für das Gerätetest

- ✅ Auf einem echten Gerät verifizieren, dass der Exec-Modus funktioniert
  (die Linux-Builds sind nicht 1:1 auf Android/Bionic übertragbar)
- ❌ Brücken: In zensierten Netzen ist ohne obfs4/Snowflake kein Bootstrap möglich
  → hier bleibt der geplante `OrbotSocksProvider` der Ausweg

## APK-Größe

| APK | vorher (M0) | nach (M1) |
|---|---|---|
| arm64-v8a | 18 MB | 28 MB |
| armeabi-v7a | 18 MB | 28 MB |
| universal | 19 MB | 40 MB |

Die +10 MB je ABI sind die Tor-Binaries. Ein Release-Build mit arm64 + armv7
liegt damit bei ca. 2 × 28 MB (geteilt über ABI-Splits) bzw. 40 MB universal.