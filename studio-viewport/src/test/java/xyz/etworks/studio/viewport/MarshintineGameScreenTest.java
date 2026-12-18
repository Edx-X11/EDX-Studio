package xyz.etworks.studio.viewport;

import org.junit.jupiter.api.Test;

import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MarshintineGameScreenTest {

    @Test
    void titleButtonsTransitionToGameAndMenuStatesWithoutAWindow() {
        MarshintineGameScreen screen = new MarshintineGameScreen("Marshintine v0.6.0-test");
        try {
            screen.setSize(800, 600);
            assertEquals(MarshintineGameScreen.ScreenState.TITLE_SCREEN, screen.getScreenState());
            List<String> actions = new ArrayList<>();
            screen.setOnAction(actions::add);

            Rectangle singleplayer = screen.computeButtons(800, 600).stream()
                    .filter(b -> b.id().equals("singleplayer"))
                    .findFirst().orElseThrow().bounds();
            screen.handleClick(new Point(singleplayer.x + singleplayer.width / 2,
                    singleplayer.y + singleplayer.height / 2));
            assertEquals(MarshintineGameScreen.ScreenState.IN_GAME, screen.getScreenState());
            assertEquals(List.of("singleplayer"), actions);

            screen.setScreenState(MarshintineGameScreen.ScreenState.PAUSED);
            Rectangle saveQuit = screen.computeButtons(800, 600).stream()
                    .filter(b -> b.id().equals("save_quit"))
                    .findFirst().orElseThrow().bounds();
            screen.handleClick(new Point(saveQuit.x + saveQuit.width / 2,
                    saveQuit.y + saveQuit.height / 2));
            assertEquals(MarshintineGameScreen.ScreenState.TITLE_SCREEN, screen.getScreenState());
            assertTrue(actions.contains("save_quit"));
        } finally {
            screen.dispose();
        }
    }

    @Test
    void hudStateClampsAndRetroPaintingWorksHeadless() {
        MarshintineGameScreen screen = new MarshintineGameScreen("Marshintine Alpha");
        try {
            screen.setPlayerHearts(99);
            assertEquals(10, screen.getPlayerHearts());
            screen.setPlayerHearts(-1);
            assertEquals(0, screen.getPlayerHearts());
            screen.setSelectedHotbarSlot(100);
            assertEquals(8, screen.getSelectedHotbarSlot());

            screen.setSize(800, 600);
            BufferedImage image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = image.createGraphics();
            try {
                screen.paintComponent(g);
            } finally {
                g.dispose();
            }
            assertNotEquals(0, image.getRGB(400, 100));
            assertNotEquals(image.getRGB(0, 0), image.getRGB(400, 100));
        } finally {
            screen.dispose();
        }
    }
}
