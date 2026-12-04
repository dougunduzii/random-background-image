pluginManagement {
    repositories {
        // Uncomment for faster downloads in mainland China:
        // maven("https://maven.aliyun.com/repository/gradle-plugin")
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    // Auto-provision JDK toolchains (e.g. JDK 21) when not installed locally
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.9.0"
}

rootProject.name = "random-background-image"
