plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.jiehui555.demotv"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.jiehui555.demotv"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }

    // omni 构件缺 x86；x86 构件与 omni 的 omni.ja/类混用会在启动时崩溃，只能各自成包
    flavorDimensions += "arch"
    productFlavors {
        create("armv7") {
            dimension = "arch"
            ndk { abiFilters += "armeabi-v7a" }
        }
        create("arm64") {
            dimension = "arch"
            ndk { abiFilters += "arm64-v8a" }
        }
        create("x86") {
            dimension = "arch"
            ndk { abiFilters += "x86" }
        }
        create("x86_64") {
            dimension = "arch"
            ndk { abiFilters += "x86_64" }
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.androidx.activity)
    implementation(libs.androidx.core.ktx)
    "armv7Implementation"(libs.geckoview)
    "arm64Implementation"(libs.geckoview)
    "x86Implementation"(libs.geckoviewx86)
    "x86_64Implementation"(libs.geckoview)
}
