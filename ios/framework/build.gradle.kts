import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// What Swift sees and how the framework is linked is decided here, so the core modules never learn
// of an Apple platform. Linking needs Xcode, so the framework is built only on a Mac.
kotlin {
    jvmToolchain(libs.versions.jvmToolchain.get().toInt())

    val frameworkName = "PassManagerKit"
    val xcf = XCFramework(frameworkName)

    // Both simulator targets go into one universal slice, so the framework links on any Mac.
    listOf(iosArm64(), iosSimulatorArm64(), iosX64()).forEach { target ->
        target.binaries.framework {
            baseName = frameworkName

            // A dynamic Kotlin framework embeds its static dependencies, and one the app also links would
            // then be there twice. Only one Kotlin framework in an app may be static.
            isStatic = true

            // Named one by one, never `transitiveExport`, which would publish every dependency.
            // An exported module must be an `api` dependency below. `core:crypto` is here because
            // Swift has to build the `Secret` that opening a vault takes.
            export(project(":core:crypto"))
            export(project(":core:domain"))
            export(project(":core:format"))
            export(project(":core:vault"))

            xcf.add(this)
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:crypto"))
            api(project(":core:domain"))
            api(project(":core:format"))
            api(project(":core:vault"))
        }
    }
}
