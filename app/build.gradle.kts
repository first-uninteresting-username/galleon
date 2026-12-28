import androidx.baselineprofile.gradle.consumer.BaselineProfileConsumerExtension
import com.android.build.api.artifact.SingleArtifact
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.compose.hot.reload) apply false
    alias(libs.plugins.baseline.profile) apply false
}

// Experimental, so only dev.sh turns it on. Normal and release builds never include it.
if (providers.gradleProperty("hotReload").isPresent) {
    apply(plugin = libs.plugins.compose.multiplatform.get().pluginId)
    apply(plugin = libs.plugins.compose.hot.reload.get().pluginId)
}

// Adds two build types, so it is only on while a profile is made. See CONTRIBUTING.md.
if (providers.gradleProperty("baselineProfile").isPresent) {
    apply(plugin = libs.plugins.baseline.profile.get().pluginId)
    dependencies { "baselineProfile"(project(":baselineprofile")) }
    configure<BaselineProfileConsumerExtension> {
        // Where release builds look for it, with or without the plugin.
        mergeIntoMain = true
        baselineProfileOutputDir = "baselineProfiles"
    }
}

android {
    namespace = "io.github.first_uninteresting_username.galleon"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.first_uninteresting_username.galleon"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["appName"] = "Galleon"
        resValue("color", "ic_launcher_background", "#12395B")
    }

    buildFeatures {
        resValues = true
    }

    androidResources {
        // Lists the translated languages in Android's settings for this app.
        generateLocaleConfig = true
    }

    signingConfigs {
        // Set by the release workflow. Without it, release builds are not signed.
        providers.environmentVariable("GALLEON_KEYSTORE").orNull?.let { keystore ->
            create("release") {
                val password = providers.environmentVariable("GALLEON_KEYSTORE_PASSWORD").get()
                storeFile = file(keystore)
                storePassword = password
                keyAlias = "galleon"
                keyPassword = password
            }
        }
    }

    buildTypes {
        debug {
            // The fake languages en-XA and ar-XB, for finding text that is fixed or doesn't fit.
            isPseudoLocalesEnabled = true
        }
        // A separate app, so that live reload's network access never reaches the real one.
        configureEach {
            if (name != "release") {
                applicationIdSuffix = ".dev"
                manifestPlaceholders["appName"] = "Galleon Dev"
                resValue("color", "ic_launcher_background", "#1B6B3A")
            }
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    // By default, a list of dependencies that only Google can read is added to the app.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        warningsAsErrors = true
        // New releases must not break the build.
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

dependencies {
    implementation(project(":media"))
    implementation(project(":editor"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.navigation.suite)
    implementation(libs.compose.material3.adaptive)
    implementation(libs.activity.compose)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.coil.compose)
    implementation(libs.telephoto.coil)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui.compose.material3)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}

/** Fails when the app, or any library merged into it, asks for network access. */
abstract class CheckNoInternetPermission : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @TaskAction
    fun check() {
        val manifest = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(mergedManifest.get().asFile)
        val permissions = listOf("uses-permission", "uses-permission-sdk-23").flatMap { tag ->
            val nodes = manifest.getElementsByTagName(tag)
            (0 until nodes.length).map {
                nodes.item(it).attributes.getNamedItem("android:name").nodeValue
            }
        }
        if ("android.permission.INTERNET" in permissions) {
            throw GradleException("The merged manifest requests INTERNET. Galleon must stay offline.")
        }
    }
}

androidComponents.onVariants { variant ->
    val name = variant.name.replaceFirstChar(Char::uppercase)
    val checkTask = tasks.register<CheckNoInternetPermission>("check${name}NoInternetPermission") {
        group = "verification"
        description = "Checks that the ${variant.name} manifest does not request INTERNET."
        mergedManifest = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
    }
    tasks.named("check") { dependsOn(checkTask) }
}
