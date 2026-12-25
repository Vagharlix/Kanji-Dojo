plugins {
    id("com.android.application")
    kotlin("plugin.compose")
    id("com.mikepenz.aboutlibraries.plugin.android")
}

kotlin {
    jvmToolchain(17)
}

android {

    namespace = "ua.syt0r.kanji"

    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        // Ne change plus après la 3.0.0 : Android y verrait une autre app, sans la progression
        applicationId = "app.kanjidojo.fsrs"
        minSdk = 26
        targetSdk = 36
        versionCode = AppVersion.versionCode
        versionName = AppVersion.versionName
    }

    buildTypes {
        getByName("debug") {
            versionNameSuffix = "-debug"
            applicationIdSuffix = ".dev"
        }

        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Clé jetable de cette machine, pour pouvoir installer un build local.
            // GitHub Actions signe ensuite l'APK avec la vraie clé, que Gradle ne voit jamais.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
    }

    dependenciesInfo {
        // Un bloc chiffré que seul Google Play sait lire
        includeInApk = false
    }

}

dependencies {
    implementation(project(":core"))
}

aboutLibraries {
    collect.configPath = file("../core/credits")
    export.excludeFields = setOf("generated")
}
