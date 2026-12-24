import java.util.Properties

plugins {
    // Kotlin support is built into AGP 9+; no separate Kotlin plugin needed.
    id("com.android.application")
}

// Release signing key, read from keystore.properties at the project root
// (git-ignored; see docs/FDROID.md in the sailer-web repo). Without it, assembleRelease produces an
// unsigned APK.
val releaseSigning = rootProject.file("keystore.properties").takeIf { it.isFile }?.let { f ->
    Properties().apply { f.inputStream().use { load(it) } }
}

android {
    namespace = "cl.erz.sailer"
    compileSdk = 34

    defaultConfig {
        applicationId = "cl.erz.sailer"
        minSdk = 24
        targetSdk = 34
        versionCode = 6
        versionName = "1.1.2"
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                storeFile = rootProject.file(releaseSigning.getProperty("storeFile"))
                storePassword = releaseSigning.getProperty("storePassword")
                keyAlias = releaseSigning.getProperty("keyAlias")
                keyPassword = releaseSigning.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (releaseSigning != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // java.time (CalendarActivity) below API 26.
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    // AGP 9+ built-in Kotlin support: compilerOptions now lives under android.kotlin
    // rather than a top-level `kotlin {}` extension from a separate plugin.
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.activity:activity-ktx:1.9.1")
    implementation("androidx.preference:preference-ktx:1.2.1")
    // Document-start scripts and origin-restricted page -> app messages.
    implementation("androidx.webkit:webkit:1.11.0")
    // Renders the site's SVG menu icons.
    implementation("com.caverock:androidsvg-aar:1.4")

    // Android Keystore-backed encryption for on-device credential storage.
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // AttendanceScannerActivity: camera preview + on-device QR decoding
    // (the bundled ML Kit model, so it works without Play Services downloads).
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    // ThemePickerActivity's pages.
    implementation("androidx.viewpager2:viewpager2:1.0.0")

    // Reads the site's pages for the native views (page/PageParser).
    implementation("org.jsoup:jsoup:1.18.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")

    testImplementation("junit:junit:4.13.2")
    // Android's own org.json is only stubs in unit tests.
    testImplementation("org.json:json:20240303")

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.2")
}
