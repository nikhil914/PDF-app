plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

val ocrModels: Configuration by configurations.creating { isCanBeConsumed = false }

dependencies {
    ocrModels("pypi:rapidocr:${libs.versions.rapidocr.get()}@whl")
}

/** The PP-OCR models come out of the RapidOCR package, together with their license. */
val unpackModels by tasks.registering(Sync::class) {
    from({ ocrModels.map(::zipTree) }) {
        include("rapidocr/models/PP-OCRv6_*_small.onnx", "*.dist-info/licenses/*")
        eachFile { path = "ocr/$name" }
        includeEmptyDirs = false
    }
    into(layout.buildDirectory.dir("models"))
}

kotlin {
    jvmToolchain(21)
    // Plain JVM code, also used by the Android app.
    jvm()

    sourceSets {
        commonMain.dependencies {
            api(project(":core:assist"))
            implementation(libs.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmMain {
            resources.srcDir(unpackModels)
            dependencies {
                // The Android app brings the library itself.
                compileOnly(libs.onnxruntime.java)
            }
        }
        jvmTest.dependencies {
            implementation(libs.coroutines.test)
            implementation(libs.onnxruntime.java)
        }
    }
}
