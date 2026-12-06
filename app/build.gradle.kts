plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.sixseven.charge"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sixseven.charge"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("VERSION_NAME") ?: "1.0.0"
    }

    // Firma: si existe la variable SIGNING_KEYSTORE (ruta a un .jks, p. ej. desde un secreto
    // de GitHub), se usa para que las actualizaciones se instalen encima. Si no, se firma con
    // la clave de depuración estándar. No se guarda ninguna clave en el repositorio.
    val ksPath = System.getenv("SIGNING_KEYSTORE")
    val customSigning = if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
        signingConfigs.create("custom") {
            storeFile = file(ksPath)
            storePassword = System.getenv("SIGNING_STORE_PASSWORD")
            keyAlias = System.getenv("SIGNING_KEY_ALIAS")
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
        }
    } else {
        null
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = customSigning ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = false
    }
}
