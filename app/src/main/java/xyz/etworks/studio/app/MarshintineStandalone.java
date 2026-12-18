package xyz.etworks.studio.app;

import xyz.etworks.studio.tools.VoxelSoundEngine;
import xyz.etworks.studio.viewport.MarshintineGameScreen;
import xyz.etworks.studio.viewport.VoxelChunkEngine;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;

/** Standalone Marshintine boot path: a pure Swing title screen plus a CPU voxel save session. */
final class MarshintineStandalone {
    private static final long DEFAULT_SEED = 0x4D415253L;

    private MarshintineStandalone() {}

    static void launch(Path projectPath, Path worldFile) {
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("[EDX-Studio] Marshintine standalone requires a display; 3D/GPU state untouched.");
            return;
        }
        Path target = worldFile == null
                ? projectPath.resolve("save").resolve("marshintine.rbicrate")
                : worldFile.toAbsolutePath().normalize();
        SwingUtilities.invokeLater(() -> showGame(target));
    }

    private static void showGame(Path worldFile) {
        MarshintineVoxelSession session;
        try {
            session = new MarshintineVoxelSession(worldFile, DEFAULT_SEED, VoxelChunkEngine.Season.SPRING);
        } catch (IOException failure) {
            JOptionPane.showMessageDialog(null,
                    "Unable to open the Marshintine world crate: " + failure.getMessage(),
                    "Marshintine Sandbox", JOptionPane.ERROR_MESSAGE);
            return;
        }

        VoxelSoundEngine sound = new VoxelSoundEngine();
        MarshintineGameScreen screen = new MarshintineGameScreen("Marshintine Voxel Sandbox (Alpha)");
        screen.setScreenState(MarshintineGameScreen.ScreenState.TITLE_SCREEN);
        screen.setOnAction(id -> {
            sound.play(VoxelSoundEngine.Sfx.UI_CLICK);
            switch (id) {
                case "singleplayer", "resume" -> screen.setScreenState(MarshintineGameScreen.ScreenState.IN_GAME);
                case "save_quit" -> {
                    saveWorld(session, sound);
                    screen.setScreenState(MarshintineGameScreen.ScreenState.TITLE_SCREEN);
                }
                case "mods_packs" -> screen.setScreenState(MarshintineGameScreen.ScreenState.MODS_AND_PACKS);
                case "options" -> screen.setScreenState(MarshintineGameScreen.ScreenState.OPTIONS);
                case "back_title" -> screen.setScreenState(MarshintineGameScreen.ScreenState.TITLE_SCREEN);
                default -> { }
            }
        });

        JFrame frame = new JFrame("Marshintine Voxel Sandbox (Alpha)");
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                saveWorld(session, sound);
                screen.dispose();
                frame.dispose();
            }
        });
        frame.add(screen, BorderLayout.CENTER);
        frame.setSize(960, 640);
        frame.setMinimumSize(new Dimension(720, 480));
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    private static void saveWorld(MarshintineVoxelSession session, VoxelSoundEngine sound) {
        try {
            int dirty = session.save();
            sound.play(VoxelSoundEngine.Sfx.BLOCK_PLACE);
            System.out.println("[EDX-Studio] Marshintine regions saved to " + session.saveFile()
                    + " (" + dirty + " dirty chunks flushed)");
        } catch (IOException failure) {
            JOptionPane.showMessageDialog(null,
                    "World save failed: " + failure.getMessage(),
                    "Marshintine Sandbox", JOptionPane.ERROR_MESSAGE);
        }
    }
}
