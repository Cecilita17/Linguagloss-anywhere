pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
    }
    // Versiones de plugins centralizadas. Se resuelven de forma perezosa: con
    // CORE_ONLY=1 el plugin de Android nunca se descarga (útil sin Android SDK).
    plugins {
        id("org.jetbrains.kotlin.jvm") version "2.1.20"
        id("org.jetbrains.kotlin.android") version "2.1.20"
        id("org.jetbrains.kotlin.plugin.compose") version "2.1.20"
        id("com.android.application") version "8.9.2"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
    }
}

rootProject.name = "LinguaGlossAnywhere"

include(":core")
// CORE_ONLY=1 compila y prueba solo la lógica pura (sin Android SDK).
if (System.getenv("CORE_ONLY") != "1") {
    include(":app")
}
