plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    for (target in listOf(iosArm64(), iosSimulatorArm64())) {
        target.binaries.framework {
            baseName = "PdfApp"
            isStatic = true
        }
    }

    sourceSets {
        iosMain.dependencies {
            implementation(project(":core:designsystem"))
            implementation(project(":composeApp"))
            implementation(libs.compose.resources)
            implementation(libs.coroutines.core)
        }
    }
}
