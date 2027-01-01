pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") {
            content {
                // Scoped strictly to LiveKit Android SDK's audioswitch transitive dependency
                includeGroup("com.github.davidliu")
            }
        }
    }
}

rootProject.name = "ChatAndroid"

include(
    ":app",
    ":core-design",
    ":core-rust",
    ":feature-auth",
    ":feature-roomlist",
    ":feature-timeline",
    ":feature-calls",
)
