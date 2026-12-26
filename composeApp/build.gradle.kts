import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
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
    android {
        namespace = "io.github.nikhil914.pdfapp.app"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget = JvmTarget.JVM_21 }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:data"))
            api(project(":core:editing"))
            api(project(":core:pdf-engine"))
            api(project(":feature:security"))
            implementation(project(":core:designsystem"))
            implementation(project(":feature:annotator"))
            implementation(project(":feature:library"))
            api(project(":feature:organizer"))
            implementation(project(":feature:reader"))
            implementation(libs.coroutines.core)
        }
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.coroutines.swing)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
    }
}

tasks.withType<Test>().configureEach {
    testLogging { exceptionFormat = TestExceptionFormat.FULL }
}

compose.desktop {
    application {
        mainClass = "io.github.nikhil914.pdfapp.app.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Dmg, TargetFormat.Deb)
            packageName = "PDF App"
            packageVersion = "1.0.0"
            modules("jdk.unsupported")
            fileAssociation(mimeType = "application/pdf", extension = "pdf", description = "PDF document")
            windows {
                menu = true
                shortcut = true
                upgradeUuid = "6f0f7f0e-9a53-4b0c-8a5e-2d6b8d0f3c41"
            }
            linux { packageName = "pdf-app" }
        }
    }
}
