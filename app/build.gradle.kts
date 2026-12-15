import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/**
 * Signierungskonfiguration.
 *
 * Erwartet `keystore.properties` im Projektwurzelverzeichnis (NICHT im Repository):
 *
 *   storeFile=/abs/pfad/onion-live-check.jks
 *   storePassword=...
 *   keyAlias=...
 *   keyPassword=...
 *
 * Fehlt die Datei, wird eine Debug-Signatur verwendet und der Release-Build schlägt bewusst fehl.
 */
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}
val hasReleaseKeystore = keystoreProperties.getProperty("storeFile") != null

/**
 * Tor-Version des eingebetteten Daemons.
 *
 * Die kmp-tor-Resource-Version kodiert die Tor-Version: 409.5.0 -> 0.4.9.5.
 * Der Wert steht hier an genau einer Stelle und wird sowohl als BuildConfig-Feld
 * als auch als Manifest-Meta-Data geschrieben. So kann die Update-Pruefung die
 * Tor-Version einer heruntergeladenen APK lesen, ohne sie zu starten.
 */
val embeddedTorVersion = "0.4.9.5"

android {
    namespace = "app.onionlive.checker"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.onionlive.checker"
        minSdk = 26
        targetSdk = 36
        versionCode = 7
        versionName = "0.3.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true

        buildConfigField("String", "TOR_VERSION", "\"$embeddedTorVersion\"")
        manifestPlaceholders["torVersion"] = embeddedTorVersion
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")

                // v2 genuegt fuer minSdk 26; v3 erlaubt spaeter einen
                // Schluesselwechsel, ohne die App-Paketkennung zu aendern.
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")

            if (!hasReleaseKeystore) {
                logger.error(
                    "keystore.properties fehlt - der Release-Build wird NICHT signiert " +
                        "und schlägt fehl. Siehe README.md."
                )
            }
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    // Tor laeuft als eigener Prozess und braucht ausfuehrbare Dateien in nativeLibraryDir.
    packaging {
        jniLibs {
            useLegacyPackaging = true
            // lyrebird ist ein ausfuehrbares PIE-Binary, keine Bibliothek.
            // Nicht strippen - es wurde bereits mit -s -w gebaut.
            keepDebugSymbols += "**/liblyrebird.so"
        }
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.kotlin_module")
    }

    // Release: arm64 + armv7 (Decision). Debug: Universal-APK fuer Emulator/Testgeraete.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets.getByName("main") {
        kotlin.srcDir("src/main/kotlin")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        warningsAsErrors = false
        abortOnError = true
        checkDependencies = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.biometric)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)

    // Tor 0.4.9.5, eingebettet als Kindprozess (exec-Variante, GPL-Build).
    // Die Android-Binaries werden nach nativeLibraryDir entpackt (useLegacyPackaging oben).
    implementation(libs.kmp.tor.runtime)
    implementation(libs.kmp.tor.resource.exec)
    // androidx.startup: kmp-tor registriert darueber seinen Resource-Initializer,
    // der die Pfade der entpackten Tor-Binaries aufloest.
    implementation(libs.androidx.startup)

    // JVM-Unit-Tests erhalten die Desktop-Tor-Builds fuer echte Integrationstests.
    testImplementation(libs.kmp.tor.resource.unit.test)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}