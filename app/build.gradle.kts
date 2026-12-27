plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("com.android.compose.screenshot") version "0.0.1-alpha16"
}

// Set by the build workflow. Local builds use the debug key and a fixed version.
val signingKeystore: String? = System.getenv("SIGNING_KEYSTORE")
val buildNumber: Int? = System.getenv("BUILD_NUMBER")?.toIntOrNull()

android {
    experimentalProperties["android.experimental.enableScreenshotTest"] = true
    namespace = "io.github.pedroprdh.calistonight.app"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "io.github.pedroprdh.calistonight"
        minSdk = 29
        targetSdk = 37
        versionCode = buildNumber?.let { 100 + it } ?: 2
        versionName = "0.2.${buildNumber?.let { 100 + it } ?: 0}"
    }
    // Updates only install over a build signed with the same key.
    signingConfigs {
        if (signingKeystore != null) {
            create("release") {
                storeFile = file(signingKeystore)
                storePassword = System.getenv("SIGNING_PASSWORD")
                keyAlias = "calistonight"
                keyPassword = System.getenv("SIGNING_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (signingKeystore != null) "release" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    packaging {
        // Bouncy Castle ships these files in several jars. Keep one copy of its license.
        resources.pickFirsts += setOf("META-INF/LICENSE.md", "META-INF/NOTICE.md")
        resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
    }
}

dependencies {
    implementation(project(":service"))
    implementation(project(":remote"))
    implementation(project(":protocol:input"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
<<<<<<< HEAD
    screenshotTestImplementation(platform(libs.compose.bom))
    screenshotTestImplementation("androidx.compose.ui:ui-tooling")
    screenshotTestImplementation("com.android.tools.screenshot:screenshot-validation-api:0.0.1-alpha16")
=======
    testImplementation(libs.junit)
>>>>>>> novedades-en-la-app
}
