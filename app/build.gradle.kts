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
}

tasks.processResources {
    from(rootProject.file("templates")) { into("templates") }
}

tasks.named<JavaExec>("run") {
    workingDir = rootProject.projectDir
}

tasks.register<JavaExec>("generateStudioIcons") {
    dependsOn(tasks.classes)
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("xyz.etworks.studio.app.StudioIconGenerator")
    args(layout.buildDirectory.dir("generated/icons").get().asFile.absolutePath)
    outputs.dir(layout.buildDirectory.dir("generated/icons"))
}
