plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

// The desktop link: everything the phone and the desktop must agree on byte for byte, and
// nothing either of them does alone. Wire types, the frame codec, the Noise handshake, the
// SAS, and the two state machines — no sockets, no threads, no platform. A socket is a
// port each application supplies, the way VaultFileStore is for storage.
//
// This is the module settings.gradle.kts reserved for the pairing wire contract. It exists
// now because ADR-0001 defined the first wire type that needs it.
kotlin {
    explicitApi()
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
    jvmToolchain(libs.versions.jvmToolchain.get().toInt())

    android {
        namespace = "com.passmanager.link"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()
        withHostTestBuilder {}.configure {}
    }

    jvm()

    iosArm64()
    iosSimulatorArm64()
    iosX64()

    sourceSets {
        commonMain.dependencies {
            // `api`: a Secret is what a handshake yields and what a SecretFrame opens into,
            // so anything driving a link needs to see it.
            api(project(":core:crypto"))
            // Category keys are validated against the domain's own list.
            implementation(project(":core:domain"))
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(project(":core:testing"))
        }
    }
}
