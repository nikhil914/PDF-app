plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    // Android consumes this target too: the code uses no desktop API, and Gradle picks PDFium's
    // Android binaries when it resolves the app.
    jvm()

    sourceSets {
        commonMain.dependencies {
            api(project(":core:domain"))
            implementation(libs.coroutines.core)
        }
        jvmMain.dependencies {
            implementation(libs.kitepdf.pdf)
            implementation(libs.nucleus.pdfium)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
    }
}
