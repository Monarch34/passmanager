import org.gradle.internal.os.OperatingSystem
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    // No version: the shared modules already put the Kotlin plugin on the build's classpath.
    id("org.jetbrains.kotlin.jvm")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

// `link/` and `safe/` never import each other, so that nothing from the phone reaches the disk; CI checks it.
kotlin {
    jvmToolchain(libs.versions.jvmToolchain.get().toInt())
    // TitleBar.kt calls Windows through it.
    compilerOptions { freeCompilerArgs.add("-Xadd-modules=jdk.incubator.foreign") }
}

dependencies {
    // :core:vault brings these too; named because they are used here directly.
    implementation(project(":core:crypto"))
    implementation(project(":core:domain"))
    implementation(project(":core:vault"))
    implementation(project(":core:link"))
    implementation(project(":core:design"))
    implementation(libs.zxing.core)

    // The natives of the host that builds: a package can only be made on its own system.
    implementation(compose.desktop.currentOs)
    implementation(libs.jetbrains.compose.material3)
    // Dispatchers.Swing, the AWT event thread.
    implementation(libs.kotlinx.coroutines.swing)

    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.serialization.json)
}

sourceSets.main {
    resources.srcDir(rootProject.file("core/design/brands"))
}

val writeAppVersion = tasks.register<WriteProperties>("writeAppVersion") {
    destinationFile = layout.buildDirectory.file("generated/app-version/app-version.properties")
    property("version", libs.versions.appVersion.get())
}

tasks.processResources {
    // The shield is the phone's drawing; ShieldArt.kt reads it.
    from(rootProject.file("apps/android/src/main/res/drawable/ic_vault_shield.xml"))
    from(writeAppVersion)
}

val applicationClass = "com.passmanager.desktop.MainKt"
// The second line of the entry names the window's class (the main class, dots as dashes), so that the dock finds the icon.
// jpackage has no option for it, but writes the group into the entry as it stands.
val menuEntryGroup = "Utility;Security\\nStartupWMClass=" + applicationClass.replace('.', '-')

tasks.test {
    useJUnitPlatform()
    systemProperty("passmanager.menuEntryGroup", menuEntryGroup)
    // The screen tests draw off screen, so they need no display.
    systemProperty("java.awt.headless", "true")
}

// Rendered at build time, so that the icons always match the shield drawing.
val appIconsDir = layout.buildDirectory.dir("generated/app-icons")
val generateAppIcons = tasks.register<JavaExec>("generateAppIcons") {
    // A local copy: a lambda that captured the script's own value would break the configuration cache.
    val outputDir = appIconsDir
    group = "build"
    description = "Renders the packages' icons from the shield drawing."
    // `project.`: inside this block a bare `the` would be the task's own.
    classpath = project.the<SourceSetContainer>()["main"].runtimeClasspath
    mainClass.set("com.passmanager.desktop.tools.AppIconGeneratorKt")
    systemProperty("java.awt.headless", "true")
    argumentProviders.add(CommandLineArgumentProvider { listOf(outputDir.get().asFile.absolutePath) })
    outputs.dir(outputDir)
}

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
        javaHome = javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(libs.versions.jvmToolchain.get().toInt()))
        }.get().metadata.installationPath.asFile.absolutePath

        // The heap must hold an export's Argon2 (128 MiB) plus one attachment being sealed. The stack cap is for the UI toolkit's
        // dozens of threads.
        jvmArgs += listOf(
            "-XX:+UseSerialGC",
            "-Xms24m",
            "-Xmx512m",
            "-Xss512k",
            // C1 only: less memory and a faster start, for a slower unlock of the local safe.
            "-XX:TieredStopAtLevel=1",
            "-XX:+PerfDisableSharedMem",
            "-Dfile.encoding=UTF-8",
        )
        if (OperatingSystem.current().isWindows) {
            jvmArgs += listOf("--add-modules=jdk.incubator.foreign", "--enable-native-access=ALL-UNNAMED")
        }

        nativeDistributions {
            // Linux packages are built on Linux, the Msi on Windows with WiX. No Dmg until there is an .icns and a bundleID.
            targetFormats(TargetFormat.Rpm, TargetFormat.Deb, TargetFormat.Msi)
            packageName = "PassManager"
            packageVersion = libs.versions.appVersion.get()
            // Windows shows the description as the program's name, in its firewall's question for one.
            description = if (OperatingSystem.current().isWindows) "PassManager"
            else "A password manager that keeps everything on the device it runs on."
            vendor = "PassManager"
            licenseFile.set(rootProject.file("LICENSE"))

            // jlink bundles exactly these.
            modules("java.base", "java.desktop", "java.logging")
            if (OperatingSystem.current().isWindows) modules("jdk.incubator.foreign")

            linux {
                // Package names are lowercase; menus show the name above.
                packageName = "passmanager-desktop"
                appCategory = "Utility"
                menuGroup = menuEntryGroup
                rpmLicenseType = "MIT"
                debMaintainer = "PassManager contributors"
                shortcut = true
                // Mapped from the task, so packaging renders the icon first.
                iconFile.set(generateAppIcons.map { appIconsDir.get().file("app-icon.png") })
            }

            windows {
                menu = true
                shortcut = true
                menuGroup = "PassManager"
                // Not the 1.x client's code: sharing it would make this install replace that one.
                upgradeUuid = "7b1f4c2e-9a3d-4e58-b6c1-2f0e8d5a9c47"
                iconFile.set(generateAppIcons.map { appIconsDir.get().file("app-icon.ico") })
            }
        }
    }
}

// The Microsoft Store's package. It is not signed: the Store does that.
val msixDir = layout.buildDirectory.dir("msix")
val stageMsix = tasks.register<Sync>("stageMsix") {
    val version = libs.versions.appVersion.get()
    from(tasks.named("createDistributable")) {
        eachFile { path = path.removePrefix("PassManager/") }
    }
    from(generateAppIcons) {
        include("store/*")
        eachFile { path = "Assets/$name" }
    }
    from("src/windows/AppxManifest.xml") {
        expand(mapOf("version" to version)) { escapeBackslash = true }
    }
    includeEmptyDirs = false
    into(msixDir.map { it.dir("content") })
}

tasks.register<Exec>("packageMsix") {
    group = "compose desktop"
    description = "Builds the Microsoft Store package. Windows only; WINDOWS_SDK_BIN is the folder of makeappx.exe."
    dependsOn(stageMsix)
    workingDir(msixDir)
    commandLine(
        "cmd", "/c",
        // makepri lists the icons by size; without its list Windows uses only the plain ones.
        "set PATH=%WINDOWS_SDK_BIN%;%PATH%" +
            "&& makepri createconfig /cf icons.xml /dq en-US /o" +
            " && makepri new /pr content /cf icons.xml /mn content\\AppxManifest.xml /of content\\resources.pri /o" +
            " && makeappx pack /d content /p PassManager-${libs.versions.appVersion.get()}.msix /o",
    )
}

// ADR-0016, R-SUPPLY-03: `sbom` lists every library the desktop distribution carries.
extra["sbomClasspath"] = "runtimeClasspath"
extra["sbomVersion"] = libs.versions.appVersion.get()
apply(from = rootProject.file("gradle/sbom.gradle.kts"))
