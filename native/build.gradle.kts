plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.pedroprdh.calistonight.nativelib"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }
}
