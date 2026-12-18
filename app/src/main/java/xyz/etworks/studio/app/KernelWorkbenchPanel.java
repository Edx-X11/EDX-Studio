package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.os.QemuRunnerBridge;
import javax.swing.*;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.*;
import java.nio.file.Path;
import java.util.function.Consumer;

/** Workspace 5 optional QEMU workbench; missing external tools are a normal state. */
final class KernelWorkbenchPanel extends JPanel implements AutoCloseable {
    private final QemuRunnerBridge bridge = new QemuRunnerBridge();
    private final JTextField isoPath = new JTextField("rbi-kernel.iso", 32);
    private final JTextPane serial = new JTextPane();
    private final JLabel status = new JLabel();
    private final JTextField keyInput = new JTextField("ENTER", 12);
    private final Path projectPath;
    private final Consumer<String> log;
    private StudioTheme theme;

    KernelWorkbenchPanel(Path projectPath, StudioTheme theme, Consumer<String> log) {
        super(new BorderLayout(8, 8));
        this.projectPath = projectPath; this.theme = theme; this.log = log == null ? ignored -> {} : log;
        buildUi();
        bridge.setSerialListener(event -> SwingUtilities.invokeLater(() -> appendSerial(event)));
        bridge.setExitListener(message -> SwingUtilities.invokeLater(() -> status.setText(message)));
        status.setText(bridge.availability().available()
            ? "QEMU found: " + bridge.availability().executable()
            : bridge.availability().diagnostic());
        setTheme(theme);
    }

    void setTheme(StudioTheme value) {
        theme = value; setBackground(Color.decode(value.background()));
        serial.setBackground(Color.decode(value.background())); serial.setForeground(Color.decode(value.text()));
        status.setForeground(Color.decode(value.text())); repaint();
    }

    @Override public void close() { bridge.close(); }

    private void buildUi() {
        JPanel top = new JPanel(new BorderLayout(6, 6));
        JPanel select = new JPanel(new FlowLayout(FlowLayout.LEADING));
        JButton browse = new JButton("Select kernel ISO"); browse.addActionListener(e -> chooseIso());
        JButton start = new JButton("Start QEMU"); start.addActionListener(e -> startQemu());
        JButton stop = new JButton("Stop"); stop.addActionListener(e -> stopQemu());
        select.add(new JLabel("Boot image")); select.add(isoPath); select.add(browse); select.add(start); select.add(stop);
        top.add(select, BorderLayout.NORTH);
        status.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        top.add(status, BorderLayout.SOUTH);
        serial.setEditable(false); serial.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        JScrollPane console = new JScrollPane(serial); console.setBorder(BorderFactory.createTitledBorder("RB-Term · COM1 serial"));
        JPanel input = new JPanel(new FlowLayout(FlowLayout.LEADING));
        JButton sendKey = new JButton("Send PS/2 key"); sendKey.addActionListener(e -> sendPs2Key());
        input.add(new JLabel("QEMU monitor key")); input.add(keyInput); input.add(sendKey);
        JButton sendSerial = new JButton("Write serial input"); sendSerial.addActionListener(e -> sendSerial());
        input.add(sendSerial);
        JLabel instructions = new JLabel("<html>Build an ISO with your RBI-OS / RBIScript freestanding toolchain, then select it above. "
            + "QEMU is optional; serial output highlights <b>[PASS]</b> and <b>[KERNEL PANIC]</b>.</html>");
        JPanel bottom = new JPanel(new BorderLayout()); bottom.add(instructions, BorderLayout.NORTH); bottom.add(input, BorderLayout.CENTER);
        add(top, BorderLayout.NORTH); add(console, BorderLayout.CENTER); add(bottom, BorderLayout.SOUTH);
    }

    private void chooseIso() {
        JFileChooser chooser = new JFileChooser(projectPath.toFile());
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("ISO images", "iso"));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) isoPath.setText(chooser.getSelectedFile().toPath().toString());
    }
    private void startQemu() {
        final Path iso;
        try { iso = Path.of(isoPath.getText().trim()); }
        catch (RuntimeException invalidPath) {
            status.setText("Enter a valid path to an existing .iso image.");
            return;
        }
        QemuRunnerBridge.LaunchResult result = bridge.start(iso);
        status.setText(result.diagnostic());
        if (result.started()) appendText("[EDX] " + result.diagnostic() + "\n", new Color(0xC0, 0x84, 0xFC));
        else log.accept(result.diagnostic());
    }
    private void stopQemu() {
        bridge.close();
        status.setText("QEMU stopped.");
        appendText("[EDX] QEMU stopped.\n", Color.GRAY);
    }
    private void sendPs2Key() {
        boolean sent = bridge.sendPs2Key(keyInput.getText().trim());
        status.setText(bridge.diagnostic());
        if (!sent) log.accept(bridge.diagnostic());
    }
    private void sendSerial() {
        String text = JOptionPane.showInputDialog(this, "Text for the guest COM1 serial input");
        if (text != null && !bridge.sendSerial(text + "\n")) {
            status.setText(bridge.diagnostic()); log.accept(bridge.diagnostic());
        }
    }
    private void appendSerial(QemuRunnerBridge.SerialEvent event) {
        Color color = switch (event.marker()) {
            case PASS -> new Color(0x86, 0xEF, 0xAC);
            case KERNEL_PANIC -> new Color(0xF8, 0x71, 0x71);
            case INFO -> Color.decode(theme.text());
        };
        appendText(event.text() + "\n", color);
        if (event.marker() != QemuRunnerBridge.Marker.INFO) {
            status.setText(event.marker() == QemuRunnerBridge.Marker.PASS ? "Kernel reported [PASS]." : "Kernel reported [KERNEL PANIC].");
            log.accept(event.text());
        }
    }
    private void appendText(String text, Color color) {
        StyledDocument document = serial.getStyledDocument();
        SimpleAttributeSet attributes = new SimpleAttributeSet();
        StyleConstants.setForeground(attributes, color);
        try {
            document.insertString(document.getLength(), text, attributes);
            serial.setCaretPosition(document.getLength());
        } catch (javax.swing.text.BadLocationException ignored) { }
    }
}
