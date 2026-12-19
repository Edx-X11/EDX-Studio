// Stamps the build version into version.properties so the window title, About box,
// --version output and Environment Doctor always show the version that was built.
tasks.processResources {
    val buildVersion = project.version.toString()
    inputs.property("version", buildVersion)
    filesMatching("**/version.properties") {
        expand("version" to buildVersion)
    }
}
