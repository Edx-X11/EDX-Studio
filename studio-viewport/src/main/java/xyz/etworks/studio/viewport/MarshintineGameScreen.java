package xyz.etworks.studio.viewport;

import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Clean-room retro menu/HUD screen used by the Marshintine standalone sandbox. Pure Swing/AWT
 * raster painting: no Vulkan, LWJGL, GPU context, or external asset is required.
 */
public final class MarshintineGameScreen extends JPanel {

    public enum ScreenState {
        TITLE_SCREEN, IN_GAME, PAUSED, MODS_AND_PACKS, OPTIONS
    }

    public record MenuAction(String id, String label, Rectangle bounds, boolean halfWidth) {}

    private static final Color PLUM_BG = new Color(0x18, 0x13, 0x1D);
    private static final Color PLUM_PANEL = new Color(0x26, 0x1E, 0x2E);
    private static final Color BUTTON_BASE = new Color(0x4A, 0x3F, 0x56);
    private static final Color BUTTON_HOVER = new Color(0x6B, 0x4C, 0x7A);
    private static final Color BUTTON_LIGHT = new Color(0x8C, 0x76, 0xA3);
    private static final Color BUTTON_SHADOW = new Color(0x23, 0x1B, 0x2B);
    private static final Color ROSE_ACCENT = new Color(0xF4, 0x72, 0xB6);
    private static final Color ROSE_GLOW = new Color(0xF9, 0xA8, 0xD4);
    private static final Color TEXT_PRIMARY = new Color(0xFD, 0xF7, 0xFA);
    private static final Color TEXT_MUTED = new Color(0xC4, 0xB5, 0xD0);

    private static final List<String> SPLASH_QUOTES = List.of(
            "Now with 100% more Rose Quartz!",
            "Powered by RBIScript & .rbicrate!",
            "Alpha cliffs & seasonal lochs!",
            "Region r.0.0.rbinbt ready!",
            "Made in EDX-Studio!",
            "Programmer art forever!"
    );

    private ScreenState state = ScreenState.TITLE_SCREEN;
    private final String versionBanner;
    private final String activeSplash;
    private final BufferedImage tiledSoilTexture;
    private int playerHearts = 10;
    private int selectedHotbarSlot = 0;

    private final String[] hotbarLabels = {
            "Slate Stone", "Rose Grass", "Timber Log", "Rose Crystal", "Loch Water",
            "Cobble", "Glass Lantern", "Torch", "Compass"
    };
    private final Color[] hotbarColors = {
            new Color(0x64, 0x74, 0x8B), new Color(0xF9, 0xA8, 0xD4), new Color(0x92, 0x40, 0x0E),
            new Color(0xF4, 0x72, 0xB6), new Color(0x38, 0xBD, 0xF8), new Color(0x47, 0x55, 0x69),
            new Color(0xE8, 0x79, 0xF9), new Color(0xFB, 0xBF, 0x24), new Color(0xC0, 0x84, 0xFC)
    };

    private float splashPhase = 0.0f;
    private Point mousePos = new Point(-1, -1);
    private Consumer<String> onAction = ignored -> {};
    private final Timer animTimer;

    public MarshintineGameScreen(String versionBanner) {
        this.versionBanner = Objects.requireNonNullElse(versionBanner, "Marshintine Alpha");
        this.activeSplash = SPLASH_QUOTES.get(new Random(42L).nextInt(SPLASH_QUOTES.size()));
        this.tiledSoilTexture = generateTiledSoilTexture();
        setBackground(PLUM_BG);
        setFocusable(true);

        addMouseMotionListener(new MouseMotionAdapter() {
            @Override public void mouseMoved(MouseEvent e) {
                mousePos = e.getPoint();
                repaint();
            }
        });
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                handleClick(e.getPoint());
            }
        });
        addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    if (state == ScreenState.IN_GAME) {
                        setScreenState(ScreenState.PAUSED);
                    } else if (state == ScreenState.PAUSED) {
                        setScreenState(ScreenState.IN_GAME);
                    } else if (state == ScreenState.MODS_AND_PACKS || state == ScreenState.OPTIONS) {
                        setScreenState(ScreenState.TITLE_SCREEN);
                    }
                } else if (e.getKeyCode() >= KeyEvent.VK_1 && e.getKeyCode() <= KeyEvent.VK_9) {
                    setSelectedHotbarSlot(e.getKeyCode() - KeyEvent.VK_1);
                }
            }
        });

        this.animTimer = new Timer(33, e -> {
            if (state == ScreenState.TITLE_SCREEN && isShowing()) {
                splashPhase += 0.14f;
                repaint();
            }
        });
        this.animTimer.start();
    }

    public void setOnAction(Consumer<String> onAction) {
        this.onAction = onAction == null ? ignored -> {} : onAction;
    }

    public void setScreenState(ScreenState next) {
        this.state = Objects.requireNonNull(next, "state");
        repaint();
    }

    public ScreenState getScreenState() {
        return state;
    }

    public void setPlayerHearts(int hearts) {
        this.playerHearts = Math.clamp(hearts, 0, 10);
        repaint();
    }

    public int getPlayerHearts() {
        return playerHearts;
    }

    public void setSelectedHotbarSlot(int slot) {
        this.selectedHotbarSlot = Math.clamp(slot, 0, 8);
        repaint();
    }

    public int getSelectedHotbarSlot() {
        return selectedHotbarSlot;
    }

    /** Stops the animation timer when the screen is removed from a window. */
    public void dispose() {
        animTimer.stop();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        int w = getWidth();
        int h = getHeight();
        switch (state) {
            case TITLE_SCREEN -> paintTitleScreen(g2, w, h);
            case IN_GAME -> {
                paintWorldBackdropPlaceholder(g2, w, h);
                paintInGameHud(g2, w, h);
            }
            case PAUSED -> {
                paintWorldBackdropPlaceholder(g2, w, h);
                paintInGameHud(g2, w, h);
                paintPauseOverlay(g2, w, h);
            }
            case MODS_AND_PACKS -> paintSubMenu(g2, w, h, "Mods & Texture Packs (.rbicrate / rbitex.json 0.1)");
            case OPTIONS -> paintSubMenu(g2, w, h, "Marshintine Options");
        }
        g2.dispose();
    }

    private void paintTitleScreen(Graphics2D g2, int w, int h) {
        paintTiledSoilBackground(g2, w, h);
        drawShadowedText(g2, versionBanner, 10, 20, new Font(Font.MONOSPACED, Font.BOLD, 14), TEXT_MUTED);

        int logoCenterY = Math.max(85, h / 5);
        paintBlockLogo(g2, "MARSHINTINE", w / 2, logoCenterY);

        float pulseScale = 1.0f + 0.06f * (float) Math.sin(splashPhase);
        AffineTransform oldTx = g2.getTransform();
        g2.translate(w / 2.0 + 165, logoCenterY + 18);
        g2.rotate(Math.toRadians(-18.0));
        g2.scale(pulseScale, pulseScale);
        drawShadowedText(g2, activeSplash, -90, 0, new Font(Font.MONOSPACED, Font.BOLD, 15), ROSE_ACCENT);
        g2.setTransform(oldTx);

        for (MenuAction button : computeButtons(w, h)) {
            paintBeveledButton(g2, button.label(), button.bounds(), button.bounds().contains(mousePos));
        }

        String copyright = "RBIndustries (Edx-X11) · Built with EDX-Studio";
        Font footerFont = new Font(Font.MONOSPACED, Font.PLAIN, 13);
        int textW = g2.getFontMetrics(footerFont).stringWidth(copyright);
        drawShadowedText(g2, copyright, w - textW - 14, h - 12, footerFont, TEXT_PRIMARY);
    }

    private void paintPauseOverlay(Graphics2D g2, int w, int h) {
        g2.setColor(new Color(0x12, 0x0D, 0x17, 185));
        g2.fillRect(0, 0, w, h);
        Font headerFont = new Font(Font.MONOSPACED, Font.BOLD, 18);
        String title = "Game menu";
        int titleW = g2.getFontMetrics(headerFont).stringWidth(title);
        drawShadowedText(g2, title, (w - titleW) / 2, Math.max(70, h / 4), headerFont, TEXT_PRIMARY);
        for (MenuAction button : computeButtons(w, h)) {
            paintBeveledButton(g2, button.label(), button.bounds(), button.bounds().contains(mousePos));
        }
    }

    private void paintInGameHud(Graphics2D g2, int w, int h) {
        drawShadowedText(g2, versionBanner, 10, 20, new Font(Font.MONOSPACED, Font.BOLD, 14), TEXT_PRIMARY);

        int cx = w / 2;
        int cy = h / 2;
        g2.setColor(ROSE_GLOW);
        g2.fillRect(cx - 7, cy - 1, 15, 2);
        g2.fillRect(cx - 1, cy - 7, 2, 15);

        int slotSize = 40;
        int hotbarW = slotSize * 9;
        int hotbarX = (w - hotbarW) / 2;
        int hotbarY = h - slotSize - 14;
        int heartY = hotbarY - 22;

        for (int i = 0; i < 10; i++) {
            paintPixelHeart(g2, hotbarX + i * 16, heartY, i < playerHearts);
        }

        g2.setColor(new Color(0x18, 0x13, 0x1D, 220));
        g2.fillRect(hotbarX - 2, hotbarY - 2, hotbarW + 4, slotSize + 4);
        g2.setColor(BUTTON_LIGHT);
        g2.drawRect(hotbarX - 2, hotbarY - 2, hotbarW + 4, slotSize + 4);

        for (int slot = 0; slot < 9; slot++) {
            int sx = hotbarX + slot * slotSize;
            g2.setColor(PLUM_PANEL);
            g2.fillRect(sx + 2, hotbarY + 2, slotSize - 4, slotSize - 4);
            g2.setColor(hotbarColors[slot]);
            g2.fillRect(sx + 10, hotbarY + 10, slotSize - 20, slotSize - 20);
            g2.setColor(BUTTON_LIGHT);
            g2.drawRect(sx + 10, hotbarY + 10, slotSize - 20, slotSize - 20);
            if (slot == selectedHotbarSlot) {
                g2.setColor(ROSE_ACCENT);
                g2.setStroke(new BasicStroke(2.5f));
                g2.drawRect(sx + 1, hotbarY + 1, slotSize - 2, slotSize - 2);
                g2.setStroke(new BasicStroke(1.0f));
            }
        }

        String itemLabel = hotbarLabels[selectedHotbarSlot];
        Font itemFont = new Font(Font.MONOSPACED, Font.BOLD, 13);
        int labelW = g2.getFontMetrics(itemFont).stringWidth(itemLabel);
        drawShadowedText(g2, itemLabel, (w - labelW) / 2, heartY - 12, itemFont, ROSE_GLOW);
    }

    private void paintSubMenu(Graphics2D g2, int w, int h, String heading) {
        paintTiledSoilBackground(g2, w, h);
        Font font = new Font(Font.MONOSPACED, Font.BOLD, 18);
        int headingW = g2.getFontMetrics(font).stringWidth(heading);
        drawShadowedText(g2, heading, (w - headingW) / 2, 60, font, TEXT_PRIMARY);
        for (MenuAction button : computeButtons(w, h)) {
            paintBeveledButton(g2, button.label(), button.bounds(), button.bounds().contains(mousePos));
        }
    }

    public List<MenuAction> computeButtons(int w, int h) {
        int buttonW = Math.max(120, Math.min(360, w - 60));
        int buttonH = 38;
        int bx = (w - buttonW) / 2;
        int startY = Math.max(150, h / 3 + 10);
        return switch (state) {
            case TITLE_SCREEN -> List.of(
                    new MenuAction("singleplayer", "Singleplayer", new Rectangle(bx, startY, buttonW, buttonH), false),
                    new MenuAction("multiplayer", "Multiplayer", new Rectangle(bx, startY + 48, buttonW, buttonH), false),
                    new MenuAction("mods_packs", "Mods and Texture Packs", new Rectangle(bx, startY + 96, buttonW, buttonH), false),
                    new MenuAction("options", "Options...", new Rectangle(bx, startY + 158, buttonW, buttonH), false)
            );
            case PAUSED -> List.of(
                    new MenuAction("resume", "Back to game", new Rectangle(bx, startY, buttonW, buttonH), false),
                    new MenuAction("save_quit", "Save and quit to title", new Rectangle(bx, startY + 48, buttonW, buttonH), false),
                    new MenuAction("options", "Options...", new Rectangle(bx, startY + 110, buttonW, buttonH), false)
            );
            case MODS_AND_PACKS, OPTIONS -> List.of(
                    new MenuAction("back_title", "Done", new Rectangle(bx, h - 75, buttonW, buttonH), false)
            );
            case IN_GAME -> List.of();
        };
    }

    public void handleClick(Point point) {
        if (point == null) return;
        for (MenuAction button : computeButtons(getWidth(), getHeight())) {
            if (!button.bounds().contains(point)) continue;
            switch (button.id()) {
                case "singleplayer", "resume" -> setScreenState(ScreenState.IN_GAME);
                case "mods_packs" -> setScreenState(ScreenState.MODS_AND_PACKS);
                case "options" -> setScreenState(ScreenState.OPTIONS);
                case "save_quit", "back_title" -> setScreenState(ScreenState.TITLE_SCREEN);
                default -> { }
            }
            onAction.accept(button.id());
            return;
        }
    }

    private void paintBeveledButton(Graphics2D g2, String label, Rectangle r, boolean hovered) {
        g2.setColor(Color.BLACK);
        g2.drawRect(r.x - 1, r.y - 1, r.width + 1, r.height + 1);
        g2.setColor(hovered ? BUTTON_HOVER : BUTTON_BASE);
        g2.fillRect(r.x, r.y, r.width, r.height);
        g2.setColor(hovered ? ROSE_ACCENT : BUTTON_LIGHT);
        g2.fillRect(r.x, r.y, r.width, 2);
        g2.fillRect(r.x, r.y, 2, r.height);
        g2.setColor(BUTTON_SHADOW);
        g2.fillRect(r.x, r.y + r.height - 2, r.width, 2);
        g2.fillRect(r.x + r.width - 2, r.y, 2, r.height);

        Font font = new Font(Font.MONOSPACED, Font.BOLD, 15);
        FontMetrics metrics = g2.getFontMetrics(font);
        int tx = r.x + (r.width - metrics.stringWidth(label)) / 2;
        int ty = r.y + (r.height + metrics.getAscent() - metrics.getDescent()) / 2;
        drawShadowedText(g2, label, tx, ty, font, hovered ? ROSE_GLOW : TEXT_PRIMARY);
    }

    private void paintBlockLogo(Graphics2D g2, String title, int centerX, int baselineY) {
        Font logoFont = new Font(Font.MONOSPACED, Font.BOLD, 48);
        FontMetrics metrics = g2.getFontMetrics(logoFont);
        int x = centerX - metrics.stringWidth(title) / 2;
        g2.setFont(logoFont);
        g2.setColor(new Color(0x12, 0x0C, 0x18));
        for (int d = 6; d >= 1; d--) {
            g2.drawString(title, x + d, baselineY + d);
        }
        g2.setColor(new Color(0xE2, 0xD4, 0xEB));
        g2.drawString(title, x, baselineY);
    }

    private void paintPixelHeart(Graphics2D g2, int x, int y, boolean filled) {
        g2.setColor(Color.BLACK);
        g2.fillRect(x + 1, y, 5, 11);
        g2.fillRect(x + 7, y, 5, 11);
        g2.fillRect(x, y + 2, 13, 6);
        g2.fillRect(x + 3, y + 9, 7, 3);
        g2.setColor(filled ? ROSE_ACCENT : PLUM_PANEL);
        g2.fillRect(x + 2, y + 2, 9, 6);
        g2.fillRect(x + 4, y + 8, 5, 2);
        if (filled) {
            g2.setColor(ROSE_GLOW);
            g2.fillRect(x + 2, y + 2, 2, 2);
        }
    }

    private void paintTiledSoilBackground(Graphics2D g2, int w, int h) {
        int tile = tiledSoilTexture.getWidth();
        for (int ty = 0; ty < h; ty += tile) {
            for (int tx = 0; tx < w; tx += tile) {
                g2.drawImage(tiledSoilTexture, tx, ty, null);
            }
        }
    }

    private void paintWorldBackdropPlaceholder(Graphics2D g2, int w, int h) {
        GradientPaint sky = new GradientPaint(
                0, 0, new Color(0x1E, 0x16, 0x29), 0, h, new Color(0x36, 0x22, 0x42));
        g2.setPaint(sky);
        g2.fillRect(0, 0, w, h);
    }

    private static void drawShadowedText(Graphics2D g2, String text, int x, int y, Font font, Color color) {
        g2.setFont(font);
        g2.setColor(new Color(0x10, 0x0B, 0x14));
        g2.drawString(text, x + 2, y + 2);
        g2.setColor(color);
        g2.drawString(text, x, y);
    }

    private static BufferedImage generateTiledSoilTexture() {
        int scale = 4;
        int size = 16 * scale;
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        Random random = new Random(1337L);
        Color[] tones = {
                new Color(0x21, 0x18, 0x28),
                new Color(0x29, 0x1E, 0x32),
                new Color(0x1B, 0x13, 0x22),
                new Color(0x32, 0x24, 0x3D)
        };
        for (int py = 0; py < 16; py++) {
            for (int px = 0; px < 16; px++) {
                g.setColor(tones[random.nextInt(tones.length)]);
                g.fillRect(px * scale, py * scale, scale, scale);
            }
        }
        g.dispose();
        return image;
    }
}
