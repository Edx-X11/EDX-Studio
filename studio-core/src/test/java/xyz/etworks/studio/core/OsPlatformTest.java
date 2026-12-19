package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class OsPlatformTest {
    @Test void detectsEveryDesktopFamilyAndArchitecture() {
        assertEquals(OsPlatform.Family.WINDOWS, OsPlatform.detect("Windows 11", "amd64", Map.of()).family());
        assertEquals(OsPlatform.Family.MACOS, OsPlatform.detect("Mac OS X", "aarch64", Map.of()).family());
        assertEquals(OsPlatform.Family.LINUX, OsPlatform.detect("Linux", "x86_64", Map.of()).family());
        assertEquals(OsPlatform.Family.FREEBSD, OsPlatform.detect("FreeBSD", "amd64", Map.of()).family());
        assertEquals(OsPlatform.Family.OTHER_BSD, OsPlatform.detect("OpenBSD", "amd64", Map.of()).family());
        assertEquals(OsPlatform.Arch.ARM64, OsPlatform.detect("Windows 11", "aarch64", Map.of()).arch());
        assertEquals(OsPlatform.Arch.X64, OsPlatform.detect("Linux", "amd64", Map.of()).arch());
        assertEquals(OsPlatform.Family.OTHER, OsPlatform.detect(null, null, null).family());
    }

    @Test void picksTheMatchingLwjglNativesClassifier() {
        assertEquals("natives-windows", OsPlatform.detect("Windows 10", "amd64", Map.of()).lwjglNativesClassifier());
        assertEquals("natives-windows-arm64", OsPlatform.detect("Windows 11", "aarch64", Map.of()).lwjglNativesClassifier());
        assertEquals("natives-macos-arm64", OsPlatform.detect("Mac OS X", "aarch64", Map.of()).lwjglNativesClassifier());
        assertEquals("natives-macos", OsPlatform.detect("Mac OS X", "x86_64", Map.of()).lwjglNativesClassifier());
        assertEquals("natives-linux-arm64", OsPlatform.detect("Linux", "aarch64", Map.of()).lwjglNativesClassifier());
        assertEquals("natives-freebsd", OsPlatform.detect("FreeBSD", "amd64", Map.of()).lwjglNativesClassifier());
        assertEquals("", OsPlatform.detect("OpenBSD", "amd64", Map.of()).lwjglNativesClassifier());
    }

    @Test void recognisesWaylandX11AndMissingDisplays() {
        assertEquals(OsPlatform.DisplayServer.WAYLAND, OsPlatform.detect("Linux", "amd64",
            Map.of("WAYLAND_DISPLAY", "wayland-0", "DISPLAY", ":0")).displayServer());
        assertEquals(OsPlatform.DisplayServer.NONE, OsPlatform.detect("Linux", "amd64",
            Map.of("XDG_SESSION_TYPE", "wayland")).displayServer(), "Wayland without XWayland cannot show Swing windows");
        assertEquals(OsPlatform.DisplayServer.X11, OsPlatform.detect("FreeBSD", "amd64", Map.of("DISPLAY", ":0")).displayServer());
        assertEquals(OsPlatform.DisplayServer.NONE, OsPlatform.detect("Linux", "amd64", Map.of()).displayServer());
        assertEquals(OsPlatform.DisplayServer.COCOA, OsPlatform.detect("Mac OS X", "aarch64", Map.of()).displayServer());
        assertTrue(OsPlatform.detect("Linux", "amd64", Map.of("DISPLAY", ":1")).describe().contains("Linux x64 (X11)"));
    }

    @Test void currentPlatformIsKnownOnSupportedRunners() {
        assertNotNull(OsPlatform.current());
        assertFalse(OsPlatform.current().describe().isBlank());
    }
}
