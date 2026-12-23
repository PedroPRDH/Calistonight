plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.pedroprdh.calistonight.service"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":discovery"))
    implementation(project(":protocol:nvhttp"))
}
