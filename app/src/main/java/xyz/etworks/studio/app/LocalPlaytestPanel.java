package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.tools.LocalMultiplayerHarness;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.List;

/** Headless-safe local split-screen simulation with two independent client views and authoritative @server ticks. */
final class LocalPlaytestPanel extends JPanel implements AutoCloseable {
    private final LocalMultiplayerHarness harness = new LocalMultiplayerHarness();
    private final ClientView[] views = {new ClientView(0), new ClientView(1)};
    private final JSlider latency = new JSlider(0, 150, 0);
    private final JLabel latencyLabel = new JLabel("Simulated latency: 0 ms");
    private final Timer timer = new Timer(50, e -> tick());
    private StudioTheme theme;

    LocalPlaytestPanel(StudioTheme theme) {
        super(new BorderLayout(8, 8));
        this.theme = theme;
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEADING));
        JButton start = new JButton("Start 2 Player Test");
        start.addActionListener(e -> start());
        JButton stop = new JButton("Stop");
        stop.addActionListener(e -> { timer.stop(); harness.stop(); tick(); });
        latency.setPreferredSize(new Dimension(180, 32));
        latency.addChangeListener(e -> {
            harness.setLatencyMillis(latency.getValue());
            latencyLabel.setText("Simulated latency: " + latency.getValue() + " ms");
        });
        controls.add(start);
        controls.add(stop);
        controls.add(latencyLabel);
        controls.add(latency);
        controls.add(new JLabel("P1: WASD / Click · P2: Arrows / Click"));
        add(controls, BorderLayout.NORTH);

        JPanel clients = new JPanel(new GridLayout(1, 2, 8, 0));
        clients.add(views[0]);
        clients.add(views[1]);
        add(clients, BorderLayout.CENTER);
        setTheme(theme);
        tick();
    }

    void start() {
        harness.start();
        timer.start();
        tick();
    }

    void setTheme(StudioTheme value) {
        theme = value;
        StudioLookAndFeel.styleHierarchy(this, value);
        for (ClientView view : views) view.repaint();
    }

    @Override public void close() {
        timer.stop();
        harness.close();
    }

    private void tick() {
        List<LocalMultiplayerHarness.ClientSnapshot> snapshots = harness.running()
            ? harness.tick()
            : harness.snapshots();
        for (int i = 0; i < 2; i++) views[i].setSnapshot(snapshots.get(i));
    }

    private final class ClientView extends JPanel {
        private final int player;
        private LocalMultiplayerHarness.ClientSnapshot snapshot;

        ClientView(int player) {
            this.player = player;
            setPreferredSize(new Dimension(360, 400));
            setFocusable(true);
            addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
                @Override public void mouseMoved(java.awt.event.MouseEvent e) {
                    if (snapshot != null) {
                        harness.rotateCamera(player, (float) e.getX() / Math.max(1, getWidth()) * (float) (Math.PI * 2));
                    }
                }
            });
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                    requestFocusInWindow();
                    harness.submitMove(player, e.getButton() == 1 ? 1 : -1, 0);
                }
            });
            addKeyListener(new KeyAdapter() {
                @Override public void keyPressed(KeyEvent e) {
                    if (!harness.running()) return;
                    if (player == 0) {
                        if (e.getKeyCode() == KeyEvent.VK_W) harness.submitMove(0, 0, -1);
                        else if (e.getKeyCode() == KeyEvent.VK_S) harness.submitMove(0, 0, 1);
                        else if (e.getKeyCode() == KeyEvent.VK_A) harness.submitMove(0, -1, 0);
                        else if (e.getKeyCode() == KeyEvent.VK_D) harness.submitMove(0, 1, 0);
                    } else {
                        if (e.getKeyCode() == KeyEvent.VK_UP) harness.submitMove(1, 0, -1);
                        else if (e.getKeyCode() == KeyEvent.VK_DOWN) harness.submitMove(1, 0, 1);
                        else if (e.getKeyCode() == KeyEvent.VK_LEFT) harness.submitMove(1, -1, 0);
                        else if (e.getKeyCode() == KeyEvent.VK_RIGHT) harness.submitMove(1, 1, 0);
                    }
                }
            });
        }

        void setSnapshot(LocalMultiplayerHarness.ClientSnapshot value) {
            snapshot = value;
            repaint();
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            int w = getWidth(), h = getHeight();
            g.setColor(Color.decode(theme.surface()));
            g.fillRect(0, 0, w, h);
            g.setColor(Color.decode(theme.text()));
            g.drawString("Player " + (player + 1) + " · camera yaw "
                + String.format(java.util.Locale.ROOT, "%.2f", snapshot == null ? 0 : snapshot.cameraYaw()), 12, 20);
            g.setColor(Color.decode(theme.orchid()));
            for (int x = w / 2 - 60; x < w; x += 30) g.drawLine(x, h / 2, x, h);
            for (int y = h / 2; y < h; y += 28) g.drawLine(0, y, w, y);
            g.setColor(Color.decode(player == 0 ? theme.accent() : theme.orchid()));
            int px = w / 2 + (int) ((snapshot == null ? 0 : snapshot.x()) * 15);
            int py = h / 2 + (int) ((snapshot == null ? 0 : snapshot.z()) * 15);
            g.fillOval(px - 8, py - 8, 16, 16);
            g.setColor(Color.decode(theme.text()));
            g.drawString(snapshot == null ? "Stopped" : snapshot.hud() + " · " + snapshot.latencyMillis() + " ms", 12, h - 14);
            g.dispose();
        }
    }
}
