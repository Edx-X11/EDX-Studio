package xyz.etworks.studio.app;

import xyz.etworks.studio.core.CliAgentBridge;
import xyz.etworks.studio.core.CommandRegistry;
import xyz.etworks.studio.core.EnvironmentDoctor;
import xyz.etworks.studio.core.ExecutableLocator;
import xyz.etworks.studio.core.FriendlyError;
import xyz.etworks.studio.core.OsPlatform;
import xyz.etworks.studio.core.RecentProjects;
import xyz.etworks.studio.core.StudioPaths;
import xyz.etworks.studio.core.StudioSettings;
import xyz.etworks.studio.core.StudioVersion;
import xyz.etworks.studio.core.ProjectFileWatcher;
import xyz.etworks.studio.core.ProjectHub;
import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.core.WorkspaceState;
import xyz.etworks.studio.crate.CrateProjectManager;
import xyz.etworks.studio.data.DataRegistry;
import xyz.etworks.studio.data.FirstGameRuntime;
import xyz.etworks.studio.tools.GameExporter;
import xyz.etworks.studio.viewport.BakeryLightmapper;
import xyz.etworks.studio.viewport.EnvironmentSettings;
import xyz.etworks.studio.viewport.LightmapBakeController;
import xyz.etworks.studio.viewport.VoxelChunkEngine;
import xyz.etworks.studio.viewport.ViewportWidget;
import xyz.etworks.studio.viewport.VoxelWorldView;

import javax.swing.*;
import javax.swing.event.TableModelEvent;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import java.awt.*;
import java.awt.event.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.Timer;

/** Three-pane Swing workstation. GPU surfaces are only constructed for a GPU-enabled profile. */
final class StudioMainWindow implements WelcomeHubDialog.Host {
    private record FileRef(Path path) {
        @Override public String toString() { return path.getFileName().toString(); }
    }
    private record NodeRef(String kind, String id) {
        @Override public String toString() { return id; }
    }

    private static final class VoxelInputState {
        boolean forward, backward, left, right, jump, sprint;
        void clear() { forward = backward = left = right = jump = sprint = false; }
    }

    private final JFrame frame;
    private final WorkspaceState workspaceState = new WorkspaceState();
    private final JComboBox<ProjectHub.ProjectProfile> profileBox = new JComboBox<>(ProjectHub.ProjectProfile.values());
    private final JTabbedPane workspaces = new JTabbedPane();
    private final JTree explorer = new JTree(new DefaultMutableTreeNode("EDX-Studio"));
    private final DefaultTableModel inspectorModel = new DefaultTableModel(new Object[]{"Property / Component", "Value"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return column == 1; }
    };
    private final JTable inspectorTable = new JTable(inspectorModel);
    private TypedInspectorPanel inspectorPanel;
    private final JLabel status = new JLabel("Ready");
    private final JLabel statusRight = new JLabel();
    private final StudioPaths paths = StudioPaths.current();
    private final StudioSettings settings = new StudioSettings(paths.settingsFile());
    private final RecentProjects recentProjects = new RecentProjects(paths.recentProjectsFile());
    private final CommandRegistry commands = new CommandRegistry();
    private ErrorBanner errorBanner;
    private JSplitPane centerAndInspector;
    private JSplitPane leftAndCenter;
    private JSplitPane vertical;
    private final JProgressBar bakeProgress = new JProgressBar(0, 100);
    private final JTextArea terminal = new JTextArea();
    private final JTextArea diagnostics = new JTextArea();
    private final JTabbedPane consoleTabs = new JTabbedPane();
    private final WorkspaceState.Workspace[] workspaceOrder = WorkspaceState.Workspace.values();
    private final Map<String, Object> selectedProperties = new LinkedHashMap<>();
    private final List<EditorTabSession> openSessions = new ArrayList<>();
    private Path projectPath;
    private StudioTheme theme = StudioTheme.ROSE_DARK;
    private FirstGameRuntime runtime;
    private RbiEditorPanel editor;
    private EditorTabSession activeEditorSession;
    private JTabbedPane scriptTabs;
    private JTabbedPane worldTabs;
    private StudioAiPanel aiPanel;
    private NbtWorkspacePanel nbtWorkspace;
    private TextureCanvasPanel texturePanel;
    private CuboidWorkspacePanel cuboidWorkspace;
    private VisualLogicWorkspacePanel logicWorkspace;
    private KernelWorkbenchPanel kernelWorkbench;
    private LocalPlaytestPanel localPlaytest;
    private EnvironmentPanel environmentPanel;
    private VulkanStatusPanel vulkanPanel;
    private ViewportWidget viewport;
    private ProjectFileWatcher projectWatcher;
    private MarshintineVoxelSession voxelSession;
    private final VoxelInputState voxelInput = new VoxelInputState();
    private VoxelWorldView voxelView;
    private JButton playButton;
    private long lastVoxelTick;
    private int voxelHudTicks;
    private boolean voxelPlaying;
    private Timer simulationTimer;
    private long lastFpsTime = System.nanoTime();
    private int frameCount;
    private double fps;
    private String selectedDataType;
    private String selectedDataId;
    private String selectedEntity = "Workspace";

    StudioMainWindow(Path projectPath, ProjectHub.ProjectProfile initialProfile) {
        this(projectPath, initialProfile, null);
    }

    StudioMainWindow(Path projectPath, ProjectHub.ProjectProfile initialProfile, Path assetToOpen) {
        theme = "dawn".equals(settings.get("theme", "dark")) ? StudioTheme.ROSE_DAWN : StudioTheme.ROSE_DARK;
        if (theme == StudioTheme.ROSE_DAWN) workspaceState.toggleTheme();
        StudioLookAndFeel.apply(theme);
        frame = new JFrame(StudioVersion.label());
        List<java.awt.image.BufferedImage> icons = new StudioIconGenerator().images();
        frame.setIconImages(icons);
        try {
            if (Taskbar.isTaskbarSupported()) Taskbar.getTaskbar().setIconImage(icons.get(icons.size() - 1));
        } catch (UnsupportedOperationException | SecurityException ignored) { }
        this.projectPath = projectPath.toAbsolutePath().normalize();
        workspaceState.selectProfile(initialProfile);
        profileBox.setSelectedItem(initialProfile);
        FriendlyError loadError = null;
        try {
            runtime = new FirstGameRuntime(this.projectPath);
        } catch (IOException | RuntimeException ex) {
            log("Project load error: " + ex.getMessage());
            loadError = FriendlyError.from("load the project in " + this.projectPath.getFileName(), ex);
        }
        buildWindow();
        startProjectWatcher();
        rebuildWorkspaceTabs();
        refreshExplorer();
        showInspector(new NodeRef("entity", "Workspace"));
        registerCommands();
        updateTitle();
        recentProjects.remember(this.projectPath);
        if (loadError != null) showError(loadError);
        if (assetToOpen != null) openPath(assetToOpen);
    }

    void show() {
        restoreWindowBounds();
        frame.setVisible(true);
        SwingUtilities.invokeLater(this::restoreDividers);
    }

    /** Restores the panel sizes from last time, or sensible proportions on first run. */
    private void restoreDividers() {
        int width = leftAndCenter.getWidth();
        int left = settings.getInt("layout.explorerWidth", 250);
        int inspector = settings.getInt("layout.inspectorWidth", 390);
        int console = settings.getInt("layout.consoleHeight", 180);
        leftAndCenter.setDividerLocation(Math.max(180, Math.min(left, width / 3)));
        int rest = centerAndInspector.getWidth();
        centerAndInspector.setDividerLocation(Math.max(420, rest - Math.max(260, Math.min(inspector, rest / 2))));
        int height = vertical.getHeight();
        vertical.setDividerLocation(Math.max(200, height - Math.max(90, Math.min(console, height / 2))));
    }

    void openWelcomeHub() {
        WelcomeHubDialog.show(frame, this);
    }

    // ---- WelcomeHubDialog.Host -------------------------------------------------------------

    @Override public StudioTheme theme() { return theme; }
    @Override public Path currentProject() { return projectPath; }
    @Override public List<Path> recentProjects() { return recentProjects.list(); }

    @Override public void choose(ProjectHub.ProjectProfile chosenProfile, Path chosenPath) {
        if (chosenPath != null && !chosenPath.toAbsolutePath().normalize().equals(projectPath)) {
            loadProjectFolder(chosenPath);
        }
        if (chosenProfile != null && chosenProfile != profileBox.getSelectedItem()) {
            profileBox.setSelectedItem(chosenProfile);
        }
    }

    @Override public void openWithChooser() { openFileOrProject(); }

    @Override public void createFromTemplate() {
        Path suggested = DefaultProjectLocator.nextFreeFolder(paths.projectsDir(), "my-first-game");
        JFileChooser chooser = new JFileChooser(paths.projectsDir().toFile());
        chooser.setDialogTitle("Create the First Game project in…");
        chooser.setSelectedFile(suggested.toFile());
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        chooser.setApproveButtonText("Create project");
        chooser.setApproveButtonToolTipText("Copy the starter game into this new folder and open it");
        if (chooser.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        Path target = chooser.getSelectedFile().toPath();
        try {
            DefaultProjectLocator.copyTemplateInto(target, true);
            loadProjectFolder(target);
            profileBox.setSelectedItem(ProjectHub.ProjectProfile.GAME_3D);
            status.setText("Created " + target.getFileName() + " from the First Game template · press F5 to play");
            log("Created project from template: " + target);
        } catch (IOException | RuntimeException failure) {
            showError(FriendlyError.from("create the project in " + target, failure));
        }
    }

    @Override public EnvironmentDoctor.Inputs doctorInputs() {
        EnvironmentDoctor.Inputs base = EnvironmentDoctor.currentInputs(renderModeDescription(), projectPath);
        String rbis = settings.get("rbis.path", "");
        if (rbis.isBlank()) return base;
        Map<String, String> env = new HashMap<>(System.getenv());
        env.put("EDX_RBISCRIPT", rbis);
        return new EnvironmentDoctor.Inputs(base.javaFeatureVersion(), base.javaVendor(), base.platform(), base.headless(),
            base.renderMode(), base.projectDir(), base.settingsDir(), base.maxHeapBytes(),
            new ExecutableLocator(OsPlatform.current(), env, System.getProperty("user.home", ".")), base.writable());
    }

    @Override public void applyFix(String fixId) {
        switch (fixId == null ? "" : fixId) {
            case FriendlyError.FIX_CPU_PREVIEW -> {
                ViewportWidget.setPreferCpuPreview(true);
                if (viewport != null) viewport.switchToCpuPreview("Switched to CPU preview");
                status.setText("3D scene now uses the CPU preview. It stays on until you restart EDX-Studio.");
                updateStatusRight();
            }
            case FriendlyError.FIX_LOCATE_RBIS -> locateRbiScript();
            case FriendlyError.FIX_CHOOSE_FOLDER -> openFileOrProject();
            case EnvironmentDoctor.FIX_OPEN_SETTINGS -> {
                StudioPaths.ensureWritable(paths.configDir());
                if (!DesktopActions.open(paths.configDir())) status.setText("Settings folder: " + paths.configDir());
            }
            case "doctor" -> openDoctor();
            case FriendlyError.FIX_REPAIR_RBINBT -> {
                selectCodeWorkspace();
                consoleTabs.setSelectedIndex(1);
                status.setText("The Diagnostics tab and the NBT tool show the line and column of the problem.");
            }
            default -> { }
        }
    }

    @Override public void showQuickTour() { QuickTourDialog.show(frame, theme); }
    @Override public boolean showAtStartup() { return settings.getBoolean("hub.showOnStartup", false); }
    @Override public void setShowAtStartup(boolean value) {
        settings.put("hub.showOnStartup", value);
        settings.save();
    }

    boolean hubWantedAtStartup() { return showAtStartup(); }

    /** Opens anything the user points at: a project folder, a .rbicrate, a script or an NBT/schematic file. */
    @Override public void openPath(Path target) {
        if (target == null) return;
        Path path = target.toAbsolutePath().normalize();
        if (Files.isDirectory(path)) {
            loadProjectFolder(path);
            return;
        }
        if (!Files.isRegularFile(path)) {
            showError(FriendlyError.from("open " + path.getFileName(), new java.nio.file.NoSuchFileException(path.toString())));
            return;
        }
        if (extension(path).equals("rbicrate")) {
            openCrate(path);
            return;
        }
        if (isTextEditorFile(path)) openScript(path);
        else openAsset(path);
    }

    private void openCrate(Path crate) {
        String name = crate.getFileName().toString().replaceFirst("(?i)\\.rbicrate$", "");
        Path destination = DefaultProjectLocator.nextFreeFolder(paths.projectsDir(), name.isBlank() ? "crate" : name);
        try {
            var result = new CrateProjectManager().unpackCrate(crate, destination);
            if (!result.valid()) throw new java.util.zip.ZipException("invalid crate: " + String.join(", ", result.failures()));
            loadProjectFolder(destination);
            status.setText("Unpacked " + crate.getFileName() + " into " + destination);
        } catch (IOException | RuntimeException failure) {
            showError(FriendlyError.from("open " + crate.getFileName(), failure));
        }
    }

    private void locateRbiScript() {
        Object[] options = {"Locate rbis…", "Get RBIScript", "Cancel"};
        int choice = JOptionPane.showOptionDialog(frame,
            "<html><body style='width:360px'><b>rbis</b> is the RBIScript command that runs and builds your scripts.<br><br>"
                + "If you already installed it, point EDX-Studio at the program. Otherwise open the RBIScript page to download it.</body></html>",
            "Install / Locate RBIScript", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
        if (choice == 1) {
            DesktopActions.browse("https://github.com/Edx-X11/RBIScript");
            return;
        }
        if (choice != 0) return;
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Locate the rbis program");
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        Path chosen = chooser.getSelectedFile().toPath().toAbsolutePath();
        settings.put("rbis.path", chosen.toString());
        settings.save();
        status.setText("Using RBIScript at " + chosen);
        log("RBIScript CLI set to " + chosen + " (saved in " + settings.file() + ")");
    }

    /** Shows a friendly banner; also logged for the RB-Term console. */
    void showError(FriendlyError error) {
        if (error == null) return;
        log(error.title() + ": " + error.what());
        if (errorBanner != null) errorBanner.showError(error);
    }

    private String renderModeDescription() {
        if (viewport != null) return viewport.rendererDescription();
        Object profile = profileBox.getSelectedItem();
        if (profile instanceof ProjectHub.ProjectProfile p && p.initializes3dRenderer) {
            return ViewportWidget.cpuPreviewRequested() ? "CPU preview (requested)" : "OpenGL 3.3 core (starts with the World workspace)";
        }
        return "";
    }

    private void updateTitle() {
        String name = projectPath.getFileName() == null ? projectPath.toString() : projectPath.getFileName().toString();
        frame.setTitle(name + " — " + StudioVersion.label());
    }

    private void updateStatusRight() {
        Object profile = profileBox.getSelectedItem();
        String render = renderModeDescription();
        String renderText = render.isBlank() ? "0 MB VRAM" : render.startsWith("CPU") ? "CPU preview" : "OpenGL";
        statusRight.setText((profile instanceof ProjectHub.ProjectProfile p ? p.id : "") + "  ·  " + renderText
            + "  ·  " + Shortcuts.text(Shortcuts.menuShift(KeyEvent.VK_P)) + " commands  ·  F1 tour");
    }

    private void restoreWindowBounds() {
        int w = settings.getInt("window.width", -1), h = settings.getInt("window.height", -1);
        int x = settings.getInt("window.x", Integer.MIN_VALUE), y = settings.getInt("window.y", Integer.MIN_VALUE);
        if (w >= 900 && h >= 600 && x != Integer.MIN_VALUE && y != Integer.MIN_VALUE) {
            Rectangle wanted = new Rectangle(x, y, w, h);
            for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                Rectangle screen = device.getDefaultConfiguration().getBounds();
                Rectangle visible = screen.intersection(wanted);
                if (visible.width >= 200 && visible.height >= 120) {
                    frame.setBounds(wanted);
                    break;
                }
            }
        } else {
            fitToScreen();
        }
        if (settings.getBoolean("window.maximized", false)) frame.setExtendedState(Frame.MAXIMIZED_BOTH);
    }

    /** Never open larger than the usable screen (small laptops, 150–200% scaling). */
    private void fitToScreen() {
        Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int w = Math.min(frame.getWidth(), usable.width - 40);
        int h = Math.min(frame.getHeight(), usable.height - 40);
        frame.setSize(Math.max(900, w), Math.max(600, h));
        frame.setLocationRelativeTo(null);
    }

    private void saveWindowState() {
        boolean maximized = (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
        settings.put("window.maximized", maximized);
        if (!maximized) {
            Rectangle b = frame.getBounds();
            settings.put("window.x", b.x);
            settings.put("window.y", b.y);
            settings.put("window.width", b.width);
            settings.put("window.height", b.height);
        }
        settings.put("theme", theme == StudioTheme.ROSE_DAWN ? "dawn" : "dark");
        if (leftAndCenter != null && leftAndCenter.getWidth() > 0) {
            settings.put("layout.explorerWidth", leftAndCenter.getDividerLocation());
            settings.put("layout.inspectorWidth", centerAndInspector.getWidth() - centerAndInspector.getDividerLocation());
            settings.put("layout.consoleHeight", vertical.getHeight() - vertical.getDividerLocation());
        }
        settings.put("lastProject", projectPath);
        settings.save();
    }

    private void openAsset(Path asset) {
        if (isTextEditorFile(asset)) {
            openScript(asset);
            return;
        }
        if (nbtWorkspace != null) {
            int code = indexOfWorkspace(WorkspaceState.Workspace.CODE_AI);
            if (code >= 0) {
                workspaces.setSelectedIndex(code);
                Component comp = workspaces.getComponentAt(code);
                if (comp instanceof JTabbedPane tools) {
                    tools.setSelectedComponent(nbtWorkspace);
                    nbtWorkspace.openFile(asset);
                }
            }
        }
    }

    private void buildWindow() {
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.setSize(1520, 960);
        frame.setMinimumSize(new Dimension(1100, 720));
        frame.setLocationRelativeTo(null);
        frame.setJMenuBar(buildMenu());

        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.getAccessibleContext().setAccessibleName("Main toolbar");
        JLabel profileLabel = new JLabel("Profile ");
        profileLabel.setLabelFor(profileBox);
        toolbar.add(profileLabel);
        profileBox.setToolTipText("<html>Choose which workspaces are open.<br>code_only and app_ui never start the GPU (0 MB VRAM).</html>");
        profileBox.getAccessibleContext().setAccessibleName("Workspace profile");
        profileBox.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean selected, boolean focus) {
                Component c = super.getListCellRendererComponent(list, value, index, selected, focus);
                if (value instanceof ProjectHub.ProjectProfile p) setText(profileLabel(p));
                return c;
            }
        });
        toolbar.add(profileBox);
        toolbar.addSeparator();
        toolbar.add(toolButton("Welcome Hub", "Templates, recent projects and the Environment Doctor", null, this::openWelcomeHub));
        toolbar.add(toolButton("Commands", "Search every action by name", Shortcuts.menuShift(KeyEvent.VK_P), this::openCommandPalette));
        toolbar.addSeparator();
        playButton = toolButton("▶ Play", "Play your world: walk around in it, break and place blocks", Shortcuts.plain(KeyEvent.VK_F5), this::togglePlay);
        toolbar.add(playButton);
        toolbar.add(toolButton("Test 2 Players", "Split-screen playtest for two local players", Shortcuts.shift(KeyEvent.VK_F5), this::startLocalPlaytest));
        toolbar.add(toolButton("Reload", "Hot-reload .rbis data and scene files from disk", Shortcuts.plain(KeyEvent.VK_F6), this::reloadProject));
        toolbar.addSeparator();
        toolbar.add(toolButton("Save World", "Save the voxel world's changed chunks to save/marshintine.rbicrate", null, this::saveVoxelWorld));
        toolbar.add(toolButton("Load World", "Reload the voxel world from save/marshintine.rbicrate", null, this::loadVoxelWorld));
        toolbar.add(toolButton("Pack .rbicrate", "Package the whole project into one shareable .rbicrate file", null, this::packProject));
        toolbar.add(toolButton("Bake GI", "Bake global-illumination lightmaps on the CPU (3D profiles)", null, this::beginBake));
        JButton themeToggle = toolButton(theme == StudioTheme.ROSE_DARK ? "Rose Dawn" : "E_DX Rose",
            "Switch between the dark E_DX Rose and light Rose Dawn themes", null, null);
        themeToggle.addActionListener(e -> {
            toggleTheme();
            themeToggle.setText(theme == StudioTheme.ROSE_DARK ? "Rose Dawn" : "E_DX Rose");
        });
        toolbar.add(themeToggle);
        toolbar.add(Box.createHorizontalGlue());
        bakeProgress.setStringPainted(true);
        bakeProgress.setString("Bake idle");
        bakeProgress.setToolTipText("Progress of the current GI lightmap bake");
        bakeProgress.setPreferredSize(new Dimension(160, 24));
        bakeProgress.setMaximumSize(new Dimension(180, 28));
        toolbar.add(bakeProgress);

        profileBox.addActionListener(e -> {
            ProjectHub.ProjectProfile selected = (ProjectHub.ProjectProfile) profileBox.getSelectedItem();
            if (selected == null) return;
            if (voxelPlaying) stopVoxelPlay();
            if (runtime != null && runtime.snapshot().playing()) {
                runtime.stop();
                if (simulationTimer != null) simulationTimer.stop();
            }
            var snapshot = workspaceState.selectProfile(selected);
            if (snapshot.profile().initializes3dRenderer && viewport == null) {
                log("3D profile selected; initializing its viewport workspace.");
            }
            if (!snapshot.profile().initializes3dRenderer && viewport != null) {
                viewport.stop();
                viewport = null;
            }
            rebuildWorkspaceTabs();
            applyTheme(theme);
            refreshExplorer();
            registerWorkspaceCommands();
            updateStatusRight();
            status.setText("Profile: " + selected.id + (selected.initializes3dRenderer
                ? " · 3D workspaces open" : " · Code mode, GPU not started"));
        });
        errorBanner = new ErrorBanner(theme, this::applyFix);
        JPanel top = new JPanel(new BorderLayout());
        top.add(toolbar, BorderLayout.NORTH);
        top.add(errorBanner, BorderLayout.SOUTH);
        frame.add(top, BorderLayout.NORTH);

        explorer.setRootVisible(false);
        explorer.setShowsRootHandles(true);
        explorer.addTreeSelectionListener(e -> handleTreeSelection());
        JScrollPane treeScroll = new JScrollPane(explorer);
        treeScroll.setPreferredSize(new Dimension(250, 600));
        JPanel left = new JPanel(new BorderLayout());
        JPanel explorerHeader = new JPanel(new BorderLayout());
        JLabel explorerLabel = new JLabel("Scene & Project Explorer");
        explorerLabel.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 6));
        JButton addObject = new JButton("+ Add Object");
        addObject.setToolTipText("Add a scene object (light, crystal, NPC, trigger…) at the viewport focus point");
        addObject.addActionListener(e -> showAddObjectPicker());
        explorerHeader.add(explorerLabel, BorderLayout.CENTER);
        explorerHeader.add(addObject, BorderLayout.EAST);
        left.add(explorerHeader, BorderLayout.NORTH);
        left.add(treeScroll, BorderLayout.CENTER);

        JPanel center = new JPanel(new BorderLayout());
        center.add(workspaces, BorderLayout.CENTER);
        inspectorPanel = new TypedInspectorPanel(theme, inspectorModel, inspectorTable,
            (key, value) -> {
                selectedProperties.put(key, value);
                commitInspectorEdit(0);
            },
            this::addComponent);
        inspectorModel.addTableModelListener(event -> {
            if (event.getType() == TableModelEvent.UPDATE) commitInspectorEdit(event.getFirstRow());
        });

        inspectorPanel.setMinimumSize(new Dimension(260, 200));
        left.setMinimumSize(new Dimension(180, 200));
        center.setMinimumSize(new Dimension(420, 200));
        centerAndInspector = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, center, inspectorPanel);
        centerAndInspector.setResizeWeight(1.0);
        centerAndInspector.setOneTouchExpandable(true);
        leftAndCenter = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, centerAndInspector);
        leftAndCenter.setResizeWeight(.17);
        leftAndCenter.setDividerLocation(250);
        leftAndCenter.setOneTouchExpandable(true);

        terminal.setEditable(false);
        terminal.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        diagnostics.setEditable(false);
        diagnostics.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        consoleTabs.addTab("RB-Term / QEMU Serial", new JScrollPane(terminal));
        consoleTabs.addTab("Diagnostics", new JScrollPane(diagnostics));
        consoleTabs.setPreferredSize(new Dimension(1000, 180));
        vertical = new JSplitPane(JSplitPane.VERTICAL_SPLIT, leftAndCenter, consoleTabs);
        vertical.setResizeWeight(.80);
        vertical.setDividerLocation(690);
        vertical.setOneTouchExpandable(true);
        frame.add(vertical, BorderLayout.CENTER);
        status.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        statusRight.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        statusRight.setToolTipText("Active profile, renderer and the two shortcuts worth remembering");
        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.add(status, BorderLayout.CENTER);
        statusBar.add(statusRight, BorderLayout.EAST);
        frame.add(statusBar, BorderLayout.SOUTH);

        installShortcuts();
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { close(); }
        });
        frame.getRootPane().registerKeyboardAction(e -> { if (errorBanner != null) errorBanner.hideBanner(); },
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        applyTheme(theme);
        updateStatusRight();
    }

    private JButton toolButton(String label, String description, KeyStroke shortcut, Runnable action) {
        JButton button = new JButton(label);
        button.setToolTipText(Shortcuts.tip(description, shortcut));
        button.getAccessibleContext().setAccessibleDescription(description);
        if (action != null) button.addActionListener(e -> action.run());
        return button;
    }

    private JMenuBar buildMenu() {
        JMenuBar bar = new JMenuBar();
        JMenu file = new JMenu("File");
        file.setMnemonic(KeyEvent.VK_F);
        file.add(menuItem("New Script (.rbis)…", Shortcuts.menu(KeyEvent.VK_N), "Create a script from a starter", this::newScript));
        file.add(menuItem("Open Script / Project / .rbicrate…", Shortcuts.menu(KeyEvent.VK_O), "Open a file, a project folder or a crate", this::openFileOrProject));
        file.add(menuItem("New Project from First Game Template…", null, "Copy the starter game into a new folder", this::createFromTemplate));
        file.add(menuItem("Welcome Hub…", null, "Templates, recent projects and the Environment Doctor", this::openWelcomeHub));
        JMenu recentMenu = new JMenu("Open Recent");
        recentMenu.addMenuListener(new javax.swing.event.MenuListener() {
            @Override public void menuSelected(javax.swing.event.MenuEvent e) {
                recentMenu.removeAll();
                List<Path> recent = recentProjects.list();
                if (recent.isEmpty()) {
                    JMenuItem none = new JMenuItem("No recent projects");
                    none.setEnabled(false);
                    recentMenu.add(none);
                }
                for (Path path : recent) {
                    JMenuItem item = new JMenuItem(path.getFileName() == null ? path.toString() : path.getFileName().toString());
                    item.setToolTipText(path.toString());
                    item.addActionListener(ev -> loadProjectFolder(path));
                    recentMenu.add(item);
                }
                StudioLookAndFeel.styleHierarchy(recentMenu.getPopupMenu(), theme);
            }
            @Override public void menuDeselected(javax.swing.event.MenuEvent e) { }
            @Override public void menuCanceled(javax.swing.event.MenuEvent e) { }
        });
        file.add(recentMenu);
        file.addSeparator();
        file.add(menuItem("Save", Shortcuts.menu(KeyEvent.VK_S), "Save the current script", this::saveScript));
        file.add(menuItem("Save As…", Shortcuts.menuShift(KeyEvent.VK_S), "Save the current script under a new name", this::saveScriptAs));
        file.add(menuItem("Close Tab", Shortcuts.menu(KeyEvent.VK_W), "Close the current script tab", this::closeEditorTab));
        file.addSeparator();
        file.add(menuItem("Pack .rbicrate…", null, "Package the whole project into one shareable file", this::packProject));
        file.add(menuItem("Export Game (Standalone / VPM / Steam)…", null, "Export a playable build", this::exportGameDialog));
        if (!Shortcuts.isMac()) {
            file.addSeparator();
            file.add(menuItem("Exit", null, "Close EDX-Studio", this::close));
        }
        bar.add(file);

        JMenu play = new JMenu("Play");
        play.setMnemonic(KeyEvent.VK_P);
        play.add(menuItem("Play / Stop", Shortcuts.plain(KeyEvent.VK_F5), "Start or stop Play-In-Editor", this::togglePlay));
        play.add(menuItem("Test 2 Players (Split-Screen)", Shortcuts.shift(KeyEvent.VK_F5), "Local split-screen playtest", this::startLocalPlaytest));
        play.add(menuItem("Hot-Reload Project Data", Shortcuts.plain(KeyEvent.VK_F6), "Reload .rbis data and scenes from disk", this::reloadProject));
        play.addSeparator();
        play.add(menuItem("Bake GI Lightmaps…", null, "CPU global-illumination bake", this::beginBake));
        bar.add(play);

        JMenu view = new JMenu("View");
        view.setMnemonic(KeyEvent.VK_V);
        view.add(menuItem("Command Palette…", Shortcuts.menuShift(KeyEvent.VK_P), "Search every action by name", this::openCommandPalette));
        view.addSeparator();
        for (int i = 0; i < workspaceOrder.length; i++) {
            WorkspaceState.Workspace workspace = workspaceOrder[i];
            view.add(menuItem(workspaceTitle(workspace), Shortcuts.menu(KeyEvent.VK_1 + i),
                "Switch to the " + workspaceTitle(workspace) + " workspace", () -> selectWorkspace(workspace)));
        }
        view.addSeparator();
        view.add(menuItem("Toggle Rose Dawn / E_DX Rose", null, "Light or dark theme", this::toggleTheme));
        view.add(menuItem("Use CPU Preview for 3D", null, "Draw the 3D scene without OpenGL (VMs, remote desktops, old GPUs)",
            () -> applyFix(FriendlyError.FIX_CPU_PREVIEW)));
        bar.add(view);

        JMenu help = new JMenu("Help");
        help.setMnemonic(KeyEvent.VK_H);
        help.add(menuItem("Quick Tour & Shortcuts", Shortcuts.plain(KeyEvent.VK_F1), "Workspaces and keyboard cheat sheet", this::showQuickTour));
        help.add(menuItem("Environment Doctor…", null, "Check Java, RBIScript, rendering and folders", this::openDoctor));
        help.add(menuItem("Install / Locate RBIScript…", null, "Point EDX-Studio at the rbis command", this::locateRbiScript));
        help.addSeparator();
        help.add(menuItem("Open Settings Folder", null, paths.configDir().toString(), () -> applyFix(EnvironmentDoctor.FIX_OPEN_SETTINGS)));
        help.add(menuItem("Open Crash Logs Folder", null, paths.logsDir().toString(), () -> {
            StudioPaths.ensureWritable(paths.logsDir());
            DesktopActions.open(paths.logsDir());
        }));
        help.add(menuItem("Report a Problem…", null, "Open the EDX-Studio issue tracker",
            () -> DesktopActions.browse("https://github.com/Edx-X11/EDX-Studio/issues")));
        help.addSeparator();
        help.add(menuItem("About EDX-Studio", null, "Version, licence and system details", this::showAbout));
        bar.add(help);
        return bar;
    }

    private static JMenuItem menuItem(String label, KeyStroke accelerator, String description, Runnable action) {
        JMenuItem item = new JMenuItem(label);
        if (accelerator != null) item.setAccelerator(accelerator);
        if (description != null && !description.isBlank()) item.setToolTipText(description);
        item.addActionListener(e -> action.run());
        return item;
    }

    private void openCommandPalette() {
        registerWorkspaceCommands();
        CommandPaletteDialog.show(frame, commands, theme);
    }

    private void openDoctor() {
        EnvironmentDoctorPanel.showDialog(frame, theme, this::doctorInputs, this::applyFix);
    }

    private void showAbout() {
        OsPlatform platform = OsPlatform.current();
        JLabel body = new JLabel("<html><body style='width:360px'><b>" + StudioVersion.label() + "</b><br>"
            + "Clean-room MIT-licensed Java 21 studio for RBIScript and RBI projects.<br><br>"
            + "Java " + Runtime.version() + " (" + ErrorBanner.escape(System.getProperty("java.vendor", "")) + ")<br>"
            + ErrorBanner.escape(platform.describe()) + "<br>"
            + "Renderer: " + ErrorBanner.escape(renderModeDescription().isBlank() ? "not started (0 MB VRAM)" : renderModeDescription()) + "<br>"
            + "Settings: " + ErrorBanner.escape(paths.configDir().toString()) + "<br><br>"
            + "Uses LWJGL 3.3.6 (BSD-3-Clause) and lwjgl3-awt (MIT).</body></html>");
        body.setIcon(new ImageIcon(new StudioIconGenerator().render(64)));
        body.setIconTextGap(14);
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(body);
        StudioLookAndFeel.styleHierarchy(panel, theme);
        Object[] options = {"GitHub page", "Close"};
        int choice = JOptionPane.showOptionDialog(frame, panel, "About EDX-Studio", JOptionPane.DEFAULT_OPTION,
            JOptionPane.PLAIN_MESSAGE, null, options, options[1]);
        if (choice == 0) DesktopActions.browse("https://github.com/Edx-X11/EDX-Studio");
    }

    private void selectWorkspace(WorkspaceState.Workspace workspace) {
        int index = indexOfWorkspace(workspace);
        if (index >= 0) {
            workspaces.setSelectedIndex(index);
            return;
        }
        status.setText(workspaceTitle(workspace) + " is not part of the " + profileBox.getSelectedItem()
            + " profile. Pick a profile that includes it (for example 'all').");
    }

    /** Fills the Command Palette with every action, profile and template. */
    private void registerCommands() {
        KeyStroke none = null;
        cmd("file.new", "File", "New Script", Shortcuts.menu(KeyEvent.VK_N), "Create a .rbis script from a starter", this::newScript);
        cmd("file.open", "File", "Open Script / Project / .rbicrate", Shortcuts.menu(KeyEvent.VK_O), "", this::openFileOrProject);
        cmd("file.save", "File", "Save", Shortcuts.menu(KeyEvent.VK_S), "", this::saveScript);
        cmd("file.saveAs", "File", "Save As", Shortcuts.menuShift(KeyEvent.VK_S), "", this::saveScriptAs);
        cmd("file.close", "File", "Close Tab", Shortcuts.menu(KeyEvent.VK_W), "", this::closeEditorTab);
        cmd("file.pack", "File", "Pack .rbicrate", none, "Package the project into one shareable file", this::packProject);
        cmd("file.export", "File", "Export Game", none, "Standalone, VPM or Steam build", this::exportGameDialog);
        cmd("template.firstGame", "Template", "New Project from First Game Template", none, "Copy the starter game into a new folder", this::createFromTemplate);
        cmd("hub.open", "Help", "Welcome Hub", none, "Templates, recent projects, Environment Doctor", this::openWelcomeHub);
        cmd("help.tour", "Help", "Quick Tour & Shortcuts", Shortcuts.plain(KeyEvent.VK_F1), "", this::showQuickTour);
        cmd("help.doctor", "Help", "Environment Doctor", none, "Check Java, RBIScript, rendering and folders", this::openDoctor);
        cmd("help.rbis", "Help", "Install / Locate RBIScript", none, "", this::locateRbiScript);
        cmd("help.about", "Help", "About EDX-Studio", none, "", this::showAbout);
        cmd("help.settings", "Help", "Open Settings Folder", none, paths.configDir().toString(), () -> applyFix(EnvironmentDoctor.FIX_OPEN_SETTINGS));
        cmd("play.toggle", "Play", "Play / Stop", Shortcuts.plain(KeyEvent.VK_F5), "", this::togglePlay);
        cmd("play.split", "Play", "Test 2 Players (Split-Screen)", Shortcuts.shift(KeyEvent.VK_F5), "", this::startLocalPlaytest);
        cmd("play.reload", "Play", "Hot-Reload Project Data", Shortcuts.plain(KeyEvent.VK_F6), "", this::reloadProject);
        cmd("world.save", "World", "Save Voxel World", none, "", this::saveVoxelWorld);
        cmd("world.load", "World", "Load Voxel World", none, "", this::loadVoxelWorld);
        cmd("world.bake", "World", "Bake GI Lightmaps", none, "Draft, High or Ultra preset", this::beginBake);
        cmd("world.add", "World", "Add Object", none, "Light, crystal, NPC, trigger…", this::showAddObjectPicker);
        cmd("view.theme", "Settings", "Toggle Rose Dawn / E_DX Rose Theme", none, "", this::toggleTheme);
        cmd("view.cpu", "Settings", "Use CPU Preview for 3D", none, "Draw the 3D scene without OpenGL", () -> applyFix(FriendlyError.FIX_CPU_PREVIEW));
        for (ProjectHub.ProjectProfile profile : ProjectHub.ProjectProfile.values()) {
            cmd("profile." + profile.id, "Profile", "Switch to " + profile.id,
                none, profile.initializes3dRenderer ? "Opens 3D workspaces (uses the GPU)" : "No GPU (0 MB VRAM)",
                () -> profileBox.setSelectedItem(profile));
        }
        registerWorkspaceCommands();
    }

    private void registerWorkspaceCommands() {
        commands.unregisterCategory("Workspace");
        for (int i = 0; i < workspaceOrder.length; i++) {
            WorkspaceState.Workspace workspace = workspaceOrder[i];
            if (indexOfWorkspace(workspace) < 0) continue;
            cmd("workspace." + workspace.name(), "Workspace", workspaceTitle(workspace),
                Shortcuts.menu(KeyEvent.VK_1 + i), "", () -> selectWorkspace(workspace));
        }
    }

    private void cmd(String id, String category, String title, KeyStroke key, String description, Runnable action) {
        commands.register(id, category, title, Shortcuts.text(key), description, action);
    }

    private void rebuildWorkspaceTabs() {
        if (voxelPlaying) stopVoxelPlay();
        if (activeEditorSession != null) activeEditorSession.capture();
        if (simulationTimer != null) { simulationTimer.stop(); simulationTimer = null; }
        if (kernelWorkbench != null) { kernelWorkbench.close(); kernelWorkbench = null; }
        if (localPlaytest != null) { localPlaytest.close(); localPlaytest = null; }
        environmentPanel = null;
        vulkanPanel = null;
        worldTabs = null;
        workspaces.removeAll();
        editor = null;
        activeEditorSession = null;
        scriptTabs = null;
        aiPanel = null;
        nbtWorkspace = null;
        texturePanel = null;
        cuboidWorkspace = null;
        logicWorkspace = null;

        ProjectHub.ProjectProfile profile = (ProjectHub.ProjectProfile) profileBox.getSelectedItem();
        if (profile == null) return;
        if (viewport != null) {
            // Rebuilding always creates a fresh viewport; release the old GL canvas and timer first.
            viewport.stop();
            viewport = null;
        }
        for (WorkspaceState.Workspace workspace : workspaceOrder) {
            if (!available(profile, workspace)) continue;
            JComponent content = switch (workspace) {
                case CODE_AI -> createCodeWorkspace(profile);
                case HAMMER_WORLD -> createWorldWorkspace();
                case MODELER_VOXEL -> createModelerWorkspace();
                case QUEST_LOGIC -> createQuestWorkspace();
                case KERNEL_OS -> createKernelWorkspace();
            };
            workspaces.addTab(workspaceTitle(workspace), content);
            workspaces.setToolTipTextAt(workspaces.getTabCount() - 1, Shortcuts.tip(workspaceDescription(workspace),
                Shortcuts.menu(KeyEvent.VK_1 + workspace.ordinal())));
        }
        int selectedIndex = indexOfWorkspace(workspaceState.snapshot().workspace());
        // A 3D game opens on its world, not on an empty script.
        int world = indexOfWorkspace(WorkspaceState.Workspace.HAMMER_WORLD);
        if (profile == ProjectHub.ProjectProfile.GAME_3D && world >= 0) selectedIndex = world;
        if (selectedIndex >= 0) workspaces.setSelectedIndex(selectedIndex);
        applyTheme(theme);
    }

    private JComponent createCodeWorkspace(ProjectHub.ProjectProfile profile) {
        JTabbedPane tools = new JTabbedPane();
        scriptTabs = new JTabbedPane();
        scriptTabs.addChangeListener(e -> activateEditorTab());
        scriptTabs.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isMiddleMouseButton(e)) {
                    int index = scriptTabs.indexAtLocation(e.getX(), e.getY());
                    if (index >= 0) {
                        Component comp = scriptTabs.getComponentAt(index);
                        for (EditorTabSession s : List.copyOf(openSessions)) {
                            if (s.editor() == comp) {
                                closeSession(s);
                                break;
                            }
                        }
                    }
                }
            }
        });

        if (openSessions.isEmpty()) {
            Path initial = projectPath.resolve("scenes/main_world.rbis").toAbsolutePath().normalize();
            try {
                String source = Files.isRegularFile(initial)
                    ? Files.readString(initial, StandardCharsets.UTF_8)
                    : "// RBIScript\n@server\nfn main() {\n}\n";
                registerEditorSession(initial, source, source);
            } catch (IOException ex) {
                registerEditorSession(initial, "// Unable to open initial script: " + ex.getMessage() + "\n", "");
            }
        }
        for (EditorTabSession session : openSessions) addEditorTab(session);
        if (!openSessions.isEmpty()) activateEditorTab();

        tools.addTab("Scripts", scriptTabs);
        aiPanel = new StudioAiPanel(editor, theme, projectPath, this::launchCliAgent);
        tools.addTab("AI Assistant & Diff", aiPanel);
        nbtWorkspace = new NbtWorkspacePanel(theme);
        tools.addTab("NBT & Schematics", nbtWorkspace);
        if (profile.activeWorkspaces.contains(ProjectHub.Workspace.TEXTURE_2D)) {
            texturePanel = new TextureCanvasPanel(theme);
            tools.addTab("2D Texture Studio", texturePanel);
        }
        return tools;
    }

    private JComponent createWorldWorkspace() {
        worldTabs = new JTabbedPane();
        viewport = new ViewportWidget(theme, this::log, index -> {
            if (runtime == null) return;
            List<String> entities = runtime.snapshot().entities();
            if (!entities.isEmpty()) {
                showInspector(new NodeRef("entity", entities.get(Math.floorMod(index, entities.size()))));
            }
        });
        viewport.setFallbackListener(reason -> SwingUtilities.invokeLater(() -> {
            updateStatusRight();
            if (!ViewportWidget.cpuPreviewRequested()) {
                showError(FriendlyError.of("3D is using the CPU preview",
                    "OpenGL 3.3 could not start here (" + reason + "), so the scene is drawn by the CPU.",
                    "Common in virtual machines, remote desktops and older GPUs. Editing, playing and baking still work.",
                    "Open Environment Doctor", "doctor"));
            }
        }));
        if (runtime != null) {
            viewport.setMovementInput(runtime::move);
            viewport.setEntities(runtime.snapshot().entities());
            viewport.setSceneBackground(runtime.snapshot().background());
        }

        JPanel worldPanel = new JPanel(new BorderLayout());
        JToolBar controls = new JToolBar();
        controls.setFloatable(false);

        JButton moveBtn = new JButton("Move");
        moveBtn.setToolTipText("Move gizmo: drag the coloured arrows to move the selection (also in the Q menu)");
        moveBtn.addActionListener(e -> { viewport.setGizmoMode(ViewportWidget.GizmoMode.MOVE); status.setText("Gizmo: Move"); });
        JButton rotBtn = new JButton("Rotate");
        rotBtn.setToolTipText("Rotate gizmo (also in the Q menu)");
        rotBtn.addActionListener(e -> { viewport.setGizmoMode(ViewportWidget.GizmoMode.ROTATE); status.setText("Gizmo: Rotate"); });
        JButton scaleBtn = new JButton("Scale");
        scaleBtn.setToolTipText("Scale gizmo (also in the Q menu)");
        scaleBtn.addActionListener(e -> { viewport.setGizmoMode(ViewportWidget.GizmoMode.SCALE); status.setText("Gizmo: Scale"); });

        JToggleButton snapBtn = new JToggleButton("Grid Snap");
        snapBtn.setToolTipText("Snap moved objects to the grid");
        snapBtn.addActionListener(e -> { viewport.setGridSnap(snapBtn.isSelected()); status.setText("Grid snap " + (snapBtn.isSelected() ? "on" : "off")); });

        JButton shadingBtn = new JButton("Shading: Lit + GI");
        shadingBtn.setToolTipText("Cycle shading: Lit + GI → Shaded → Wireframe");
        shadingBtn.addActionListener(e -> {
            ViewportWidget.ShadingMode next = switch (viewport.shadingMode()) {
                case LIT_GI -> ViewportWidget.ShadingMode.SHADED;
                case SHADED -> ViewportWidget.ShadingMode.WIREFRAME;
                case WIREFRAME -> ViewportWidget.ShadingMode.LIT_GI;
            };
            viewport.setShadingMode(next);
            shadingBtn.setText("Shading: " + switch (next) {
                case LIT_GI -> "Lit + GI";
                case SHADED -> "Shaded";
                case WIREFRAME -> "Wireframe";
            });
        });

        JToggleButton skyBtn = new JToggleButton("Skybox", true);
        skyBtn.setToolTipText("Show the RBI Atmos sky or HDRI");
        skyBtn.addActionListener(e -> viewport.setShowSkybox(skyBtn.isSelected()));
        JToggleButton gridBtn = new JToggleButton("Grid", true);
        gridBtn.setToolTipText("Show the ground grid");
        gridBtn.addActionListener(e -> viewport.setShowGrid(gridBtn.isSelected()));
        JToggleButton probesBtn = new JToggleButton("Probes", true);
        probesBtn.setToolTipText("Show baked light probes");
        probesBtn.addActionListener(e -> viewport.setShowProbes(probesBtn.isSelected()));

        for (AbstractButton b : List.of(moveBtn, rotBtn, scaleBtn, snapBtn, shadingBtn, skyBtn, gridBtn, probesBtn)) {
            controls.add(b);
        }

        JSlider speed = new JSlider(1, 20, 6);
        speed.setToolTipText("Camera fly speed");
        speed.addChangeListener(e -> viewport.setFlySpeed(speed.getValue() * 0.08f));
        controls.add(new JLabel(" Fly speed "));
        controls.add(speed);

        worldPanel.add(controls, BorderLayout.NORTH);
        worldPanel.add(viewport, BorderLayout.CENTER);
        worldTabs.addTab("World Viewport", worldPanel);

        vulkanPanel = new VulkanStatusPanel(theme);
        worldTabs.addTab("Device Capabilities", vulkanPanel);

        localPlaytest = new LocalPlaytestPanel(theme);
        worldTabs.addTab("2 Player Playtest", localPlaytest);

        worldTabs.addTab("Toolbox", createToolboxPanel());

        environmentPanel = new EnvironmentPanel(projectPath, theme, settings -> {
            if (viewport != null) {
                viewport.setEnvironment(settings);
                viewport.setSceneBackground(hex(settings.horizonRgb()));
            }
        });
        worldTabs.addTab("Environment & Skybox", environmentPanel);
        return worldTabs;
    }

    private JComponent createModelerWorkspace() {
        cuboidWorkspace = new CuboidWorkspacePanel(projectPath, theme, this::log);
        texturePanel = cuboidWorkspace.textureCanvas();
        return cuboidWorkspace;
    }

    private JComponent createQuestWorkspace() {
        logicWorkspace = new VisualLogicWorkspacePanel(theme, this::log);
        return logicWorkspace;
    }

    private JComponent createKernelWorkspace() {
        kernelWorkbench = new KernelWorkbenchPanel(projectPath, theme, this::log);
        return kernelWorkbench;
    }

    /**
     * Keys that are not menu accelerators. Ctrl/Cmd+1..5, F1, F5, Shift+F5, F6 and the File
     * shortcuts live on menu items so they appear in the menus and the Command Palette.
     */
    private void installShortcuts() {
        bind("Q", "quick-actions", this::showQuickActions);
        bindVoxelMovement(KeyEvent.VK_W, "voxel-forward",
            () -> voxelInput.forward = true, () -> voxelInput.forward = false);
        bindVoxelMovement(KeyEvent.VK_S, "voxel-backward",
            () -> voxelInput.backward = true, () -> voxelInput.backward = false);
        bindVoxelMovement(KeyEvent.VK_A, "voxel-left",
            () -> voxelInput.left = true, () -> voxelInput.left = false);
        bindVoxelMovement(KeyEvent.VK_D, "voxel-right",
            () -> voxelInput.right = true, () -> voxelInput.right = false);
        bindVoxelMovement(KeyEvent.VK_SPACE, "voxel-jump",
            () -> voxelInput.jump = true, () -> voxelInput.jump = false);
        bindVoxelMovement(KeyEvent.VK_SHIFT, "voxel-sprint",
            () -> voxelInput.sprint = true, () -> voxelInput.sprint = false);
        for (int slot = 1; slot <= 9; slot++) {
            final int selected = slot - 1;
            bindVoxelMovement(KeyEvent.VK_0 + slot, "voxel-slot-" + slot,
                () -> { if (voxelSession != null) voxelSession.selectSlot(selected); }, () -> { });
        }
        bind("E", "mobsi", () -> {
            if (runtime != null && runtime.interact()) log("mobsi: anvil interaction · +10 score");
        });
    }

    private void bind(String key, String name, Runnable action) {
        frame.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), name);
        frame.getRootPane().getActionMap().put(name, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                Component focusOwner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                if (key.length() == 1 && focusOwner instanceof javax.swing.text.JTextComponent) return;
                action.run();
            }
        });
    }

    private void bindVoxelMovement(int keyCode, String actionName, Runnable onPress, Runnable onRelease) {
        InputMap inputMap = frame.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap actionMap = frame.getRootPane().getActionMap();
        inputMap.put(KeyStroke.getKeyStroke(keyCode, 0), actionName + ".press");
        inputMap.put(KeyStroke.getKeyStroke(keyCode, 0, true), actionName + ".release");
        actionMap.put(actionName + ".press", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) {
                if (!voxelKeysActive()) return;
                onPress.run();
            }
        });
        actionMap.put(actionName + ".release", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) {
                if (!voxelKeysActive()) return;
                onRelease.run();
            }
        });
    }

    private boolean voxelKeysActive() {
        // The play view reads the keyboard itself while it is showing.
        if (voxelView != null) return false;
        if (!voxelPlaying || voxelSession == null) return false;
        Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return !(focus instanceof javax.swing.text.JTextComponent);
    }

    private void togglePlay() {
        if (voxelPlayAvailable()) {
            if (voxelPlaying) stopVoxelPlay();
            else startVoxelPlay();
            return;
        }
        if (runtime == null) return;
        if (runtime.snapshot().playing()) {
            runtime.stop();
            if (simulationTimer != null) simulationTimer.stop();
            log("Play-In-Editor stopped.");
        } else {
            runtime.start();
            simulationTimer = new Timer(50, e -> tickSimulation());
            simulationTimer.start();
            log("Play-In-Editor started · F5 to stop · E near the anvil to interact.");
        }
        updateRuntimeHud();
    }

    private void startLocalPlaytest() {
        if (localPlaytest == null) {
            status.setText("Select a profile with the World & Hammer workspace to start local playtest.");
            return;
        }
        int world = indexOfWorkspace(WorkspaceState.Workspace.HAMMER_WORLD);
        if (world >= 0) workspaces.setSelectedIndex(world);
        if (worldTabs != null) worldTabs.setSelectedComponent(localPlaytest);
        localPlaytest.start();
    }

    private JPanel createToolboxPanel() {
        JPanel panel = new JPanel(new GridLayout(0, 3, 12, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        String[][] entries = {
            {"3D Mesh", "Static cuboid or imported .rbimesh prop"},
            {"Rose Crystal", "Emissive Marshintine crystal bounce source"},
            {"Point / Spot Light", "Dynamic realtime + Bakery GI emitter"},
            {"Skybox & Weather", "RBI Atmos 24h sky or HDRI cubemap"},
            {"NPC with Routine", "Scheduled village blacksmith actor"},
            {"Interactive mobsi Anvil", "E-interactable crafting station (+10 score)"},
            {"Trigger Volume", "Spatial RBIScript event zone"},
            {"UI HUD Label", "StarterGui overlay element"}
        };
        for (String[] entry : entries) {
            JButton card = new JButton("<html><b>✦  " + entry[0] + "</b><br><small>" + entry[1] + "</small></html>");
            card.setPreferredSize(new Dimension(200, 76));
            card.setToolTipText("Spawn " + entry[0] + " into the current scene");
            card.addActionListener(e -> spawnObject(entry[0]));
            panel.add(card);
        }
        return panel;
    }

    private void showAddObjectPicker() {
        String[] catalog = {
            "Mesh / 3D Mesh",
            "Mesh / Rose Crystal",
            "Lighting / Point Light",
            "Lighting / Spot Light",
            "Environment / Skybox & Weather",
            "Characters / NPC with Routine",
            "Interactables / mobsi Anvil",
            "Triggers / Trigger Volume",
            "UI / HUD Label"
        };
        JTextField search = new JTextField();
        DefaultListModel<String> model = new DefaultListModel<>();
        for (String row : catalog) model.addElement(row);
        JList<String> results = new JList<>(model);
        results.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        results.setSelectedIndex(0);
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            private void update() {
                String query = search.getText().toLowerCase(Locale.ROOT);
                model.clear();
                for (String row : catalog) if (row.toLowerCase(Locale.ROOT).contains(query)) model.addElement(row);
                if (!model.isEmpty()) results.setSelectedIndex(0);
            }
            public void insertUpdate(javax.swing.event.DocumentEvent e) { update(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { update(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { update(); }
        });
        JPanel picker = new JPanel(new BorderLayout(6, 6));
        picker.setPreferredSize(new Dimension(430, 360));
        picker.add(search, BorderLayout.NORTH);
        picker.add(new JScrollPane(results), BorderLayout.CENTER);
        StudioLookAndFeel.styleHierarchy(picker, theme);
        int choice = JOptionPane.showConfirmDialog(frame, picker, "Add Object", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (choice == JOptionPane.OK_OPTION && results.getSelectedValue() != null) {
            spawnObject(results.getSelectedValue().substring(results.getSelectedValue().indexOf('/') + 2));
        }
    }

    private void spawnObject(String label) {
        if (runtime == null) {
            log("Open a project before adding scene objects.");
            return;
        }
        String name = runtime.spawnEntity(label);
        if (viewport != null) viewport.setEntities(runtime.snapshot().entities());
        showInspector(new NodeRef("entity", name));
        status.setText("Added " + name + " at the viewport focus.");
        log("Added scene object: " + name);
        refreshExplorer();
    }

    private void showQuickActions() {
        int world = indexOfWorkspace(WorkspaceState.Workspace.HAMMER_WORLD);
        if (world < 0 || workspaces.getSelectedIndex() != world || viewport == null) return;
        JPopupMenu menu = new JPopupMenu("Quick Actions (Q)");
        addQuickItem(menu, "Add Object…", this::showAddObjectPicker);
        menu.addSeparator();
        addQuickItem(menu, "Move Gizmo", () -> { viewport.setGizmoMode(ViewportWidget.GizmoMode.MOVE); status.setText("Gizmo: Move"); });
        addQuickItem(menu, "Rotate Gizmo", () -> { viewport.setGizmoMode(ViewportWidget.GizmoMode.ROTATE); status.setText("Gizmo: Rotate"); });
        addQuickItem(menu, "Scale Gizmo", () -> { viewport.setGizmoMode(ViewportWidget.GizmoMode.SCALE); status.setText("Gizmo: Scale"); });
        addQuickItem(menu, "Turn On Grid Snap", () -> { viewport.setGridSnap(true); status.setText("Grid snap on"); });
        menu.addSeparator();
        addQuickItem(menu, "Bake GI Lightmaps…", this::beginBake);
        StudioLookAndFeel.styleHierarchy(menu, theme);
        menu.show(viewport, Math.max(20, viewport.getWidth() / 2 - 80), Math.max(20, viewport.getHeight() / 2 - 90));
    }

    private static void addQuickItem(JPopupMenu menu, String label, Runnable action) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(e -> action.run());
        menu.add(item);
    }

    private static String hex(float[] rgb) {
        return String.format("#%02X%02X%02X", Math.round(rgb[0] * 255), Math.round(rgb[1] * 255), Math.round(rgb[2] * 255));
    }

    private void tickSimulation() {
        if (voxelPlaying && voxelSession != null) {
            long nowNanos = System.nanoTime();
            double dt = lastVoxelTick == 0 ? 1 / 60.0 : Math.min(0.1, (nowNanos - lastVoxelTick) / 1e9);
            lastVoxelTick = nowNanos;
            if (voxelView != null) {
                voxelSession.tick(dt, voxelView.forward(), voxelView.backward(), voxelView.left(), voxelView.right(),
                    voxelView.jump(), voxelView.sprint());
                voxelView.repaint();
            } else {
                voxelSession.tick(dt,
                    voxelInput.forward, voxelInput.backward, voxelInput.left, voxelInput.right,
                    voxelInput.jump, voxelInput.sprint);
            }
            if (++voxelHudTicks % 15 == 0) updateVoxelHud();
            return;
        }
        runtime.tick();
        frameCount++;
        long now = System.nanoTime();
        if (now - lastFpsTime >= 1_000_000_000L) {
            fps = frameCount * 1e9 / (now - lastFpsTime);
            frameCount = 0;
            lastFpsTime = now;
        }
        updateRuntimeHud();
    }

    private void updateRuntimeHud() {
        if (runtime == null) return;
        FirstGameRuntime.Snapshot snap = runtime.snapshot();
        status.setText((snap.playing() ? "PLAY" : "STOPPED") + " · " + snap.smithRoutine()
            + " · " + snap.entities().size() + " scene entities · " + snap.loadedDataEntries() + " data entries");
        if (viewport != null) viewport.setHud(snap, fps);
    }

    private boolean voxelPlayAvailable() {
        Object profile = profileBox.getSelectedItem();
        return viewport != null && (profile == ProjectHub.ProjectProfile.GAME_3D
            || profile == ProjectHub.ProjectProfile.ALL_IN_ONE);
    }

    private Path voxelWorldFile() {
        return projectPath.resolve("save").resolve("marshintine.rbicrate");
    }

    private void startVoxelPlay() {
        if (voxelSession == null) {
            try {
                voxelSession = new MarshintineVoxelSession(voxelWorldFile(), 0x4D415253L,
                    VoxelChunkEngine.Season.SPRING);
            } catch (IOException | RuntimeException failure) {
                showError(FriendlyError.from("load the Marshintine world", failure));
                return;
            }
        }
        if (runtime != null && runtime.snapshot().playing()) runtime.stop();
        voxelPlaying = true;
        lastVoxelTick = 0;
        // Show the world itself, from the player's eyes, where the editor's scene was.
        int world = indexOfWorkspace(WorkspaceState.Workspace.HAMMER_WORLD);
        if (world >= 0) workspaces.setSelectedIndex(world);
        if (worldTabs != null) worldTabs.setSelectedIndex(0);
        voxelView = new VoxelWorldView();
        voxelView.setStopHint("F5   stop and save");
        voxelView.attach(voxelSession, new VoxelWorldView.Actions() {
            @Override public void look(float deltaYaw, float deltaPitch) { voxelSession.look(deltaYaw, deltaPitch); }
            @Override public void breakBlock() { voxelSession.breakBlock(); }
            @Override public void placeBlock() { voxelSession.placeBlock(); }
            @Override public void selectSlot(int slot) { voxelSession.selectSlot(slot); }
            @Override public void nextSlot(int delta) { voxelSession.selectNextSlot(delta); }
        });
        viewport.showPlayView(voxelView);
        if (playButton != null) playButton.setText("■ Stop");
        simulationTimer = new Timer(16, e -> tickSimulation());
        simulationTimer.start();
        log("Playing the Marshintine world · click it to look around · WASD walk · Space jump · Shift run · left click breaks, right click places · F5 stops.");
        updateVoxelHud();
    }

    private void stopVoxelPlay() {
        voxelPlaying = false;
        voxelInput.clear();
        wireVoxelInput(false);
        if (simulationTimer != null) simulationTimer.stop();
        if (viewport != null) viewport.hidePlayView();
        if (playButton != null) playButton.setText("▶ Play");
        if (voxelView != null) voxelView.attach(null, null);
        voxelView = null;
        if (voxelSession != null) {
            try {
                int dirty = voxelSession.save();
                log("Marshintine regions saved (" + dirty + " dirty chunks flushed).");
            } catch (IOException failure) {
                log("Marshintine world save failed: " + failure.getMessage());
            }
        }
        updateVoxelHud();
    }

    private void wireVoxelInput(boolean enabled) {
        if (viewport == null) return;
        viewport.setVoxelInput(enabled ? new ViewportWidget.VoxelInput() {
            @Override public void onLook(float deltaYaw, float deltaPitch) {
                if (voxelPlaying && voxelSession != null) voxelSession.look(deltaYaw, deltaPitch);
            }
            @Override public void onPrimary() {
                if (voxelPlaying && voxelSession != null && voxelSession.breakBlock()) updateVoxelHud();
            }
            @Override public void onSecondary() {
                if (voxelPlaying && voxelSession != null && voxelSession.placeBlock()) updateVoxelHud();
            }
        } : null, enabled);
    }

    private void updateVoxelHud() {
        if (voxelSession == null) {
            status.setText("Marshintine world not loaded · press F5 in a 3D profile to generate one");
            return;
        }
        String hud = (voxelPlaying ? "PLAY · " : "STOPPED · ") + voxelSession.hudText();
        status.setText(hud);
        if (viewport != null) viewport.setVoxelHud(hud);
    }

    private void saveVoxelWorld() {
        if (voxelSession == null) {
            log("Start Marshintine voxel play (F5) or load a world before saving.");
            return;
        }
        try {
            int dirty = voxelSession.save();
            log("Saved " + voxelSession.saveFile() + " (" + dirty + " dirty chunks written to region crate).");
            updateVoxelHud();
        } catch (IOException | RuntimeException failure) {
            showError(FriendlyError.from("save the voxel world", failure));
        }
    }

    private void loadVoxelWorld() {
        if (voxelPlaying) stopVoxelPlay();
        try {
            voxelSession = new MarshintineVoxelSession(voxelWorldFile(), 0x4D415253L,
                VoxelChunkEngine.Season.SPRING);
            log("Loaded world regions from " + voxelWorldFile());
            updateVoxelHud();
        } catch (IOException | RuntimeException failure) {
            showError(FriendlyError.from("load the voxel world", failure));
        }
    }

    private void reloadProject() {
        if (runtime == null) return;
        try {
            FirstGameRuntime.Snapshot snapshot = runtime.reload();
            if (viewport != null) {
                viewport.setEntities(snapshot.entities());
                viewport.setSceneBackground(snapshot.background());
            }
            refreshExplorer();
            updateRuntimeHud();
            log("/reload completed · " + snapshot.loadedDataEntries() + " data entries hot-swapped from disk.");
        } catch (IOException | RuntimeException ex) {
            log("/reload failed: " + ex.getMessage());
        }
    }

    private void startProjectWatcher() {
        closeProjectWatcher();
        try {
            projectWatcher = new ProjectFileWatcher(projectPath, changed ->
                SwingUtilities.invokeLater(() -> onProjectFilesChanged(changed)));
            projectWatcher.start();
            log("Live disk reload armed for " + projectPath + " (250 ms debounce).");
        } catch (IOException failure) {
            log("Live disk reload unavailable: " + failure.getMessage());
        }
    }

    private void closeProjectWatcher() {
        if (projectWatcher != null) {
            projectWatcher.close();
            projectWatcher = null;
        }
    }

    private void onProjectFilesChanged(java.util.Set<Path> changed) {
        boolean reloadData = false;
        for (Path file : changed) {
            Path key = file.toAbsolutePath().normalize();
            EditorTabSession session = findSessionByPath(key);
            if (session == null) {
                reloadData = true;
                continue;
            }
            if (session.dirty()) {
                log("Live reload skipped for unsaved buffer " + key.getFileName());
                reloadData = true;
                continue;
            }
            try {
                String source = Files.readString(key, StandardCharsets.UTF_8);
                session.editor().loadSource(source);
                session.markSaved();
                refreshEditorTabTitle(session);
                log("Live reload refreshed clean buffer " + key.getFileName());
                reloadData = true;
            } catch (IOException failure) {
                log("Live reload failed for " + key.getFileName() + ": " + failure.getMessage());
            }
        }
        if (reloadData) reloadProject();
    }

    private void launchCliAgent(StudioAiPanel.AgentLaunchRequest request) {
        try {
            Process process = new CliAgentBridge().launchAgent(request.kind(), request.projectDir(), request.prompt());
            log("Launched " + request.kind().displayName + " (pid " + process.pid() + ") with prompt: "
                + (request.prompt().isBlank() ? "<empty>" : request.prompt()));
        } catch (IOException | RuntimeException failure) {
            showError(FriendlyError.of("Could not start " + request.kind().displayName,
                "The '" + request.kind().executable + "' command could not be started: " + failure.getMessage(),
                "Install it (it must be on PATH, or in ~/.local/bin, Homebrew or npm's global folder) and reopen the AI Assistant tab.",
                "", ""));
        }
    }

    private void beginBake() {
        if (viewport == null) {
            log("Bake GI requires a 3D profile.");
            return;
        }
        BakeryLightmapper.Settings settings = BakeryBakeDialog.show(frame, theme);
        if (settings == null) return;
        bakeProgress.setValue(0);
        bakeProgress.setString("Baking…");
        EnvironmentSettings environment = environmentPanel == null ? EnvironmentSettings.defaults() : environmentPanel.settings();
        new LightmapBakeController().bake(
            settings,
            environment.sunDirection(),
            environment.sunColor(),
            environment.horizonRgb(),
            percent -> SwingUtilities.invokeLater(() -> {
                bakeProgress.setValue(percent);
                bakeProgress.setString("Baking " + percent + "%");
            }),
            result -> SwingUtilities.invokeLater(() -> {
                if (viewport != null) viewport.applyLightmap(result);
                bakeProgress.setValue(100);
                bakeProgress.setString("Bake applied · " + result.probes().size() + " probes");
                log("CPU GI bake applied (" + settings.preset() + ", " + settings.resolution()
                    + "px, " + settings.lightMode() + ", probes=" + result.probes().size() + ").");
            })
        );
    }

    private void exportGameDialog() {
        GameExporter.Target target = (GameExporter.Target) JOptionPane.showInputDialog(
            frame, "Choose export target", "Export Game",
            JOptionPane.PLAIN_MESSAGE, null, GameExporter.Target.values(), GameExporter.Target.STANDALONE);
        if (target == null) return;
        String appId = "";
        if (target == GameExporter.Target.STEAM) {
            appId = JOptionPane.showInputDialog(frame, "Numeric Steam App ID (e.g. 480)");
            if (appId == null || appId.isBlank()) return;
        }
        JFileChooser chooser = new JFileChooser(projectPath.toAbsolutePath().getParent().toFile());
        chooser.setSelectedFile(new java.io.File(projectPath.getFileName() + "-" + target.name().toLowerCase(Locale.ROOT) + ".zip"));
        if (chooser.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        try {
            var report = new GameExporter().export(target, projectPath, chooser.getSelectedFile().toPath(),
                projectPath.getFileName().toString(), appId, Map.of());
            log("Exported " + target + " -> " + report.output().getFileName() + " (" + report.files().size() + " files)");
            for (String diag : report.diagnostics()) log("Export note: " + diag);
        } catch (Exception ex) {
            showError(FriendlyError.from("export the " + target + " build", ex));
        }
    }

    private void refreshExplorer() {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("EDX-Studio");
        DefaultMutableTreeNode workspaceNode = node(root, new NodeRef("entity", "Workspace"));
        List<String> entities = runtime == null
            ? List.of("Terrain", "Rose Shrine", "Village Anvil", "Player")
            : runtime.snapshot().entities();
        for (String entity : entities) node(workspaceNode, new NodeRef("entity", entity));
        DefaultMutableTreeNode replicated = node(root, new NodeRef("entity", "ReplicatedStorage"));
        DefaultMutableTreeNode data = node(replicated, new NodeRef("entity", "Data"));
        DataRegistry registry = runtime == null ? null : runtime.registry();
        if (registry != null) {
            for (String type : List.of("data_item", "data_biome", "data_loot")) {
                for (String id : registry.entries(type).keySet()) node(data, new NodeRef(type, id));
            }
        }
        node(root, new NodeRef("entity", "ServerScriptService"));
        DefaultMutableTreeNode starter = node(root, new NodeRef("entity", "StarterGui"));
        node(starter, new NodeRef("entity", "Rose HUD"));
        DefaultMutableTreeNode files = node(root, new NodeRef("entity", "Project Files"));
        if (Files.isDirectory(projectPath)) addFileNodes(files, projectPath, 0);
        explorer.setModel(new DefaultTreeModel(root));
        for (int i = 0; i < explorer.getRowCount(); i++) explorer.expandRow(i);
    }

    private DefaultMutableTreeNode node(DefaultMutableTreeNode parent, Object data) {
        DefaultMutableTreeNode child = new DefaultMutableTreeNode(data);
        parent.add(child);
        return child;
    }

    private void addFileNodes(DefaultMutableTreeNode parent, Path path, int depth) {
        if (depth > 5) return;
        try (var children = Files.list(path)) {
            for (Path child : children.sorted().toList()) {
                if (Files.isSymbolicLink(child)) continue;
                DefaultMutableTreeNode next = node(parent, new FileRef(child));
                if (Files.isDirectory(child)) addFileNodes(next, child, depth + 1);
            }
        } catch (IOException ex) {
            log("File tree: " + ex.getMessage());
        }
    }

    private void handleTreeSelection() {
        Object value = explorer.getLastSelectedPathComponent();
        if (!(value instanceof DefaultMutableTreeNode selected)) return;
        Object user = selected.getUserObject();
        if (user instanceof FileRef fileRef) {
            Path path = fileRef.path();
            if (Files.isRegularFile(path)) {
                if (isTextEditorFile(path)) openScript(path);
                else openAsset(path);
            }
            Path rel = path.startsWith(projectPath) ? projectPath.relativize(path) : path.getFileName();
            showInspector(new NodeRef("file", rel.toString().replace('\\', '/')));
            return;
        }
        if (user instanceof NodeRef ref) showInspector(ref);
    }

    private void showInspector(NodeRef ref) {
        selectedDataType = ref.kind().startsWith("data_") ? ref.kind() : null;
        selectedDataId = selectedDataType == null ? null : ref.id();
        selectedEntity = ref.id();
        inspectorPanel.setEntityTitle(ref.id());
        selectedProperties.clear();
        if (selectedDataType != null && runtime != null) {
            runtime.registry().find(selectedDataType, selectedDataId)
                .ifPresent(entry -> selectedProperties.putAll(entry.components()));
        } else {
            selectedProperties.put("Transform.position",
                selectedEntity.equals("Player") && runtime != null
                    ? (runtime.snapshot().playerX() + ", 0, " + runtime.snapshot().playerZ())
                    : "0, 0, 0");
            selectedProperties.put("Transform.rotation", "0, 0, 0");
            selectedProperties.put("Transform.scale", "1, 1, 1");
            if (selectedEntity.equals("Rose Shrine")) selectedProperties.put("EmissiveColor", "#F472B6");
            if (selectedEntity.equals("Workspace")) selectedProperties.put("BackgroundColor", runtime == null ? "#18131D" : runtime.snapshot().background());
            if (selectedEntity.equals("Player")) {
                selectedProperties.put("Health", 100);
                selectedProperties.put("Score", runtime == null ? 0 : runtime.snapshot().score());
            }
            if (selectedEntity.equals("Village Anvil")) selectedProperties.put("Interaction", "mobsi.anvil");
        }
        inspectorModel.setRowCount(0);
        selectedProperties.forEach((key, value) -> inspectorModel.addRow(new Object[]{key, String.valueOf(value)}));
        inspectorPanel.setProperties(selectedProperties);
    }

    private void addComponent() {
        String name = JOptionPane.showInputDialog(frame, "Component name", "Add Component", JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.isBlank()) return;
        selectedProperties.put(name.trim(), "");
        inspectorModel.addRow(new Object[]{name.trim(), ""});
        inspectorPanel.setProperties(selectedProperties);
        commitInspectorEdit(inspectorModel.getRowCount() - 1);
    }

    private void commitInspectorEdit(int ignoredRow) {
        if (selectedDataType != null && runtime != null) {
            Map<String, Object> next = new LinkedHashMap<>();
            for (int row = 0; row < inspectorModel.getRowCount(); row++) {
                next.put(String.valueOf(inspectorModel.getValueAt(row, 0)), inspectorModel.getValueAt(row, 1));
            }
            runtime.registry().register(selectedDataType, selectedDataId, next);
        }
        Object bg = selectedProperties.get("BackgroundColor");
        if (bg != null && viewport != null) viewport.setSceneBackground(String.valueOf(bg));
    }

    private void loadProjectFolder(Path dir) {
        if (voxelPlaying) stopVoxelPlay();
        else if (voxelSession != null && voxelSession.unsavedChunkCount() > 0) saveVoxelWorld();
        voxelSession = null;
        closeProjectWatcher();
        Path previous = projectPath;
        projectPath = dir.toAbsolutePath().normalize();
        try {
            runtime = new FirstGameRuntime(projectPath);
            if (!projectPath.equals(previous)) rebuildWorkspaceTabs();
            if (aiPanel != null) aiPanel.setProjectDirectory(projectPath);
            if (viewport != null) {
                viewport.setEntities(runtime.snapshot().entities());
                viewport.setMovementInput(runtime::move);
                viewport.setSceneBackground(runtime.snapshot().background());
            }
            refreshExplorer();
            startProjectWatcher();
            recentProjects.remember(projectPath);
            updateTitle();
            if (errorBanner != null) errorBanner.hideBanner();
            status.setText("Opened " + projectPath);
            log("Opened project " + projectPath);
        } catch (IOException | RuntimeException ex) {
            showError(FriendlyError.from("open the project " + projectPath.getFileName(), ex));
        }
    }

    private void openScript(Path path) {
        try {
            Path key = path.toAbsolutePath().normalize();
            EditorTabSession session = findSessionByPath(key);
            if (session == null) {
                String source = Files.readString(key, StandardCharsets.UTF_8);
                session = registerEditorSession(key, source, source);
                if (scriptTabs != null) addEditorTab(session);
            }
            selectCodeWorkspace();
            if (scriptTabs != null) {
                int index = scriptTabs.indexOfComponent(session.editor());
                if (index >= 0) scriptTabs.setSelectedIndex(index);
            }
            activateEditorSession(session);
            status.setText("Editing " + key);
            log("Opened " + key.getFileName());
        } catch (IOException | RuntimeException ex) {
            showError(FriendlyError.from("open " + path.getFileName(), ex));
        }
    }

    private EditorTabSession findSessionByPath(Path normalized) {
        for (EditorTabSession s : openSessions) {
            if (normalized.equals(s.path())) return s;
        }
        return null;
    }

    private void saveScript() {
        if (activeEditorSession == null) return;
        if (activeEditorSession.path() == null) {
            saveScriptAs();
            return;
        }
        try {
            Path file = activeEditorSession.path();
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(file, editor.source(), StandardCharsets.UTF_8);
            activeEditorSession.markSaved();
            refreshEditorTabTitle(activeEditorSession);
            status.setText("Saved " + file);
            log("Saved " + file.getFileName());
        } catch (IOException | RuntimeException ex) {
            showError(FriendlyError.from("save " + activeEditorSession.title().replace("* ", ""), ex));
        }
    }

    private EditorTabSession registerEditorSession(Path path, String source, String saved) {
        RbiEditorPanel panel = new RbiEditorPanel(theme, source);
        panel.setDiagnosticSink(message -> SwingUtilities.invokeLater(() -> diagnostics.setText(message)));
        Path normalized = path == null ? null : path.toAbsolutePath().normalize();
        EditorTabSession session = new EditorTabSession(normalized, panel, saved);
        session.setChangeListener(() -> SwingUtilities.invokeLater(() -> refreshEditorTabTitle(session)));
        openSessions.add(session);
        return session;
    }

    private void addEditorTab(EditorTabSession session) {
        if (scriptTabs == null || scriptTabs.indexOfComponent(session.editor()) >= 0) return;
        scriptTabs.addTab(session.title(), session.editor());
        int index = scriptTabs.indexOfComponent(session.editor());
        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        header.setOpaque(false);
        JLabel label = new JLabel(session.title());
        label.setForeground(Color.decode(theme.text()));
        JButton close = new JButton("×");
        close.setToolTipText("Close " + session.title());
        close.setFocusable(false);
        close.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
        close.addActionListener(e -> closeSession(session));
        header.add(label);
        header.add(close);
        scriptTabs.setTabComponentAt(index, header);
        session.restore();
    }

    private void refreshEditorTabTitle(EditorTabSession session) {
        if (scriptTabs == null) return;
        int i = scriptTabs.indexOfComponent(session.editor());
        if (i < 0) return;
        scriptTabs.setTitleAt(i, session.title());
        Component c = scriptTabs.getTabComponentAt(i);
        if (c instanceof JPanel p && p.getComponentCount() > 0 && p.getComponent(0) instanceof JLabel l) {
            l.setText(session.title());
            l.setForeground(Color.decode(session.dirty() ? theme.accent() : theme.text()));
        }
    }

    private void activateEditorTab() {
        if (scriptTabs == null) return;
        if (activeEditorSession != null) activeEditorSession.capture();
        Component c = scriptTabs.getSelectedComponent();
        for (EditorTabSession s : openSessions) {
            if (s.editor() == c) {
                s.restore();
                activateEditorSession(s);
                return;
            }
        }
        activateEditorSession(null);
    }

    private void activateEditorSession(EditorTabSession session) {
        activeEditorSession = session;
        editor = session == null ? null : session.editor();
        if (aiPanel != null) aiPanel.setEditor(editor);
    }

    private void selectCodeWorkspace() {
        int i = indexOfWorkspace(WorkspaceState.Workspace.CODE_AI);
        if (i >= 0) workspaces.setSelectedIndex(i);
    }

    private boolean confirmDiscard(EditorTabSession session) {
        if (!session.dirty()) return true;
        int result = JOptionPane.showConfirmDialog(frame, "Save changes to " + session.title() + "?",
            "Unsaved changes", JOptionPane.YES_NO_CANCEL_OPTION);
        if (result == JOptionPane.CANCEL_OPTION || result == JOptionPane.CLOSED_OPTION) return false;
        if (result == JOptionPane.YES_OPTION) {
            activateEditorSession(session);
            saveScript();
            return !session.dirty();
        }
        return true;
    }

    private void closeSession(EditorTabSession session) {
        if (!confirmDiscard(session)) return;
        int index = scriptTabs == null ? -1 : scriptTabs.indexOfComponent(session.editor());
        if (index >= 0) scriptTabs.removeTabAt(index);
        openSessions.remove(session);
        if (activeEditorSession == session) activateEditorTab();
    }

    private void closeEditorTab() {
        if (activeEditorSession != null) closeSession(activeEditorSession);
    }

    private void saveScriptAs() {
        if (activeEditorSession == null) return;
        JFileChooser chooser = new JFileChooser(projectPath.toFile());
        chooser.setSelectedFile((activeEditorSession.path() == null
            ? projectPath.resolve("scripts/new_script.rbis")
            : activeEditorSession.path()).toFile());
        if (chooser.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        Path target = chooser.getSelectedFile().toPath();
        if (!target.getFileName().toString().contains(".")) target = Path.of(target + ".rbis");
        try {
            Files.createDirectories(target.toAbsolutePath().getParent());
            Files.writeString(target, editor.source(), StandardCharsets.UTF_8);
            activeEditorSession.setPath(target.toAbsolutePath().normalize());
            activeEditorSession.markSaved();
            refreshEditorTabTitle(activeEditorSession);
            refreshExplorer();
        } catch (IOException | RuntimeException ex) {
            showError(FriendlyError.from("save " + target.getFileName(), ex));
        }
    }

    private void newScript() {
        String[] types = {"Server behavior", "Scene", "Routine", "Plain script", "Untitled buffer"};
        String type = (String) JOptionPane.showInputDialog(frame, "Choose a starter", "New Script",
            JOptionPane.PLAIN_MESSAGE, null, types, types[0]);
        if (type == null) return;
        if ("Untitled buffer".equals(type)) {
            EditorTabSession session = registerEditorSession(null, "// Untitled RBIScript\nfn main() {\n}\n", "");
            selectCodeWorkspace();
            if (scriptTabs != null) {
                addEditorTab(session);
                scriptTabs.setSelectedComponent(session.editor());
            }
            activateEditorSession(session);
            return;
        }
        String name = JOptionPane.showInputDialog(frame, "Script name", "new_script");
        if (name == null || name.isBlank()) return;
        String file = name.endsWith(".rbis") ? name : name + ".rbis";
        Path target = projectPath.resolve("scripts").resolve(file);
        String source = switch (type) {
            case "Server behavior" -> "@server\nbehavior \"" + name.replace(".rbis", "") + "\" {\n    state idle {\n        routine tick() {\n        }\n    }\n}\n";
            case "Scene" -> "scene \"" + name.replace(".rbis", "") + "\" {\n}\n";
            case "Routine" -> "routine \"" + name.replace(".rbis", "") + "\" {\n    wait(1 sec);\n}\n";
            default -> "fn main() {\n}\n";
        };
        try {
            Files.createDirectories(target.getParent());
            if (Files.exists(target)) {
                showError(FriendlyError.of("That script already exists",
                    target.getFileName() + " is already in " + target.getParent() + ".",
                    "EDX-Studio never overwrites files. It has been opened instead; pick another name for a new script.", "", ""));
                openScript(target);
                return;
            }
            Files.writeString(target, source, StandardCharsets.UTF_8);
            openScript(target);
            refreshExplorer();
        } catch (IOException | RuntimeException ex) {
            showError(FriendlyError.from("create " + file, ex));
        }
    }

    private void openFileOrProject() {
        JFileChooser chooser = new JFileChooser(projectPath.toFile());
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
            "EDX source, crate, NBT, and schematic files",
            "rbis", "rbinbt", "glsl", "vert", "frag", "comp", "rbicrate", "schem", "schematic", "nbt", "dat"));
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        openPath(chooser.getSelectedFile().toPath());
    }

    private static boolean isTextEditorFile(Path p) {
        String x = extension(p);
        return Set.of("rbis", "rbinbt", "glsl", "vert", "frag", "comp", "shader").contains(x);
    }

    private static String extension(Path p) {
        String name = p.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private void packProject() {
        JFileChooser chooser = new JFileChooser(projectPath.toAbsolutePath().getParent().toFile());
        chooser.setSelectedFile(new java.io.File(projectPath.getFileName().toString() + ".rbicrate"));
        if (chooser.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        Path target = chooser.getSelectedFile().toPath();
        if (!target.toString().endsWith(".rbicrate")) target = Path.of(target + ".rbicrate");
        try {
            new CrateProjectManager().packCrate(projectPath, target);
            status.setText("Packed " + target.getFileName() + " · share this one file to send the whole project");
            log("Created " + target);
        } catch (IOException | RuntimeException ex) {
            showError(FriendlyError.from("pack " + target.getFileName(), ex));
        }
    }

    private void toggleTheme() {
        theme = workspaceState.toggleTheme().darkTheme() ? StudioTheme.ROSE_DARK : StudioTheme.ROSE_DAWN;
        applyTheme(theme);
    }

    private void applyTheme(StudioTheme value) {
        theme = value;
        StudioLookAndFeel.apply(value);
        SwingUtilities.updateComponentTreeUI(frame);
        StudioLookAndFeel.styleHierarchy(frame.getContentPane(), value);
        if (frame.getJMenuBar() != null) StudioLookAndFeel.styleHierarchy(frame.getJMenuBar(), value);
        StudioLookAndFeel.style(explorer, value);
        StudioLookAndFeel.style(inspectorTable, value);
        for (EditorTabSession s : openSessions) {
            s.editor().setTheme(value);
            refreshEditorTabTitle(s);
        }
        if (inspectorPanel != null) inspectorPanel.setTheme(value);
        if (errorBanner != null) errorBanner.setTheme(value);
        if (aiPanel != null) aiPanel.setTheme(value);
        if (nbtWorkspace != null) nbtWorkspace.setTheme(value);
        if (texturePanel != null) texturePanel.setTheme(value);
        if (viewport != null) viewport.setTheme(value);
        if (vulkanPanel != null) vulkanPanel.setTheme(value);
        if (localPlaytest != null) localPlaytest.setTheme(value);
        if (environmentPanel != null) environmentPanel.setTheme(value);
        if (cuboidWorkspace != null) cuboidWorkspace.setTheme(value);
        if (logicWorkspace != null) logicWorkspace.setTheme(value);
        if (kernelWorkbench != null) kernelWorkbench.setTheme(value);
        terminal.setBackground(Color.decode(value.background()));
        terminal.setForeground(Color.decode(value.text()));
        diagnostics.setBackground(Color.decode(value.background()));
        diagnostics.setForeground(Color.decode(value.text()));
        status.setForeground(Color.decode(value.text()));
        statusRight.setForeground(Color.decode(value.orchid()));
        frame.getContentPane().repaint();
    }

    private void log(String text) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> log(text));
            return;
        }
        terminal.append("[EDX] " + text + "\n");
        terminal.setCaretPosition(terminal.getDocument().getLength());
    }

    private void close() {
        for (EditorTabSession session : List.copyOf(openSessions)) {
            if (!confirmDiscard(session)) return;
        }
        if (voxelPlaying) stopVoxelPlay();
        else if (voxelSession != null && voxelSession.unsavedChunkCount() > 0) saveVoxelWorld();
        closeProjectWatcher();
        if (simulationTimer != null) simulationTimer.stop();
        if (viewport != null) viewport.stop();
        if (localPlaytest != null) localPlaytest.close();
        if (kernelWorkbench != null) kernelWorkbench.close();
        saveWindowState();
        frame.dispose();
    }

    private static JPanel titled(String title, JComponent content) {
        JPanel p = new JPanel(new BorderLayout());
        JLabel heading = new JLabel(title);
        heading.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 6));
        p.add(heading, BorderLayout.NORTH);
        p.add(content, BorderLayout.CENTER);
        return p;
    }

    private static boolean available(ProjectHub.ProjectProfile p, WorkspaceState.Workspace w) {
        return switch (w) {
            case CODE_AI -> true;
            case HAMMER_WORLD -> p == ProjectHub.ProjectProfile.GAME_3D || p == ProjectHub.ProjectProfile.ALL_IN_ONE;
            case MODELER_VOXEL, QUEST_LOGIC -> p == ProjectHub.ProjectProfile.GAME_3D
                || p == ProjectHub.ProjectProfile.MODDING || p == ProjectHub.ProjectProfile.ALL_IN_ONE;
            case KERNEL_OS -> p == ProjectHub.ProjectProfile.KERNEL_OS || p == ProjectHub.ProjectProfile.ALL_IN_ONE;
        };
    }

    static String profileLabel(ProjectHub.ProjectProfile profile) {
        return switch (profile) {
            case CODE_ONLY -> "Code only · no GPU";
            case APP_UI -> "Desktop app / UI · no GPU";
            case KERNEL_OS -> "Kernel & OS · no GPU";
            case GAME_3D -> "3D game";
            case MODDING -> "Voxel & modding";
            case ALL_IN_ONE -> "All-in-one";
        };
    }

    private static String workspaceDescription(WorkspaceState.Workspace w) {
        return switch (w) {
            case CODE_AI -> "Scripts, AI assistant, NBT & schematic tools";
            case HAMMER_WORLD -> "3D viewport, sky, lighting, GI bakes and playtests";
            case MODELER_VOXEL -> "Cuboid modeler and 2D texture studio";
            case QUEST_LOGIC -> "Visual quest and logic graph";
            case KERNEL_OS -> "RBI kernel hooks and the QEMU serial workbench";
        };
    }

    private static String workspaceTitle(WorkspaceState.Workspace w) {
        return switch (w) {
            case CODE_AI -> "Code & AI";
            case HAMMER_WORLD -> "World & Hammer";
            case MODELER_VOXEL -> "Modeler & 2D Studio";
            case QUEST_LOGIC -> "Quest & Logic";
            case KERNEL_OS -> "Kernel & OS";
        };
    }

    private WorkspaceState.Workspace workspaceForTitle(String title) {
        for (var w : workspaceOrder) if (workspaceTitle(w).equals(title)) return w;
        return null;
    }

    private int indexOfWorkspace(WorkspaceState.Workspace workspace) {
        for (int i = 0; i < workspaces.getTabCount(); i++) {
            if (workspace.equals(workspaceForTitle(workspaces.getTitleAt(i)))) return i;
        }
        return -1;
    }
}
