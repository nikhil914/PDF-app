pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        // The text recognition models are published only inside this Python package. The address holds its hash.
        ivy("https://files.pythonhosted.org/packages/95/6b/9867b4316ef83931a631470c9a79145a4f1206866085363b012b7bf58c75") {
            patternLayout { artifact("[module]-[revision]-py3-none-any.[ext]") }
            metadataSources { artifact() }
            content { includeModule("pypi", "rapidocr") }
        }
    }
}

rootProject.name = "pdf-app"

include(":androidApp")
include(":composeApp")
include(":core:ai")
include(":core:assist")
include(":core:data")
include(":core:desktop")
include(":core:designsystem")
include(":core:domain")
include(":core:editing")
include(":core:ocr")
include(":core:pdf-engine")
include(":core:speech")
include(":feature:annotator")
include(":feature:assistant")
include(":feature:library")
include(":feature:organizer")
include(":feature:readaloud")
include(":feature:reader")
include(":feature:scan")
include(":feature:security")
include(":iosApp")
include(":webApp")
