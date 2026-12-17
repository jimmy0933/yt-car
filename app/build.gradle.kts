plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "com.jimmy.ytcar"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.jimmy.carvideo"
        minSdk = 26
        targetSdk = 35
        versionCode = runNumber
        versionName = "0.1.$runNumber"
    }

    // 簽章金鑰由 GitHub Secrets 提供（CI 會解碼成檔案並設定環境變數），不放在 repo 裡
    val keystorePath = System.getenv("YTCAR_KEYSTORE")
    if (keystorePath != null) {
        signingConfigs {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("YTCAR_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("YTCAR_KEY_ALIAS")
                keyPassword = System.getenv("YTCAR_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // 本機沒有金鑰時用 debug 簽章，方便測試
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    // 舊版 support library 會觸發一些 lint 錯誤，自用 App 不需要擋編譯
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

configurations.all {
    exclude(group = "com.android.support", module = "support-compat")
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    // 非官方 Android Auto SDK（投影類 App 的 CarActivity），它需要舊版 support library（與 AndroidX 不同套件，不衝突）
    // 取自 jitpack 的 com.github.martoreto:aauto-sdk:v4.7，修正了新版編譯工具不接受的 res/values/ids.xml
    implementation(files("libs/aauto-sdk-v4.7-fixed.aar"))
    implementation("com.android.support:support-fragment:25.4.0")
    implementation("com.android.support:recyclerview-v7:25.4.0")
    // support-compat 有幾個類別跟 androidx.core 重複，改用拿掉重複類別的版本（app/libs）
    implementation(files("libs/support-compat-25.4.0-nodup.jar"))
}
