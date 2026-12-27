import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { browser() }
    iosArm64()
    iosSimulatorArm64()
    android {
        namespace = "io.github.nikhil914.pdfapp.app"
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
        commonMain.dependencies {
            api(project(":core:assist"))
            api(project(":core:data"))
            api(project(":core:designsystem"))
            api(project(":core:editing"))
            api(project(":core:pdf-engine"))
            api(project(":core:speech"))
            api(project(":feature:assistant"))
            api(project(":feature:security"))
            implementation(project(":feature:annotator"))
            implementation(project(":feature:library"))
            api(project(":feature:organizer"))
            implementation(project(":feature:readaloud"))
            implementation(project(":feature:reader"))
            api(project(":feature:scan"))
            implementation(libs.compose.resources)
            implementation(libs.coroutines.core)
        }
        jvmMain.dependencies {
            implementation(project(":core:desktop"))
            implementation(compose.desktop.currentOs)
            implementation(libs.coroutines.swing)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.compose.ui.test)
            implementation(libs.coroutines.test)
        }
    }
}

tasks.withType<Test>().configureEach {
    testLogging { exceptionFormat = TestExceptionFormat.FULL }
    // AndroidTextsTest reads them.
    inputs.files(rootProject.subprojects.map { it.file("build.gradle.kts") }.filter { it.exists() })
        .withPropertyName("buildFiles").withPathSensitivity(PathSensitivity.RELATIVE)
}

compose.resources {
    packageOfResClass = "io.github.nikhil914.pdfapp.app.resources"
    // The app modules show some of these texts too.
    publicResClass = true
}

compose.desktop {
    application {
        mainClass = "io.github.nikhil914.pdfapp.app.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Dmg, TargetFormat.Deb, TargetFormat.Rpm)
            packageName = "PDF App"
            packageVersion = "1.0.0"
            description = "PDF reader"
            vendor = "nikhil914"
            // Screen readers on Windows need the accessibility bridge.
            // Secure connections to most servers need the elliptic curve module.
            modules("jdk.accessibility", "jdk.crypto.ec", "jdk.unsupported")
            fileAssociation(mimeType = "application/pdf", extension = "pdf", description = "PDF document")
            windows {
                iconFile = file("icons/app.ico")
                menu = true
                menuGroup = "PDF App"
                shortcut = true
                dirChooser = true
                // No administrator needed.
                perUserInstall = true
                upgradeUuid = "6f0f7f0e-9a53-4b0c-8a5e-2d6b8d0f3c41"
            }
            macOS {
                iconFile = file("icons/app.icns")
                bundleID = "io.github.nikhil914.pdfapp"
            }
            linux {
                iconFile = file("icons/app.png")
                packageName = "pdf-app"
                menuGroup = "Office"
            }
        }
    }
}
