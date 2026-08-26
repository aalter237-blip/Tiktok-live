plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.tiktoklive.agent"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.tiktoklive.agent"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        // التطبيق للهواتف فقط: شاشة عمودية (مفروضة في AndroidManifest)
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")

    // الشبكة + WebSocket — بها نتصل بتيك توك مباشرة من الهاتف
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // التزامن
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
