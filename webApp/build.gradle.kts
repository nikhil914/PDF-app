import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName = "pdf-app"
        browser { commonWebpackConfig { outputFileName = "pdf-app.js" } }
        binaries.executable()
    }

    sourceSets {
        wasmJsMain.dependencies {
            implementation(project(":core:designsystem"))
            implementation(project(":core:pdf-engine"))
            implementation(project(":feature:viewer"))
            implementation(libs.coroutines.core)
            implementation(libs.kotlinx.browser)
        }
    }
}
