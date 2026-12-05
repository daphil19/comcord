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
    plugins {
        id(
            "org.gradle.toolchains.foojay-resolver-convention",
        ) version
            providers.gradleProperty("foojayResolverVersion").get()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention")
}

rootProject.name = "Comcord"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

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
        maven("https://gitlab.com/api/v4/projects/68438621/packages/maven") {
            content {
                includeGroup("de.connect2x.conventions")
            }
        }
        // trixnity-messenger prod
        maven("https://gitlab.com/api/v4/projects/47538655/packages/maven")
        // trixnity-messenger dev builds
        maven("https://gitlab.com/api/v4/projects/26519650/packages/maven")
    }
    versionCatalogs {
        create("messengerLibs") {
            // Match Messenger 4.12.1's c2x-settings-plugin version. Update this
            // timestamp from the selected Messenger tag's settings.gradle.kts,
            // never independently to the latest catalog release.
            from("de.connect2x.conventions:c2x-shared-catalog:20261127.140753")
        }
    }
}

include(":composeApp", ":androidApp")
