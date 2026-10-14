# Entwicklungsumgebung (Onion Live Check)

Diese Datei beschreibt die Toolchain für die lokale Entwicklung bzw. den Build auf
einer Maschine **ohne Android Studio**. Sie gehört nicht in das App-Repository.

## 1. Voraussetzungen

| Komponente | Version | Pfad |
|---|---|---|
| JDK | 17 (LTS) | `~/tools/jdk17` |
| Android SDK | Platform 36, Build-Tools 36.0.0, Platform-Tools | `~/Android/Sdk` |
| Gradle | 8.14.3 (über Wrapper genutzt) | `~/tools/gradle-8.14.3` |

Keine Root-Rechte nötig – alles wird tarball-/zip-basiert nach `~/` installiert.

## 2. Umgebungsvariablen

```bash
source ~/tools/android-env.sh
```

Diese Datei setzt `JAVA_HOME`, `ANDROID_HOME`, `ANDROID_SDK_ROOT` und ergänzt `PATH`.

## 3. Setup (falls Neuinstallation nötig)

```bash
# JDK 17
mkdir -p ~/tools && cd ~/tools
curl -L -o jdk17.tar.gz "https://aka.ms/download-jdk/microsoft-jdk-17-linux-x64.tar.gz"
7z x jdk17.tar.gz && tar xf microsoft-jdk-17*.tar && mv jdk-17* jdk17

# Android SDK
mkdir -p ~/Android/Sdk/cmdline-tools && cd ~/Android/Sdk/cmdline-tools
curl -L -o ct.zip "https://dl.google.com/android/repository/commandlinetools-linux-16111833_latest.zip"
7z x ct.zip && mv cmdline-tools latest
source ~/tools/android-env.sh
yes | ~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager --licenses
~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0"
```

> Hinweis: `api.adoptium.net` ist in dieser Umgebung gesperrt; JDK-Tarballs von
> Microsoft, Azul oder direkt aus GitHub-Releases funktionieren.

## 4. Bauen

```bash
source ~/tools/android-env.sh
cd ~/Projekte/onion-live-check

./gradlew assembleDebug        # Debug-APKs (arm64-v8a, armeabi-v7a, universal)
./gradlew testDebugUnitTest    # JVM-Unit-Tests
./gradlew assembleRelease      # Release (benötigt keystore.properties, siehe README)
./gradlew lint                 # Android Lint
```

Ergebnis: `app/build/outputs/apk/debug/`

## 5. Versions-Pinning (bewusste Entscheidungen)

| Komponente | Version | Begründung |
|---|---|---|
| AGP | 8.13.2 | Letzte stabile 8.x-Reihe |
| Gradle | 8.14.3 | Von AGP 8.13 unterstützt |
| Kotlin | 2.3.21 | Aktuellste stabile Version mit Compose-Plugin |
| Compose BOM | 2026.06.01 | **Letzte BOM mit AGP-8.13-Kompatibilität.** BOM 2026.08.00+ verlangt `androidx.compose.ui` ≥ 1.12, das `minCompileSdk = 37` bzw. AGP ≥ 9.1 setzt |
| lifecycle | 2.10.0 | 2.11.x verlangt compileSdk 37 |
| navigation-compose | 2.9.0 | 2.10.x verlangt compileSdk 37 |
| compileSdk / targetSdk | 36 | Obergrenze von AGP 8.13 |
| minSdk | 26 | Keystore-AES-GCM, moderne Bildschirm-APIs |

Wer auf **AGP 9.4** wechselt, kann die aktuelle Compose BOM (2026.09.00) und
`compileSdk = 37` verwenden. Das ist eine bewusste Abwägung zugunsten der
Build-Stabilität und wurde in `gradle/libs.versions.toml` kommentiert.

## 6. Bekannte Einschränkungen dieser Umgebung

- **Kein Emulator/KVM** → keine Instrumented-Tests. JVM-Unit-Tests decken die
  Logik ab; die Geräteprüfung erfolgt manuell nach der Checkliste in
  `docs/THREAT_MODEL.md` / README.
- 4 CPU / 11 GB RAM: Der erste Gradle-Lauf lädt rund 1 GB Abhängigkeiten und
  dauert einige Minuten.