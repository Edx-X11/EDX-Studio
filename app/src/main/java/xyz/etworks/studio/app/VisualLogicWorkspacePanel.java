package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.tools.RbiCodeEmitter;
import xyz.etworks.studio.tools.VisualLogicGraph;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/** Workspace 4 visual event/condition/action graph with bidirectional RBIScript preview. */
final class VisualLogicWorkspacePanel extends JPanel {
    private final VisualLogicGraph graph = new VisualLogicGraph();
    private final RbiCodeEmitter emitter = new RbiCodeEmitter();
    private final GraphCanvas canvas = new GraphCanvas();
    private final JTextArea source = new JTextArea();
    private final JLabel status = new JLabel("Choose nodes and connect them.");
    private final Set<String> selected = new LinkedHashSet<>();
    private final Consumer<String> log;
    private StudioTheme theme;
    private boolean updatingSource;

    VisualLogicWorkspacePanel(StudioTheme theme, Consumer<String> log) {
        super(new BorderLayout(6, 6)); this.theme = theme; this.log = log == null ? ignored -> {} : log;
        seedGraph();
        buildUi();
        updatePreview();
        setTheme(theme);
    }

    void setTheme(StudioTheme value) {
        theme = value;
        canvas.repaint();
        source.setBackground(Color.decode(value.background()));
        source.setForeground(Color.decode(value.text()));
        status.setForeground(Color.decode(value.text()));
        setBackground(Color.decode(value.background()));
        repaint();
    }

    private void seedGraph() {
        String event = graph.addEvent(VisualLogicGraph.Event.INTERACT, 40, 50);
        String condition = graph.addCondition("nearby(\"anvil\")", 40, 190);
        String action = graph.addAction("mobsi.interact(\"anvil\")", 40, 330);
        graph.connect(event, condition); graph.connect(condition, action);
    }

    private void buildUi() {
        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEADING));
        JButton addEvent = new JButton("+ Event"); addEvent.addActionListener(e -> addEvent());
        JButton addCondition = new JButton("+ Condition"); addCondition.addActionListener(e ->
            addNode(() -> graph.addCondition("can_interact()", 40, nextY()), "Condition added."));
        JButton addAction = new JButton("+ Action"); addAction.addActionListener(e ->
            addNode(() -> graph.addAction("mobsi.interact(\"anvil\")", 40, nextY()), "Action added."));
        JButton connect = new JButton("Connect selected"); connect.addActionListener(e -> connectSelected());
        JButton composite = new JButton("Collapse into Composite"); composite.addActionListener(e -> collapseSelected());
        JButton expand = new JButton("Expand Composite"); expand.addActionListener(e -> expandSelected());
        JButton apply = new JButton("Apply .rbis to graph"); apply.addActionListener(e -> importSource());
        for (JButton button : List.of(addEvent, addCondition, addAction, connect, composite, expand, apply)) toolbar.add(button);
        toolbar.add(status);

        source.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        source.setTabSize(4);
        source.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { }
            public void removeUpdate(DocumentEvent e) { }
            public void changedUpdate(DocumentEvent e) { }
        });
        JScrollPane sourcePane = new JScrollPane(source);
        sourcePane.setBorder(BorderFactory.createTitledBorder("Live RBIScript"));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(canvas), sourcePane);
        split.setResizeWeight(.52); split.setDividerSize(6);
        add(toolbar, BorderLayout.NORTH); add(split, BorderLayout.CENTER);
    }

    private interface IdFactory { String make(); }
    private void addNode(IdFactory factory, String message) {
        String id = factory.make(); selected.clear(); selected.add(id); graphChanged(message);
    }
    private void addEvent() {
        VisualLogicGraph.Event event = (VisualLogicGraph.Event)JOptionPane.showInputDialog(this,
            "Event trigger", "Add Event", JOptionPane.PLAIN_MESSAGE, null,
            VisualLogicGraph.Event.values(), VisualLogicGraph.Event.INTERACT);
        if (event != null) addNode(() -> graph.addEvent(event, 40, nextY()), "Event trigger added.");
    }
    private void connectSelected() {
        List<String> ids = new ArrayList<>(selected);
        if (ids.size() < 2) { status.setText("Select at least two nodes."); return; }
        try {
            for (int i = 1; i < ids.size(); i++) graph.connect(ids.get(i - 1), ids.get(i));
            graphChanged("Connected selected nodes.");
        } catch (RuntimeException failure) { status.setText(failure.getMessage()); }
    }
    private void collapseSelected() {
        if (selected.size() < 2) { status.setText("Select two or more nodes first."); return; }
        String name = JOptionPane.showInputDialog(this, "Composite name", "Reusable procedure");
        if (name == null || name.isBlank()) return;
        try {
            String composite = graph.collapse(selected, name, 40, nextY());
            selected.clear(); selected.add(composite);
            graphChanged("Collapsed selection into " + name + ".");
        } catch (RuntimeException failure) { status.setText(failure.getMessage()); }
    }
    private void expandSelected() {
        if (selected.size() != 1) { status.setText("Select one composite node."); return; }
        try { graph.expand(selected.iterator().next()); selected.clear(); graphChanged("Composite expanded."); }
        catch (RuntimeException failure) { status.setText(failure.getMessage()); }
    }
    private void importSource() {
        try {
            VisualLogicGraph imported = emitter.parse(source.getText());
            graph.clear();
            Map<String, String> ids = new HashMap<>();
            for (VisualLogicGraph.Node node : imported.nodes()) {
                String id = switch (node.kind()) {
                    case EVENT -> graph.addEvent(VisualLogicGraph.Event.valueOf(node.value().toUpperCase(Locale.ROOT)), node.x(), node.y());
                    case CONDITION -> graph.addCondition(node.value(), node.x(), node.y());
                    case ACTION -> graph.addAction(node.value(), node.x(), node.y());
                    case COMPOSITE -> throw new IllegalArgumentException("Import nested composites from the graph editor.");
                };
                ids.put(node.id(), id);
            }
            for (VisualLogicGraph.Edge edge : imported.edges()) graph.connect(ids.get(edge.from()), ids.get(edge.to()));
            selected.clear(); graphChanged("Imported .rbis routines into the visual graph.");
        } catch (RuntimeException failure) {
            status.setText("Import failed: " + failure.getMessage());
        }
    }
    private void graphChanged(String message) {
        status.setText(message);
        canvas.repaint();
        updatePreview();
    }
    private void updatePreview() {
        RbiCodeEmitter.Emission emission = emitter.emit(graph);
        updatingSource = true;
        source.setText(emission.source());
        source.setCaretPosition(0);
        updatingSource = false;
        if (!emission.valid()) status.setText(String.join("; ", emission.diagnostics()));
    }
    private int nextY() { return graph.nodes().stream().mapToInt(VisualLogicGraph.Node::y).max().orElse(0) + 130; }
    private void recolor(Graphics2D g, Color color) { g.setColor(color); }

    private final class GraphCanvas extends JPanel {
        private String dragging;
        private Point dragOffset;
        GraphCanvas() {
            setPreferredSize(new Dimension(560, 650));
            setBackground(theme == null ? Color.DARK_GRAY : Color.decode(theme.background()));
            setFocusable(true);
            addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    requestFocusInWindow();
                    String id = nodeAt(e.getPoint());
                    if (id == null) selected.clear();
                    else {
                        if (!e.isShiftDown()) selected.clear();
                        if (!selected.add(id) && e.isShiftDown()) selected.remove(id);
                        dragging = id; var node = graph.node(id);
                        dragOffset = new Point(e.getX() - node.x(), e.getY() - node.y());
                    }
                    repaint();
                }
                @Override public void mouseReleased(MouseEvent e) { dragging = null; }
            });
            addMouseMotionListener(new MouseAdapter() {
                @Override public void mouseDragged(MouseEvent e) {
                    if (dragging == null) return;
                    graph.move(dragging, Math.max(10, e.getX() - dragOffset.x), Math.max(10, e.getY() - dragOffset.y));
                    updatePreview(); repaint();
                }
            });
        }
        private String nodeAt(Point p) {
            for (var node : graph.nodes()) if (new Rectangle(node.x(), node.y(), 210, 78).contains(p)) return node.id();
            return null;
        }
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            for (VisualLogicGraph.Edge edge : graph.edges()) {
                var from = graph.node(edge.from()); var to = graph.node(edge.to());
                int x1 = from.x() + 105, y1 = from.y() + 78, x2 = to.x() + 105, y2 = to.y();
                g.setColor(Color.decode(theme.orchid())); g.setStroke(new BasicStroke(2));
                g.drawLine(x1, y1, x2, y2);
                g.fillPolygon(new int[]{x2 - 5, x2 + 5, x2}, new int[]{y2 - 8, y2 - 8, y2}, 3);
            }
            for (VisualLogicGraph.Node node : graph.nodes()) {
                Color fill = switch (node.kind()) {
                    case EVENT -> new Color(0x5C, 0x3C, 0x77);
                    case CONDITION -> new Color(0x3B, 0x4A, 0x66);
                    case ACTION -> new Color(0x4A, 0x3B, 0x35);
                    case COMPOSITE -> new Color(0x5A, 0x3C, 0x59);
                };
                g.setColor(fill); g.fillRoundRect(node.x(), node.y(), 210, 78, 12, 12);
                g.setColor(Color.decode(selected.contains(node.id()) ? theme.accent() : theme.orchid()));
                g.setStroke(new BasicStroke(selected.contains(node.id()) ? 3 : 1)); g.drawRoundRect(node.x(), node.y(), 210, 78, 12, 12);
                g.setColor(Color.decode(theme.text())); g.setFont(getFont().deriveFont(Font.BOLD, 12f));
                g.drawString(node.kind() == VisualLogicGraph.Kind.EVENT ? "EVENT · " + node.value().toUpperCase(Locale.ROOT)
                    : node.kind().name() + (node.kind() == VisualLogicGraph.Kind.COMPOSITE ? " · " + node.value() : ""),
                    node.x() + 10, node.y() + 19);
                g.setFont(getFont().deriveFont(Font.PLAIN, 11f));
                g.drawString(trim(node.kind() == VisualLogicGraph.Kind.COMPOSITE
                    ? node.collapsedNodes().size() + " grouped blocks" : node.value(), 29), node.x() + 10, node.y() + 48);
            }
            g.dispose();
        }
        private String trim(String value, int max) { return value.length() <= max ? value : value.substring(0, max - 1) + "…"; }
    }
}
