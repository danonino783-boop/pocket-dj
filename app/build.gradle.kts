import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "io.pocketdj.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.pocketdj.app"
        minSdk = 31
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val localProps = Properties()
        rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use {
            localProps.load(it)
        }
        val spotifyClientId = localProps.getProperty("spotify.client_id")
             ?.takeIf { it.isNotBlank() }
            ?: providers.environmentVariable("SPOTIFY_CLIENT_ID").getOrElse("")
        buildConfigField(
            "String",
            "SPOTIFY_CLIENT_ID",
            "\"$spotifyClientId\""
        )
        buildConfigField(
            "String",
            "SPOTIFY_REDIRECT_URI",
            "\"pocketdj://callback\""
        )
        val gitHash = providers.exec {
            commandLine("git", "rev-parse", "--short", "HEAD")
        }.standardOutput.asText.map { it.trim() }.getOrElse("unknown")
        buildConfigField("String", "GIT_HASH", "\"$gitHash\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        compose = true
    }

    androidResources {
        noCompress += ".litertlm"
    }

    // 2.5GB モデルファイルは compressDebugAssets が Java の byte[] 上限（~2.1GB）を超えて失敗するため
    // assets ソースセットから除外し、adb push / filesDir コピー済みのものを使用する
    sourceSets.named("main") {
        assets.exclude("gemma4e2b.litertlm")
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)

    // DI
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    // Hilt 2.54 の kotlin-metadata-jvm は Kotlin 2.3.x メタデータ未対応のため上書き
    annotationProcessor("org.jetbrains.kotlin:kotlin-metadata-jvm:2.3.20")

    // Async
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.core)
    // WorkManager (para descargar noticias solo con Wi-Fi)
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    // On-device LLM (LiteRT-LM / Gemma 4)
    implementation(libs.litertlm.android)

    // HTTP client (Spotify Web API)
    implementation(libs.okhttp)

    // Descompresión de modelos TTS (.tar.bz2) para Kokoro / Sherpa-ONNX
    implementation("org.apache.commons:commons-compress:1.27.1")

    // Secure token storage
    implementation(libs.security.crypto)

    // Custom Tabs (OAuth フロー用)
    implementation(libs.androidx.browser)

    // Spotify App Remote SDK
    // Requires: Issue #15 完了後（app/libs/ に *.aar を配置してから有効化）
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))

    // Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.foundation)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.media3.exoplayer)
    debugImplementation(libs.compose.ui.tooling)

    // Test
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.json)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
}
