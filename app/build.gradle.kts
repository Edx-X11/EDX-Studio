import java.io.ByteArrayOutputStream
import javax.inject.Inject

plugins {
    application
}

dependencies {
    implementation(project(":studio-core"))
    implementation(project(":studio-crate"))
    implementation(project(":studio-data"))
    implementation(project(":studio-viewport"))
    implementation(project(":studio-tools"))
    implementation(project(":studio-os-bridge"))
}

application {
    mainClass.set("xyz.etworks.studio.app.StudioApp")
    applicationName = "edx-studio"
    applicationDefaultJvmArgs = listOf("-Xmx4G")
}

tasks.processResources {
    from(rootProject.file("templates")) { into("templates") }
}

tasks.jar {
    manifest {
        attributes(
            "Implementation-Title" to "EDX-Studio",
            "Implementation-Version" to project.version.toString(),
        )
    }
}

distributions {
    main {
        contents {
            from(rootProject.file("LICENSE"))
            from(rootProject.file("THIRD-PARTY-NOTICES.md"))
        }
    }
}

tasks.named<JavaExec>("run") {
    workingDir = rootProject.projectDir
}

tasks.register<JavaExec>("generateStudioIcons") {
    group = "distribution"
    description = "Renders the PNG/ICO/ICNS application icons used by the installers."
    dependsOn(tasks.classes)
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("xyz.etworks.studio.app.StudioIconGenerator")
    args(layout.buildDirectory.dir("generated/icons").get().asFile.absolutePath)
    outputs.dir(layout.buildDirectory.dir("generated/icons"))
}

// ---- Universal fat JAR ---------------------------------------------------------------------
// One EDX-Studio-<version>-all.jar that runs on any OS with Java 21: every LWJGL native the
// project uses is bundled for Windows, macOS, Linux and FreeBSD (x64 and arm64 where LWJGL
// ships them). LWJGL extracts the right one at runtime; without one the 3D view falls back to
// the CPU preview.
val lwjglVersion = "3.3.6"
val universalNatives: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}
dependencies {
    val classifiers = listOf(
        "natives-windows", "natives-windows-arm64",
        "natives-macos", "natives-macos-arm64",
        "natives-linux", "natives-linux-arm64",
        "natives-freebsd",
    )
    for (classifier in classifiers) {
        for (module in listOf("lwjgl", "lwjgl-opengl")) {
            universalNatives("org.lwjgl:$module:$lwjglVersion:$classifier")
        }
    }
}

val allJar by tasks.registering(Jar::class) {
    group = "distribution"
    description = "Builds the cross-platform EDX-Studio-<version>-all.jar."
    archiveFileName.set("EDX-Studio-${project.version}-all.jar")
    destinationDirectory.set(layout.buildDirectory.dir("dist"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes(
            "Main-Class" to application.mainClass.get(),
            "Implementation-Title" to "EDX-Studio",
            "Implementation-Version" to project.version.toString(),
            "Multi-Release" to "true",
        )
    }
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath, universalNatives)
    from({
        (configurations.runtimeClasspath.get().files + universalNatives.files)
            .filter { it.name.endsWith(".jar") }
            .map { zipTree(it) }
    }) {
        exclude("module-info.class", "META-INF/versions/*/module-info.class")
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/INDEX.LIST")
    }
    from(rootProject.file("LICENSE")) { into("META-INF") }
    from(rootProject.file("THIRD-PARTY-NOTICES.md")) { into("META-INF") }
}

// ---- Slim bundled Java runtime --------------------------------------------------------------
// jdeps finds the JDK modules the app and its libraries really use; jlink builds a stripped
// runtime from them that jpackage bundles, so end users never need to install Java.
abstract class JlinkRuntime : DefaultTask() {
    @get:Inject abstract val execOps: ExecOperations
    @get:InputFiles abstract val classpath: ConfigurableFileCollection
    @get:InputFile abstract val mainJar: RegularFileProperty
    @get:Input abstract val extraModules: ListProperty<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun link() {
        val javaHome = File(System.getProperty("java.home"))
        val exe = if (System.getProperty("os.name").lowercase().contains("win")) ".exe" else ""
        val jdeps = File(javaHome, "bin/jdeps$exe")
        val jlink = File(javaHome, "bin/jlink$exe")
        // Analyse every class jar once (natives jars hold only libraries). Passing a jar both as a
        // target and on --class-path makes jdeps report split packages.
        val jars = (classpath.files + mainJar.get().asFile)
            .filter { it.name.endsWith(".jar") && !it.name.contains("-natives-") }
            .map { it.absolutePath }.distinct()
        val output = ByteArrayOutputStream()
        val result = execOps.exec {
            commandLine(listOf(jdeps.absolutePath, "--print-module-deps", "--ignore-missing-deps", "--multi-release", "21") + jars)
            standardOutput = output
            isIgnoreExitValue = true
        }
        // jdeps may print warnings before the answer; the module list is the last line.
        val moduleName = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)*$")
        val lastLine = output.toString().lines().map { it.trim() }.lastOrNull { it.isNotEmpty() } ?: ""
        val parsed = lastLine.split(',').map { it.trim() }
        val detected = if (result.exitValue == 0 && parsed.isNotEmpty() && parsed.all { moduleName.matches(it) }) lastLine else {
            logger.warn("jdeps could not analyse the classpath (exit ${result.exitValue}); using the safe default module set")
            "java.base,java.desktop,java.logging"
        }
        val modules = (detected.split(',') + extraModules.get())
            .map { it.trim() }.filter { it.isNotEmpty() }.toSortedSet()
        logger.lifecycle("Bundled runtime modules: ${modules.joinToString(",")}")
        val target = outputDir.get().asFile
        target.deleteRecursively()
        execOps.exec {
            commandLine(jlink.absolutePath, "--add-modules", modules.joinToString(","),
                "--strip-debug", "--no-header-files", "--no-man-pages", "--compress=zip-6",
                "--output", target.absolutePath)
        }
    }
}

tasks.register<JlinkRuntime>("jlinkRuntime") {
    group = "distribution"
    description = "Builds the slim Java runtime that the installers bundle."
    classpath.from(configurations.runtimeClasspath)
    mainJar.set(tasks.jar.flatMap { it.archiveFile })
    // Screen readers on Windows, Unsafe for LWJGL, and small modules some libraries load reflectively.
    extraModules.set(listOf("java.desktop", "jdk.unsupported", "jdk.accessibility", "jdk.zipfs", "jdk.crypto.ec", "jdk.charsets"))
    outputDir.set(layout.buildDirectory.dir("jlink-runtime"))
}
