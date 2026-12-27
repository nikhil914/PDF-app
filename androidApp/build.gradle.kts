plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.nikhil914.pdfapp"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "io.github.nikhil914.pdfapp"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.1.0"
        // Only old emulators still need 32-bit x86, and text recognition would add 43 MB for them.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // Keeps the APK small; the libraries for text recognition are large.
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    implementation(project(":composeApp"))
    implementation(project(":core:ocr"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.foundation)
    implementation(libs.compose.resources)
    implementation(libs.coroutines.android)
    implementation(libs.mlkit.document.scanner)
    implementation(libs.onnxruntime.android)
}
