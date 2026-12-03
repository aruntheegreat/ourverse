import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// google-services.json comes from the user's Firebase console; keep the build
// working until it exists.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

// Release signing. The release keystore is never committed: its credentials
// come from keystore.properties (gitignored) or the environment. See
// keystore/README.md. Without them a release build is refused rather than
// quietly signed with the public debug key.
val releaseCredentials = Properties().apply {
    val propertiesFile = rootProject.file("keystore.properties")
    if (propertiesFile.exists()) propertiesFile.inputStream().use { load(it) }
}
fun releaseCredential(name: String, environmentName: String): String? =
    (releaseCredentials.getProperty(name) ?: System.getenv(environmentName))
        ?.takeIf { it.isNotBlank() }

val releaseStoreFile = releaseCredential("storeFile", "OURVERSE_STORE_FILE")
val releaseStorePassword = releaseCredential("storePassword", "OURVERSE_STORE_PASSWORD")
val releaseKeyAlias = releaseCredential("keyAlias", "OURVERSE_KEY_ALIAS")
val releaseKeyPassword = releaseCredential("keyPassword", "OURVERSE_KEY_PASSWORD")
val releaseSigningConfigured =
    listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
        .all { it != null }

if (!releaseSigningConfigured &&
    gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }
) {
    throw GradleException(
        "Release signing is not configured. Create a release keystore and put its " +
            "credentials in keystore.properties (see keystore/README.md), or export " +
            "OURVERSE_STORE_FILE, OURVERSE_STORE_PASSWORD, OURVERSE_KEY_ALIAS and " +
            "OURVERSE_KEY_PASSWORD.",
    )
}

android {
    namespace = "com.lovenote.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.lovenote.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 58
        versionName = "0.58"
        resValue("string", "call_turn_endpoint", providers.environmentVariable("OURVERSE_TURN_ENDPOINT").orNull.orEmpty())
    }

    signingConfigs {
        if (releaseSigningConfigured) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // Optimized builds are what make Compose scrolling smooth.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Only ever the private release key. Installed apps accept an
            // update only if it is signed with the same key, so this is what
            // stops a tampered download from being installed as an update.
            signingConfig = signingConfigs.findByName("release")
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
    val composeBom = platform("androidx.compose:compose-bom:2024.09.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.5")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")

    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("io.getstream:stream-webrtc-android:1.1.3")
    implementation("androidx.glance:glance-appwidget:1.1.0")
    implementation("androidx.glance:glance-material3:1.1.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    implementation(platform("com.google.firebase:firebase-bom:33.3.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-crashlytics")
    implementation("com.google.firebase:firebase-firestore")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")

    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")

    testImplementation("junit:junit:4.13.2")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
}
