pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Calistonight"

include(
    ":app",
    ":service",
    ":discovery",
    ":media",
    ":remote",
    ":core:crypto",
    ":protocol:pairing",
    ":protocol:nvhttp", ":protocol:stream", ":protocol:input", ":native",
    ":tools:devhost",
)
