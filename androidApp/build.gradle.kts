import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use(::load)
}

/** From the environment on GitHub, from local.properties elsewhere. See docs/android-release.md. */
fun signingValue(name: String): String? =
    (providers.environmentVariable(name).orNull ?: localProperties.getProperty(name))?.takeIf { it.isNotBlank() }

val uploadKey = signingValue("RELEASE_KEYSTORE_FILE")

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
        versionCode = 2
        versionName = "1.1.0"
        // Only old emulators still need 32-bit x86, and text recognition would add 43 MB for them.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    signingConfigs {
        if (uploadKey != null) {
            create("release") {
                storeFile = rootProject.file(uploadKey)
                storePassword = signingValue("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = signingValue("RELEASE_KEY_ALIAS")
                keyPassword = signingValue("RELEASE_KEY_PASSWORD") ?: storePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the upload key the files stay unsigned.
            signingConfig = signingConfigs.findByName("release")
        }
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
