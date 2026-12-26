plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
    // Plain JVM code, also used by the Android app.
    jvm()

    sourceSets {
        commonMain.dependencies {
            api(project(":core:domain"))
            api(project(":core:pdf-engine"))
            implementation(libs.coroutines.core)
            implementation(libs.serialization.json)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
    }
}
