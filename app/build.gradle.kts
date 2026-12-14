import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing. The key details go in keystore.properties, which is not in git.
// With no key, the release build uses the debug key, so it still installs for tests.
val keystoreFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    keystoreFile.takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val hasReleaseKey = keystoreFile.exists()

android {
    namespace = "app.time.clock"
    // Material 3 Expressive (1.5) needs compileSdk 37 and AGP 9.1+.
    compileSdk = 37

    defaultConfig {
        applicationId = "app.time.clock"
        minSdk = 36 // Android 16
        targetSdk = 36
        // CI sets both, as in Dialtone: the name from the release tag, and a code that rises
        // with every build, so each APK installs as an update. A local build uses these.
        versionCode = System.getenv("CLOCK_VERSION_CODE")?.toIntOrNull() ?: 2
        versionName = System.getenv("CLOCK_VERSION_NAME")?.removePrefix("v") ?: "0.1.1"
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // Test builds install beside the release one.
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
        }
        release {
            // R8: shrink, optimize and obfuscate; drop unused resources.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed, so the APK installs: the release key when there is one, else the debug key.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

if (!hasReleaseKey && gradle.startParameter.taskNames.any { it.contains("Release") }) {
    logger.warn("Release build signed with the debug key: add keystore.properties to sign with a release key.")
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
        )
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.datastore.preferences)

    testImplementation(libs.junit)
    testImplementation(libs.json)
}

base.archivesName.set("clock")
