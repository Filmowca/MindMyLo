import org.gradle.api.plugins.BasePluginExtension
import java.util.Properties

plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.1.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.0"
}

// Release signing credentials are read primarily from environment variables
// (KEYSTORE_PATH, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD — used in CI),
// with optional local keystore.properties fallback, and a safe fallback to
// debug signing when building locally without a release keystore.
val signingProps = Properties().apply {
    val f = file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

val resolvedStoreFile: File? = System.getenv("KEYSTORE_PATH")
    ?.takeIf { it.isNotBlank() }
    ?.let { file(it) }
    ?.takeIf { it.isFile }
    ?: signingProps.getProperty("storeFile")
        ?.takeIf { it.isNotBlank() }
        ?.let { file(it) }
        ?.takeIf { it.isFile }

val resolvedStorePassword: String? = System.getenv("KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
    ?: signingProps.getProperty("storePassword")?.takeIf { it.isNotBlank() }
val resolvedKeyAlias: String? = System.getenv("KEY_ALIAS")?.takeIf { it.isNotBlank() }
    ?: signingProps.getProperty("keyAlias")?.takeIf { it.isNotBlank() }
val resolvedKeyPassword: String? = System.getenv("KEY_PASSWORD")?.takeIf { it.isNotBlank() }
    ?: signingProps.getProperty("keyPassword")?.takeIf { it.isNotBlank() }

val hasReleaseSigning: Boolean = resolvedStoreFile != null &&
    resolvedStorePassword != null &&
    resolvedKeyAlias != null &&
    resolvedKeyPassword != null

val resolvedVersionCode: Int = findProperty("versionCode")
    ?.toString()
    ?.trim()
    ?.toIntOrNull()
    ?.takeIf { it > 0 }
    ?: 1

// Optional: build outside a synced folder (OneDrive can lock build files).
(findProperty("csBuildDir") as String? ?: System.getenv("CS_BUILD_DIR")
    ?: if (projectDir.absolutePath.contains("OneDrive", ignoreCase = true))
        File(System.getProperty("java.io.tmpdir"), "mindmylo-build").path else null
)?.let { layout.buildDirectory.set(file(it)) }

configure<BasePluginExtension> {
    archivesName.set("MindMylo")
}

android {
    // Keep Kotlin/R/JNI namespace stable so C++ JNI symbols in llama_jni.cpp & whisper_jni.cpp match 1:1.
    namespace = "com.craft.capturespace"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.filmowca.mindmylo"
        minSdk = 26
        targetSdk = 35
        // Accepts -PversionCode=<int> from Gradle / CI (defaults to 1 locally).
        versionCode = resolvedVersionCode
        versionName = "1.5.0"
        resValue("string", "build_timestamp_ms", System.currentTimeMillis().toString())
        // Measures the rules in mechanics.json inside the installed app (see tools/measure-mechanics.ps1).
        testInstrumentationRunner = "com.craft.capturespace.MeasureRules"
        // On-device engine (llama.cpp + mtmd), CPU only, 64-bit ARM phones only. Other processors
        // (such as an x86 emulator) still install the app; it then says the engine isn't available.
        externalNativeBuild {
            cmake {
                abiFilters("arm64-v8a")
                arguments("-DANDROID_STL=c++_static", "-DCMAKE_BUILD_TYPE=Release")
                cppFlags("-O3")
            }
        }
    }
    ndkVersion = "28.2.13676358"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    packaging {
        jniLibs { useLegacyPackaging = false }
    }
    // Measure the release build itself, signed with the same key.
    testBuildType = "release"

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = resolvedStoreFile
                storePassword = resolvedStorePassword
                keyAlias = resolvedKeyAlias
                keyPassword = resolvedKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation(project(":whisper"))
    // PDF text extraction (Apache License 2.0); scanned pages go through the picture path instead.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    testImplementation("junit:junit:4.13.2")
}
