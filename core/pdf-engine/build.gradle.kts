import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    // Android consumes this target too: the code uses no desktop API, and Gradle picks PDFium's
    // Android binaries when it resolves the app.
    jvm()
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        compilerOptions { freeCompilerArgs.add("-Xwasm-enable-array-range-checks") }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(project(":core:domain"))
            implementation(libs.coroutines.core)
            implementation(libs.kitepdf.pdf)
        }
        jvmMain.dependencies {
            implementation(libs.nucleus.pdfium)
        }
        wasmJsMain.dependencies {
            implementation(libs.kotlinx.browser)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
    }
}
