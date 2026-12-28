plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baseline.profile)
}

android {
    namespace = "io.github.first_uninteresting_username.galleon.baselineprofile"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        minSdk = 33
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    targetProjectPath = ":app"
}

dependencies {
    implementation(libs.junit)
    implementation(libs.androidx.test.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.benchmark.macro.junit4)
}

androidComponents.onVariants { variant ->
    // The tested app has another ID than the released one.
    variant.instrumentationRunnerArguments.put(
        "targetAppId",
        variant.testedApks.map { variant.artifacts.getBuiltArtifactsLoader().load(it)!!.applicationId },
    )
}
