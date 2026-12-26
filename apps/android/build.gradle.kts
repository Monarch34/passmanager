plugins {
    // AGP 9 has built-in Kotlin support, so there is no `kotlin-android` plugin to apply.
    // This module is deliberately NOT a Kotlin Multiplatform module: from AGP 9.0 the two
    // plugins are mutually exclusive, and an application entry point has no reason to be
    // multiplatform anyway — everything shared lives under core/.
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.passmanager"
    compileSdk = libs.versions.compileSdk.get().toInt()

    // lintDebug runs the full set in CI; the "vital" subset again on assembleRelease cost 1.5 min.
    lint { checkReleaseBuilds = false }

    defaultConfig {
        applicationId = "com.passmanager"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        val appVersion = libs.versions.appVersion.get()
        versionCode = versionCodeFrom(appVersion)
        versionName = appVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // ADR-0008 §5a: unlock duration log is compiled into the bench build only.
        buildConfigField("boolean", "BENCH_LOG", "false")
    }

    buildTypes {
        // One application id per purpose (ADR-0007), held to that table by
        // tools/ci/assert-android-ids.sh. A test build that claimed the live id would install
        // over the released application and inherit its vault. The namespace is not the
        // application id and does not move: R and every import stay `com.passmanager`.
        debug {
            applicationIdSuffix = ".dev"
        }

        // The live application: the id already installed on phones. Unsigned here on
        // purpose; the key never enters the repository (ADR-0007 §3, §4).
        release {
            applicationIdSuffix = ".v2"
            // R8: on a mid-range phone a debug build took 1673 ms to reach its lock screen,
            // against 511 ms for the 1.x release.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // No phone runs the x86 libraries; an emulator gets them in the other builds.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }

        // The release, measurable: same shrinking, same non-debuggable process, installed
        // beside the live application rather than over it.
        create("bench") {
            initWith(getByName("release"))
            applicationIdSuffix = ".bench"
            ndk { abiFilters.clear() }
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            buildConfigField("boolean", "BENCH_LOG", "true")
        }
    }

    buildFeatures {
        compose = true
        // For the version the About screen shows. One number, from the one place it is set.
        buildConfig = true
    }

    compileOptions {
        val java = JavaVersion.toVersion(libs.versions.jvmToolchain.get())
        sourceCompatibility = java
        targetCompatibility = java
    }

    testOptions {
        unitTests {
            // The render tests draw real screens, and a screen needs the merged manifest and
            // the theme it names.
            isIncludeAndroidResources = true
        }
    }

    sourceSets {
        getByName("main") {
            // The logo bundle, one file shared with the desktop. It stays text and the APK's
            // own compression shrinks it: as Kotlin it would be dex, which minSdk 31 stores
            // uncompressed (R-SIZE-01).
            assets.directories.add("../../core/design/brands")
        }
        getByName("test") {
            // Shared UI tests and robots (ADR-0008 §2), compiled into both test and androidTest.
            kotlin.directories.add("src/uiTest/kotlin")
        }
        getByName("androidTest") {
            kotlin.directories.add("src/uiTest/kotlin")
        }
    }
}

dependencies {
    // Only :core:vault is used directly; the rest come through it as `api` dependencies.
    // They are named anyway so that a module this application compiles against is visible
    // here rather than arriving invisibly through somebody else's transitive graph.
    implementation(project(":core:crypto"))
    implementation(project(":core:domain"))
    implementation(project(":core:vault"))
    // The desktop link's phone side: the state machine, the QR grammar and the wire types.
    // The sockets and the camera around them are this application's, under `pairing/`.
    implementation(project(":core:link"))
    // The visual language, shared with the desktop (ADR-0002); iOS mirrors it by hand.
    implementation(project(":core:design"))

    // One bill of materials fixes every Compose artifact, so they cannot drift into a
    // combination nobody has tested together.
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    // Provides ComponentActivity for createComposeRule in debug/unit tests only (ADR-0008 §3).
    debugImplementation(libs.compose.ui.test.manifest)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.core.ktx)
    // Brings androidx.fragment with it, which is why MainActivity is a FragmentActivity:
    // BiometricPrompt needs one and ComponentActivity is not.
    implementation(libs.androidx.biometric)
    // Ahead of what biometric 1.1.0 would otherwise pull in. See the catalog: the old
    // FragmentActivity crashes on any Activity Result launch.
    implementation(libs.androidx.fragment)
    // The attachment viewer renders a PDF page off the main thread and serialises access to
    // the renderer, which is a coroutine API used directly rather than through Compose.
    implementation(libs.kotlinx.coroutines.android)

    // The pairing scanner: a camera preview and an offline QR decoder. See the catalog for
    // why these four CameraX artifacts and not the usual five.
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.compose)
    implementation(libs.zxing.core)

    // Host tests: the pairing client against a real `DesktopLink` over loopback sockets, and
    // the pure pieces (on-link matching, QR decoding). They run on the build machine's JVM,
    // which is the point — nothing here needs a device to be proven.
    // `test-junit`, not plain `test`: AGP's built-in Kotlin does not pick the JUnit 4 flavour
    // of kotlin-test for a unit-test task the way the multiplatform plugin does, and without
    // it `kotlin.test.Test` does not exist. It brings JUnit 4.13.2 with it.
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.serialization.json)
    // Draws the pairing screens on the build machine. See the catalog.
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)

    // Instrumented UI tests on the emulator (ADR-0008 §2, §3).
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(kotlin("test-junit"))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.uiautomator)
}

// What each variant installs as, written out so tools/ci/assert-android-ids.sh can hold it to
// ADR-0007's table (R-BUILD-01) without building an APK.
abstract class ApplicationIds : DefaultTask() {
    @get:Input
    abstract val ids: MapProperty<String, String>

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun write() {
        val lines = ids.get().toSortedMap().map { (variant, id) -> "$variant $id" }
        output.get().asFile.writeText(lines.joinToString("\n", postfix = "\n"))
    }
}

val applicationIds = tasks.register<ApplicationIds>("applicationIds") {
    output = layout.buildDirectory.file("applicationIds.txt")
}

androidComponents {
    onVariants { variant ->
        applicationIds.configure { ids.put(variant.name, variant.applicationId) }
    }
}

// R-BUILD-04: without ANDROID_SERIAL Gradle installs, uninstalls and tests on every device,
// a phone on USB with a real vault included. Checked by assert-android-ids.sh.
abstract class RequireEmulatorSerial : DefaultTask() {
    @get:Input
    abstract val serial: Property<String>

    @TaskAction
    fun check() {
        if (serial.get() != EmulatorSerial) {
            throw GradleException(
                "refusing ANDROID_SERIAL='${serial.get()}': device tasks run only with " +
                    "ANDROID_SERIAL=$EmulatorSerial (use tools/dev/device-test.sh)",
            )
        }
    }

    private companion object {
        const val EmulatorSerial = "emulator-5554"
    }
}

val requireEmulatorSerial = tasks.register<RequireEmulatorSerial>("requireEmulatorSerial") {
    serial = providers.environmentVariable("ANDROID_SERIAL").orElse("")
}

tasks.configureEach {
    if (name.startsWith("install") || name.startsWith("uninstall") || name.startsWith("connected")) {
        dependsOn(requireEmulatorSerial)
    }
}

// ADR-0007 §5 (R-VERSION-01, R-VERSION-02): MAJOR*10000 + MINOR*100 + PATCH, MINOR and PATCH <= 99.
private fun versionCodeFrom(version: String): Int {
    val parts = version.split(".")
    require(parts.size == 3 && parts.all { it.isNotEmpty() && it.all(Char::isDigit) }) {
        "appVersion '$version' must be MAJOR.MINOR.PATCH (digits only)"
    }
    val (major, minor, patch) = parts.map {
        requireNotNull(it.toIntOrNull()) { "appVersion '$version' has a component out of range" }
    }
    require(minor <= 99 && patch <= 99) {
        "appVersion '$version' must have MINOR and PATCH <= 99"
    }
    return major * 10_000 + minor * 100 + patch
}

// ADR-0016, R-SUPPLY-03: `sbom` lists every library the release APK carries.
extra["sbomClasspath"] = "releaseRuntimeClasspath"
extra["sbomVersion"] = libs.versions.appVersion.get()
apply(from = rootProject.file("gradle/sbom.gradle.kts"))
