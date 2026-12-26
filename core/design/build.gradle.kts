plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

// Design tokens as plain numbers and strings, without Compose: iOS reads them too, and each app wraps them in its own types.
kotlin {
    explicitApi()
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
    jvmToolchain(libs.versions.jvmToolchain.get().toInt())

    android {
        namespace = "com.passmanager.design"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()
        withHostTestBuilder {}.configure {}
    }

    jvm()

    iosArm64()
    iosSimulatorArm64()
    iosX64()

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

// BrandBundleTest reads the bundle from here; without this line a changed bundle would not rerun it.
tasks.named("jvmTest") {
    inputs.dir("brands").withPathSensitivity(PathSensitivity.RELATIVE)
}
