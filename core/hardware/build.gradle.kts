// Android library: reads real device data (Build, PackageManager, /proc, getprop).
// All parsing and normalisation lives in pure Kotlin classes so it is unit testable.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "dev.decklite.core.hardware"
    compileSdk = 34

    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    api(project(":core:config"))
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
