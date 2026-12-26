plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

// The visual language, as data. Colours, the type scale, radii, spacing, motion durations and
// the per-category tint and glyph: every value that three applications must agree on so that
// one vault looks like one product on a phone, on a desktop and on an iPhone.
//
// Deliberately dependency-free, and deliberately not a Compose module. It holds numbers, not
// components: `Long` ARGB, `Int` sizes in density-independent pixels, `String` path data. Each
// UI layer wraps them in its own types — `Color(...)`, `dp`, `ImageVector` — and keeps its own
// components. A design system that shipped composables would force the desktop to take
// Android's Material version, and iOS could not read it at all.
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
