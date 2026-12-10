import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing (H-02 / L-19): the signing key and its passwords are NEVER
// in this tree. The properties file is read from, in order:
//   1. the NEXCODE_KEYSTORE_PROPERTIES environment variable (absolute path),
//   2. ../keystore.properties — next to the repo checkout, OUTSIDE the tree,
//   3. keystore.properties in the repo root (covered by .gitignore — never commit).
// Expected keys: storeFile, storePassword, keyAlias, keyPassword.
// storeFile may be absolute or relative to the ROOT project directory.
// Without a properties file, assembleRelease produces an UNSIGNED APK that
// must be signed (apksigner) before any distribution.
val keystorePropertiesFile: File? =
    System.getenv("NEXCODE_KEYSTORE_PROPERTIES")?.let { File(it) }?.takeIf { it.isFile }
        ?: rootProject.file("../keystore.properties").takeIf { it.isFile }
        ?: rootProject.file("keystore.properties").takeIf { it.isFile }

if (keystorePropertiesFile == null) {
    logger.warn(
        "NEXCODE 0.9.9: no release keystore configured (set NEXCODE_KEYSTORE_PROPERTIES " +
            "or place keystore.properties outside the tree); assembleRelease will be UNSIGNED."
    )
}

android {
    namespace = "com.x4r.nexcode"
    compileSdk = 36 // 0.9.3 baseline; see docs/BUILD_GUIDE.md before changing the SDK target.

    defaultConfig {
        applicationId = "com.x4r.nexcode"
        minSdk = 26
        targetSdk = 36
        versionCode = 15
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // PTY native library (ported from AndroidHarness, docs/ANDROIDHARNESS-REUSE.md §5.1).
        // Requires the NDK; if the NDK is absent the build fails here rather
        // than shipping an APK whose terminal silently lacks PTY support.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    // NDK 27.2.12479018 — the version the ported PTY code was built against.
    // Install with: sdkmanager "ndk;27.2.12479018" "cmake;3.22.1"
    ndkVersion = "27.2.12479018"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // H-02: release builds are minified + shrunk + (when configured) signed
    // with the release key. The ProGuard rules in app/proguard-rules.pro keep
    // the Shizuku user service, the hand-written Binder Stub/Proxy and the
    // JNI PTY bridge alive under R8.
    signingConfigs {
        if (keystorePropertiesFile != null) {
            val keystoreProperties = Properties().apply {
                keystorePropertiesFile.inputStream().use { load(it) }
            }
            create("release") {
                keystoreProperties.getProperty("storeFile")?.let { storeFile = rootProject.file(it) }
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Only set when a release keystore was configured above; without
            // it the APK is unsigned (see the note at the top of this file).
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            // Debuggable on purpose: debug builds are for development on the
            // owner's device only. Anything distributed uses the release
            // buildType above (not debuggable, minified, signed).
            isDebuggable = true
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // Dependency set retained for the compileSdk 36 baseline (see docs/BUILD_GUIDE.md):
    // The newer 2026.12.00 BOM (Compose 1.13.1 / Material3 1.5.0), Activity
    // 1.13.0 and Lifecycle 2.11.1 failed the API-36 AAR metadata check during
    // the 2026-12-07 dependency update attempt. The retained 2025.09.01 BOM
    // (Compose 1.9.2 / Material3 1.4.0), Activity 1.10.1 and Lifecycle 2.9.3
    // were checked for minCompileSdk 35. API 37 availability is documented in
    // docs/BUILD_GUIDE.md; upgrade only with a complete SDK-37 build.
    // Versions live in gradle/libs.versions.toml (mechanical move, no changes).
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)

    implementation(libs.activity.compose)
    implementation(libs.activity.ktx)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    debugImplementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)

    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.ktx)

    // Shizuku API 13.1.5 (Apache-2.0) — Fase F. Ported from AndroidHarness
    // (docs/ANDROIDHARNESS-REUSE.md §5.4). No version from the harness BOM is
    // adopted in this snapshot; 13.1.5 is retained from the API-36 dependency baseline.
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    debugImplementation(libs.compose.ui.tooling)

    // XZ stream support for verified Debian package extraction in Pocket Linux.
    // M-18: 1.10 -> 1.12 (latest; 1.10 had no OSV entry but was outdated).
    implementation(libs.xz)

    testImplementation(libs.junit)
    // Real org.json for unit tests (M-01): android.jar stubs return null
    // under isReturnDefaultValues=true; the real jar shadows them here.
    testImplementation(libs.org.json)
}
