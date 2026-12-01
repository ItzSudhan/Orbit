plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Version: $ORBIT_VERSION if set, else the workspace Cargo.toml's top-level `version = "..."`.
// versionCode = major*10000 + minor*100 + patch (min 1) so it rises with every release.
val orbitVersion: String = System.getenv("ORBIT_VERSION")?.trim()?.removePrefix("v")?.takeIf { it.isNotEmpty() }
    ?: rootProject.file("../Cargo.toml").takeIf { it.exists() }?.readLines()
        ?.firstNotNullOfOrNull { Regex("""^version\s*=\s*"([^"]+)"""").find(it)?.groupValues?.get(1) }
    ?: "0.0.1"
val orbitVersionCode: Int = orbitVersion.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    .let { (it.getOrElse(0) { 0 } * 10000 + it.getOrElse(1) { 0 } * 100 + it.getOrElse(2) { 0 }).coerceAtLeast(1) }

android {
    namespace = "dev.orbit.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.orbit.android"
        minSdk = 26
        targetSdk = 36
        versionCode = orbitVersionCode
        versionName = orbitVersion
        // Update feed (GitHub Releases API). Debug builds may point at a local mock via $ORBIT_UPDATE_FEED
        // (a base URL serving latest.json and releases.json); release builds always use GitHub.
        buildConfigField("String", "UPDATE_FEED", "\"\"")
    }

    // Optional release keystore from the environment (CI). Falls back to the debug key so a local
    // `assembleRelease` still produces an installable APK.
    val keystorePath = System.getenv("ORBIT_KEYSTORE_PATH")?.takeIf { it.isNotBlank() && file(it).exists() }
    signingConfigs {
        if (keystorePath != null) create("release") {
            storeFile = file(keystorePath)
            storePassword = System.getenv("ORBIT_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("ORBIT_KEY_ALIAS")
            keyPassword = System.getenv("ORBIT_KEY_PASSWORD") ?: System.getenv("ORBIT_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "UPDATE_FEED", "\"${System.getenv("ORBIT_UPDATE_FEED")?.trim().orEmpty()}\"")
            // liborbit_core.so is built for these two ABIs only (scripts/build-android.sh).
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystorePath != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
            // Phones are arm64; x86_64 (emulators, a few Chromebooks) only ships when asked for,
            // which keeps the release APK about 4 MB smaller.
            ndk {
                abiFilters += if (System.getenv("ORBIT_ALL_ABIS") == "1") listOf("arm64-v8a", "x86_64") else listOf("arm64-v8a")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs { useLegacyPackaging = false }
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.animation.ExperimentalSharedTransitionApi",
            "androidx.compose.foundation.ExperimentalFoundationApi",
        )
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.mlkit.barcode)
    implementation(libs.zxing.core)
    implementation(libs.kotlinx.coroutines.android)
    // UniFFI bindings load liborbit_core.so through JNA (AAR = Android native dispatch libs).
    implementation("${libs.jna.get().module}:${libs.jna.get().version}@aar")
    debugImplementation(libs.compose.ui.tooling)
}
