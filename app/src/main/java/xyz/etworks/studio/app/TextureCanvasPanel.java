package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.tools.TextureStudio;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.Path;
import java.util.function.Consumer;

final class TextureCanvasPanel extends JPanel {
    private final TextureStudio texture;
    private final Canvas canvas;
    private StudioTheme theme;
    private int layer = 0, brush = 4, color = 0xFFF472B6;
    private boolean normalPreview;
    private Runnable changeListener = () -> {};
    private Consumer<Graphics2D> overlayPainter = ignored -> {};
    TextureCanvasPanel(StudioTheme theme) { this(theme, new TextureStudio(128, 128)); }
    TextureCanvasPanel(StudioTheme theme, TextureStudio texture) {
        super(new BorderLayout());
        this.texture = java.util.Objects.requireNonNull(texture);
        this.theme = theme; this.canvas = new Canvas(); setBackground(Color.decode(theme.background()));
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEADING)); tools.setBackground(Color.decode(theme.surface()));
        JComboBox<String> layers = new JComboBox<>(new String[]{"Background"});
        layers.addActionListener(e -> { if (layers.getSelectedIndex() >= 0) layer = layers.getSelectedIndex(); });
        JButton add = new JButton("Add layer"); add.addActionListener(e -> { String name = "Layer " + texture.layerCount(); texture.addLayer(name, TextureStudio.BlendMode.NORMAL, 1); layers.addItem(name); layers.setSelectedIndex(texture.layerCount() - 1); canvas.repaint(); changeListener.run(); }); tools.add(add); tools.add(layers);
        JComboBox<TextureStudio.BlendMode> blend = new JComboBox<>(TextureStudio.BlendMode.values()); blend.addActionListener(e -> { texture.setLayerMode(layer, (TextureStudio.BlendMode)blend.getSelectedItem()); changeListener.run(); }); tools.add(new JLabel("Blend")); tools.add(blend);
        JSpinner size = new JSpinner(new SpinnerNumberModel(4, 1, 32, 1)); size.addChangeListener(e -> brush = (int)size.getValue()); tools.add(new JLabel("Brush")); tools.add(size);
        JCheckBox mirrorX = new JCheckBox("Mirror X"), mirrorY = new JCheckBox("Mirror Y"), wrap = new JCheckBox("Wrap (W)"), normal = new JCheckBox("Normal map");
        ActionListener mirror = e -> texture.setMirrorAxes(mirrorX.isSelected(), mirrorY.isSelected()); mirrorX.addActionListener(mirror); mirrorY.addActionListener(mirror);
        wrap.addActionListener(e -> { texture.setWrapAroundTiling(wrap.isSelected()); changeListener.run(); }); normal.addActionListener(e -> { normalPreview = normal.isSelected(); canvas.repaint(); changeListener.run(); });
        tools.add(mirrorX); tools.add(mirrorY); tools.add(wrap); tools.add(normal);
        JButton pick = new JButton("Color"); pick.addActionListener(e -> { Color chosen = JColorChooser.showDialog(this, "Brush color", new Color(color, true)); if (chosen != null) color = chosen.getRGB(); }); tools.add(pick);
        JButton export = new JButton("Export PNG"); export.addActionListener(e -> export()); tools.add(export);
        add(tools, BorderLayout.NORTH); add(canvas, BorderLayout.CENTER);
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_W, 0), "toggle-wrap");
        getActionMap().put("toggle-wrap", new AbstractAction() { public void actionPerformed(ActionEvent e) { wrap.setSelected(!wrap.isSelected()); texture.setWrapAroundTiling(wrap.isSelected()); changeListener.run(); } });
    }
    void setTheme(StudioTheme next) { theme=next; setBackground(Color.decode(next.background())); canvas.setBackground(Color.decode(next.background())); repaint(); }
    void setChangeListener(Runnable listener) { changeListener = listener == null ? () -> {} : listener; }
    void setOverlayPainter(Consumer<Graphics2D> painter) { overlayPainter = painter == null ? ignored -> {} : painter; canvas.repaint(); }
    TextureStudio texture() { return texture; }
    private void export() { JFileChooser chooser = new JFileChooser(); chooser.setSelectedFile(new java.io.File("texture.png")); if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) try { texture.exportPng(chooser.getSelectedFile().toPath()); } catch (Exception ex) { JOptionPane.showMessageDialog(this, ex.getMessage(), "PNG export failed", JOptionPane.ERROR_MESSAGE); } }
    private final class Canvas extends JPanel {
        Canvas() { setBackground(Color.decode(theme.background())); setPreferredSize(new Dimension(650, 650)); setFocusable(true); addMouseListener(new MouseAdapter() { public void mousePressed(MouseEvent e) { paintAt(e); } }); addMouseMotionListener(new MouseMotionAdapter() { public void mouseDragged(MouseEvent e) { paintAt(e); } }); }
        private void paintAt(MouseEvent e) { requestFocusInWindow(); int side = Math.min(getWidth(), getHeight()); int left = (getWidth()-side)/2, top=(getHeight()-side)/2; int x=(e.getX()-left)*texture.width()/Math.max(1,side), y=(e.getY()-top)*texture.height()/Math.max(1,side); texture.paintBrush(layer, x,y,brush,color,0.75f); repaint(); changeListener.run(); }
        protected void paintComponent(Graphics g) { super.paintComponent(g); int side = Math.min(getWidth(), getHeight()); int left=(getWidth()-side)/2, top=(getHeight()-side)/2; int[] pixels = normalPreview ? texture.generateNormalMap(4f) : texture.flatten(); java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(texture.width(),texture.height(),java.awt.image.BufferedImage.TYPE_INT_ARGB); image.setRGB(0,0,texture.width(),texture.height(),pixels,0,texture.width()); Graphics2D g2=(Graphics2D)g.create(); g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR); g2.drawImage(image,left,top,side,side,null); Graphics2D overlay=(Graphics2D)g2.create(); overlay.translate(left,top); overlay.scale(side/(double)texture.width(),side/(double)texture.height()); overlayPainter.accept(overlay); overlay.dispose(); g2.setColor(Color.decode(theme.orchid())); g2.drawRect(left,top,side,side); g2.dispose(); }
    }
}
