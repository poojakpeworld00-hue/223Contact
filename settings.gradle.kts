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
        maven {
            url = uri("https://maven.kpeworld.com/releases")
            credentials {
                username = providers.gradleProperty("repo.user").orNull
                password = providers.gradleProperty("repo.password").orNull
            }
            content {
                includeGroup("io.lighthouse")
            }
        }
    }
}
rootProject.name = "223_Contacts"
include(":app")
