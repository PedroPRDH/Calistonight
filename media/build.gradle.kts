plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.pedroprdh.calistonight.media"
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
    api(project(":protocol:input"))
    api(project(":protocol:stream"))
}
