plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "fr.plys.tv"
    compileSdk = 35
    defaultConfig {
        applicationId = "fr.plys.tv"
        minSdk = 26
        targetSdk = 35
        versionCode = 35
        versionName = "1.1.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["appLabel"] = "@string/app_name"
        // Scheme of the links into the app; the debug app has its own, so both can be installed side by side.
        manifestPlaceholders["deepLinkScheme"] = "plys"
        buildConfigField("String", "DEEP_LINK_SCHEME", "\"plys\"")
        // GitHub repository whose latest release the app offers as an update; empty disables the check.
        buildConfigField("String", "UPDATE_REPO", "\"${providers.gradleProperty("plys.updateRepo").getOrElse("Glideh/plys")}\"")
        // This app's APK among the release assets (the Fire TV app, fire/, builds these sources as plys-fire.apk).
        buildConfigField("String", "RELEASE_APK", "\"plys-tv.apk\"")
        // Name of the app in its User-Agent, from which the server tells the clients apart.
        buildConfigField("String", "CLIENT_NAME", "\"Plys-TV\"")
        // Publishes the resume and next-up rails to the Android TV / Google TV launcher's Watch Next row.
        buildConfigField("boolean", "WATCH_NEXT", "true")
    }
    signingConfigs {
        create("release") {
            val keystore = System.getenv("PLYS_KEYSTORE")?.takeIf { it.isNotBlank() }
            if (keystore != null) {
                storeFile = file(keystore)
            }
            storePassword = System.getenv("PLYS_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("PLYS_KEY_ALIAS")
            keyPassword = System.getenv("PLYS_KEY_PASSWORD")
        }
    }
    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-dev"
            resValue("string", "debug_app_label", "Plys TV Test")
            manifestPlaceholders["appLabel"] = "@string/debug_app_label"
            manifestPlaceholders["deepLinkScheme"] = "plys-debug"
            buildConfigField("String", "DEEP_LINK_SCHEME", "\"plys-debug\"")
            buildConfigField("String", "UPDATE_REPO", "\"\"")
        }
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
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
    kotlinOptions { jvmTarget = "17" }
    lint {
        // The release APK build skips lintVital: CI already runs :app:lintRelease on develop before any release.
        checkReleaseBuilds = false
    }
}

// Shared with the Fire TV app (fire/), which builds these sources.
apply(from = "dependencies.gradle.kts")
