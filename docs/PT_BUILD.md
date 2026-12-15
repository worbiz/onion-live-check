# Pluggable Transport Build (lyrebird)

Onion Live Check bündelt **lyrebird** für obfs4/Snowflake.

## Quelle

- Upstream: `https://gitlab.torproject.org/tpo/anti-censorship/pluggable-transports/lyrebird`
- Gepinnter Commit: `0332f937b7406783ce894a9e2d300333a82b4790` (2026-12-01)
- Lizenz: BSD-3-Clause (siehe `app/src/main/assets/licenses/lyrebird-LICENSE.txt`)

## Build-Umgebung

- Go: `go1.27.5 linux/amd64`
- Android NDK: `28.2.13676358`
- Host: Linux x86_64

## Build-Befehle

```bash
export VERSION=0.0.0-0332f937
export PATH=/path/to/go/bin:$PATH

# arm64-v8a
CGO_ENABLED=0 GOOS=android GOARCH=arm64 \
  go build -buildmode=pie -trimpath \
  -ldflags="-s -w -checklinkname=0 -X main.lyrebirdVersion=$VERSION" \
  -o liblyrebird-arm64.so ./cmd/lyrebird

# armeabi-v7a
export CC=$ANDROID_HOME/ndk/28.2.13676358/toolchains/llvm/prebuilt/linux-x86_64/bin/armv7a-linux-androideabi26-clang
CGO_ENABLED=1 GOOS=android GOARCH=arm GOARM=7 \
  go build -buildmode=pie -trimpath \
  -ldflags="-s -w -checklinkname=0 -X main.lyrebirdVersion=$VERSION" \
  -o liblyrebird-armv7.so ./cmd/lyrebird
```

Hinweis: Für Go 1.25+ ist `-checklinkname=0` erforderlich (golang.org Issue 73617).

## Ablage im APK

- `app/src/main/jniLibs/arm64-v8a/liblyrebird.so`
- `app/src/main/jniLibs/armeabi-v7a/liblyrebird.so`

`useLegacyPackaging = true` sorgt dafür, dass die Binary extrahiert und über
`applicationInfo.nativeLibraryDir` ausführbar ist.

## Integritätsprüfung

Die gelieferten Binaries werden per SHA-256 geprüft (siehe Release-Notizen/Build-Log).
Vor einem Release:

```bash
sha256sum app/src/main/jniLibs/*/liblyrebird.so
```

## Warum Reflection in TorRawSettings?

kmp-tor 2.6.0 stellt keine öffentliche API für `Bridge`/`UseBridges`/
`ClientTransportPlugin`/`EntryNodes`/`StrictNodes` bereit (Upstream-Issue #626).
`TorRawSettings` kapselt den internen Zugriff und schlägt bei API-Drift
kontrolliert fehl (`TorConfigException`), statt still falsch zu konfigurieren.
