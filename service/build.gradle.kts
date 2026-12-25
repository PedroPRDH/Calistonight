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
    implementation(project(":media"))
    implementation(project(":remote"))
    implementation(project(":protocol:input"))
    // The ENet library that protocol/stream loads.
    implementation(project(":native"))
    implementation(project(":protocol:nvhttp"))
}
