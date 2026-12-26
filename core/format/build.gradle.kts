plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    explicitApi()
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
    jvmToolchain(libs.versions.jvmToolchain.get().toInt())

    android {
        namespace = "com.passmanager.format"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()

        // Without this, commonTest compiles for Android but never runs.
        withHostTestBuilder {}.configure {}
    }

    jvm()

    // iosX64 too: `generic/platform=iOS Simulator` builds both simulator architectures.
    iosArm64()
    iosSimulatorArm64()
    iosX64()

    sourceSets {
        commonMain.dependencies {
            api(project(":core:domain"))
            implementation(project(":core:crypto"))
            // Not `api`: the JSON types stay out of the Swift framework's surface.
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(project(":core:testing"))
        }
    }
}
