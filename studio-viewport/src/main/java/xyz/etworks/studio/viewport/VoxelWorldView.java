package xyz.etworks.studio.viewport;

import xyz.etworks.studio.viewport.VoxelChunkEngine.ChunkMesh;
import xyz.etworks.studio.viewport.VoxelPlayerController.RaycastHit;

import javax.swing.JPanel;
import java.awt.AWTException;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The world as the player sees it, and the controls to play in it.
 *
 * <ul>
 *   <li>Click the view to take the mouse: moving it looks around. <b>Esc</b> gives it back.</li>
 *   <li><b>W A S D</b> (or the arrow keys) walk, <b>Space</b> jumps, <b>Shift</b> runs.</li>
 *   <li><b>Left click</b> breaks the block under the crosshair, <b>right click</b> places one.</li>
 *   <li><b>1-9</b> or the mouse wheel pick the block to place. <b>H</b> hides the help.</li>
 * </ul>
 *
 * Where the mouse can't be taken (no {@link Robot}), drag with a button held to look, and click
 * without moving to break or place.
 */
public final class VoxelWorldView extends JPanel {
    /** The world to show. Called on the Swing thread. */
    public interface World {
        Collection<ChunkMesh> meshes();
        VoxelSoftwareRenderer.Camera camera();
        Optional<RaycastHit> target();
        List<VoxelSoftwareRenderer.Box> mobs();
        /** Names of the blocks in the hotbar, in order. */
        List<String> hotbarNames();
        /** RGB colours of the blocks in the hotbar. */
        int[] hotbarColors();
        int selectedSlot();
        /** One line for the corner of the screen, such as the position. */
        String statusLine();
    }

    /** What the player asks for. Called on the Swing thread. */
    public interface Actions {
        void look(float deltaYawDeg, float deltaPitchDeg);
        void breakBlock();
        void placeBlock();
        void selectSlot(int slot);
        void nextSlot(int delta);
    }

    private static final float LOOK_DEGREES_PER_PIXEL = 0.14f;
    private static final int MAX_RENDER_WIDTH = 720;

    private final VoxelSoftwareRenderer renderer = new VoxelSoftwareRenderer();
    private final Map<ChunkMesh, VoxelSoftwareRenderer.PreparedMesh> prepared = new IdentityHashMap<>();
    private final Robot robot;
    private final Cursor hiddenCursor;
    private World world;
    private Actions actions;
    private BufferedImage frame;
    private boolean captured;
    private boolean showHelp = true;
    private boolean forward, backward, left, right, jump, sprint;
    private Point dragFrom;
    private boolean dragged;
    private String stopHint = "F5 stops";
    private double frameMillis;

    public VoxelWorldView() {
        setFocusable(true);
        setBackground(new Color(0x1B1420));
        setFocusTraversalKeysEnabled(false);
        robot = createRobot();
        hiddenCursor = createHiddenCursor();

        addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) { key(e, true); }
            @Override public void keyReleased(KeyEvent e) { key(e, false); }
        });
        addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) {
                clearKeys();
                release();
            }
        });
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (robot != null && !captured) {
                    capture();           // the first click only takes the mouse
                    return;
                }
                if (captured) {
                    act(e.getButton());
                } else {
                    dragFrom = e.getPoint();
                    dragged = false;
                }
            }
            @Override public void mouseReleased(MouseEvent e) {
                if (!captured && dragFrom != null && !dragged) act(e.getButton());
                dragFrom = null;
            }
            @Override public void mouseMoved(MouseEvent e) { moved(e); }
            @Override public void mouseDragged(MouseEvent e) { moved(e); }
            @Override public void mouseWheelMoved(MouseWheelEvent e) {
                if (actions != null && e.getWheelRotation() != 0) actions.nextSlot(e.getWheelRotation() > 0 ? 1 : -1);
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    private static Robot createRobot() {
        if (GraphicsEnvironment.isHeadless() || Boolean.getBoolean("edx.studio.noMouseCapture")) return null;
        try {
            return new Robot();
        } catch (AWTException | RuntimeException unavailable) {
            return null;
        }
    }

    private static Cursor createHiddenCursor() {
        if (GraphicsEnvironment.isHeadless()) return null;
        try {
            return Toolkit.getDefaultToolkit().createCustomCursor(
                new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), new Point(0, 0), "hidden");
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Sets the world to draw and where the player's actions go; null for either stops play. */
    public void attach(World world, Actions actions) {
        this.world = world;
        this.actions = actions;
        prepared.clear();
        clearKeys();
        if (world == null) release();
        repaint();
    }

    /** The text shown for how to leave, such as "F5 stops". */
    public void setStopHint(String hint) { stopHint = hint == null ? "" : hint; }

    public boolean forward() { return forward; }
    public boolean backward() { return backward; }
    public boolean left() { return left; }
    public boolean right() { return right; }
    public boolean jump() { return jump; }
    public boolean sprint() { return sprint; }

    /** True while moving the mouse looks around. */
    public boolean mouseCaptured() { return captured; }

    /** True when this computer lets the view take the mouse; otherwise looking is by dragging. */
    public boolean canCaptureMouse() { return robot != null; }

    /** Gives the mouse back to the desktop. */
    public void release() {
        if (!captured) return;
        captured = false;
        setCursor(Cursor.getDefaultCursor());
        repaint();
    }

    private void capture() {
        if (robot == null || !isShowing()) return;
        captured = true;
        if (hiddenCursor != null) setCursor(hiddenCursor);
        recenter();
        repaint();
    }

    private void recenter() {
        Point origin = getLocationOnScreen();
        robot.mouseMove(origin.x + getWidth() / 2, origin.y + getHeight() / 2);
    }

    private void moved(MouseEvent e) {
        if (actions == null) return;
        if (captured) {
            int dx = e.getX() - getWidth() / 2, dy = e.getY() - getHeight() / 2;
            if (dx == 0 && dy == 0) return;
            look(dx, dy);
            recenter();
        } else if (dragFrom != null) {
            int dx = e.getX() - dragFrom.x, dy = e.getY() - dragFrom.y;
            if (Math.abs(dx) + Math.abs(dy) < 3 && !dragged) return;
            dragged = true;
            dragFrom = e.getPoint();
            look(dx, dy);
        }
    }

    /** Mouse right turns right and mouse up looks up (yaw grows to the left, pitch grows upward). */
    private void look(int dx, int dy) {
        actions.look(-dx * LOOK_DEGREES_PER_PIXEL, -dy * LOOK_DEGREES_PER_PIXEL);
        repaint();
    }

    private void act(int button) {
        if (actions == null) return;
        if (button == MouseEvent.BUTTON1) actions.breakBlock();
        else if (button == MouseEvent.BUTTON3) actions.placeBlock();
        repaint();
    }

    private void key(KeyEvent e, boolean down) {
        switch (e.getKeyCode()) {
            case KeyEvent.VK_W, KeyEvent.VK_UP -> forward = down;
            case KeyEvent.VK_S, KeyEvent.VK_DOWN -> backward = down;
            case KeyEvent.VK_A, KeyEvent.VK_LEFT -> left = down;
            case KeyEvent.VK_D, KeyEvent.VK_RIGHT -> right = down;
            case KeyEvent.VK_SPACE -> jump = down;
            case KeyEvent.VK_SHIFT -> sprint = down;
            case KeyEvent.VK_ESCAPE -> { if (down) release(); }
            case KeyEvent.VK_H -> { if (down) { showHelp = !showHelp; repaint(); } }
            default -> {
                int slot = e.getKeyCode() - KeyEvent.VK_1;
                if (down && slot >= 0 && slot < 9 && actions != null) {
                    actions.selectSlot(slot);
                    repaint();
                } else {
                    return;
                }
            }
        }
        e.consume();
    }

    private void clearKeys() {
        forward = backward = left = right = jump = sprint = false;
    }

    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        int w = getWidth(), h = getHeight();
        if (w < 8 || h < 8) return;
        Graphics2D g2 = (Graphics2D) g.create();
        if (world == null) {
            g2.setColor(new Color(0xFDF7FA));
            drawCentered(g2, "No world loaded", w / 2, h / 2);
            g2.dispose();
            return;
        }
        // Draw at a size the CPU keeps up with, then scale: the blocks stay crisp.
        int scale = Math.max(1, (int) Math.ceil(w / (double) MAX_RENDER_WIDTH));
        int rw = Math.max(8, w / scale), rh = Math.max(8, h / scale);
        if (frame == null || frame.getWidth() != rw || frame.getHeight() != rh) {
            frame = new BufferedImage(rw, rh, BufferedImage.TYPE_INT_RGB);
        }
        long start = System.nanoTime();
        renderer.render(((DataBufferInt) frame.getRaster().getDataBuffer()).getData(), rw, rh,
            world.camera(), meshes(), world.mobs());
        frameMillis = frameMillis * 0.9 + (System.nanoTime() - start) / 1e6 * 0.1;
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g2.drawImage(frame, 0, 0, w, h, null);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        float sx = w / (float) rw, sy = h / (float) rh;
        world.target().ifPresent(hit -> outlineBlock(g2, hit, sx, sy));
        crosshair(g2, w / 2, h / 2);
        hotbar(g2, w, h);
        status(g2, w);
        if (showHelp) help(g2);
        if (!captured) prompt(g2, w, h);
        g2.dispose();
    }

    private Collection<VoxelSoftwareRenderer.PreparedMesh> meshes() {
        Collection<ChunkMesh> current = world.meshes();
        List<VoxelSoftwareRenderer.PreparedMesh> list = new ArrayList<>(current.size());
        for (ChunkMesh mesh : current) list.add(prepared.computeIfAbsent(mesh, VoxelSoftwareRenderer::prepare));
        if (prepared.size() > current.size() * 2 + 8) {
            // forget chunks that were rebuilt or unloaded
            Map<ChunkMesh, VoxelSoftwareRenderer.PreparedMesh> keep = new IdentityHashMap<>();
            for (ChunkMesh mesh : current) keep.put(mesh, prepared.get(mesh));
            prepared.clear();
            prepared.putAll(keep);
        }
        return list;
    }

    private void outlineBlock(Graphics2D g, RaycastHit hit, float sx, float sy) {
        double e = 0.004;
        double x0 = hit.blockX() - e, y0 = hit.blockY() - e, z0 = hit.blockZ() - e;
        double x1 = hit.blockX() + 1 + e, y1 = hit.blockY() + 1 + e, z1 = hit.blockZ() + 1 + e;
        double[][] c = {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}, {x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}};
        int[][] edges = {{0, 1}, {1, 2}, {2, 3}, {3, 0}, {4, 5}, {5, 6}, {6, 7}, {7, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        for (int pass = 0; pass < 2; pass++) {
            g.setColor(pass == 0 ? new Color(0, 0, 0, 150) : new Color(0xFDF7FA));
            g.setStroke(new BasicStroke(pass == 0 ? 4f : 1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int[] edge : edges) {
                float[] s = renderer.projectSegment(c[edge[0]][0], c[edge[0]][1], c[edge[0]][2], c[edge[1]][0], c[edge[1]][1], c[edge[1]][2]);
                if (s != null) g.drawLine(Math.round(s[0] * sx), Math.round(s[1] * sy), Math.round(s[2] * sx), Math.round(s[3] * sy));
            }
        }
    }

    private static void crosshair(Graphics2D g, int cx, int cy) {
        g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(0, 0, 0, 130));
        g.drawLine(cx - 9, cy, cx + 9, cy);
        g.drawLine(cx, cy - 9, cx, cy + 9);
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(Color.WHITE);
        g.drawLine(cx - 8, cy, cx + 8, cy);
        g.drawLine(cx, cy - 8, cx, cy + 8);
    }

    private void hotbar(Graphics2D g, int w, int h) {
        List<String> names = world.hotbarNames();
        int[] colors = world.hotbarColors();
        int n = Math.min(names.size(), colors.length);
        if (n == 0) return;
        int slot = Math.clamp((w - 40) / n, 28, 52), gap = 4;
        int total = n * slot + (n - 1) * gap, x0 = (w - total) / 2, y0 = h - slot - 14;
        int selected = world.selectedSlot();
        g.setFont(getFont().deriveFont(Font.BOLD, 11f));
        for (int i = 0; i < n; i++) {
            int x = x0 + i * (slot + gap);
            g.setColor(new Color(20, 14, 26, 190));
            g.fillRoundRect(x, y0, slot, slot, 8, 8);
            g.setColor(new Color(colors[i]));
            g.fillRoundRect(x + 6, y0 + 6, slot - 12, slot - 12, 5, 5);
            g.setStroke(new BasicStroke(i == selected ? 3f : 1f));
            g.setColor(i == selected ? Color.WHITE : new Color(255, 255, 255, 70));
            g.drawRoundRect(x, y0, slot, slot, 8, 8);
            shadowed(g, String.valueOf(i + 1), x + 5, y0 + 14);
        }
        if (selected >= 0 && selected < n) {
            g.setFont(getFont().deriveFont(Font.BOLD, 14f));
            drawCentered(g, names.get(selected), w / 2, y0 - 10);
        }
    }

    private void status(Graphics2D g, int w) {
        String text = world.statusLine();
        if (text == null || text.isEmpty()) return;
        g.setFont(getFont().deriveFont(Font.PLAIN, 12f));
        int tw = g.getFontMetrics().stringWidth(text);
        shadowed(g, text, w - tw - 12, 20);
    }

    private void help(Graphics2D g) {
        String[] lines = {
            "W A S D   walk          Space   jump          Shift   run",
            "Mouse   look around",
            "Left click   break a block          Right click   place a block",
            "1-9 or wheel   choose the block to place",
            "Esc   free the mouse          " + stopHint + "          H   hide this"};
        g.setFont(getFont().deriveFont(Font.PLAIN, 13f));
        FontMetrics fm = g.getFontMetrics();
        int width = 0;
        for (String line : lines) width = Math.max(width, fm.stringWidth(line));
        int lineHeight = fm.getHeight() + 2, x = 12, y = 12;
        g.setColor(new Color(20, 14, 26, 185));
        g.fillRoundRect(x, y, width + 24, lineHeight * lines.length + 16, 12, 12);
        g.setColor(new Color(0xFDF7FA));
        for (int i = 0; i < lines.length; i++) g.drawString(lines[i], x + 12, y + 8 + fm.getAscent() + i * lineHeight);
    }

    private void prompt(Graphics2D g, int w, int h) {
        String text = robot != null ? "Click to play" : "Drag to look around  ·  click to break or place";
        g.setFont(getFont().deriveFont(Font.BOLD, 22f));
        FontMetrics fm = g.getFontMetrics();
        int tw = fm.stringWidth(text), bw = tw + 48, bh = fm.getHeight() + 24;
        int x = (w - bw) / 2, y = h / 2 + 36;
        g.setColor(new Color(20, 14, 26, 205));
        g.fillRoundRect(x, y, bw, bh, 16, 16);
        g.setColor(new Color(0xF472B6));
        g.setStroke(new BasicStroke(2f));
        g.drawRoundRect(x, y, bw, bh, 16, 16);
        g.setColor(Color.WHITE);
        g.drawString(text, x + 24, y + 12 + fm.getAscent());
    }

    private static void shadowed(Graphics2D g, String text, int x, int y) {
        g.setColor(new Color(0, 0, 0, 170));
        g.drawString(text, x + 1, y + 1);
        g.setColor(Color.WHITE);
        g.drawString(text, x, y);
    }

    private static void drawCentered(Graphics2D g, String text, int cx, int baseline) {
        shadowed(g, text, cx - g.getFontMetrics().stringWidth(text) / 2, baseline);
    }

    /** Milliseconds the CPU took to draw recent frames, averaged. */
    public double frameMillis() { return frameMillis; }
}
