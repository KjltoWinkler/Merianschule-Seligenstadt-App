rootProject.name = "MerianschuleSeligenstadtApp"

pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
}

if (file("androidApp").exists()) {
    include(":androidApp")
}
if (file("wearApp").exists()) {
    include(":wearApp")
}
if (file("desktopApp").exists()) {
    include(":desktopApp")
}
if (file("webApp").exists()) {
    include(":webApp")
}
include(":shared")
if (file("server").exists()) {
    include(":server")
}