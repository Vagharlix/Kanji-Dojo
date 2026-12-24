pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }

    val kotlinVersion = "2.1.20"
    val agpVersion = "9.5.3"

    plugins {
        kotlin("multiplatform") version kotlinVersion
        kotlin("android") version kotlinVersion
        kotlin("plugin.serialization") version kotlinVersion
        kotlin("plugin.compose") version kotlinVersion
        id("com.android.application") version agpVersion
        id("com.android.library") version agpVersion
        id("org.jetbrains.compose") version "1.8.2"
        id("app.cash.sqldelight") version "2.0.2"
        id("com.mikepenz.aboutlibraries.plugin") version "12.0.0"
        id("org.sonarqube") version "7.6.0.18749"
    }
}

rootProject.name = "kanji-dojo"
include(":app", ":desktopApp", ":core")
