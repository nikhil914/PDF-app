plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    // Plain JVM code, also used by the Android app.
    jvm()

    sourceSets {
        commonMain.dependencies {
            api(project(":core:editing"))
            api(project(":core:pdf-engine"))
            api(libs.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
