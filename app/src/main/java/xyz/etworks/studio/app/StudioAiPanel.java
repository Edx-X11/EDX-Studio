package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioAiAgent;
import xyz.etworks.studio.core.StudioTheme;

import javax.swing.*;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.Map;

/** Dockable AI assistant with configurable provider/endpoint and unified diff apply into PieceTableBuffer. */
final class StudioAiPanel extends JPanel {
    private final JComboBox<StudioAiAgent.Provider> providerBox = new JComboBox<>(StudioAiAgent.Provider.values());
    private final JTextField endpointField = new JTextField("http://localhost:11434", 18);
    private final JTextField modelField = new JTextField("built-in", 10);
    private final JTextArea prompt = new JTextArea(3, 30);
    private final JTextArea diff = new JTextArea();
    private final JLabel status = new JLabel("Offline RBIScript assistant · no API key or network required");
    private RbiEditorPanel editor;
    private StudioAiAgent.Proposal pending;
    private StudioTheme theme;

    StudioAiPanel(RbiEditorPanel editor, StudioTheme theme) {
        super(new BorderLayout(8, 8));
        this.editor = editor;
        this.theme = theme;
        var detected = StudioAiAgent.Configuration.fromEnvironment(System.getenv());
        providerBox.setSelectedItem(detected.provider());
        if (!detected.endpoint().isBlank()) endpointField.setText(detected.endpoint());
        if (!detected.model().isBlank()) modelField.setText(detected.model());

        prompt.setLineWrap(true);
        prompt.setWrapStyleWord(true);
        diff.setEditable(false);
        diff.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

        JPanel configRow = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 4));
        configRow.add(new JLabel("Provider"));
        configRow.add(providerBox);
        configRow.add(new JLabel("Endpoint"));
        configRow.add(endpointField);
        configRow.add(new JLabel("Model"));
        configRow.add(modelField);

        JButton generate = new JButton("Generate diff");
        generate.addActionListener(e -> generate());
        JButton apply = new JButton("Apply to Buffer");
        apply.addActionListener(e -> {
            if (pending != null && this.editor != null) {
                this.editor.applyProposal(0, this.editor.source().length(), pending.after());
                status.setText("Applied as one undoable PieceTableBuffer edit.");
            }
        });
        JButton reject = new JButton("Reject");
        reject.addActionListener(e -> {
            pending = null;
            diff.setText("");
            status.setText("Proposal rejected.");
        });

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEADING));
        actions.add(generate);
        actions.add(apply);
        actions.add(reject);

        JPanel top = new JPanel(new BorderLayout(4, 4));
        JPanel promptHeader = new JPanel(new BorderLayout());
        promptHeader.add(configRow, BorderLayout.NORTH);
        promptHeader.add(new JLabel("Ask for an RBIScript edit or diagnostic fix. Tags: @file @crate @scene @nbt @kernel"), BorderLayout.SOUTH);
        top.add(promptHeader, BorderLayout.NORTH);
        top.add(new JScrollPane(prompt), BorderLayout.CENTER);
        top.add(actions, BorderLayout.SOUTH);

        add(top, BorderLayout.NORTH);
        add(new JScrollPane(diff), BorderLayout.CENTER);
        status.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        add(status, BorderLayout.SOUTH);
        setTheme(theme);
    }

    void setEditor(RbiEditorPanel editor) { this.editor = editor; }

    void setTheme(StudioTheme theme) {
        this.theme = theme;
        StudioLookAndFeel.styleHierarchy(this, theme);
        prompt.setBackground(Color.decode(theme.surface()));
        prompt.setForeground(Color.decode(theme.text()));
        diff.setBackground(Color.decode(theme.background()));
        diff.setForeground(Color.decode(theme.text()));
        status.setForeground(Color.decode(theme.text()));
        repaint();
    }

    private void generate() {
        if (editor == null) {
            status.setText("Open a code tab first.");
            return;
        }
        var cfg = new StudioAiAgent.Configuration(
            (StudioAiAgent.Provider) providerBox.getSelectedItem(),
            endpointField.getText().trim(),
            modelField.getText().trim()
        );
        StudioAiAgent agent = new StudioAiAgent(cfg);
        Map<String, String> contexts = new LinkedHashMap<>();
        contexts.put("@file", "active buffer (" + editor.buffer().lineCount() + " lines)");
        pending = agent.propose(prompt.getText(), editor.source(), editor.caretPosition(), contexts);
        diff.setText(pending.unifiedDiff());
        status.setText(pending.message()
            + (pending.contextTags().isEmpty() ? "" : " Context: " + String.join(" ", pending.contextTags())));
    }
}
