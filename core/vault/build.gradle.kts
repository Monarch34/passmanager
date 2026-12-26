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
        namespace = "com.passmanager.vault"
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
            api(project(":core:crypto"))
            api(project(":core:format"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(project(":core:testing"))
            implementation(libs.kotlinx.serialization.json)
        }
    }
}

// Writes fixtures/vault/ once, by hand; it refuses to overwrite. FixtureTest reads them.
tasks.register<JavaExec>("writeVaultFixtures") {
    val test = kotlin.jvm().compilations.getByName("test")
    classpath(test.output.allOutputs, test.runtimeDependencyFiles)
    mainClass = "com.passmanager.vault.FixtureWriterKt"
    args(rootProject.layout.projectDirectory.dir("fixtures/vault").asFile.absolutePath)
}
