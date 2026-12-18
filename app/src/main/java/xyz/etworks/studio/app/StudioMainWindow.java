package xyz.etworks.studio.app;

import xyz.etworks.studio.core.CliAgentBridge;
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
final class StudioMainWindow {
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
        StudioLookAndFeel.apply(theme);
        frame = new JFrame("EDX-Studio v0.5.1");
        List<java.awt.image.BufferedImage> icons = new StudioIconGenerator().images();
        frame.setIconImages(icons);
        try {
            if (Taskbar.isTaskbarSupported()) Taskbar.getTaskbar().setIconImage(icons.get(icons.size() - 1));
        } catch (UnsupportedOperationException | SecurityException ignored) { }
        this.projectPath = projectPath.toAbsolutePath().normalize();
        workspaceState.selectProfile(initialProfile);
        profileBox.setSelectedItem(initialProfile);
        try {
            runtime = new FirstGameRuntime(this.projectPath);
        } catch (IOException ex) {
            log("Project load error: " + ex.getMessage());
        }
        buildWindow();
        startProjectWatcher();
        rebuildWorkspaceTabs();
        refreshExplorer();
        showInspector(new NodeRef("entity", "Workspace"));
        if (assetToOpen != null) openAsset(assetToOpen);
    }

    void show() { frame.setVisible(true); }

    void openWelcomeHub() {
        WelcomeHubDialog.show(frame, projectPath, theme, (chosenProfile, chosenPath) -> {
            if (chosenPath != null && !chosenPath.equals(projectPath)) {
                loadProjectFolder(chosenPath);
            }
            if (chosenProfile != null && chosenProfile != profileBox.getSelectedItem()) {
                profileBox.setSelectedItem(chosenProfile);
            }
        });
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
        toolbar.add(new JLabel("Profile "));
        toolbar.add(profileBox);
        toolbar.addSeparator();
        JButton hub = new JButton("Templates / Hub");
        hub.addActionListener(e -> openWelcomeHub());
        toolbar.add(hub);
        JButton play = new JButton("▶ Play (F5)");
        play.addActionListener(e -> togglePlay());
        toolbar.add(play);
        JButton saveWorld = new JButton("Save World");
        saveWorld.addActionListener(e -> saveVoxelWorld());
        toolbar.add(saveWorld);
        JButton loadWorld = new JButton("Load World");
        loadWorld.addActionListener(e -> loadVoxelWorld());
        toolbar.add(loadWorld);
        JButton reload = new JButton("/reload (F6)");
        reload.addActionListener(e -> reloadProject());
        toolbar.add(reload);
        JButton pack = new JButton("Pack .rbicrate");
        pack.addActionListener(e -> packProject());
        toolbar.add(pack);
        JButton bake = new JButton("Bake GI Lightmaps");
        bake.addActionListener(e -> beginBake());
        toolbar.add(bake);
        JButton playtest = new JButton("Test 2 Players");
        playtest.addActionListener(e -> startLocalPlaytest());
        toolbar.add(playtest);
        JButton themeToggle = new JButton("Rose Dawn");
        themeToggle.addActionListener(e -> {
            toggleTheme();
            themeToggle.setText(theme == StudioTheme.ROSE_DARK ? "Rose Dawn" : "E_DX Rose");
        });
        toolbar.add(themeToggle);
        toolbar.add(Box.createHorizontalGlue());
        bakeProgress.setStringPainted(true);
        bakeProgress.setString("Bake idle");
        bakeProgress.setPreferredSize(new Dimension(160, 24));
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
        });
        JPanel top = new JPanel(new BorderLayout());
        top.add(toolbar, BorderLayout.NORTH);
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
        addObject.setToolTipText("Add a scene object at the current viewport focus point");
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

        JSplitPane centerAndInspector = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, center, inspectorPanel);
        centerAndInspector.setResizeWeight(.76);
        centerAndInspector.setDividerLocation(0.76);
        JSplitPane leftAndCenter = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, centerAndInspector);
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
        JSplitPane vertical = new JSplitPane(JSplitPane.VERTICAL_SPLIT, leftAndCenter, consoleTabs);
        vertical.setResizeWeight(.80);
        vertical.setDividerLocation(690);
        vertical.setOneTouchExpandable(true);
        frame.add(vertical, BorderLayout.CENTER);
        status.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        frame.add(status, BorderLayout.SOUTH);

        installShortcuts();
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { close(); }
        });
        applyTheme(theme);
    }

    private JMenuBar buildMenu() {
        JMenuBar bar = new JMenuBar();
        JMenu file = new JMenu("File");
        JMenuItem create = new JMenuItem("New Script (.rbis)…");
        create.setAccelerator(KeyStroke.getKeyStroke("control N"));
        create.addActionListener(e -> newScript());
        file.add(create);

        JMenuItem open = new JMenuItem("Open Script / Project…");
        open.setAccelerator(KeyStroke.getKeyStroke("control O"));
        open.addActionListener(e -> openFileOrProject());
        file.add(open);

        JMenuItem hubItem = new JMenuItem("Welcome / Project Hub…");
        hubItem.addActionListener(e -> openWelcomeHub());
        file.add(hubItem);

        JMenuItem save = new JMenuItem("Save");
        save.setAccelerator(KeyStroke.getKeyStroke("control S"));
        save.addActionListener(e -> saveScript());
        file.add(save);

        JMenuItem saveAs = new JMenuItem("Save As…");
        saveAs.setAccelerator(KeyStroke.getKeyStroke("control shift S"));
        saveAs.addActionListener(e -> saveScriptAs());
        file.add(saveAs);

        JMenuItem closeTab = new JMenuItem("Close Tab");
        closeTab.setAccelerator(KeyStroke.getKeyStroke("control W"));
        closeTab.addActionListener(e -> closeEditorTab());
        file.add(closeTab);

        file.addSeparator();
        JMenuItem pack = new JMenuItem("Pack .rbicrate…");
        pack.addActionListener(e -> packProject());
        file.add(pack);

        JMenuItem exportGame = new JMenuItem("Export Game (Standalone / VPM / Steam)…");
        exportGame.addActionListener(e -> exportGameDialog());
        file.add(exportGame);

        file.addSeparator();
        JMenuItem exit = new JMenuItem("Exit");
        exit.addActionListener(e -> close());
        file.add(exit);
        bar.add(file);

        JMenu play = new JMenu("Play");
        JMenuItem run = new JMenuItem("Play / Stop");
        run.setAccelerator(KeyStroke.getKeyStroke("F5"));
        run.addActionListener(e -> togglePlay());
        play.add(run);

        JMenuItem play2 = new JMenuItem("Test 2 Players (Split-Screen)");
        play2.setAccelerator(KeyStroke.getKeyStroke("shift F5"));
        play2.addActionListener(e -> startLocalPlaytest());
        play.add(play2);

        JMenuItem reload = new JMenuItem("/reload Project Data");
        reload.setAccelerator(KeyStroke.getKeyStroke("F6"));
        reload.addActionListener(e -> reloadProject());
        play.add(reload);
        bar.add(play);

        JMenu view = new JMenu("View");
        JMenuItem toggle = new JMenuItem("Toggle Rose Dawn / E_DX Rose");
        toggle.addActionListener(e -> toggleTheme());
        view.add(toggle);
        bar.add(view);
        return bar;
    }

    private void rebuildWorkspaceTabs() {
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
        if (viewport != null && !profile.initializes3dRenderer) {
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
        }
        int selectedIndex = indexOfWorkspace(workspaceState.snapshot().workspace());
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
        if (runtime != null) {
            viewport.setMovementInput(runtime::move);
            viewport.setEntities(runtime.snapshot().entities());
            viewport.setSceneBackground(runtime.snapshot().background());
        }

        JPanel worldPanel = new JPanel(new BorderLayout());
        JToolBar controls = new JToolBar();
        controls.setFloatable(false);

        JButton moveBtn = new JButton("Move [W]");
        moveBtn.addActionListener(e -> { viewport.setGizmoMode(ViewportWidget.GizmoMode.MOVE); status.setText("Gizmo: Move [W]"); });
        JButton rotBtn = new JButton("Rotate [E]");
        rotBtn.addActionListener(e -> { viewport.setGizmoMode(ViewportWidget.GizmoMode.ROTATE); status.setText("Gizmo: Rotate [E]"); });
        JButton scaleBtn = new JButton("Scale [R]");
        scaleBtn.addActionListener(e -> { viewport.setGizmoMode(ViewportWidget.GizmoMode.SCALE); status.setText("Gizmo: Scale [R]"); });

        JToggleButton snapBtn = new JToggleButton("Grid Snap");
        snapBtn.addActionListener(e -> { viewport.setGridSnap(snapBtn.isSelected()); status.setText("Grid Snap: " + snapBtn.isSelected()); });

        JButton shadingBtn = new JButton("Shading: Lit + GI");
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
        skyBtn.addActionListener(e -> viewport.setShowSkybox(skyBtn.isSelected()));
        JToggleButton gridBtn = new JToggleButton("Grid", true);
        gridBtn.addActionListener(e -> viewport.setShowGrid(gridBtn.isSelected()));
        JToggleButton probesBtn = new JToggleButton("Probes", true);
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

    private void installShortcuts() {
        for (int i = 1; i <= 5; i++) {
            final int selected = i - 1;
            frame.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("control " + i), "workspace." + i);
            frame.getRootPane().getActionMap().put("workspace." + i, new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) {
                    if (selected < workspaces.getTabCount()) workspaces.setSelectedIndex(selected);
                }
            });
        }
        bind("F5", "play", this::togglePlay);
        bind("shift F5", "playtest", this::startLocalPlaytest);
        bind("Q", "quick-actions", this::showQuickActions);
        bind("F6", "reload", this::reloadProject);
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
        bind("control S", "save", this::saveScript);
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
        addQuickItem(menu, "Move Gizmo [W]", () -> { viewport.setGizmoMode(ViewportWidget.GizmoMode.MOVE); status.setText("Move [W]"); });
        addQuickItem(menu, "Rotate Gizmo [E]", () -> { viewport.setGizmoMode(ViewportWidget.GizmoMode.ROTATE); status.setText("Rotate [E]"); });
        addQuickItem(menu, "Scale Gizmo [R]", () -> { viewport.setGizmoMode(ViewportWidget.GizmoMode.SCALE); status.setText("Scale [R]"); });
        addQuickItem(menu, "Snap to Ground [G]", () -> { viewport.setGridSnap(true); status.setText("Snapped selection to ground"); });
        addQuickItem(menu, "Focus Selected [F]", () -> status.setText("Focused on " + selectedEntity));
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
            voxelSession.tick(0.05,
                voxelInput.forward, voxelInput.backward, voxelInput.left, voxelInput.right,
                voxelInput.jump, voxelInput.sprint);
            updateVoxelHud();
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
            } catch (IOException failure) {
                log("Marshintine world load failed: " + failure.getMessage());
                return;
            }
        }
        if (runtime != null && runtime.snapshot().playing()) runtime.stop();
        voxelPlaying = true;
        wireVoxelInput(true);
        simulationTimer = new Timer(50, e -> tickSimulation());
        simulationTimer.start();
        log("Marshintine voxel play started · WASD move · Space jump · Shift sprint · drag look · L/R click break/place.");
        updateVoxelHud();
    }

    private void stopVoxelPlay() {
        voxelPlaying = false;
        voxelInput.clear();
        wireVoxelInput(false);
        if (simulationTimer != null) simulationTimer.stop();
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
        } catch (IOException failure) {
            log("World save failed: " + failure.getMessage());
        }
    }

    private void loadVoxelWorld() {
        if (voxelPlaying) stopVoxelPlay();
        try {
            voxelSession = new MarshintineVoxelSession(voxelWorldFile(), 0x4D415253L,
                VoxelChunkEngine.Season.SPRING);
            log("Loaded world regions from " + voxelWorldFile());
            updateVoxelHud();
        } catch (IOException failure) {
            log("World load failed: " + failure.getMessage());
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
            log("CLI agent launch failed: " + failure.getMessage());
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
            JOptionPane.showMessageDialog(frame, "Export failed: " + ex.getMessage(), "Export Failed", JOptionPane.ERROR_MESSAGE);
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
        closeProjectWatcher();
        projectPath = dir.toAbsolutePath().normalize();
        try {
            runtime = new FirstGameRuntime(projectPath);
            if (aiPanel != null) aiPanel.setProjectDirectory(projectPath);
            if (viewport != null) {
                viewport.setEntities(runtime.snapshot().entities());
                viewport.setMovementInput(runtime::move);
                viewport.setSceneBackground(runtime.snapshot().background());
            }
            refreshExplorer();
            startProjectWatcher();
            log("Opened project " + projectPath);
        } catch (IOException ex) {
            log("Open failed: " + ex.getMessage());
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
        } catch (IOException ex) {
            log("Cannot open " + path + ": " + ex.getMessage());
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
        } catch (IOException ex) {
            log("Save failed: " + ex.getMessage());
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
        } catch (IOException ex) {
            log("Save As failed: " + ex.getMessage());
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
                JOptionPane.showMessageDialog(frame, "File already exists: " + target);
                return;
            }
            Files.writeString(target, source, StandardCharsets.UTF_8);
            openScript(target);
            refreshExplorer();
        } catch (IOException ex) {
            log("New script failed: " + ex.getMessage());
        }
    }

    private void openFileOrProject() {
        JFileChooser chooser = new JFileChooser(projectPath.toFile());
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
            "EDX source, crate, NBT, and schematic files",
            "rbis", "rbinbt", "glsl", "vert", "frag", "comp", "rbicrate", "schem", "schematic", "nbt", "dat"));
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        Path selected = chooser.getSelectedFile().toPath();
        if (Files.isDirectory(selected)) {
            loadProjectFolder(selected);
            return;
        }
        String ext = extension(selected);
        if (ext.equals("rbicrate")) {
            try {
                Path destination = Files.createTempDirectory("edx-open-crate-");
                var result = new CrateProjectManager().unpackCrate(selected, destination);
                if (!result.valid()) throw new IOException(String.join(", ", result.failures()));
                loadProjectFolder(destination);
                rebuildWorkspaceTabs();
                return;
            } catch (IOException e) {
                log("Crate open failed: " + e.getMessage());
                return;
            }
        }
        if (isTextEditorFile(selected)) openScript(selected);
        else openAsset(selected);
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
            status.setText("Packed " + target.getFileName());
            log("Created " + target);
        } catch (IOException | RuntimeException ex) {
            log("Crate pack failed: " + ex.getMessage());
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
