package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.crate.NbtCodec;
import xyz.etworks.studio.crate.RbiNbtFormat;
import xyz.etworks.studio.tools.SchematicLoader;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Interactive binary NBT, .rbinbt, and schematic tree editor/converter. */
final class NbtWorkspacePanel extends JPanel {
    private record TagRef(NbtCodec.Tag tag) {
        @Override public String toString() {
            return tag.name() + "  <" + tag.type().name().toLowerCase(Locale.ROOT) + ">  " + shortValue(tag);
        }
    }

    private final DefaultMutableTreeNode rootNode = new DefaultMutableTreeNode("Open an NBT or schematic file");
    private final JTree tree = new JTree(rootNode);
    private final JLabel summary = new JLabel("Supports .nbt, .dat, .rbinbt, .schem (v2/v3), and .schematic");
    private StudioTheme theme;
    private NbtCodec.Tag root;
    private SchematicLoader.VoxelWorld schematic;
    private String documentId = "rbi:document";

    NbtWorkspacePanel(StudioTheme theme) {
        super(new BorderLayout(6, 6));
        this.theme = theme;
        JToolBar bar = new JToolBar();
        bar.setFloatable(false);
        button(bar, "Open…", this::open);
        button(bar, "New Compound", this::newCompound);
        button(bar, "+ Add Tag", this::addTag);
        button(bar, "Edit Tag", this::editTag);
        button(bar, "Delete Tag", this::deleteTag);
        button(bar, "Export Binary .nbt", this::exportBinary);
        button(bar, "Save as .rbinbt", this::exportText);
        button(bar, "Export .schem", this::exportSchematic);
        add(bar, BorderLayout.NORTH);
        add(new JScrollPane(tree), BorderLayout.CENTER);
        summary.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        add(summary, BorderLayout.SOUTH);
        setTheme(theme);
    }

    private static void button(JToolBar bar, String label, Runnable action) {
        JButton b = new JButton(label);
        b.addActionListener(e -> action.run());
        bar.add(b);
    }

    void setTheme(StudioTheme t) {
        theme = t;
        StudioLookAndFeel.styleHierarchy(this, t);
        StudioLookAndFeel.style(tree, t);
        summary.setForeground(Color.decode(t.text()));
    }

    private void newCompound() {
        root = NbtCodec.Tag.compound("root");
        schematic = null;
        documentId = "rbi:document";
        renderNbt();
        summary.setText("New empty NBT compound document.");
    }

    private void open() {
        JFileChooser chooser = new JFileChooser();
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            openFile(chooser.getSelectedFile().toPath());
        }
    }

    void openFile(Path file) {
        try {
            String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
            if (name.endsWith(".schem") || name.endsWith(".schematic")) {
                schematic = new SchematicLoader().read(file);
                root = null;
                renderSchematic();
                summary.setText("Voxel schematic · " + schematic.width() + " × " + schematic.height()
                    + " × " + schematic.length() + " · " + schematic.palette().size() + " palette entries");
            } else {
                schematic = null;
                if (name.endsWith(".rbinbt")) {
                    var doc = new RbiNbtFormat().parse(Files.readString(file));
                    root = doc.root();
                    documentId = doc.id();
                } else {
                    root = new NbtCodec().read(file);
                }
                renderNbt();
                summary.setText((root.name().isEmpty() ? documentId : root.name())
                    + " · " + root.children().size() + " root tags · " + file.getFileName());
            }
        } catch (Exception e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            summary.setText("Could not open " + file.getFileName() + ": " + reason);
        }
    }

    private void renderNbt() {
        rootNode.removeAllChildren();
        if (root != null) addTags(rootNode, root.children());
        ((DefaultTreeModel) tree.getModel()).reload();
        for (int i = 0; i < tree.getRowCount(); i++) tree.expandRow(i);
    }

    private void addTags(DefaultMutableTreeNode parent, List<NbtCodec.Tag> tags) {
        for (var tag : tags) {
            DefaultMutableTreeNode node = new DefaultMutableTreeNode(new TagRef(tag));
            parent.add(node);
            if (tag.type() == NbtCodec.Type.COMPOUND || tag.type() == NbtCodec.Type.LIST) {
                addTags(node, tag.children());
            }
        }
    }

    private void renderSchematic() {
        rootNode.removeAllChildren();
        if (schematic != null) {
            for (String block : schematic.palette()) rootNode.add(new DefaultMutableTreeNode(block));
        }
        ((DefaultTreeModel) tree.getModel()).reload();
    }

    private void addTag() {
        if (root == null || root.type() != NbtCodec.Type.COMPOUND) {
            summary.setText("Open or create a compound NBT document before adding tags.");
            return;
        }
        String name = JOptionPane.showInputDialog(this, "New tag name");
        if (name == null || name.isBlank()) return;
        String[] choices = {"String", "Byte", "Short", "Int", "Long", "Float", "Double"};
        String type = (String) JOptionPane.showInputDialog(this, "Tag type", "Add tag",
            JOptionPane.PLAIN_MESSAGE, null, choices, choices[0]);
        if (type == null) return;
        String input = JOptionPane.showInputDialog(this, "Tag value");
        if (input == null) return;
        try {
            NbtCodec.Type nbtType = NbtCodec.Type.valueOf(type.toUpperCase(Locale.ROOT));
            Object value = nbtType == NbtCodec.Type.STRING ? input : parseNumber(nbtType, input);
            List<NbtCodec.Tag> children = new ArrayList<>(root.children());
            children.add(new NbtCodec.Tag(name, nbtType, value));
            root = NbtCodec.Tag.compound(root.name(), children.toArray(NbtCodec.Tag[]::new));
            renderNbt();
        } catch (RuntimeException ex) {
            summary.setText("Invalid tag value: " + ex.getMessage());
        }
    }

    private void editTag() {
        if (root == null) return;
        Object selection = tree.getLastSelectedPathComponent();
        if (!(selection instanceof DefaultMutableTreeNode node) || !(node.getUserObject() instanceof TagRef selected)) {
            summary.setText("Select a scalar tag to edit.");
            return;
        }
        NbtCodec.Tag tag = selected.tag();
        if (tag.type() == NbtCodec.Type.COMPOUND || tag.type() == NbtCodec.Type.LIST) {
            summary.setText("Select a scalar leaf tag to edit its value.");
            return;
        }
        String updated = JOptionPane.showInputDialog(this, "Edit " + tag.name() + " (" + tag.type() + ")", String.valueOf(tag.value()));
        if (updated == null) return;
        try {
            Object nextValue = tag.type() == NbtCodec.Type.STRING ? updated : parseNumber(tag.type(), updated);
            root = replace(root, tag, new NbtCodec.Tag(tag.name(), tag.type(), nextValue));
            renderNbt();
            summary.setText("Updated tag " + tag.name());
        } catch (RuntimeException ex) {
            summary.setText("Invalid value: " + ex.getMessage());
        }
    }

    private void deleteTag() {
        if (root == null) return;
        Object selection = tree.getLastSelectedPathComponent();
        if (!(selection instanceof DefaultMutableTreeNode node) || !(node.getUserObject() instanceof TagRef selected)) {
            summary.setText("Select a child tag to delete.");
            return;
        }
        root = remove(root, selected.tag());
        renderNbt();
    }

    private NbtCodec.Tag replace(NbtCodec.Tag current, NbtCodec.Tag target, NbtCodec.Tag replacement) {
        List<NbtCodec.Tag> next = new ArrayList<>();
        for (var child : current.children()) {
            if (child == target) next.add(replacement);
            else next.add(child.type() == NbtCodec.Type.COMPOUND ? replace(child, target, replacement) : child);
        }
        return NbtCodec.Tag.compound(current.name(), next.toArray(NbtCodec.Tag[]::new));
    }

    private NbtCodec.Tag remove(NbtCodec.Tag current, NbtCodec.Tag target) {
        List<NbtCodec.Tag> kept = new ArrayList<>();
        for (var child : current.children()) {
            if (child == target) continue;
            kept.add(child.type() == NbtCodec.Type.COMPOUND ? remove(child, target) : child);
        }
        return NbtCodec.Tag.compound(current.name(), kept.toArray(NbtCodec.Tag[]::new));
    }

    private void exportBinary() {
        if (root == null) { summary.setText("Open NBT data first."); return; }
        Path target = savePath("document.nbt");
        if (target == null) return;
        try {
            Files.write(target, new NbtCodec().write(root, NbtCodec.Compression.NONE));
            summary.setText("Wrote " + target.getFileName());
        } catch (Exception e) {
            summary.setText("Export failed: " + e.getMessage());
        }
    }

    private void exportText() {
        if (root == null) { summary.setText("Open NBT data first."); return; }
        Path target = savePath("document.rbinbt");
        if (target == null) return;
        try {
            Files.writeString(target, new RbiNbtFormat().write(documentId, root));
            summary.setText("Wrote " + target.getFileName());
        } catch (Exception e) {
            summary.setText("Export failed: " + e.getMessage());
        }
    }

    private void exportSchematic() {
        if (schematic == null) { summary.setText("Open a schematic first."); return; }
        Path target = savePath("build.schem");
        if (target == null) return;
        try {
            new SchematicLoader().writeSpongeV2(target, schematic);
            summary.setText("Wrote Sponge v2 " + target.getFileName());
        } catch (Exception e) {
            summary.setText("Export failed: " + e.getMessage());
        }
    }

    private Path savePath(String name) {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(Path.of(name).toFile());
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return null;
        return chooser.getSelectedFile().toPath();
    }

    private static Object parseNumber(NbtCodec.Type t, String s) {
        return switch (t) {
            case BYTE -> Byte.valueOf(s);
            case SHORT -> Short.valueOf(s);
            case INT -> Integer.valueOf(s);
            case LONG -> Long.valueOf(s);
            case FLOAT -> Float.valueOf(s);
            case DOUBLE -> Double.valueOf(s);
            default -> throw new IllegalArgumentException("Unsupported numeric type");
        };
    }

    private static String shortValue(NbtCodec.Tag tag) {
        if (tag.type() == NbtCodec.Type.COMPOUND) return "{" + tag.children().size() + " tags}";
        if (tag.type() == NbtCodec.Type.LIST) return "[" + tag.children().size() + "]";
        return String.valueOf(tag.value());
    }
}
