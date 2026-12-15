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
// Cuenta del autor para la zona privada (solo la huella; se crea con tools/crear-cuenta-privada.py, no va a GitHub)
val ownerProps = Properties().apply { val f = File(keyDir, "owner.properties"); if (f.exists()) f.inputStream().use { load(it) } }

android {
    namespace = "com.autoclic.app"
    compileSdk = 35
    buildToolsVersion = "35.0.1"

    buildFeatures { buildConfig = true }

    defaultConfig {
        buildConfigField("String", "OWNER_SALT", "\"" + ownerProps.getProperty("salt", "") + "\"")
        buildConfigField("String", "OWNER_HASH", "\"" + ownerProps.getProperty("hash", "") + "\"")
        buildConfigField("int", "OWNER_ITER", ownerProps.getProperty("iter", "0"))
        applicationId = "com.autoclic.app"
        minSdk = 26          // mantener el dedo (continueStroke) requiere Android 8.0+
        targetSdk = 34
        versionCode = 14
        versionName = "2.11"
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
