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
        versionCode = 4
        versionName = "0.3.1"
    }

    // Chave fixa, vinda do segredo JOOJKEYS_CHAVE do GitHub (nunca fica no repositório).
    // Sem ela, usa a chave de debug da máquina e tudo continua compilando.
    val chave = System.getenv("JOOJKEYS_KEYSTORE")?.takeIf { it.isNotEmpty() }
    signingConfigs {
        if (chave != null) create("fixa") {
            storeFile = file(chave)
            storeType = "PKCS12"
            storePassword = System.getenv("JOOJKEYS_SENHA")
            keyAlias = "joojkeys"
            keyPassword = System.getenv("JOOJKEYS_SENHA")
        }
    }

    buildTypes {
        debug {
            if (chave != null) signingConfig = signingConfigs.getByName("fixa")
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
