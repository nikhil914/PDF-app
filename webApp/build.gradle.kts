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
        // Damaged files must raise an exception that can be caught, not stop the page.
        compilerOptions { freeCompilerArgs.add("-Xwasm-enable-array-range-checks") }
    }

    sourceSets {
        // Fetched only once a document needs them.
        wasmJsMain { resources.srcDir("../core/pdf-engine/src/jvmMain/resources") }
        wasmJsMain.dependencies {
            implementation(project(":composeApp"))
            implementation(project(":core:designsystem"))
            implementation(libs.compose.resources)
            implementation(libs.coroutines.core)
            implementation(libs.kotlinx.browser)
        }
    }
}
