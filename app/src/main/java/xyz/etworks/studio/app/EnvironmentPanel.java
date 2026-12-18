package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.viewport.EnvironmentSettings;
import xyz.etworks.studio.viewport.HdriLoader;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.function.Consumer;

/** RBI Atmos, custom HDRI/cubemap, fog, weather, and post-processing controls. */
final class EnvironmentPanel extends JPanel {
    private final JComboBox<EnvironmentSettings.SkyMode> sky = new JComboBox<>(EnvironmentSettings.SkyMode.values());
    private final JComboBox<EnvironmentSettings.Weather> weather = new JComboBox<>(EnvironmentSettings.Weather.values());
    private final JSlider time = new JSlider(0, 1439, 376);
    private final JSlider exposure = new JSlider(0, 400, 100);
    private final JSlider rotation = new JSlider(0, 360, 0);
    private final JSlider fog = new JSlider(0, 100, 0);
    private final JSlider fogHeight = new JSlider(-50, 150, 0);
    private final JSlider clouds = new JSlider(0, 100, 25);
    private final JSlider cloudSpeed = new JSlider(0, 50, 10);
    private final JSlider bloom = new JSlider(0, 160, 40);
    private final JSlider bloomThreshold = new JSlider(0, 300, 100);
    private final JSlider ao = new JSlider(0, 100, 35);
    private final JSlider vignette = new JSlider(0, 100, 10);
    private final JCheckBox aces = new JCheckBox("ACES Filmic Tone Mapping", true);
    private final JLabel timeLabel = new JLabel();
    private final JLabel cubemapLabel = new JLabel("Procedural RBI Atmos (no HDRI loaded)");
    private String zenithHex = "#372A58";
    private String horizonHex = "#E8A777";
    private String tintHex = "#FFFFFF";
    private String cubemapPath = "";
    private HdriLoader.EnvironmentMap loadedHdri;
    private final Path sceneFile;
    private final Consumer<EnvironmentSettings> changed;
    private final Gradient gradient = new Gradient();
    private StudioTheme theme;
    private EnvironmentSettings settings = EnvironmentSettings.defaults();

    EnvironmentPanel(Path project, StudioTheme theme, Consumer<EnvironmentSettings> changed) {
        super(new BorderLayout(8, 8));
        this.sceneFile = project.resolve("scenes/main_world.rbis");
        this.theme = theme;
        this.changed = changed == null ? ignored -> {} : changed;

        JPanel controls = new JPanel(new GridLayout(0, 4, 8, 6));
        controls.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        controls.add(new JLabel("Sky mode")); controls.add(sky);
        controls.add(new JLabel("Weather")); controls.add(weather);
        controls.add(new JLabel("Time of day")); controls.add(timeLabel);
        controls.add(new JLabel("Time scrubber")); controls.add(time);
        controls.add(new JLabel("Exposure")); controls.add(exposure);
        controls.add(new JLabel("Sky rotation")); controls.add(rotation);
        controls.add(new JLabel("Fog density")); controls.add(fog);
        controls.add(new JLabel("Fog height")); controls.add(fogHeight);
        controls.add(new JLabel("Cloud density")); controls.add(clouds);
        controls.add(new JLabel("Cloud speed")); controls.add(cloudSpeed);
        controls.add(new JLabel("Bloom intensity")); controls.add(bloom);
        controls.add(new JLabel("Bloom threshold")); controls.add(bloomThreshold);
        controls.add(new JLabel("Ambient occlusion")); controls.add(ao);
        controls.add(new JLabel("Vignette")); controls.add(vignette);

        JButton zenithBtn = colorButton("Zenith Color", () -> zenithHex, c -> zenithHex = c);
        JButton horizonBtn = colorButton("Horizon Color", () -> horizonHex, c -> horizonHex = c);
        JButton tintBtn = colorButton("Tint Color", () -> tintHex, c -> tintHex = c);
        JButton loadHdri = new JButton("Load HDRI / Cubemap…");
        loadHdri.addActionListener(e -> chooseHdri());
        JButton save = new JButton("Save Environment to Scene");
        save.addActionListener(e -> save());

        controls.add(zenithBtn); controls.add(horizonBtn);
        controls.add(tintBtn); controls.add(aces);
        controls.add(loadHdri); controls.add(cubemapLabel);
        controls.add(save); controls.add(new JLabel());

        add(new JScrollPane(controls), BorderLayout.NORTH);
        gradient.setPreferredSize(new Dimension(400, 180));
        add(gradient, BorderLayout.CENTER);

        for (JSlider s : new JSlider[]{time, exposure, rotation, fog, fogHeight, clouds, cloudSpeed, bloom, bloomThreshold, ao, vignette}) {
            s.addChangeListener(e -> update());
        }
        sky.addActionListener(e -> update());
        weather.addActionListener(e -> update());
        aces.addActionListener(e -> update());
        setTheme(theme);
        update();
    }

    private JButton colorButton(String title, java.util.function.Supplier<String> getter, Consumer<String> setter) {
        JButton btn = new JButton(title);
        btn.addActionListener(e -> {
            Color chosen = JColorChooser.showDialog(this, title, Color.decode(getter.get()));
            if (chosen != null) {
                setter.accept(String.format("#%02X%02X%02X", chosen.getRed(), chosen.getGreen(), chosen.getBlue()));
                update();
            }
        });
        return btn;
    }

    private void chooseHdri() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("HDRI / Skybox (.hdr, .png, .jpg)", "hdr", "png", "jpg", "jpeg"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path chosen = chooser.getSelectedFile().toPath();
        try {
            loadedHdri = new HdriLoader().load(chosen);
            cubemapPath = chosen.toString();
            cubemapLabel.setText(loadedHdri.sourceName() + " (" + loadedHdri.width() + "×" + loadedHdri.height() + ")");
            sky.setSelectedItem(EnvironmentSettings.SkyMode.CUSTOM_CUBEMAP);
            update();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not load HDRI: " + ex.getMessage(), "HDRI Load Failed", JOptionPane.ERROR_MESSAGE);
        }
    }

    EnvironmentSettings settings() { return settings; }

    void setTheme(StudioTheme value) {
        theme = value;
        StudioLookAndFeel.styleHierarchy(this, value);
        gradient.repaint();
        repaint();
    }

    private void update() {
        int min = time.getValue();
        timeLabel.setText(String.format("%02d:%02d", min / 60, min % 60));
        settings = new EnvironmentSettings(
            (EnvironmentSettings.SkyMode) sky.getSelectedItem(),
            min,
            zenithHex,
            horizonHex,
            exposure.getValue() / 100f,
            rotation.getValue(),
            tintHex,
            fog.getValue() / 100f,
            fogHeight.getValue(),
            clouds.getValue() / 100f,
            cloudSpeed.getValue() / 10f,
            (EnvironmentSettings.Weather) weather.getSelectedItem(),
            bloom.getValue() / 10f,
            bloomThreshold.getValue() / 100f,
            aces.isSelected(),
            ao.getValue() / 100f,
            vignette.getValue() / 100f,
            cubemapPath
        );
        gradient.repaint();
        changed.accept(settings);
    }

    private void save() {
        try {
            settings.saveToScene(sceneFile);
            JOptionPane.showMessageDialog(this, "Environment saved in " + sceneFile.getFileName(), "Environment saved", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Could not save environment: " + e.getMessage(), "Save failed", JOptionPane.ERROR_MESSAGE);
        }
    }

    private final class Gradient extends JPanel {
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            if (settings.skyMode() == EnvironmentSettings.SkyMode.CUSTOM_CUBEMAP && loadedHdri != null) {
                for (int y = 0; y < h; y += 2) {
                    float elev = 1f - (y / (float) Math.max(1, h));
                    float[] rgb = loadedHdri.sampleDirection(0.4f, elev * 2f - 0.5f, 0.8f, settings.rotationDegrees(), settings.exposure());
                    rgb = settings.applyPostProcessing(rgb);
                    g2.setColor(new Color(rgb[0], rgb[1], rgb[2]));
                    g2.fillRect(0, y, w, 2);
                }
            } else {
                float[] a = settings.horizonRgb(), b = settings.zenithRgb();
                Color horizon = new Color(a[0], a[1], a[2]), zenith = new Color(b[0], b[1], b[2]);
                g2.setPaint(new GradientPaint(0, 0, zenith, 0, h, horizon));
                g2.fillRect(0, 0, w, h);
            }
            if (settings.isNight()) {
                g2.setColor(new Color(255, 255, 255, 160));
                for (int i = 0; i < 24; i++) {
                    int sx = (i * 73 + 19) % Math.max(1, w);
                    int sy = (i * 41 + 11) % Math.max(1, h / 2);
                    g2.fillOval(sx, sy, 2, 2);
                }
            }
            double t = settings.minuteOfDay() / 1440.0;
            int discX = (int) (w * t);
            int discY = Math.max(20, h - 30 - (int) (Math.sin(t * Math.PI) * (h - 55)));
            g2.setColor(settings.isNight() ? new Color(0xE2, 0xE8, 0xF0) : new Color(0xFD, 0xE6, 0x8A));
            g2.fillOval(discX - 16, discY - 16, 32, 32);

            if (settings.weather() != EnvironmentSettings.Weather.CLEAR) {
                g2.setColor(switch (settings.weather()) {
                    case RAIN -> new Color(0x93, 0xC5, 0xFD, 180);
                    case SNOW -> new Color(0xFF, 0xFF, 0xFF, 200);
                    case ROSE_PETALS -> new Color(0xF4, 0x72, 0xB6, 210);
                    case CLEAR -> Color.WHITE;
                });
                for (int i = 0; i < 36; i++) {
                    int px = (i * 53 + 17) % Math.max(1, w);
                    int py = (i * 29 + 13) % Math.max(1, h);
                    if (settings.weather() == EnvironmentSettings.Weather.RAIN) g2.drawLine(px, py, px - 4, py + 12);
                    else g2.fillOval(px, py, 5, 5);
                }
            }
            g2.setColor(Color.WHITE);
            g2.drawString("RBI Atmos · " + settings.skyMode() + " · " + settings.weather()
                + (settings.acesToneMapping() ? " · ACES" : ""), 12, 20);
            g2.dispose();
        }
    }
}
