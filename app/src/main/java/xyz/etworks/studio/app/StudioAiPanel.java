package xyz.etworks.studio.app;

import xyz.etworks.studio.core.CliAgentBridge;
import xyz.etworks.studio.core.StudioAiAgent;
import xyz.etworks.studio.core.StudioTheme;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Dockable AI assistant with configurable provider/endpoint and unified diff apply into PieceTableBuffer. */
final class StudioAiPanel extends JPanel {
    record AgentLaunchRequest(CliAgentBridge.CliAgentKind kind, String prompt, Path projectDir) {}

    private final JComboBox<StudioAiAgent.Provider> providerBox = new JComboBox<>(StudioAiAgent.Provider.values());
    private final JTextField endpointField = new JTextField("http://localhost:11434", 18);
    private final JTextField modelField = new JTextField("built-in", 10);
    private final JTextArea prompt = new JTextArea(3, 30);
    private final JTextArea diff = new JTextArea();
    private final JLabel status = new JLabel("Offline RBIScript assistant · no API key or network required");
    private final JPanel cliRow = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 2));
    private final CliAgentBridge cliBridge = new CliAgentBridge();
    private final Consumer<AgentLaunchRequest> cliLauncher;
    private RbiEditorPanel editor;
    private StudioAiAgent.Proposal pending;
    private StudioTheme theme;
    private Path projectDir;

    StudioAiPanel(RbiEditorPanel editor, StudioTheme theme) {
        this(editor, theme, null, null);
    }

    StudioAiPanel(RbiEditorPanel editor, StudioTheme theme, Path projectDir,
                  Consumer<AgentLaunchRequest> cliLauncher) {
        super(new BorderLayout(8, 8));
        this.editor = editor;
        this.theme = theme;
        this.projectDir = projectDir;
        this.cliLauncher = cliLauncher;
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
        buildCliRow();

        JPanel bottom = new JPanel(new BorderLayout(4, 4));
        bottom.add(cliRow, BorderLayout.NORTH);
        bottom.add(actions, BorderLayout.SOUTH);

        JPanel top = new JPanel(new BorderLayout(4, 4));
        JPanel promptHeader = new JPanel(new BorderLayout());
        promptHeader.add(configRow, BorderLayout.NORTH);
        promptHeader.add(new JLabel("Ask for an RBIScript edit or diagnostic fix. Tags: @file @crate @scene @nbt @kernel"), BorderLayout.SOUTH);
        top.add(promptHeader, BorderLayout.NORTH);
        top.add(new JScrollPane(prompt), BorderLayout.CENTER);
        top.add(bottom, BorderLayout.SOUTH);

        add(top, BorderLayout.NORTH);
        add(new JScrollPane(diff), BorderLayout.CENTER);
        status.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        add(status, BorderLayout.SOUTH);
        setTheme(theme);
    }

    void setEditor(RbiEditorPanel editor) { this.editor = editor; }

    void setProjectDirectory(Path directory) {
        this.projectDir = directory == null ? null : directory.toAbsolutePath().normalize();
        buildCliRow();
    }

    private void buildCliRow() {
        cliRow.removeAll();
        cliRow.add(new JLabel("Terminal Agents (RB-Term)"));
        JButton rbTerm = new JButton("RB-Term");
        rbTerm.setToolTipText("Launch the current prompt in a terminal coding agent");
        rbTerm.addActionListener(e -> requestLaunch(CliAgentBridge.CliAgentKind.OPENCODE));
        cliRow.add(rbTerm);
        for (CliAgentBridge.DetectedAgent agent : cliBridge.detectInstalledAgents()) {
            JButton button = new JButton(agent.kind().displayName);
            button.setEnabled(agent.installed());
            button.setToolTipText(agent.resolvedPath());
            button.addActionListener(e -> requestLaunch(agent.kind()));
            cliRow.add(button);
        }
        cliRow.revalidate();
        cliRow.repaint();
    }

    private void requestLaunch(CliAgentBridge.CliAgentKind kind) {
        if (projectDir == null) {
            status.setText("Open a project folder before launching terminal agents.");
            return;
        }
        String initialPrompt = prompt.getText().trim();
        if (cliLauncher != null) {
            cliLauncher.accept(new AgentLaunchRequest(kind, initialPrompt, projectDir));
            status.setText("Launched " + kind.displayName + " in " + projectDir.getFileName());
        } else {
            status.setText("Prepared " + kind.displayName + " command for " + projectDir.getFileName());
        }
    }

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
