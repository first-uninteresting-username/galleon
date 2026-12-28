plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.first_uninteresting_username.galleon.editor"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        minSdk = 33
    }

    lint {
        warningsAsErrors = true
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}
