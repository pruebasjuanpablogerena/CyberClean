plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

// Si el workflow aporta un keystore real (secrets de GitHub) se usa para "release".
// Si no, "release" se firma con la clave debug para que el APK sea instalable igualmente.
val releaseKeystorePath: String? =
    System.getenv("KEYSTORE_PATH")?.takeIf { it.isNotBlank() && file(it).exists() }

android {
    namespace = "com.cybercleaner.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.cybercleaner.app"
        minSdk = 29
        targetSdk = 35
        versionCode = 3
        versionName = "1.2.0"
        // FFmpeg solo se publica para 64 bits (todos los móviles actuales)
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        // Clave FIJA del proyecto: todas las compilaciones (debug y release) se firman igual, así cada APK nuevo
        // se instala ENCIMA del anterior y conserva permisos y datos. (Mantén el repositorio PRIVADO.)
        create("personal") {
            storeFile = file("keystore/cyberclean.jks")
            storePassword = "cyberclean"
            keyAlias = "cyberclean"
            keyPassword = "cyberclean"
        }
        if (releaseKeystorePath != null) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("personal")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (releaseKeystorePath != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("personal")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures { compose = true }

    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES", "/META-INF/LICENSE*",
                "/META-INF/NOTICE*", "/META-INF/INDEX.LIST", "/META-INF/versions/**",
            )
        }
    }
}

dependencies {
    // Compose + Material 3
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // AndroidX base
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.3")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")

    // Hilt
    implementation("com.google.dagger:hilt-android:2.52")
    ksp("com.google.dagger:hilt-android-compiler:2.52")
    implementation("androidx.hilt:hilt-navigation-compose:1.2.0")
    implementation("androidx.hilt:hilt-work:1.2.0")
    ksp("androidx.hilt:hilt-compiler:1.2.0")

    // WorkManager
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Imágenes
    implementation("io.coil-kt:coil-compose:2.7.0")

    // ML Kit (offline, modelo incluido en la app)
    implementation("com.google.mlkit:face-detection:16.1.7")

    // Media3: reproductor y compresión (Transformer usa MediaCodec internamente)
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.media3:media3-transformer:1.4.1")
    implementation("androidx.media3:media3-effect:1.4.1")
    implementation("androidx.media3:media3-common:1.4.1")

    // Vista previa de archivos comprimidos: 7z/TAR/GZ y RAR
    implementation("org.apache.commons:commons-compress:1.26.2")
    implementation("com.github.junrar:junrar:7.5.5")

    // FFmpeg (fork mantenido de FFmpegKit): libmp3lame, x264, x265, vp9, opus, vorbis...
    // OJO: la variante "-gpl" es GPL-3.0. Para uso personal/sideload no hay problema; si distribuyes
    // la app, debes publicar su código bajo GPL. Para una app cerrada usa "ffmpeg-kit-full" (LGPL).
    implementation("dev.ffmpegkit-maintained:ffmpeg-kit-full-gpl:8.1.7")
}
