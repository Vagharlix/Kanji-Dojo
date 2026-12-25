allprojects {
    repositories {
        google()
        mavenCentral()
    }
}

plugins {
    kotlin("multiplatform") apply false
    kotlin("plugin.compose") apply false
    kotlin("plugin.serialization") apply false
    id("com.android.application") apply false
    id("com.android.kotlin.multiplatform.library") apply false
    id("org.jetbrains.compose") apply false
    alias(libs.plugins.build.config) apply false
    id("com.mikepenz.aboutlibraries.plugin") apply false
    id("com.mikepenz.aboutlibraries.plugin.android") apply false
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
