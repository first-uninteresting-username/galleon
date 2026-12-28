pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "galleon"

include(":app", ":media", ":editor")

if (providers.gradleProperty("baselineProfile").isPresent) include(":baselineprofile")
