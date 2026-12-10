pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
check(gradle.gradleVersion == "8.9") { "Use the Gradle 8.9 wrapper" }
rootProject.name = "Shyly"
include(":app")
