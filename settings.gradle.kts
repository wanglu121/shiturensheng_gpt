pluginManagement {
    repositories {
        google { content { includeGroupByRegex("com[.]android.*"); includeGroupByRegex("androidx.*") } }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google { content { includeGroupByRegex("com[.]android.*"); includeGroupByRegex("androidx.*"); includeGroupByRegex("com[.]google[.]android.*") } }
        mavenCentral()
    }
}

rootProject.name = "ShituRensheng"
include(":core:domain", ":core:simulation")
if (!providers.gradleProperty("kernelOnly").isPresent) {
    include(":core:persistence-room", ":app")
} else {
    rootProject.buildFileName = "kernel.gradle.kts"
}
