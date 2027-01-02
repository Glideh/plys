plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// The repository's VERSION (x.y.z), set here by scripts/bump.sh like the TV app's versionName. The version code
// follows it, so each release updates the previous one (including the 0.1.x builds released on their own before the
// app joined this repository): x * 1,000,000 + y * 1,000 + z.
val appVersion = "1.1.3"
val appVersionCode = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})""").matchEntire(appVersion)
    ?.destructured?.let { (major, minor, patch) -> major.toInt() * 1_000_000 + minor.toInt() * 1_000 + patch.toInt() }
    ?: error("The version must contain x.y.z with numbers below 1000, got '$appVersion'")

android {
    namespace = "fr.plys.mobile"
    compileSdk = 35
    defaultConfig {
        applicationId = "fr.plys.mobile"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["appLabel"] = "@string/app_name"
        // Scheme of the links into the app; the debug app has its own, so both can be installed side by side.
        manifestPlaceholders["deepLinkScheme"] = "plys"
        buildConfigField("String", "DEEP_LINK_SCHEME", "\"plys\"")
        // GitHub repository whose latest release the app offers as an update; empty disables the check.
        buildConfigField("String", "UPDATE_REPO", "\"${providers.gradleProperty("plys.updateRepo").getOrElse("Glideh/plys")}\"")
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
            resValue("string", "debug_app_label", "Plys Test")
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

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.04.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.paging:paging-runtime-ktx:3.3.6")
    implementation("androidx.paging:paging-compose:3.3.6")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.6.1")
    implementation("androidx.media3:media3-ui:1.6.1")
    implementation("androidx.media3:media3-session:1.6.1")
    implementation("com.google.android.gms:play-services-cast-framework:22.1.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
