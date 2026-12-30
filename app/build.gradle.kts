plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "cn.wangstares.starveil"
    compileSdk = 35

    defaultConfig {
        applicationId = "cn.wangstares.starveil"
        minSdk = 26
        targetSdk = 35
        versionCode = 15
        versionName = "0.11.1"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        // 固定签名：保证每次 CI 构建出的 APK 证书一致，应用内更新才能覆盖安装。
        // 这是自分发/开发签名，正式上架应用商店前应替换为你自己的发布密钥。
        create("stable") {
            storeFile = rootProject.file("keystore/starveil-dev.jks")
            storePassword = System.getenv("STARVEIL_STORE_PASSWORD") ?: "starveil-dev"
            keyAlias = System.getenv("STARVEIL_KEY_ALIAS") ?: "starveil"
            keyPassword = System.getenv("STARVEIL_KEY_PASSWORD") ?: "starveil-dev"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("stable")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("stable")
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
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.runtime:runtime")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
}
