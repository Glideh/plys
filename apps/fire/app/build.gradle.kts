plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Fire TV app: the Android TV app's sources (apps/android-tv/app/src), built under its own application id, with the
// Fire TV differences set below. Nothing is copied: a change to the TV app ships in both. In Docker, the
// fire-build compose service mounts apps/android-tv/ next to this project, so the relative path works in both places.
val tv: File = rootDir.resolve("../android-tv/app")
val tvSrc: File = tv.resolve("src")

// Same version as the TV app (scripts/bump.sh only writes apps/android-tv/app/build.gradle.kts).
val tvBuild = tv.resolve("build.gradle.kts").readText()
fun tvVersion(name: String): String =
    Regex("""^\s*$name = "?([^"\s]+)"?\s*$""", RegexOption.MULTILINE).find(tvBuild)?.groupValues?.get(1)
        ?: error("$name not found in ${tv.resolve("build.gradle.kts")}")

android {
    // The sources' package: R and BuildConfig are generated in fr.plys.tv.
    namespace = "fr.plys.tv"
    compileSdk = 35
    defaultConfig {
        applicationId = "fr.plys.fire"
        minSdk = 26
        targetSdk = 35
        versionCode = tvVersion("versionCode").toInt()
        versionName = tvVersion("versionName")
        resValue("string", "fire_app_label", "Plys")
        manifestPlaceholders["appLabel"] = "@string/fire_app_label"
        // Its own scheme, so the TV and Fire TV apps never answer each other's links.
        manifestPlaceholders["deepLinkScheme"] = "plys-fire"
        buildConfigField("String", "DEEP_LINK_SCHEME", "\"plys-fire\"")
        buildConfigField("String", "UPDATE_REPO", "\"${providers.gradleProperty("plys.updateRepo").getOrElse("Glideh/plys")}\"")
        // Updates come from this asset of the GitHub release, never from the TV app's.
        buildConfigField("String", "RELEASE_APK", "\"plys-fire.apk\"")
        // The playback history shows it apart from the TV app.
        buildConfigField("String", "CLIENT_NAME", "\"Plys-Fire\"")
        // The Fire TV launcher has no Watch Next row (Android TV provider).
        buildConfigField("boolean", "WATCH_NEXT", "false")
    }
    sourceSets {
        getByName("main") {
            manifest.srcFile(tvSrc.resolve("main/AndroidManifest.xml"))
            java.setSrcDirs(listOf(tvSrc.resolve("main/java")))
            res.setSrcDirs(listOf(tvSrc.resolve("main/res")))
            assets.setSrcDirs(listOf(tvSrc.resolve("main/assets")))
        }
        getByName("debug") {
            res.setSrcDirs(listOf(tvSrc.resolve("debug/res")))
        }
    }
    signingConfigs {
        // Same key as the TV and phone apps (scripts/build-android-signed.sh fire).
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
            resValue("string", "fire_app_label", "Plys Test")
            manifestPlaceholders["deepLinkScheme"] = "plys-fire-debug"
            buildConfigField("String", "DEEP_LINK_SCHEME", "\"plys-fire-debug\"")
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
        checkReleaseBuilds = false
    }
}

apply(from = tv.resolve("dependencies.gradle.kts"))
