plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.anshbhatt.dotmusic.android"
    compileSdkVersion("android-37.0")

    defaultConfig {
        applicationId = "com.anshbhatt.dotmusic.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 8
        versionName = "1.3.0"
        ndk {
            // Real phones only: 64-bit and 32-bit ARM. Drops x86 emulator libraries from the APK.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
        val lastfmKey = (System.getenv("DOT_LASTFM_API_KEY") ?: (project.findProperty("DOT_LASTFM_API_KEY") as String?) ?: "").trim()
        val lastfmSecret = (System.getenv("DOT_LASTFM_API_SECRET") ?: (project.findProperty("DOT_LASTFM_API_SECRET") as String?) ?: "").trim()
        buildConfigField("String", "LASTFM_API_KEY", "\"$lastfmKey\"")
        buildConfigField("String", "LASTFM_API_SECRET", "\"$lastfmSecret\"")
    }

    val keystorePath = (System.getenv("DOT_KEYSTORE") ?: (project.findProperty("DOT_KEYSTORE") as String?))?.trim()?.takeIf { it.isNotEmpty() }
    val keystorePassword = (System.getenv("DOT_KEYSTORE_PASSWORD") ?: (project.findProperty("DOT_KEYSTORE_PASSWORD") as String?))?.trim()
    val releaseKeyAlias = (System.getenv("DOT_KEY_ALIAS") ?: (project.findProperty("DOT_KEY_ALIAS") as String?))?.trim() ?: "dotmusic"
    val releaseKeyPassword = (System.getenv("DOT_KEY_PASSWORD") ?: (project.findProperty("DOT_KEY_PASSWORD") as String?))?.trim() ?: keystorePassword
    signingConfigs {
        create("release") {
            if (keystorePath != null) {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            signingConfig = if (keystorePath != null) signingConfigs.getByName("release") else null
            isMinifyEnabled = false
        }
        // Same as debug but not debuggable, so Compose runs at real speed (debug builds are much slower).
        create("fast") {
            initWith(getByName("debug"))
            isDebuggable = false
            isJniDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        // No fragments in this app; an old Fragment comes in only through Play services.
        disable += "InvalidFragmentVersionForActivityResult"
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-text-google-fonts")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("androidx.media3:media3-common:1.11.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")
    implementation("com.google.guava:guava:33.3.1-android")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.9.0")

    // YouTube stream extraction: InnerTubeX (primary) + QuickJS + NewPipe (fallback)
    implementation("com.github.MetrolistGroup.innertubex:innertubex-android:v0.13.2")
    implementation("io.github.dokar3:quickjs-kt-android:1.0.14")
    implementation("io.ktor:ktor-client-core:3.5.2")
    implementation("io.ktor:ktor-client-okhttp:3.5.2")
    implementation("io.ktor:ktor-client-content-negotiation:3.5.2")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.5.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")

    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("dev.chrisbanes.haze:haze:1.1.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.3")

    testImplementation("junit:junit:4.13.2")
}
