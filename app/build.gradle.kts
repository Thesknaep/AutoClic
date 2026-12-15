import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Llave propia para firmar (NO está en GitHub). Vive en %USERPROFILE%\.autoclic\ :
//   autoclic.jks           ← la llave
//   keystore.properties    ← storePassword=... keyAlias=autoclic keyPassword=...
// Si no existe, la versión "release" se firma con la llave de prueba.
val keyDir = File(System.getProperty("user.home"), ".autoclic")
val keyProps = Properties().apply {
    val f = File(keyDir, "keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val hasOwnKey = File(keyDir, "autoclic.jks").exists() && keyProps.getProperty("storePassword") != null

android {
    namespace = "com.autoclic.app"
    compileSdk = 35
    buildToolsVersion = "35.0.1"

    defaultConfig {
        applicationId = "com.autoclic.app"
        minSdk = 26          // mantener el dedo (continueStroke) requiere Android 8.0+
        targetSdk = 34
        versionCode = 6
        versionName = "2.3.1"
    }

    signingConfigs {
        if (hasOwnKey) create("own") {
            storeFile = File(keyDir, "autoclic.jks")
            storePassword = keyProps.getProperty("storePassword")
            keyAlias = keyProps.getProperty("keyAlias", "autoclic")
            keyPassword = keyProps.getProperty("keyPassword", keyProps.getProperty("storePassword"))
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (hasOwnKey) "own" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
