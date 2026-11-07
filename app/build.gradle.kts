plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.atube"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.atube"
        minSdk = 29 // MediaStore.Downloads without a storage permission
        targetSdk = 37
        versionCode = 37
        versionName = "0.28.0"
    }

    // yt-dlp's Python, ffmpeg and QuickJS ship as .so files that must be extracted to disk.
    packaging {
        jniLibs.useLegacyPackaging = true
        jniLibs.excludes += "lib/x86/**"
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    // Credentials live in ~/.gradle/gradle.properties, never in the project.
    val store = providers.gradleProperty("ATUBE_STORE_FILE").orNull
    signingConfigs {
        if (store != null) create("release") {
            storeFile = file(store)
            storePassword = providers.gradleProperty("ATUBE_STORE_PASSWORD").get()
            keyAlias = "atube"
            keyPassword = storePassword
        }
    }

    buildTypes {
        release {
            // ponytail: no R8. Size is dominated by the Python/ffmpeg .so files, Jackson, Rhino and the extractor would need keep rules,
            // and renaming would drop the Java-serialized caches (feed.bin, foryou.bin) on every build. Start-up speed comes from
            // the baseline profile (src/main/baseline-prof.txt) instead; revisit if a Macrobenchmark shows class loading > ~300 ms.
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    useLibrary("android.car") // CarState: the driving state on Android Automotive; absent (and unused) on phones

    compileOptions {
        isCoreLibraryDesugaringEnabled = true // NewPipeExtractor uses Java 11+ APIs
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.5")
    implementation("com.github.TeamNewPipe:nanojson:e9d656ddb49a412a5a0a5d5ef20ca7ef09549996") // the extractor's own JSON library (same commit), for Session

    val media3 = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3") // per-stream DASH: bounded range requests, see Playback.source()
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-ui-compose:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")

    val haze = "2.0.1"
    implementation("dev.chrisbanes.haze:haze:$haze")
    implementation("dev.chrisbanes.haze:haze-blur:$haze")
    implementation("dev.chrisbanes.haze:haze-blur-materials:$haze")

    implementation("com.squareup.okhttp3:okhttp:4.12.0") // one client for the extractor, Media3, Coil and the session calls
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")

    val ytdl = "0.18.1"
    implementation("io.github.junkfood02.youtubedl-android:library:$ytdl")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:$ytdl")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.11.1") // same version the library brings at runtime

    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    // A full Material scheme from one color (the theme builder). Its Compose Multiplatform material3 would lift
    // androidx material3 to an alpha; the BOM's stable one has every API it calls.
    implementation("com.materialkolor:material-kolor:5.0.1") { exclude(group = "org.jetbrains.compose.material3") }
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1") // installs src/main/baseline-prof.txt: sideloads get no cloud profile. ponytail: hand-written wildcards (all hot); generate one with Macrobenchmark if start-up lags
    implementation("androidx.window:window:1.5.1") // tabletop posture on foldables
    implementation("com.google.mlkit:genai-prompt:1.0.0-beta4") // Gemini Nano on the phone (AICore): summaries, questions, chapters

    testImplementation("junit:junit:4.13.2")
}
