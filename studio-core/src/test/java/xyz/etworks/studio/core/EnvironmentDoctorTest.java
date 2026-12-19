package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EnvironmentDoctorTest {
    @TempDir Path temp;

    private EnvironmentDoctor.Inputs inputs(int java, String render, Path project, Map<String, String> env, boolean writable) {
        // The host platform, so PATH entries use the host's separator.
        OsPlatform host = OsPlatform.current();
        return new EnvironmentDoctor.Inputs(java, "Test JDK", host, false, render, project, temp.resolve("settings"),
            4L * 1024 * 1024 * 1024, new ExecutableLocator(host, env, temp.toString()), path -> writable);
    }

    private static EnvironmentDoctor.Check check(EnvironmentDoctor.Report report, String name) {
        return report.checks().stream().filter(c -> c.name().equals(name)).findFirst().orElseThrow();
    }

    @Test void healthyMachineWithoutRbisGetsAOneClickLocateFix() throws Exception {
        Path project = Files.createDirectories(temp.resolve("game"));
        var report = new EnvironmentDoctor().examine(inputs(21, "", project, Map.of("PATH", ""), true));
        assertTrue(report.healthy());
        var rbis = check(report, "RBIScript CLI");
        assertEquals(EnvironmentDoctor.Status.WARNING, rbis.status());
        assertEquals(EnvironmentDoctor.FIX_LOCATE_RBIS, rbis.fixId());
        assertTrue(check(report, "3D rendering").detail().contains("0 MB VRAM"));
        assertEquals(EnvironmentDoctor.Status.OK, check(report, "Project folder").status());
        assertTrue(report.summary().startsWith("Ready"));
        assertTrue(report.toText().contains("Install / Locate RBIScript"));
    }

    @Test void findsRbisAndOffersCpuPreviewForOpenGl() throws Exception {
        Path bin = Files.createDirectories(temp.resolve("bin"));
        Path rbis = bin.resolve("rbis");
        Files.writeString(rbis, "#!/bin/sh\n");
        rbis.toFile().setExecutable(true);
        var report = new EnvironmentDoctor().examine(inputs(21, "OpenGL 3.3 core", temp, Map.of("PATH", bin.toString()), true));
        assertEquals(EnvironmentDoctor.Status.OK, check(report, "RBIScript CLI").status());
        assertEquals(EnvironmentDoctor.FIX_CPU_PREVIEW, check(report, "3D rendering").fixId());
    }

    @Test void reportsOldJavaAndUnwritableOrMissingProjects() {
        var report = new EnvironmentDoctor().examine(inputs(17, "CPU preview (VM)", temp.resolve("missing"), Map.of(), false));
        assertFalse(report.healthy());
        assertEquals(EnvironmentDoctor.Status.PROBLEM, check(report, "Java runtime").status());
        assertEquals(EnvironmentDoctor.FIX_CHOOSE_PROJECT, check(report, "Project folder").fixId());
        assertEquals(EnvironmentDoctor.Status.WARNING, check(report, "Settings folder").status());
        assertEquals(EnvironmentDoctor.Status.INFO, check(report, "3D rendering").status());
        assertTrue(report.summary().contains("to fix"));

        var readOnly = new EnvironmentDoctor().examine(inputs(21, "", temp, Map.of(), false));
        assertEquals(EnvironmentDoctor.Status.PROBLEM, check(readOnly, "Project folder").status());
    }

    @Test void currentInputsWorkHeadlessly() {
        var report = new EnvironmentDoctor().examine(EnvironmentDoctor.currentInputs("", temp));
        assertTrue(report.checks().size() >= 7);
        assertEquals(EnvironmentDoctor.Status.OK, check(report, "Java runtime").status());
    }
}
