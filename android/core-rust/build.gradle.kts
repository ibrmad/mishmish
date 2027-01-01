plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.chat.core.rust"
    ndkVersion = "28.2.13676358"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    api(platform(libs.compose.bom))
    api(libs.compose.runtime)
    api(libs.kotlinx.coroutines.android)
    api(libs.kotlinx.collections.immutable)
    api(libs.coil.compose)
    implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")

    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
}
