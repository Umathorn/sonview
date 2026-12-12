import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing: put these in android/keystore.properties (never commit it) or in env vars.
//   storeFile=/path/to/sonview-upload.jks  storePassword=...  keyAlias=upload  keyPassword=...
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun signing(key: String, env: String): String? = keystoreProps.getProperty(key) ?: System.getenv(env)

val serverUrl = (project.findProperty("sonview.server") as String?) ?: "ws://10.0.2.2:8080/ws"

android {
    namespace = "app.sonview"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.sonview"
        minSdk = 26
        targetSdk = 36 // Google Play requires API 36 for new apps and updates from Aug 31, 2026
        versionCode = (project.findProperty("sonview.versionCode") as String?)?.toInt() ?: 1
        versionName = (project.findProperty("sonview.versionName") as String?) ?: "0.2.0"
        buildConfigField("String", "SERVER_URL", "\"$serverUrl\"")
    }

    buildFeatures { buildConfig = true }

    signingConfigs {
        create("release") {
            signing("storeFile", "SONVIEW_STORE_FILE")?.let { storeFile = file(it) }
            storePassword = signing("storePassword", "SONVIEW_STORE_PASSWORD")
            keyAlias = signing("keyAlias", "SONVIEW_KEY_ALIAS")
            keyPassword = signing("keyPassword", "SONVIEW_KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            manifestPlaceholders["cleartext"] = "true" // allows ws:// to a local test server
        }
        release {
            manifestPlaceholders["cleartext"] = "false"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// A Play build must talk to a real HTTPS server, not the emulator test address.
tasks.matching { it.name == "bundleRelease" || it.name == "assembleRelease" }.configureEach {
    doFirst {
        require(serverUrl.startsWith("wss://")) {
            "Release builds need -Psonview.server=wss://your-server/ws (got $serverUrl)"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("io.getstream:stream-webrtc-android:1.3.10")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
