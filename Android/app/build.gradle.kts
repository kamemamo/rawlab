import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 配布用の署名。鍵とパスワードはリポジトリの外(~/.rawlab-signing)に置く。make-key.sh で作る
val signing = Properties().apply {
    val file = File(System.getProperty("user.home"), ".rawlab-signing/keystore.properties")
    if (file.exists()) file.inputStream().use(::load)
}

android {
    namespace = "io.github.kamemamo.rawlab"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.kamemamo.rawlab"
        // 写真フォルダへの保存に権限がいらない Android 10 以降
        minSdk = 29
        // Google Play は新しいアプリに API 36 以上を求める
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"
        // -Pdev を付けると、Google Play から入れたものと並べて入れられる確認用になる
        val dev = project.hasProperty("dev")
        if (dev) applicationIdSuffix = ".dev"
        manifestPlaceholders["label"] = if (dev) "RawLab 確認用" else "RawLab"
    }

    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("storePassword")
        }
    }

    buildTypes {
        release {
            // 現像の計算は、最適化しないと何倍も遅い
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // 配布用の鍵がないときは、手元で試せるように開発用の鍵で署名する(Google Play には出せない)
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.10"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.02.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
}
