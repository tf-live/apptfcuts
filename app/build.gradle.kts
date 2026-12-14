import java.util.Base64
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// A chave de assinatura fica guardada em texto (tfvmixcut-debug.keystore.b64) e é montada aqui.
// Chave fixa = cada versão nova instala por cima da anterior, sem desinstalar.
val keystoreFile = file("tfvmixcut-debug.keystore")
val keystoreText = file("tfvmixcut-debug.keystore.b64")
if (!keystoreFile.exists() && keystoreText.exists()) {
    keystoreFile.writeBytes(Base64.getMimeDecoder().decode(keystoreText.readText()))
}

android {
    namespace = "br.com.tfeventos.vmixcut"
    compileSdk = 36

    defaultConfig {
        applicationId = "br.com.tfeventos.vmixcut"
        minSdk = 26
        targetSdk = 34
        versionCode = 6
        versionName = "2.3"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = keystoreFile
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            // Versão "release" (mais rápida que a debug), assinada com a chave fixa acima.
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // Duas escolhas combinadas (cada combinação vira uma versão do app):
    //   version: video = com monitor de Preview/PGM | lite = sem vídeo, só controle (plano B)
    //   omt:     omtOn = com o decodificador OMT (biblioteca nativa) | omtOff = sem ele
    // O que o GitHub Actions monta: liteOmtOff (obrigatória), videoOmtOn (SRT + OMT) e, se esta falhar, videoOmtOff (só SRT).
    // (liteOmtOn existe no Gradle por causa da combinação, mas nunca é montada.)
    flavorDimensions += listOf("version", "omt")
    productFlavors {
        create("video") {
            dimension = "version"
        }
        create("lite") {
            dimension = "version"
            applicationIdSuffix = ".lite"
            versionNameSuffix = "-lite"
        }
        create("omtOn") {
            dimension = "omt"
        }
        create("omtOff") {
            dimension = "omt"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        // Evita erro caso uma biblioteca tenha sido compilada com um Kotlin mais novo
        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Monitor de vídeo (SRT): mesmas versões usadas pelo app de exemplo do autor da biblioteca
    "videoImplementation"("androidx.media3:media3-exoplayer:1.8.0")
    "videoImplementation"("io.github.thibaultbee.srtdroid:srtdroid-core:1.9.3")
}
