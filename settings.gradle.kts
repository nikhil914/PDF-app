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
include(":core:pdf-engine")
include(":core:speech")
include(":feature:annotator")
include(":feature:assistant")
include(":feature:library")
include(":feature:organizer")
include(":feature:readaloud")
include(":feature:reader")
include(":feature:security")
include(":iosApp")
include(":webApp")
