import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { browser() }
    iosArm64()
    iosSimulatorArm64()
    android {
        namespace = "io.github.nikhil914.pdfapp.scan"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget = JvmTarget.JVM_21 }
        androidResources { enable = true }
    }

    sourceSets {
        // Compose draws with Skia everywhere but on Android.
        for (target in listOf(jvmMain, wasmJsMain, iosMain)) target { kotlin.srcDir("src/skikoMain/kotlin") }
        commonMain.dependencies {
            api(project(":core:editing"))
            api(project(":core:pdf-engine"))
            implementation(project(":core:designsystem"))
            implementation(project(":feature:reader"))
            implementation(libs.compose.resources)
            implementation(libs.coroutines.core)
            implementation(libs.serialization.json)
        }
        jvmTest.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(kotlin("test"))
            implementation(libs.compose.ui.test)
            implementation(libs.coroutines.test)
        }
    }
}

tasks.withType<Test>().configureEach {
    testLogging { exceptionFormat = TestExceptionFormat.FULL }
}

compose.resources {
    packageOfResClass = "io.github.nikhil914.pdfapp.scan.resources"
}
