pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "bookkeeper-android"

include(":app")
include(":core:network")
include(":core:database")
include(":core:storage")
include(":core:sync")
include(":core:ui")
include(":feature:auth")
include(":feature:library")
include(":feature:book")
include(":feature:reader")
include(":feature:ingest")
