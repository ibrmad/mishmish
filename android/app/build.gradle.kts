plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.chat.app"
    ndkVersion = "28.2.13676358"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "sh.mishmi.app"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("MISHMISH_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("MISHMISH_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("MISHMISH_KEY_ALIAS")
                keyPassword = System.getenv("MISHMISH_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val hasReleaseKeystore = !System.getenv("MISHMISH_KEYSTORE_PATH").isNullOrBlank()
            val allowDebugReleaseSigning = System.getenv("MISHMISH_ALLOW_DEBUG_RELEASE_SIGNING") == "1"
            signingConfig = when {
                hasReleaseKeystore -> signingConfigs.getByName("release")
                allowDebugReleaseSigning -> signingConfigs.getByName("debug")
                else -> null
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            // Required for 16 KB page alignment on Android 15+
            useLegacyPackaging = false
        }
    }
}

dependencies {
    implementation(project(":core-design"))
    implementation(project(":core-rust"))
    implementation(project(":feature-auth"))
    implementation(project(":feature-roomlist"))
    implementation(project(":feature-timeline"))
    implementation(project(":feature-calls"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.zxing.core)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.unifiedpush.connector) {
        // UnifiedPush transitively pulls JVM Tink -> protobuf-java, which clashes with LiveKit's Android protobuf-javalite
        exclude(group = "com.google.protobuf", module = "protobuf-java")
    }

    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
}
