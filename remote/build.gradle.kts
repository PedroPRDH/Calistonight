plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.pedroprdh.calistonight.remote"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        aidl = true
    }
}

dependencies {
    api(project(":protocol:input"))
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
}
