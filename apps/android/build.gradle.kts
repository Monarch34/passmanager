plugins {
    // AGP 9 has Kotlin built in, so there is no `kotlin-android` plugin to apply.
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.passmanager"
    compileSdk = libs.versions.compileSdk.get().toInt()

    // CI runs the full lintDebug.
    lint { checkReleaseBuilds = false }

    defaultConfig {
        applicationId = "com.passmanager"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        val appVersion = libs.versions.appVersion.get()
        versionCode = versionCodeFrom(appVersion)
        versionName = appVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The unlock duration log, in the bench build only (ADR-0008 §5a).
        buildConfigField("boolean", "BENCH_LOG", "false")
    }

    buildTypes {
        // One application id per purpose (ADR-0007): a test build with the live id would install over
        // the released application and take its vault.
        debug {
            applicationIdSuffix = ".dev"
        }

        // The live application. Unsigned: the key never enters the repository.
        release {
            applicationIdSuffix = ".v2"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // No phone runs the x86 libraries; an emulator gets them in the other builds.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }

        // The release, measurable: installed beside the live application.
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
        buildConfig = true
    }

    compileOptions {
        val java = JavaVersion.toVersion(libs.versions.jvmToolchain.get())
        sourceCompatibility = java
        targetCompatibility = java
    }

    testOptions {
        unitTests {
            // The render tests need the merged manifest and the theme.
            isIncludeAndroidResources = true
            // In Gradle's 512 MB the suite leaves too little for a real 64 MB derivation, and creating a vault fails.
            all { it.maxHeapSize = "1g" }
        }
    }

    sourceSets {
        getByName("main") {
            // The logo bundle, shared with the desktop. Not Kotlin: dex is stored uncompressed (R-SIZE-01).
            assets.directories.add("../../core/design/brands")
        }
        getByName("test") {
            kotlin.directories.add("src/uiTest/kotlin")
        }
        getByName("androidTest") {
            kotlin.directories.add("src/uiTest/kotlin")
        }
    }
}

dependencies {
    implementation(project(":core:crypto"))
    implementation(project(":core:domain"))
    implementation(project(":core:vault"))
    implementation(project(":core:link"))
    implementation(project(":core:design"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    // ComponentActivity for createComposeRule, in debug and unit tests only.
    debugImplementation(libs.compose.ui.test.manifest)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.biometric)
    // Newer than the one biometric brings, which crashes on any Activity Result launch.
    implementation(libs.androidx.fragment)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.compose)
    implementation(libs.zxing.core)

    // Not plain `test`: AGP's built-in Kotlin does not pick kotlin-test's JUnit 4 flavour by itself.
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(kotlin("test-junit"))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.uiautomator)
}

// Read by tools/ci/assert-android-ids.sh, which holds the ids to ADR-0007 without building an APK.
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

// Without ANDROID_SERIAL Gradle installs, uninstalls and tests on every device, a phone with a real
// vault included (R-BUILD-04).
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

// MAJOR*10000 + MINOR*100 + PATCH (ADR-0007 §5).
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

// For `sbom`, which lists every library the release APK carries (ADR-0016).
extra["sbomClasspath"] = "releaseRuntimeClasspath"
extra["sbomVersion"] = libs.versions.appVersion.get()
apply(from = rootProject.file("gradle/sbom.gradle.kts"))
