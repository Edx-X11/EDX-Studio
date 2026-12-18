package xyz.etworks.studio.viewport;

import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.data.FirstGameRuntime;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Swing host that selects a real OpenGL core canvas or a clearly labeled CPU fallback. */
public final class ViewportWidget extends JPanel {
    public enum ShadingMode { WIREFRAME, SHADED, LIT_GI }
    public enum GizmoMode { MOVE, ROTATE, SCALE }

    /** Minimal input seam for headless voxel gameplay controllers. */
    public interface VoxelInput {
        void onLook(float deltaYaw, float deltaPitch);
        void onPrimary();
        void onSecondary();
    }

    private final JPanel renderHost = new JPanel(new BorderLayout());
    private final JLabel hud = new JLabel("Stopped", SwingConstants.CENTER);
    private final Consumer<String> log;
    private final Consumer<Integer> selection;
    private ViewportRenderer renderer;
    private SoftwarePreview softwarePreview;
    private Timer frameTimer;
    private StudioTheme theme;
    private List<String> entities = List.of("Terrain", "Rose Shrine", "Village Anvil", "Player");
    private int selected;
    private EnvironmentSettings environment = EnvironmentSettings.defaults();
    private ShadingMode shadingMode = ShadingMode.LIT_GI;
    private GizmoMode gizmoMode = GizmoMode.MOVE;
    private boolean showSkybox = true;
    private boolean showGrid = true;
    private boolean showProbes = true;
    private boolean gridSnap;
    private BakeryLightmapper.Result latestBake;
    private volatile VoxelInput voxelInput;
    private volatile boolean voxelPlayMode;
    private boolean voxelDragging;
    private int lastVoxelX, lastVoxelY;

    public ViewportWidget(StudioTheme theme, Consumer<String> log, Consumer<Integer> selection) {
        super(new BorderLayout());
        this.theme = theme;
        this.log = log == null ? ignored -> {} : log;
        this.selection = selection == null ? ignored -> {} : selection;
        renderHost.setBackground(Color.decode(theme.background()));
        JLabel legend = new JLabel("Right-drag: orbit · WASD: fly · Middle-drag: pan · Wheel: zoom · Click: select · Q: quick actions", SwingConstants.CENTER);
        legend.setForeground(Color.decode(theme.text()));
        legend.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        hud.setOpaque(true);
        hud.setBackground(Color.decode(theme.surface()));
        hud.setForeground(Color.decode(theme.text()));
        add(legend, BorderLayout.NORTH);
        add(renderHost, BorderLayout.CENTER);
        add(hud, BorderLayout.SOUTH);
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (!voxelPlayMode || voxelInput == null) return;
                requestFocusInWindow();
                lastVoxelX = e.getX();
                lastVoxelY = e.getY();
                voxelDragging = true;
                if (e.getButton() == MouseEvent.BUTTON1) voxelInput.onPrimary();
                if (e.getButton() == MouseEvent.BUTTON3) voxelInput.onSecondary();
            }
            @Override public void mouseReleased(MouseEvent e) { voxelDragging = false; }
        });
        addMouseMotionListener(new MouseMotionAdapter() {
            @Override public void mouseDragged(MouseEvent e) {
                if (!voxelPlayMode || !voxelDragging || voxelInput == null) return;
                float dx = e.getX() - lastVoxelX;
                float dy = e.getY() - lastVoxelY;
                lastVoxelX = e.getX();
                lastVoxelY = e.getY();
                voxelInput.onLook(dx * 0.25f, -dy * 0.25f);
            }
        });
        try {
            renderer = new ViewportRenderer(this.selection);
            renderer.setEntities(entities);
            renderHost.add(renderer, BorderLayout.CENTER);
            frameTimer = new Timer(16, e -> renderFrame());
            frameTimer.start();
            this.log.accept("OpenGL 3.3 core viewport requested; Vulkan capabilities are reported separately.");
        } catch (Exception | LinkageError failure) {
            installSoftwareFallback("OpenGL unavailable: " + safeMessage(failure));
        }
    }

    public void setEntities(List<String> value) {
        if (value != null && !value.isEmpty()) {
            entities = List.copyOf(value);
            if (renderer != null) renderer.setEntities(entities);
            if (softwarePreview != null) softwarePreview.repaint();
        }
    }

    public void setHud(FirstGameRuntime.Snapshot runtime, double fps) {
        String text = String.format("%s  |  %02d:%02d  |  %s  |  HP %d  |  Score %d  |  Tick %d  |  %.0f FPS",
            runtime.playing() ? "PLAY" : "STOPPED", runtime.gameMinute() / 60, runtime.gameMinute() % 60,
            runtime.biome(), runtime.playerHp(), runtime.score(), runtime.ticks(), fps);
        hud.setText(text);
        if (renderer != null) {
            renderer.setHud(text);
            renderer.setOrbitPhase(runtime.gameMinute() * ((float) Math.PI * 2 / 1440f));
        }
        renderHost.repaint();
    }

    public void applyLightmap(BakeryLightmapper.Result result) {
        latestBake = result;
        if (renderer != null) renderer.applyLightmap(result);
        renderHost.repaint();
    }

    public void setMovementInput(BiConsumer<Float, Float> listener) {
        if (renderer != null) renderer.setMovementInput(listener);
    }

    /** Enables first-person input routing; passing null exits voxel play mode. */
    public void setVoxelInput(VoxelInput listener, boolean enabled) {
        voxelInput = enabled ? listener : null;
        voxelPlayMode = enabled && listener != null;
        voxelDragging = false;
        if (renderer != null) renderer.setVoxelPlayMode(voxelPlayMode);
        if (softwarePreview != null) softwarePreview.repaint();
    }

    public void setVoxelHud(String value) {
        String text = value == null ? "" : value;
        hud.setText(text);
        if (renderer != null) renderer.setHud(text);
        renderHost.repaint();
    }

    public void setSceneBackground(String color) {
        if (renderer != null) renderer.setSceneBackground(color);
        renderHost.repaint();
    }

    public void setEnvironment(EnvironmentSettings value) {
        if (value == null) return;
        environment = value;
        if (renderer != null) renderer.setEnvironment(value);
        renderHost.repaint();
    }

    public void setShadingMode(ShadingMode mode) {
        if (mode == null) return;
        shadingMode = mode;
        if (renderer != null) renderer.setShadingMode(mode);
        renderHost.repaint();
    }

    public ShadingMode shadingMode() { return shadingMode; }

    public void setGizmoMode(GizmoMode mode) {
        if (mode == null) return;
        gizmoMode = mode;
        if (renderer != null) renderer.setGizmoMode(mode);
        renderHost.repaint();
    }

    public GizmoMode gizmoMode() { return gizmoMode; }
    public void setShowSkybox(boolean value) { showSkybox = value; if (renderer != null) renderer.setShowSkybox(value); renderHost.repaint(); }
    public void setShowGrid(boolean value) { showGrid = value; if (renderer != null) renderer.setShowGrid(value); renderHost.repaint(); }
    public void setShowProbes(boolean value) { showProbes = value; if (renderer != null) renderer.setShowProbes(value); renderHost.repaint(); }
    public void setGridSnap(boolean value) { gridSnap = value; if (renderer != null) renderer.setGridSnap(value); renderHost.repaint(); }
    public void setFlySpeed(float speed) { if (renderer != null) renderer.setFlySpeed(speed); }

    public void setTheme(StudioTheme value) {
        theme = value;
        setBackground(Color.decode(value.background()));
        renderHost.setBackground(Color.decode(value.background()));
        hud.setBackground(Color.decode(value.surface()));
        hud.setForeground(Color.decode(value.text()));
        repaint();
    }

    public void stop() {
        if (frameTimer != null) frameTimer.stop();
        if (renderer != null) try { renderer.disposeCanvas(); } catch (RuntimeException ignored) { }
    }

    private void renderFrame() {
        if (renderer == null || !renderer.isDisplayable()) return;
        try {
            renderer.render();
        } catch (RuntimeException | LinkageError failure) {
            if (frameTimer != null) frameTimer.stop();
            installSoftwareFallback("OpenGL context failed: " + safeMessage(failure));
        }
    }

    private void installSoftwareFallback(String reason) {
        if (frameTimer != null) frameTimer.stop();
        if (renderer != null) {
            renderHost.remove(renderer);
            renderer = null;
        }
        softwarePreview = new SoftwarePreview();
        renderHost.add(softwarePreview, BorderLayout.CENTER);
        renderHost.revalidate();
        renderHost.repaint();
        log.accept(reason + "; using deterministic CPU scene preview.");
    }

    private static String safeMessage(Throwable t) {
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }

    private final class SoftwarePreview extends JPanel {
        SoftwarePreview() {
            setBackground(Color.decode(theme.background()));
            addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1) {
                        selected = (selected + 1) % entities.size();
                        selection.accept(selected);
                        repaint();
                    }
                }
            });
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight(), horizon = h / 2;
            if (showSkybox) {
                float[] z = environment.zenithRgb(), hor = environment.horizonRgb();
                g2.setPaint(new GradientPaint(0, 0, new Color(z[0], z[1], z[2]), 0, horizon, new Color(hor[0], hor[1], hor[2])));
            } else {
                g2.setColor(Color.decode("#120F17"));
            }
            g2.fillRect(0, 0, w, horizon);

            if (showSkybox) {
                double t = environment.minuteOfDay() / 1440.0;
                int sx = (int) (w * t);
                int sy = Math.max(18, horizon - (int) (Math.sin(t * Math.PI) * (horizon - 28)));
                g2.setColor(environment.isNight() ? new Color(0xE2, 0xE8, 0xF0) : new Color(0xFD, 0xE6, 0x8A));
                g2.fillOval(sx - 14, sy - 14, 28, 28);
            }

            g2.setColor(Color.decode("#35283D"));
            g2.fillRect(0, horizon, w, h - horizon);
            if (showGrid) {
                g2.setColor(Color.decode("#59436A"));
                for (int i = -12; i <= 12; i++) {
                    int x = w / 2 + i * w / 36;
                    g2.drawLine(w / 2, horizon, x, h);
                }
                for (int y = horizon; y < h; y += Math.max(12, (y - horizon) / 4)) g2.drawLine(0, y, w, y);
            }
            drawDiamond(g2, w / 2 - 42, horizon - 16, selected == 1);
            drawBlock(g2, w / 2 + 54, horizon + 2, selected == 2);
            drawBlock(g2, w / 2 - 8, horizon + 44, selected == 3);
            drawGizmo(g2, selected == 1 ? w / 2 - 42 : selected == 2 ? w / 2 + 75 : w / 2 + 13,
                selected == 1 ? horizon - 16 : selected == 2 ? horizon + 17 : horizon + 59);
            if (showProbes && latestBake != null && !latestBake.probes().isEmpty()) {
                g2.setColor(Color.decode(theme.orchid()));
                for (int i = 0; i < Math.min(8, latestBake.probes().size()); i++) {
                    g2.fillOval(36 + i * 28, horizon + 18, 8, 8);
                }
            }
            g2.setColor(Color.decode(theme.accent()));
            g2.drawString("CPU scene preview · " + shadingMode + " · Gizmo: " + gizmoMode + (gridSnap ? " · Snap" : ""), 12, 20);
            g2.dispose();
        }

        private void drawGizmo(Graphics2D g, int cx, int cy) {
            g.setStroke(new BasicStroke(2f));
            g.setColor(new Color(0xEF, 0x6A, 0x74));
            g.drawLine(cx, cy, cx + 24, cy);
            g.setColor(new Color(0x63, 0xC9, 0x87));
            g.drawLine(cx, cy, cx, cy - 24);
            g.setColor(new Color(0x69, 0xA9, 0xF5));
            g.drawLine(cx, cy, cx - 16, cy + 14);
        }

        private void drawDiamond(Graphics2D g, int x, int y, boolean active) {
            Polygon p = new Polygon(new int[]{x, x + 26, x, x - 26}, new int[]{y - 44, y, y + 44, y}, 4);
            if (shadingMode != ShadingMode.WIREFRAME) {
                g.setColor(active ? Color.decode("#F472B6") : Color.decode("#C084FC"));
                g.fillPolygon(p);
            }
            g.setColor(Color.decode("#FDF7FA"));
            g.drawPolygon(p);
        }

        private void drawBlock(Graphics2D g, int x, int y, boolean active) {
            if (shadingMode != ShadingMode.WIREFRAME) {
                g.setColor(active ? Color.decode("#F472B6") : Color.decode("#98744B"));
                g.fillRect(x, y, 42, 30);
            }
            g.setColor(Color.decode("#FDF7FA"));
            g.drawRect(x, y, 42, 30);
        }
    }
}
