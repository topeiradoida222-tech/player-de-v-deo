plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.meuplayer.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.meuplayer.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 10
        versionName = "10.0"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // Chave fixa: assim as próximas versões instalam POR CIMA da anterior, sem desinstalar.
    signingConfigs {
        create("meu") {
            storeFile = file("meu.keystore")
            storePassword = "meuplayer"
            keyAlias = "meu"
            keyPassword = "meuplayer"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("meu")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("meu")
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
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.viewpager2:viewpager2:1.1.0")

    // Player (Media3 / ExoPlayer) + decodificadores FFmpeg para formatos antigos
    implementation("androidx.media3:media3-exoplayer:1.7.1")
    implementation("androidx.media3:media3-ui:1.7.1")
    implementation("io.github.anilbeesetti:nextlib-media3ext:1.7.1-0.9.0")

    // Miniaturas de vídeos e fotos
    implementation("com.github.bumptech.glide:glide:4.16.0")
}
