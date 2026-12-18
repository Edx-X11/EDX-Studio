package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.crate.CrateProjectManager;
import xyz.etworks.studio.tools.CuboidModeler;
import xyz.etworks.studio.viewport.ModelPreviewPanel;
import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Workspace 3 cuboid/bone editor with a shared UV texture and CPU mesh preview. */
final class CuboidWorkspacePanel extends JPanel {
    private record TreeRef(String id, boolean group, String name) {
        @Override public String toString() { return name; }
    }
    private final CuboidModeler model = new CuboidModeler();
    private final ModelPreviewPanel preview = new ModelPreviewPanel();
    private final TextureCanvasPanel uvCanvas;
    private final JTree tree = new JTree();
    private final JSpinner[] transform = new JSpinner[9];
    private final JCheckBox[] mirrors = {new JCheckBox("Mirror X"), new JCheckBox("Mirror Y"), new JCheckBox("Mirror Z")};
    private final JSpinner[] arrayOffset = new JSpinner[3];
    private final JSpinner arrayCount = new JSpinner(new SpinnerNumberModel(1, 1, 32, 1));
    private final JLabel selectionLabel = new JLabel("Select a cuboid to edit");
    private final Path projectPath;
    private final Consumer<String> log;
    private StudioTheme theme;
    private String selectedCuboid;
    private boolean updating;

    CuboidWorkspacePanel(Path projectPath, StudioTheme theme, Consumer<String> log) {
        super(new BorderLayout(6, 6));
        this.projectPath = projectPath; this.theme = theme;
        this.log = log == null ? ignored -> {} : log;
        String cube = model.addCuboid("Cube", "root", new CuboidModeler.Vec3(4, 4, 4), new CuboidModeler.Vec3(8, 8, 8));
        selectedCuboid = cube;
        uvCanvas = new TextureCanvasPanel(theme, model.texture());
        uvCanvas.setChangeListener(this::refreshPreview);
        uvCanvas.setOverlayPainter(this::paintUvGuides);
        buildUi();
        rebuildTree();
        selectCuboid(cube);
        setTheme(theme);
        refreshPreview();
    }

    TextureCanvasPanel textureCanvas() { return uvCanvas; }
    void setTheme(StudioTheme value) {
        theme = value; setBackground(Color.decode(value.background()));
        StudioLookAndFeel.styleHierarchy(this, value);
        StudioLookAndFeel.style(tree, value);
        preview.setTheme(value); uvCanvas.setTheme(value);
        repaint();
    }

    private void buildUi() {
        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 4));
        JButton addBone = new JButton("+ Bone / Group"); addBone.addActionListener(e -> addGroup());
        JButton addCube = new JButton("+ Cuboid"); addCube.addActionListener(e -> addCuboid());
        JButton pack = new JButton("Export .rbimesh + .rbicrate"); pack.addActionListener(e -> exportCrate());
        JButton block = new JButton("Minecraft Block JSON"); block.addActionListener(e -> exportMinecraft(false));
        JButton entity = new JButton("Minecraft Entity JSON"); entity.addActionListener(e -> exportMinecraft(true));
        toolbar.add(addBone); toolbar.add(addCube);
        for (JCheckBox mirror : mirrors) {
            mirror.addActionListener(e -> updateModifiers());
            toolbar.add(mirror);
        }
        toolbar.add(new JLabel("Array")); toolbar.add(arrayCount);
        for (int i = 0; i < arrayOffset.length; i++) {
            arrayOffset[i] = new JSpinner(new SpinnerNumberModel(i == 0 ? 1.0 : 0.0, -64.0, 64.0, 1.0));
            arrayOffset[i].addChangeListener(e -> updateModifiers());
        }
        toolbar.add(new JLabel("Δ")); for (JSpinner offset : arrayOffset) toolbar.add(offset);
        arrayCount.addChangeListener(e -> updateModifiers());
        toolbar.add(pack); toolbar.add(block); toolbar.add(entity);

        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Model");
        tree.setRootVisible(true); tree.setShowsRootHandles(true);
        tree.addTreeSelectionListener(e -> {
            Object last = tree.getLastSelectedPathComponent();
            if (last instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof TreeRef ref) {
                if (ref.group()) { selectedCuboid = null; selectionLabel.setText("Bone: " + ref.name()); }
                else selectCuboid(ref.id());
            }
        });
        JPanel treePanel = new JPanel(new BorderLayout());
        treePanel.add(new JScrollPane(tree), BorderLayout.CENTER);
        JSplitPane previewAndUv = new JSplitPane(JSplitPane.VERTICAL_SPLIT, preview, uvCanvas);
        previewAndUv.setResizeWeight(.54); previewAndUv.setDividerSize(6);
        JSplitPane content = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, treePanel, previewAndUv);
        content.setResizeWeight(.2); content.setDividerSize(6);
        JPanel inspector = buildInspector();
        add(toolbar, BorderLayout.NORTH); add(content, BorderLayout.CENTER); add(inspector, BorderLayout.SOUTH);
        setPreferredSize(new Dimension(900, 650));
    }

    private JPanel buildInspector() {
        JPanel panel = new JPanel(new BorderLayout(8, 4));
        selectionLabel.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        panel.add(selectionLabel, BorderLayout.NORTH);
        JPanel grid = new JPanel(new GridLayout(3, 7, 5, 3));
        grid.add(new JLabel("")); grid.add(axis("X", new Color(0xEF, 0x6A, 0x74)));
        grid.add(axis("Y", new Color(0x63, 0xC9, 0x87))); grid.add(axis("Z", new Color(0x69, 0xA9, 0xF5)));
        grid.add(new JLabel("")); grid.add(new JLabel("")); grid.add(new JLabel(""));
        String[] labels = {"Origin", "Origin", "Origin", "Size", "Size", "Size", "Rotation", "Rotation", "Rotation"};
        for (int i = 0; i < transform.length; i++) {
            double initial = i >= 3 && i < 6 ? 8 : 0;
            double min = i >= 3 && i < 6 ? .1 : -512;
            transform[i] = new JSpinner(new SpinnerNumberModel(initial, min, 512.0, i >= 6 ? 5.0 : 1.0));
            final int index = i;
            transform[i].addChangeListener(e -> applyTransform());
            if (i % 3 == 0) grid.add(new JLabel(labels[i]));
            grid.add(transform[i]);
        }
        panel.add(grid, BorderLayout.CENTER);
        return panel;
    }

    private JLabel axis(String text, Color color) {
        JLabel label = new JLabel(text, SwingConstants.CENTER); label.setForeground(color); label.setFont(label.getFont().deriveFont(Font.BOLD)); return label;
    }
    private void addGroup() {
        TreeRef ref = selectedRef();
        String parent = ref == null ? "root" : ref.group() ? ref.id() : model.cuboids().stream()
            .filter(c -> c.id().equals(ref.id())).map(CuboidModeler.Cuboid::groupId).findFirst().orElse("root");
        String id = model.addGroup("Bone " + model.groups().size(), parent, new CuboidModeler.Vec3(0, 0, 0));
        rebuildTree(); selectNode(id, true); log.accept("Added model bone group.");
    }
    private void addCuboid() {
        TreeRef ref = selectedRef();
        String group = ref == null ? "root" : ref.group() ? ref.id() : model.cuboids().stream()
            .filter(c -> c.id().equals(ref.id())).map(CuboidModeler.Cuboid::groupId).findFirst().orElse("root");
        String id = model.addCuboid("Cuboid " + model.cuboids().size(), group,
            new CuboidModeler.Vec3(4, 4, 4), new CuboidModeler.Vec3(4, 4, 4));
        rebuildTree(); selectCuboid(id); refreshPreview(); log.accept("Added a cuboid.");
    }
    private void selectCuboid(String id) {
        selectedCuboid = id;
        CuboidModeler.Cuboid cuboid = model.cuboids().stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
        if (cuboid == null) return;
        selectionLabel.setText("Cuboid: " + cuboid.name() + " · " + cuboid.groupId());
        double[] values = {cuboid.origin().x(), cuboid.origin().y(), cuboid.origin().z(),
            cuboid.size().x(), cuboid.size().y(), cuboid.size().z(),
            cuboid.rotation().x(), cuboid.rotation().y(), cuboid.rotation().z()};
        updating = true;
        for (int i = 0; i < values.length; i++) transform[i].setValue(values[i]);
        updating = false;
        selectNode(id, false);
    }
    private void applyTransform() {
        if (updating || selectedCuboid == null) return;
        model.updateCuboid(selectedCuboid,
            new CuboidModeler.Vec3(number(0), number(1), number(2)),
            new CuboidModeler.Vec3(number(3), number(4), number(5)),
            new CuboidModeler.Vec3(number(6), number(7), number(8)));
        rebuildTree(); refreshPreview();
    }
    private double number(int index) { return ((Number)transform[index].getValue()).doubleValue(); }
    private void updateModifiers() {
        model.setMirrorAxes(mirrors[0].isSelected(), mirrors[1].isSelected(), mirrors[2].isSelected());
        model.setArrayModifier((Integer)arrayCount.getValue(), new CuboidModeler.Vec3(
            ((Number)arrayOffset[0].getValue()).doubleValue(),
            ((Number)arrayOffset[1].getValue()).doubleValue(),
            ((Number)arrayOffset[2].getValue()).doubleValue()));
        refreshPreview();
    }
    private void refreshPreview() {
        List<ModelPreviewPanel.Box> boxes = new ArrayList<>();
        try {
            for (var instance : model.previewInstances()) {
                var c = instance.source(); var p = instance.origin(); var r = instance.rotation();
                boxes.add(new ModelPreviewPanel.Box(c.name(), p.x(), p.y(), p.z(),
                    c.size().x(), c.size().y(), c.size().z(), r.x(), r.y(), r.z(),
                    instance.mirrorX() || instance.mirrorY() || instance.mirrorZ()));
            }
            preview.setBoxes(boxes);
            BufferedImage image = new BufferedImage(model.texture().width(), model.texture().height(), BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0, 0, image.getWidth(), image.getHeight(), model.texture().flatten(), 0, image.getWidth());
            preview.setTexture(image);
            model.uvLayouts();
            uvCanvas.repaint();
        } catch (RuntimeException failure) {
            log.accept("Model preview update: " + failure.getMessage());
        }
    }
    private void paintUvGuides(Graphics2D graphics) {
        Map<String, CuboidModeler.UvLayout> layouts;
        try { layouts = model.uvLayouts(); } catch (RuntimeException ex) { return; }
        Color[] colors = {Color.decode(theme.accent()), Color.decode(theme.orchid()), new Color(0x8B, 0xD3, 0xB2)};
        int index = 0;
        for (var layout : layouts.values()) {
            graphics.setColor(colors[index++ % colors.length]);
            for (var rect : layout.faces().values())
                graphics.drawRect(rect.u(), rect.v(), Math.max(1, rect.width()), Math.max(1, rect.height()));
        }
    }
    private TreeRef selectedRef() {
        Object value = tree.getLastSelectedPathComponent();
        if (value instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof TreeRef ref) return ref;
        return null;
    }
    private void selectNode(String id, boolean group) {
        var root = (DefaultMutableTreeNode)tree.getModel().getRoot();
        var path = findPath(root, id, group);
        if (path != null) tree.setSelectionPath(path);
    }
    private javax.swing.tree.TreePath findPath(DefaultMutableTreeNode node, String id, boolean group) {
        if (node.getUserObject() instanceof TreeRef ref && ref.id().equals(id) && ref.group() == group)
            return new javax.swing.tree.TreePath(node.getPath());
        for (int i = 0; i < node.getChildCount(); i++) {
            var found = findPath((DefaultMutableTreeNode)node.getChildAt(i), id, group);
            if (found != null) return found;
        }
        return null;
    }
    private void rebuildTree() {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Model");
        for (var group : model.groups()) if (group.parentId() == null) addGroupNode(root, group.id());
        tree.setModel(new DefaultTreeModel(root));
        for (int i = 0; i < tree.getRowCount(); i++) tree.expandRow(i);
        if (selectedCuboid != null) selectNode(selectedCuboid, false);
    }
    private void addGroupNode(DefaultMutableTreeNode parent, String id) {
        var group = model.groups().stream().filter(g -> g.id().equals(id)).findFirst().orElseThrow();
        var node = new DefaultMutableTreeNode(new TreeRef(group.id(), true, group.name()));
        parent.add(node);
        for (var child : model.groups()) if (id.equals(child.parentId())) addGroupNode(node, child.id());
        for (var cuboid : model.cuboids()) if (id.equals(cuboid.groupId()))
            node.add(new DefaultMutableTreeNode(new TreeRef(cuboid.id(), false, cuboid.name())));
    }
    private void exportCrate() {
        JFileChooser chooser = new JFileChooser(projectPath.toFile());
        chooser.setSelectedFile(projectPath.resolveSibling(projectPath.getFileName() + ".rbicrate").toFile());
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path target = chooser.getSelectedFile().toPath();
        if (!target.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".rbicrate")) target = Path.of(target + ".rbicrate");
        try {
            Path mesh = projectPath.resolve("models/edx-model.rbimesh");
            model.exportRbiMesh(mesh);
            new CrateProjectManager().packCrate(projectPath, target);
            log.accept("Packed " + mesh.getFileName() + " in " + target.getFileName() + ".");
        } catch (IOException | RuntimeException failure) {
            JOptionPane.showMessageDialog(this, failure.getMessage(), "Model export failed", JOptionPane.ERROR_MESSAGE);
        }
    }
    private void exportMinecraft(boolean entity) {
        JFileChooser chooser = new JFileChooser(projectPath.toFile());
        chooser.setSelectedFile(projectPath.resolve(entity ? "model.geo.json" : "model.json").toFile());
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        String defaultTexture = "edx:model";
        String textureId = JOptionPane.showInputDialog(this, "Texture resource location", defaultTexture);
        if (textureId == null) return;
        try {
            Path output = chooser.getSelectedFile().toPath();
            var files = entity ? model.exportMinecraftEntityJson(output, textureId)
                : model.exportMinecraftBlockJson(output, textureId);
            log.accept("Exported " + files.model().getFileName() + " and " + files.texture().getFileName() + ".");
        } catch (IOException | RuntimeException failure) {
            JOptionPane.showMessageDialog(this, failure.getMessage(), "Minecraft export failed", JOptionPane.ERROR_MESSAGE);
        }
    }
    private void recolor(Component component) {
        if (component instanceof JComponent swing) {
            swing.setBackground(Color.decode(theme.background()));
            if (component instanceof JLabel) swing.setForeground(Color.decode(theme.text()));
        }
        if (component instanceof Container container) for (Component child : container.getComponents()) recolor(child);
    }
}
