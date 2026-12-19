dependencies {
    implementation(project(":studio-core"))
    implementation(project(":studio-data"))

    val lwjglVersion = "3.3.6"
    implementation(platform("org.lwjgl:lwjgl-bom:$lwjglVersion"))
    implementation("org.lwjgl:lwjgl")
    implementation("org.lwjgl:lwjgl-vulkan")
    implementation("org.lwjgl:lwjgl-opengl")
    // 0.2.3 is built against LWJGL 3.3.5; 0.2.4+ need LWJGL 3.4 (Callback$Descriptor) and break with 3.3.6.
    // Its POM asks for natives through a Maven-profile property Gradle cannot resolve, so the
    // LWJGL modules it needs (core, OpenGL, JAWT) are declared here instead.
    implementation("org.lwjglx:lwjgl3-awt:0.2.3") { exclude(group = "org.lwjgl") }
    implementation("org.lwjgl:lwjgl-jawt")

    // Natives for the machine that builds (installDist, jpackage). The universal all.jar in
    // :app bundles every platform. Override with -PlwjglNatives=natives-xyz for cross builds.
    val osName = System.getProperty("os.name").lowercase()
    val osArch = System.getProperty("os.arch").lowercase()
    val arm = osArch.contains("aarch64") || osArch.contains("arm64")
    val lwjglNatives = providers.gradleProperty("lwjglNatives").orNull ?: when {
        osName.contains("win") -> if (arm) "natives-windows-arm64" else "natives-windows"
        osName.contains("mac") -> if (arm) "natives-macos-arm64" else "natives-macos"
        osName.contains("freebsd") -> "natives-freebsd"
        else -> if (arm) "natives-linux-arm64" else "natives-linux"
    }
    runtimeOnly("org.lwjgl:lwjgl::$lwjglNatives")
    runtimeOnly("org.lwjgl:lwjgl-opengl::$lwjglNatives")
}
