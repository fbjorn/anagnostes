import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Version: release builds get it from the git tag (-PappVersion=0.2.0, see .github/workflows/release.yml);
// builds without it (Android Studio) are "0.0.0-dev".
val appVersion = providers.gradleProperty("appVersion").orNull ?: "0.0.0-dev"

/**
 * major.minor.patch[-label.n] -> major * 10_000_000 + minor * 10_000 + patch * 100 + n (99 for a
 * final release), so 0.2.0-beta.1 (20001) installs before 0.2.0 (20099) and 0.2.1 (20199) after.
 */
fun versionCodeOf(version: String): Int {
    val match = Regex("""(\d+)\.(\d+)\.(\d+)(?:-[0-9A-Za-z]+\.(\d+))?""").matchEntire(version)
        ?: throw GradleException("appVersion '$version' is not major.minor.patch[-label.n]")
    val (major, minor, patch, pre) = match.destructured
    require(minor.toInt() < 1000 && patch.toInt() < 100) { "appVersion '$version' is out of range for versionCode" }
    val n = pre.ifEmpty { "99" }.toInt()
    require(n in 1..98 || pre.isEmpty()) { "Pre-release number in '$version' must be 1..98" }
    return major.toInt() * 10_000_000 + minor.toInt() * 10_000 + patch.toInt() * 100 + n
}

android {
    namespace = "cc.fbjorn.anagnostes"

    // Lets the user pick the app's language in the system settings (Android 13+).
    androidResources {
        generateLocaleConfig = true
    }
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "cc.fbjorn.anagnostes"
        minSdk = 29
        targetSdk = 37
        versionCode = if (appVersion.endsWith("-dev")) 1 else versionCodeOf(appVersion)
        versionName = appVersion
        // Part of the screen-page cache key: a new Readium may lay text out differently.
        buildConfigField("String", "READIUM_VERSION", "\"${libs.versions.readium.get()}\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release signing, from the first of:
    // - ANDROID_KEYSTORE_FILE, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, ANDROID_KEY_PASSWORD
    //   environment variables (CI, see .github/workflows/release.yml);
    // - keystore.properties with storeFile/storePassword/keyAlias/keyPassword (local, not committed).
    // Without either, release builds are signed with the debug key so they can still be installed for
    // testing, unless -PrequireReleaseSigning is given (CI releases must never ship with the debug key).
    // Switching keys on a device needs an uninstall first.
    val keystoreProps = rootProject.file("keystore.properties").takeIf { it.exists() }
        ?.let { file -> Properties().apply { file.inputStream().use(::load) } }
    fun env(name: String) = providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }
    val signing: Map<String, String>? = env("ANDROID_KEYSTORE_FILE")?.let { file ->
        mapOf(
            "storeFile" to file,
            "storePassword" to (env("ANDROID_KEYSTORE_PASSWORD") ?: throw GradleException("ANDROID_KEYSTORE_PASSWORD is not set")),
            "keyAlias" to (env("ANDROID_KEY_ALIAS") ?: throw GradleException("ANDROID_KEY_ALIAS is not set")),
            "keyPassword" to (env("ANDROID_KEY_PASSWORD") ?: throw GradleException("ANDROID_KEY_PASSWORD is not set")),
        )
    } ?: keystoreProps?.let { p -> listOf("storeFile", "storePassword", "keyAlias", "keyPassword").associateWith { p.getProperty(it) } }
    if (signing == null && providers.gradleProperty("requireReleaseSigning").isPresent) {
        throw GradleException("Release signing is required but no keystore is configured")
    }
    signingConfigs {
        if (signing != null) {
            create("release") {
                storeFile = rootProject.file(signing.getValue("storeFile"))
                storePassword = signing.getValue("storePassword")
                keyAlias = signing.getValue("keyAlias")
                keyPassword = signing.getValue("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        // Required by Readium.
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(project(":opds"))
    implementation(project(":formats"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.fragment.ktx)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material3.adaptive.layout)
    implementation(libs.androidx.compose.material3.adaptive.navigation)
    implementation(libs.androidx.compose.material3.navigation.suite)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)

    implementation(libs.okhttp)
    implementation(libs.okhttp.digest)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // EPUB reader
    implementation(libs.readium.shared)
    implementation(libs.readium.streamer)
    implementation(libs.readium.navigator)
    // Reads link targets to show notes in a sheet (also used by Readium).
    implementation(libs.jsoup)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    // A real XmlPullParser in place of android.jar's stub.
    testImplementation(libs.kxml2)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
