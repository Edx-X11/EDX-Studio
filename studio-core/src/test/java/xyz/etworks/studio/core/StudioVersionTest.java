package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StudioVersionTest {
    @Test void buildStampsARealVersion() {
        String version = StudioVersion.current();
        assertFalse(version.isBlank());
        assertFalse(version.contains("${"), "processResources must expand the version");
        assertTrue(version.matches("\\d+\\.\\d+\\.\\d+.*") || version.equals("dev"), version);
        assertEquals("EDX-Studio " + version, StudioVersion.label());
    }
}
