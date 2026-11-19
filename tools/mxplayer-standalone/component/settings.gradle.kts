@file:Suppress("UnstableApiUsage")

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
        maven {
            url = uri(file("../../../../liquidglass_sketch/dist/maven"))
            content { includeGroup("dev.liquidglass") }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "MxPlayerLiquidTabs"
