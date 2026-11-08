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
            url = uri(providers.gradleProperty("liquidGlassRepository")
                .getOrElse("../liquidglass_sketch/dist/maven"))
            content { includeGroup("dev.liquidglass") }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "LiquidTab"
include(":app")
include(":xposed-stubs")
