pluginManagement {
    repositories {
        // Google's repository is asked only for Google's groups.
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

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "passmanager"

// Dependencies only point downward: vault -> format -> domain -> crypto.
include(":core:crypto")
include(":core:domain")
include(":core:format")
include(":core:vault")

// The desktop link's wire contract, shared by both ends (ADR-0001).
include(":core:link")

// Colours, type scale, spacing and glyphs as plain data, with no Compose (ADR-0002).
include(":core:design")

// For tests only: never a main dependency of any module.
include(":core:testing")

// Its own module: from AGP 9.0 `com.android.application` cannot share one with the multiplatform plugin.
include(":apps:android")

include(":apps:desktop")

// The public copy of this repository has no tools/.
if (file("tools").isDirectory) {
    include(":tools:v1-import")

    include(":tools:perf")

    include(":tools:glyphs")

    include(":tools:brands")
}

// The umbrella that becomes PassManagerKit.xcframework.
include(":ios:framework")
