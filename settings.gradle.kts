pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }

    val kotlinVersion = "2.5.0"
    val agpVersion = "8.5.2"

    plugins {
        kotlin("multiplatform") version kotlinVersion
        kotlin("android") version kotlinVersion
        kotlin("plugin.serialization") version kotlinVersion
        kotlin("plugin.compose") version kotlinVersion
        id("com.android.application") version agpVersion
        id("com.android.library") version agpVersion
        id("org.jetbrains.compose") version "1.13.0"
        id("app.cash.sqldelight") version "2.4.1"
        id("com.mikepenz.aboutlibraries.plugin") version "12.0.0"
        id("org.sonarqube") version "7.6.0.18749"
    }
}

rootProject.name = "kanji-dojo"
include(":app", ":desktopApp", ":core")
