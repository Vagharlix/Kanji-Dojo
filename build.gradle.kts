allprojects {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

plugins {
    kotlin("multiplatform") apply false
    kotlin("plugin.compose") apply false
    kotlin("plugin.serialization") apply false
    kotlin("android") apply false
    id("com.android.application") apply false
    id("com.android.library") apply false
    id("org.jetbrains.compose") apply false
    id("org.jetbrains.compose.hot-reload") apply false
    alias(libs.plugins.build.config) apply false
    id("com.mikepenz.aboutlibraries.plugin") apply false
    id("org.sonarqube")
}

sonar {
    properties {
        property("sonar.organization", "vagharlix")
        property("sonar.projectKey", "Vagharlix_Kanji-Dojo")
        // La couverture n'est pas mesurée : sans cette ligne, elle compte pour 0 %
        property("sonar.coverage.exclusions", "**/*")
    }
}

project(":app") {
    // Par défaut SonarQube lirait la variante Google Play, qui n'est jamais distribuée
    configure<org.sonarqube.gradle.SonarExtension> { setAndroidVariant("fdroidOptimized") }
}
