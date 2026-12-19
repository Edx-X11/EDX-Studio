package xyz.etworks.studio.app;

import org.junit.jupiter.api.Test;
import xyz.etworks.studio.core.ProjectHub;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class StartupAndHelpTest {
    @Test void linuxScaleComesFromTheDesktopOrOverride() {
        assertNull(StudioApp.linuxUiScale(Map.of()));
        assertNull(StudioApp.linuxUiScale(Map.of("GDK_SCALE", "1")));
        assertEquals("2", StudioApp.linuxUiScale(Map.of("GDK_SCALE", "2")));
        assertEquals("1.5", StudioApp.linuxUiScale(Map.of("QT_SCALE_FACTOR", "1.5")));
        assertEquals("1.25", StudioApp.linuxUiScale(Map.of("EDX_STUDIO_SCALE", "1.25", "GDK_SCALE", "2")));
        assertEquals("2", StudioApp.linuxUiScale(Map.of("EDX_STUDIO_SCALE", "banana", "GDK_SCALE", "2")));
        assertNull(StudioApp.linuxUiScale(Map.of("GDK_SCALE", "9")));
    }

    @Test void helpAndDoctorRunWithoutADisplay() {
        try {
            StudioApp.main(new String[] {"--version"});
            StudioApp.main(new String[] {"--help"});
            StudioApp.main(new String[] {"--doctor", "--cpu-preview"});
            StudioApp.main(new String[] {"--headless", "--profile=not-a-profile"});
        } finally {
            xyz.etworks.studio.viewport.ViewportWidget.setPreferCpuPreview(false);
        }
    }

    @Test void welcomeHubOffersTheFourStartingPoints() {
        assertEquals(4, WelcomeHubDialog.PRIMARY.size());
        assertEquals(ProjectHub.ProjectProfile.CODE_ONLY, WelcomeHubDialog.PRIMARY.getFirst().profile());
        assertFalse(WelcomeHubDialog.PRIMARY.getFirst().profile().initializes3dRenderer, "Code mode must stay at 0 MB VRAM");
        Set<ProjectHub.ProjectProfile> reachable = new HashSet<>();
        WelcomeHubDialog.PRIMARY.forEach(card -> { if (card.profile() != null) reachable.add(card.profile()); });
        WelcomeHubDialog.MORE.forEach(card -> reachable.add(card.profile()));
        assertEquals(Set.of(ProjectHub.ProjectProfile.values()), reachable, "every profile is reachable from the hub");
    }

    @Test void quickTourListsTheDocumentedShortcuts() {
        String sheet = QuickTourDialog.cheatSheet().toString();
        for (String key : new String[] {"F5", "Shift+F5", "F6", "Q", "E", "F1"}) assertTrue(sheet.contains(key), key);
        assertTrue(sheet.contains("Command Palette"));
    }
}
