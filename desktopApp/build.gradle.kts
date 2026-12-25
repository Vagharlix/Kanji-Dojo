plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
    id("com.mikepenz.aboutlibraries.plugin")
}

kotlin {

    jvm()

    jvmToolchain(17)

    sourceSets {

        jvmMain {
            dependencies {
                implementation(libs.compose.components.resources)
                implementation(project(":core"))
            }
        }

    }

}

val mainClassKt = "ua.syt0r.kanji.desktopApp.MainKt"

compose.desktop {
    application {
        mainClass = mainClassKt
    }
}

compose.resources {
    generateResClass = always
    packageOfResClass = "ua.syt0r.kanji.desktopApp"
}

aboutLibraries {
    collect.configPath = file("../core/credits")
    export.excludeFields = setOf("generated")
}
