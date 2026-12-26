import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    // No version, as tools/v1-import: the Kotlin plugin is already on the build's classpath
    // because the shared modules apply the multiplatform one.
    id("org.jetbrains.kotlin.jvm")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

// A plain JVM module and deliberately so. It has exactly one target, and an application
// entry point has no reason to be multiplatform: everything shared lives under core/, and
// this module consumes the JVM variant of each of those the way any JVM library would.
//
// Two features, two packages, one rule: `link/` (the agent for the phone's vault) and `safe/`
// (the optional local vault) never import each other. CI greps for it, because the promise
// that nothing from the phone reaches the disk is only worth what enforces it.
kotlin {
    jvmToolchain(libs.versions.jvmToolchain.get().toInt())
}

dependencies {
    // Only :core:vault is used directly; the rest come through it as `api` dependencies.
    // Named anyway, so a module this application compiles against is visible here rather
    // than arriving invisibly through somebody else's transitive graph.
    implementation(project(":core:crypto"))
    implementation(project(":core:domain"))
    implementation(project(":core:vault"))
    // The desktop's side of the link (ADR-0001): the state machine this application drives
    // over a ServerSocket. The QR it shows is drawn with ZXing; nothing else is decoded here.
    implementation(project(":core:link"))
    // The visual language, shared with the phone (ADR-0002); iOS mirrors it by hand.
    implementation(project(":core:design"))
    implementation(libs.zxing.core)

    // The desktop runtime for the host this build runs on (Skia, the AWT bridge, window
    // management). Packaging bundles the same host's natives, so a Linux build makes a Linux
    // package; cross-packaging is not a thing jpackage does.
    implementation(compose.desktop.currentOs)
    implementation(libs.jetbrains.compose.material3)
    // Dispatchers.Swing: the AWT event thread is the desktop's main thread, and it is the
    // only thread the vault session is ever touched from. Argon2 runs on Dispatchers.Default
    // and hands its result back here.
    implementation(libs.kotlinx.coroutines.swing)

    testImplementation(kotlin("test"))
    // The loopback phone in the tests decodes the QR it is handed; the application itself
    // never decodes one and does not take the library.
    testImplementation(libs.kotlinx.serialization.json)
}

// The brand logos (R-ICON-07) go on the classpath as they are; the jar compresses them.
sourceSets.main {
    resources.srcDir(rootProject.file("core/design/brands"))
}

// The version the settings name (R-VERSION-01), from the catalog the package's own comes from.
val writeAppVersion = tasks.register<WriteProperties>("writeAppVersion") {
    destinationFile = layout.buildDirectory.file("generated/app-version/app-version.properties")
    property("version", libs.versions.appVersion.get())
}

tasks.processResources {
    // The shield is the phone's drawing (ui/components/ShieldArt.kt reads it), so there is one to change.
    from(rootProject.file("apps/android/src/main/res/drawable/ic_vault_shield.xml"))
    from(writeAppVersion)
}

val applicationClass = "com.passmanager.desktop.MainKt"
// The menu entry's group, and a line of the entry's own that names the class AWT gives the window:
// the main class, dots as dashes. The dock shows the entry's icon for a window it can match.
// jpackage has no option for that line, but writes the group into the entry as it stands.
val menuEntryGroup = "Utility;Security\\nStartupWMClass=" + applicationClass.replace('.', '-')

tasks.test {
    useJUnitPlatform()
    systemProperty("passmanager.menuEntryGroup", menuEntryGroup)
    // The screen tests render through Skia's software backend into an off-screen image.
    // Headless keeps that honest on a CI runner with no display, and equally on a desk.
    systemProperty("java.awt.headless", "true")
}

// ── Icons ────────────────────────────────────────────────────────────────────
// The packaging rasters are rendered at build time rather than committed as binaries, so a
// palette or geometry edit reaches the installer, the menu entry and the running window in the
// same change. The same code draws the mark inside the app.
val appIconsDir = layout.buildDirectory.dir("generated/app-icons")
val generateAppIcons = tasks.register<JavaExec>("generateAppIcons") {
    // A local copy of the Provider. A lambda that named the script-level `appIconsDir`
    // directly would capture the build script itself, which the configuration cache cannot
    // serialise; a local it can.
    val outputDir = appIconsDir
    group = "build"
    description = "Renders app-icon.png and app-icon.ico from the shield drawing."
    // project.the<>(): inside a task-configuration block the receiver is the task, which is
    // ExtensionAware in its own right and carries no SourceSetContainer.
    classpath = project.the<SourceSetContainer>()["main"].runtimeClasspath
    mainClass.set("com.passmanager.desktop.tools.AppIconGeneratorKt")
    systemProperty("java.awt.headless", "true")
    argumentProviders.add(CommandLineArgumentProvider { listOf(outputDir.get().asFile.absolutePath) })
    outputs.dir(outputDir)
}

// ── Design review without a vault ────────────────────────────────────────────
// Draws every screen, both themes, both window widths, into build/ui-previews/*.png with an
// in-memory vault of representative entries. No window, no passphrase typed, no display.
val renderUiPreviews = tasks.register<JavaExec>("renderUiPreviews") {
    // Local for the same reason as in generateAppIcons.
    val outputDir = layout.buildDirectory.dir("ui-previews")
    group = "verification"
    description = "Renders each desktop screen to build/ui-previews as PNGs, in both themes."
    classpath = project.the<SourceSetContainer>()["test"].runtimeClasspath
    mainClass.set("com.passmanager.desktop.tools.UiPreviewRendererKt")
    systemProperty("java.awt.headless", "true")
    argumentProviders.add(CommandLineArgumentProvider { listOf(outputDir.get().asFile.absolutePath) })
    outputs.dir(outputDir)
}

compose.desktop {
    application {
        mainClass = applicationClass
        // Packaging uses the same JDK 17 as compilation and as CI.
        javaHome = javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(libs.versions.jvmToolchain.get().toInt()))
        }.get().metadata.installationPath.asFile.absolutePath

        // Small on purpose. The serial collector is one thread and the smallest footprint
        // the JVM offers, and a vault is kilobytes; the ceiling only has to clear Argon2's
        // export cost (128 MiB, held for a few seconds) plus one attachment being sealed.
        // The stack cap keeps the dozens of threads a UI toolkit starts from each reserving
        // a megabyte of address space.
        jvmArgs += listOf(
            "-XX:+UseSerialGC",
            "-Xms24m",
            "-Xmx512m",
            "-Xss512k",
            // C1 only. Measured on the host: 37 MB less resident and half the start-up CPU.
            // The agent never derives a key on the desktop, so no hot loop misses C2; the
            // optional local safe pays a slower unlock, which its settings text says.
            "-XX:TieredStopAtLevel=1",
            "-XX:+PerfDisableSharedMem",
            "-Dfile.encoding=UTF-8",
        )

        nativeDistributions {
            // Development: `./gradlew :apps:desktop:run`.
            // Linux: `:apps:desktop:packageRpm` (Fedora, RHEL) and `:apps:desktop:packageDeb`.
            // Windows: `:apps:desktop:packageMsi` on a Windows build machine with WiX.
            // macOS is deliberately absent until an .icns and a `macOS { bundleID }` block
            // exist; a Dmg declared without them ships jpackage's default Java icon.
            targetFormats(TargetFormat.Rpm, TargetFormat.Deb, TargetFormat.Msi)
            packageName = "PassManager"
            packageVersion = libs.versions.appVersion.get()
            description = "A password manager that keeps everything on the device it runs on."
            vendor = "PassManager"
            licenseFile.set(rootProject.file("LICENSE"))

            // The bundled runtime is a jlink image of exactly these modules. java.desktop
            // brings java.prefs and java.datatransfer with it; the link is a plain
            // socket, so no HTTP client, no naming, no XML.
            modules("java.base", "java.desktop", "java.logging")

            linux {
                // Package names must be lowercase and space-free; the display name above is
                // what the launcher and the menu entry show.
                packageName = "passmanager-desktop"
                appCategory = "Utility"
                menuGroup = menuEntryGroup
                rpmLicenseType = "MIT"
                debMaintainer = "PassManager contributors"
                shortcut = true
                // Mapping the TaskProvider carries the dependency, so packaging renders the
                // icon first.
                iconFile.set(generateAppIcons.map { appIconsDir.get().file("app-icon.png") })
            }

            windows {
                menu = true
                shortcut = true
                menuGroup = "PassManager"
                // A different product from the 1.x desktop client, which paired with a phone
                // over the LAN. Sharing its upgrade code would make this install replace it.
                upgradeUuid = "7b1f4c2e-9a3d-4e58-b6c1-2f0e8d5a9c47"
                iconFile.set(generateAppIcons.map { appIconsDir.get().file("app-icon.ico") })
            }
        }
    }
}

// ADR-0016, R-SUPPLY-03: `sbom` lists every library the desktop distribution carries.
extra["sbomClasspath"] = "runtimeClasspath"
extra["sbomVersion"] = libs.versions.appVersion.get()
apply(from = rootProject.file("gradle/sbom.gradle.kts"))
