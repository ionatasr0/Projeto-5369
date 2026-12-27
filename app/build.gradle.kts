plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.joojdevs.keys"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.joojdevs.keys"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "0.2.0"
    }

    buildTypes {
        debug {
            // Continua assinado com a chave de debug, mas o Android otimiza o código:
            // apps "debuggable" rodam bem mais devagar, e num teclado isso vira atraso.
            isDebuggable = false
        }
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core:1.13.1")   // FileProvider (enviar imagens)
    // Tradução offline no aparelho (modelos baixados uma vez)
    implementation("com.google.mlkit:translate:17.0.3")
}
