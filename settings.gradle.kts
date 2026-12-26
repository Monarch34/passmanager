pluginManagement {
    repositories {
        // Narrowed by group so an Android artifact can only ever come from Google's
        // repository. Without the filter, `google()` being listed first means a
        // compromised or typosquatted coordinate on any other host is reachable for
        // everything the build resolves.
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
    // A module that declares its own repositories is a module whose dependencies can come
    // from somewhere this file never approved.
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

// ── The shared core ─────────────────────────────────────────────────────────
// Split by what each part is allowed to know, not by size. The dependency arrows only
// ever point downward:
//
//   apps:android ─┬─> core:vault ──┐
//                 ├─> core:format ─┼─> core:crypto   (primitives; knows nothing else)
//                 └─> core:domain ─┘   (the item model; a leaf)
//
// crypto knows nothing about items and format knows nothing about storage, so neither can
// grow a dependency on the other by accident.
include(":core:crypto")
include(":core:domain")
include(":core:format")
include(":core:vault")

// The desktop link's wire contract. Two applications have to agree on it byte for byte, and
// a contract living inside one of them is not a contract — which is why it is its own
// module, and why it arrived only with the first wire type that needed it (ADR-0001).
include(":core:link")

// The visual language, as data: colours, the type scale, radii, spacing, motion durations and
// the per-category tint and glyph. Three applications have to agree on these for one vault to
// look like one product, and a design system living inside one of them is not a contract
// (ADR-0002). Dependency-free and Compose-free on purpose: it holds numbers, not components.
include(":core:design")

// Shared test-only utilities (fuzz mutator, etc.). Never a main dependency of any module.
include(":core:testing")

// ── Applications ────────────────────────────────────────────────────────────
// The Android entry point must be its own module: from AGP 9.0 the Kotlin Multiplatform
// plugin and `com.android.application` cannot coexist in one Gradle project.
include(":apps:android")

// The desktop client. A plain Kotlin/JVM module, not multiplatform: it
// has one target, and everything it shares with the phone already lives under core/. It opens
// the same .pmvault the phone writes, through the same core:vault, and its only connection is
// the phone's (link/).
include(":apps:desktop")

// ── Tools ───────────────────────────────────────────────────────────────────
// Not part of either application and not on any path that reaches one. The public copy of this
// repository has no tools/, so they are included only where they are.
if (file("tools").isDirectory) {
    // Carries a version 1 vault forward exactly once, on a desk; users of version 2 have never
    // heard of version 1 and there is no import screen.
    include(":tools:v1-import")

    // Measures vault unlock time on the JVM and writes JSON Lines (R-PERF-01); never ships.
    include(":tools:perf")

    // Generates core/design's glyph geometry from the Material Icons the 1.x line drew. Runs on a
    // desk, writes one committed file, and is on no application's path.
    include(":tools:glyphs")

    // Generates the logo bundle the applications ship from a brand list and two pinned Simple Icons
    // releases. Runs on a desk, writes one committed file, and is on no application's path.
    include(":tools:brands")
}

// The umbrella that becomes PassManagerKit.xcframework. It holds no code — it exists so
// that which modules Swift can see is one decision in one file, and so the core modules
// never learn that an Apple platform exists.
include(":ios:framework")
