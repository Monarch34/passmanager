plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

kotlin {
    explicitApi()
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
    jvmToolchain(libs.versions.jvmToolchain.get().toInt())

    android {
        namespace = "com.passmanager.crypto"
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
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
