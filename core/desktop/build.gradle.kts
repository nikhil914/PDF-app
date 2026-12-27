plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

/** The library for the computer that builds, like the rest of the desktop app. */
val onnxRuntime: String = run {
    val arm = System.getProperty("os.arch") == "aarch64"
    val name = System.getProperty("os.name")
    val system = if (name.startsWith("Windows")) "windows" else if (name.startsWith("Mac")) "osx" else "linux"
    // Newer versions no longer support Intel Macs.
    val version = if (system == "osx" && !arm) libs.versions.onnxruntime.macIntel else libs.versions.onnxruntime.asProvider()
    "com.jyuzawa:onnxruntime-cpu:${version.get()}:$system-${if (arm) "aarch_64" else "x86_64"}@jar"
}

kotlin {
    jvmToolchain(21)
    jvm()

    sourceSets {
        jvmMain.dependencies {
            api(project(":core:ai"))
            api(project(":core:pdf-engine"))
            api(project(":core:ocr"))
            implementation(libs.coroutines.core)
            implementation(libs.jna.platform)
            runtimeOnly(onnxRuntime)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
    }
}

tasks.register("printClasspath") {
    val test = tasks.named<Test>("jvmTest")
    dependsOn("jvmTestClasses")
    doLast { println("CLASSPATH " + test.get().classpath.asPath) }
}
