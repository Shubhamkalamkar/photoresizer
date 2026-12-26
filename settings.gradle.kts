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

rootProject.name = "PhotoUtility"
include(":app")
include(":core:common")
include(":core:designsystem")
include(":core:data")
include(":core:media")
include(":core:image")
include(":feature:home")
include(":feature:resize")
include(":feature:compress")
include(":feature:convert")
include(":feature:edit")
include(":feature:presets")
include(":feature:history")
include(":feature:settings")
