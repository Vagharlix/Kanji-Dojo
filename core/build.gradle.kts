@file:OptIn(ExperimentalBuildToolsApi::class, ExperimentalKotlinGradlePluginApi::class)

import org.jetbrains.kotlin.buildtools.api.ExperimentalBuildToolsApi
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.compose")
    alias(libs.plugins.build.config)
    id("app.cash.sqldelight")
}

kotlin {

    jvm()
    android {
        namespace = "ua.syt0r.kanji.core"
        compileSdk {
            version = release(37) { minorApiLevel = 1 }
        }
        minSdk = 26

        // Sans cela, l'APK ne contient ni les textes ni le dictionnaire
        androidResources.enable = true
    }

    // javaMain : le code Java commun à Android et au desktop
    applyDefaultHierarchyTemplate {
        common {
            group("java") {
                withJvm()
                // withAndroidTarget() ne voit pas la cible créée par le plugin d'Android
                withCompilations { it.platformType == KotlinPlatformType.androidJvm }
            }
        }
    }

    jvmToolchain(17)

    sourceSets {
        commonMain {
            dependencies {
                api(libs.compose.ui)
                api(libs.compose.foundation)
                api(libs.compose.material)
                api(libs.compose.material3)
                api(libs.material3.window.size.clazz)
                api(libs.compose.runtime)
                api(libs.compose.material.icons.extended)
                api(libs.compose.components.resources)

                api(libs.koin.core)
                api(libs.koin.compose)
                api(libs.koin.compose.viewmodel)

                api(libs.kotlinx.datetime)
                api(libs.kotlinx.serialization.json)

                implementation(libs.datastore.preferences.core)
                implementation(libs.wanakana.core)
                implementation(libs.okio)

                // Flux de fichiers et adresses des liens ; l'app ne se connecte à aucun serveur
                api(libs.ktor.io)
                implementation(libs.ktor.http)

                api(libs.aboutlibraries.core)

                api(libs.compose.reorderable)
            }
        }
        commonTest {
            dependencies {
                implementation(kotlin("test"))
            }
        }
        androidMain {
            dependencies {
                implementation(libs.sqldelight.android.driver)

                api(libs.lifecycle.viewmodel.ktx)

                implementation(libs.work.runtime.ktx)

                api(libs.koin.android)

                implementation(libs.navigation.compose)
                api(libs.activity.compose)
                api(libs.datastore.preferences)
                api(libs.compose.ui.tooling.preview)

                api(libs.core.ktx)
                api(libs.appcompat)
                implementation(libs.media3.exoplayer)
            }
        }
        jvmMain {
            dependencies {
                implementation(libs.sqldelight.jvm.sqlite.driver)
            }
        }
    }
}

dependencies {
    // Affiche les aperçus dans Android Studio ; l'APK publié n'en a pas besoin
    androidRuntimeClasspath(libs.compose.ui.tooling)
}

compose.resources {
    generateResClass = always
    packageOfResClass = "ua.syt0r.kanji"
    publicResClass = true
}

registerPrepareAppAssetTasks()

sqldelight {
    linkSqlite = true
    databases {
        create("AppDataDatabase") {
            packageName.set("ua.syt0r.kanji.core.app_data.db")
            srcDirs("src/commonMain/sqldelight_app_data")
        }
        create("UserDataDatabase") {
            packageName.set("ua.syt0r.kanji.core.user_data.db")
            srcDirs("src/commonMain/sqldelight_user_data")
        }
    }
}

buildConfig {

    packageName = "ua.syt0r.kanji"

    buildConfigField("versionCode", AppVersion.versionCode.toLong())
    buildConfigField("versionName", AppVersion.versionName)
    buildConfigField("appDataAssetName", AppAssets.AppDataAssetFileName)
    buildConfigField("appDataDatabaseVersion", AppAssets.AppDataDatabaseVersion)

    val kanaVoiceFieldName = "kanaVoiceAssetName"

    sourceSets.getByName("androidMain") {
        buildConfigField(
            name = kanaVoiceFieldName,
            value = AppAssets.kanaVoiceOpus.fileName
        )
    }

    sourceSets.getByName("jvmMain") {
        buildConfigField(
            name = kanaVoiceFieldName,
            value = AppAssets.kanaVoiceWav.fileName
        )
    }

}

tasks.withType<Test> {
    useJUnitPlatform()
}
