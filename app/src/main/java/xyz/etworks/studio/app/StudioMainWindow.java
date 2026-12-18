package xyz.etworks.studio.app;

import xyz.etworks.studio.core.ProjectHub;
import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.core.WorkspaceState;
import xyz.etworks.studio.crate.CrateProjectManager;
import xyz.etworks.studio.data.DataRegistry;
import xyz.etworks.studio.data.FirstGameRuntime;
import xyz.etworks.studio.viewport.BakeryLightmapper;
import xyz.etworks.studio.viewport.LightmapBakeController;
import xyz.etworks.studio.viewport.ViewportWidget;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.event.TableModelEvent;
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
    private record NodeRef(String kind, String id) {
        @Override public String toString() { return id; }
    }

    private final JFrame frame = new JFrame("EDX-Studio");
    private final WorkspaceState workspaceState = new WorkspaceState();
    private final JComboBox<ProjectHub.ProjectProfile> profileBox = new JComboBox<>(ProjectHub.ProjectProfile.values());
    private final JTabbedPane workspaces = new JTabbedPane();
    private final JTree explorer = new JTree(new DefaultMutableTreeNode("EDX-Studio"));
    private final DefaultTableModel inspectorModel = new DefaultTableModel(new Object[]{"Property / Component", "Value"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return column == 1; }
    };
    private final JTable inspectorTable = new JTable(inspectorModel);
    private final JLabel inspectorTitle = new JLabel("Inspector");
    private final JLabel status = new JLabel("Ready");
    private final JProgressBar bakeProgress = new JProgressBar(0, 100);
    private final JTextArea terminal = new JTextArea();
    private final JTextArea diagnostics = new JTextArea();
    private final JTabbedPane consoleTabs = new JTabbedPane();
    private final WorkspaceState.Workspace[] workspaceOrder = WorkspaceState.Workspace.values();
    private final Map<String, Object> selectedProperties = new LinkedHashMap<>();
    private Path projectPath;
    private Path currentFile;
    private StudioTheme theme = StudioTheme.ROSE_DARK;
    private FirstGameRuntime runtime;
    private RbiEditorPanel editor;
    private TextureCanvasPanel texturePanel;
    private CuboidWorkspacePanel cuboidWorkspace;
    private VisualLogicWorkspacePanel logicWorkspace;
    private KernelWorkbenchPanel kernelWorkbench;
    private ViewportWidget viewport;
    private Timer simulationTimer;
    private long lastFpsTime = System.nanoTime();
    private int frameCount;
    private double fps;
    private String selectedDataType;
    private String selectedDataId;
    private String selectedEntity = "Workspace";

    StudioMainWindow(Path projectPath, ProjectHub.ProjectProfile initialProfile) {
        this.projectPath = projectPath;
        workspaceState.selectProfile(initialProfile);
        profileBox.setSelectedItem(initialProfile);
        try { runtime = new FirstGameRuntime(projectPath); }
        catch (IOException ex) { log("Project load error: " + ex.getMessage()); }
        buildWindow();
        rebuildWorkspaceTabs();
        refreshExplorer();
        showInspector(new NodeRef("entity", "Workspace"));
    }

    void show() { frame.setVisible(true); }

    private void buildWindow() {
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.setSize(1520, 960); frame.setMinimumSize(new Dimension(1100, 720)); frame.setLocationRelativeTo(null);
        frame.setJMenuBar(buildMenu());
        JToolBar toolbar = new JToolBar(); toolbar.setFloatable(false);
        toolbar.add(new JLabel("Profile ")); toolbar.add(profileBox); toolbar.addSeparator();
        JButton play = new JButton("▶ Play (F5)"); play.addActionListener(e -> togglePlay()); toolbar.add(play);
        JButton reload = new JButton("/reload (F6)"); reload.addActionListener(e -> reloadProject()); toolbar.add(reload);
        JButton pack = new JButton("Pack .rbicrate"); pack.addActionListener(e -> packProject()); toolbar.add(pack);
        JButton bake = new JButton("Bake GI Lightmaps"); bake.addActionListener(e -> beginBake()); toolbar.add(bake);
        JButton themeToggle = new JButton("Rose Dawn"); themeToggle.addActionListener(e -> toggleTheme()); toolbar.add(themeToggle);
        toolbar.add(Box.createHorizontalGlue()); bakeProgress.setStringPainted(true); bakeProgress.setString("Bake idle"); bakeProgress.setPreferredSize(new Dimension(150, 24)); toolbar.add(bakeProgress);
        profileBox.addActionListener(e -> {
            ProjectHub.ProjectProfile selected = (ProjectHub.ProjectProfile)profileBox.getSelectedItem();
            if (selected == null) return;
            if (runtime != null && runtime.snapshot().playing()) { runtime.stop(); if (simulationTimer != null) simulationTimer.stop(); }
            var snapshot = workspaceState.selectProfile(selected);
            if (snapshot.profile().initializes3dRenderer && viewport == null) log("3D profile selected; initializing its viewport workspace.");
            if (!snapshot.profile().initializes3dRenderer && viewport != null) { viewport.stop(); viewport = null; }
            rebuildWorkspaceTabs(); applyTheme(theme); refreshExplorer();
        });
        JPanel top = new JPanel(new BorderLayout()); top.add(toolbar, BorderLayout.NORTH); frame.add(top, BorderLayout.NORTH);

        explorer.setRootVisible(false); explorer.setShowsRootHandles(true);
        workspaces.addChangeListener(e -> {
            int index = workspaces.getSelectedIndex();
            if (index >= 0 && index < workspaces.getTabCount()) {
                WorkspaceState.Workspace selected = workspaceForTitle(workspaces.getTitleAt(index));
                if (selected != null) workspaceState.selectWorkspace(selected);
            }
        });
        explorer.addTreeSelectionListener(e -> handleTreeSelection());
        JScrollPane treeScroll = new JScrollPane(explorer); treeScroll.setPreferredSize(new Dimension(250, 600));
        JPanel left = titled("Scene & Project Explorer", treeScroll);

        JPanel center = new JPanel(new BorderLayout());
        center.add(workspaces, BorderLayout.CENTER);
        JSplitPane centerAndInspector = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, center, buildInspector());
        centerAndInspector.setResizeWeight(.78); centerAndInspector.setDividerLocation(0.78);
        JSplitPane leftAndCenter = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, centerAndInspector);
        leftAndCenter.setResizeWeight(.17); leftAndCenter.setDividerLocation(250);
        leftAndCenter.setOneTouchExpandable(true);

        terminal.setEditable(false); terminal.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        diagnostics.setEditable(false); diagnostics.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        consoleTabs.addTab("RB-Term / QEMU Serial", new JScrollPane(terminal));
        consoleTabs.addTab("Diagnostics", new JScrollPane(diagnostics));
        consoleTabs.setPreferredSize(new Dimension(1000, 180));
        JSplitPane vertical = new JSplitPane(JSplitPane.VERTICAL_SPLIT, leftAndCenter, consoleTabs);
        vertical.setResizeWeight(.80); vertical.setDividerLocation(690); vertical.setOneTouchExpandable(true);
        frame.add(vertical, BorderLayout.CENTER);
        status.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10)); frame.add(status, BorderLayout.SOUTH);
        installShortcuts();
        frame.addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent e) { close(); } });
        applyTheme(theme);
    }

    private JMenuBar buildMenu() {
        JMenuBar bar = new JMenuBar(); JMenu file = new JMenu("File");
        JMenuItem open = new JMenuItem("Open Project…"); open.addActionListener(e -> openProjectDialog()); file.add(open);
        JMenuItem save = new JMenuItem("Save Script"); save.setAccelerator(KeyStroke.getKeyStroke("control S")); save.addActionListener(e -> saveScript()); file.add(save);
        JMenuItem pack = new JMenuItem("Pack .rbicrate…"); pack.addActionListener(e -> packProject()); file.add(pack);
        file.addSeparator(); JMenuItem exit = new JMenuItem("Exit"); exit.addActionListener(e -> close()); file.add(exit); bar.add(file);
        JMenu play = new JMenu("Play"); JMenuItem run = new JMenuItem("Play / Stop"); run.setAccelerator(KeyStroke.getKeyStroke("F5")); run.addActionListener(e -> togglePlay()); play.add(run);
        JMenuItem reload = new JMenuItem("/reload Project Data"); reload.setAccelerator(KeyStroke.getKeyStroke("F6")); reload.addActionListener(e -> reloadProject()); play.add(reload); bar.add(play);
        JMenu view = new JMenu("View"); JMenuItem toggle = new JMenuItem("Toggle Rose Dawn / E_DX Rose"); toggle.addActionListener(e -> toggleTheme()); view.add(toggle); bar.add(view);
        return bar;
    }

    private JComponent buildInspector() {
        JPanel panel = new JPanel(new BorderLayout(4, 8)); panel.setPreferredSize(new Dimension(300, 600));
        inspectorTitle.setBorder(BorderFactory.createEmptyBorder(10, 10, 4, 4)); panel.add(inspectorTitle, BorderLayout.NORTH);
        inspectorTable.setFillsViewportHeight(true); inspectorTable.setRowHeight(24);
        panel.add(new JScrollPane(inspectorTable), BorderLayout.CENTER);
        JButton add = new JButton("+ Add Component"); add.addActionListener(e -> addComponent()); panel.add(add, BorderLayout.SOUTH);
        inspectorModel.addTableModelListener(event -> { if (event.getType() == TableModelEvent.UPDATE) commitInspectorEdit(event.getFirstRow()); });
        return panel;
    }

    private void rebuildWorkspaceTabs() {
        if (simulationTimer != null) { simulationTimer.stop(); simulationTimer = null; }
        if (kernelWorkbench != null) { kernelWorkbench.close(); kernelWorkbench = null; }
        workspaces.removeAll(); editor = null; texturePanel = null;
        cuboidWorkspace = null; logicWorkspace = null;
        ProjectHub.ProjectProfile profile = (ProjectHub.ProjectProfile)profileBox.getSelectedItem();
        if (profile == null) return;
        if (viewport != null && !profile.initializes3dRenderer) { viewport.stop(); viewport = null; }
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
        editor = new RbiEditorPanel(theme); editor.setDiagnosticSink(message -> SwingUtilities.invokeLater(() -> diagnostics.setText(message)));
        tools.addTab("RBIScript Editor", editor);
        if (profile.activeWorkspaces.contains(ProjectHub.Workspace.TEXTURE_2D)) {
            texturePanel = new TextureCanvasPanel(theme); tools.addTab("2D Texture Studio", texturePanel);
        }
        return tools;
    }

    private JComponent createWorldWorkspace() {
        JTabbedPane view = new JTabbedPane();
        viewport = new ViewportWidget(theme, this::log, index -> {
            if (runtime == null) return;
            List<String> entities = runtime.snapshot().entities();
            if (!entities.isEmpty()) showInspector(new NodeRef("entity", entities.get(Math.floorMod(index, entities.size()))));
        });
        if(runtime!=null)viewport.setMovementInput(runtime::move);
        if (runtime != null) {
            viewport.setEntities(runtime.snapshot().entities());
            viewport.setSceneBackground(runtime.snapshot().background());
        }
        view.addTab("World Viewport", viewport);
        view.addTab("Device Capabilities", new VulkanStatusPanel(theme));
        return view;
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
        for (int i=1;i<=5;i++) {
            final int selected = i-1;
            frame.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("control " + i), "workspace." + i);
            frame.getRootPane().getActionMap().put("workspace." + i, new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { if (selected < workspaces.getTabCount()) workspaces.setSelectedIndex(selected); } });
        }
        bind("F5", "play", this::togglePlay); bind("F6", "reload", this::reloadProject); bind("control S", "save", this::saveScript);
        bind("E", "mobsi", () -> { if (runtime != null && runtime.interact()) log("mobsi: anvil interaction · +10 score"); });
    }
    private void bind(String key, String name, Runnable action) {
        frame.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), name);
        frame.getRootPane().getActionMap().put(name, new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { action.run(); } });
    }

    private void togglePlay() {
        if (runtime == null) return;
        if (runtime.snapshot().playing()) { runtime.stop(); if (simulationTimer != null) simulationTimer.stop(); log("Play-In-Editor stopped."); }
        else {
            runtime.start();
            simulationTimer = new Timer(50, e -> tickSimulation()); simulationTimer.start(); log("Play-In-Editor started · F5 to stop · E near the anvil to interact.");
        }
        updateRuntimeHud();
    }
    private void tickSimulation() {
        runtime.tick(); frameCount++;
        long now=System.nanoTime(); if(now-lastFpsTime>=1_000_000_000L){fps=frameCount*1e9/(now-lastFpsTime);frameCount=0;lastFpsTime=now;}
        updateRuntimeHud();
    }
    private void updateRuntimeHud() {
        if (runtime == null) return;
        FirstGameRuntime.Snapshot snap=runtime.snapshot();
        status.setText((snap.playing()?"PLAY":"STOPPED")+" · "+snap.smithRoutine()+" · "+snap.entities().size()+" scene entities · "+snap.loadedDataEntries()+" data entries");
        if(viewport!=null)viewport.setHud(snap,fps);
    }

    private void reloadProject() {
        if (runtime == null) return;
        try {
            FirstGameRuntime.Snapshot snapshot=runtime.reload();
            if(viewport!=null){viewport.setEntities(snapshot.entities());viewport.setSceneBackground(snapshot.background());}
            refreshExplorer(); updateRuntimeHud(); log("/reload completed · "+snapshot.loadedDataEntries()+" data entries hot-swapped from disk.");
        } catch (IOException | RuntimeException ex) { log("/reload failed: "+ex.getMessage()); }
    }

    private void beginBake() {
        if (viewport == null) { log("Bake GI requires a 3D profile."); return; }
        JSpinner bounces=new JSpinner(new SpinnerNumberModel(2,0,8,1));
        JSpinner samples=new JSpinner(new SpinnerNumberModel(64,1,4096,16));
        JCheckBox denoise=new JCheckBox("Denoise",true), probes=new JCheckBox("Generate SH L1 probes",true);
        JPanel options=new JPanel(new GridLayout(0,2,8,8)); options.add(new JLabel("Bounce count"));options.add(bounces);options.add(new JLabel("Samples"));options.add(samples);options.add(denoise);options.add(probes);
        if(JOptionPane.showConfirmDialog(frame,options,"Bake GI Lightmaps",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        bakeProgress.setValue(0);bakeProgress.setString("Baking…");
        var settings=new BakeryLightmapper.Settings(256,(int)bounces.getValue(),(int)samples.getValue(),probes.isSelected(),denoise.isSelected());
        new LightmapBakeController().bake(settings,new float[]{-.4f,.9f,.3f},new float[]{1f,.78f,.7f},new float[]{.3f,.24f,.35f},
            percent->SwingUtilities.invokeLater(()->{bakeProgress.setValue(percent);bakeProgress.setString("Baking "+percent+"%");}),
            result->SwingUtilities.invokeLater(()->{if(viewport!=null)viewport.applyLightmap(result);bakeProgress.setValue(100);bakeProgress.setString("Bake applied · "+result.probes().size()+" probes");log("CPU GI bake applied to the active scene preview.");}));
    }

    private void refreshExplorer() {
        DefaultMutableTreeNode root=new DefaultMutableTreeNode("EDX-Studio");
        DefaultMutableTreeNode workspaceNode=node(root,"Workspace",new NodeRef("entity","Workspace"));
        List<String> entities=runtime==null?List.of("Terrain","Rose Shrine","Village Anvil","Player"):runtime.snapshot().entities();
        for(String entity:entities)node(workspaceNode,entity,new NodeRef("entity",entity));
        DefaultMutableTreeNode replicated=node(root,"ReplicatedStorage",new NodeRef("entity","ReplicatedStorage"));
        DefaultMutableTreeNode data=node(replicated,"Data",new NodeRef("entity","Data"));
        DataRegistry registry=runtime==null?null:runtime.registry();
        if(registry!=null)for(String type:List.of("data_item","data_biome","data_loot")) {
            for(String id:registry.entries(type).keySet())node(data,id,new NodeRef(type,id));
        }
        DefaultMutableTreeNode scripts=node(root,"ServerScriptService",new NodeRef("entity","ServerScriptService"));
        DefaultMutableTreeNode starter=node(root,"StarterGui",new NodeRef("entity","StarterGui"));
        node(starter,"Rose HUD",new NodeRef("entity","Rose HUD"));
        DefaultMutableTreeNode files=node(root,"Project Files",new NodeRef("entity","Project Files"));
        if(Files.isDirectory(projectPath)) addFileNodes(files,projectPath,0);
        explorer.setModel(new DefaultTreeModel(root));
        for(int i=0;i<explorer.getRowCount();i++) explorer.expandRow(i);
    }
    private DefaultMutableTreeNode node(DefaultMutableTreeNode parent,String name,Object data){DefaultMutableTreeNode child=new DefaultMutableTreeNode(data); parent.add(child); return child;}
    private void addFileNodes(DefaultMutableTreeNode parent,Path path,int depth) {
        if(depth>5)return;
        try(var children=Files.list(path)) { for(Path child:children.sorted().toList()) {
            if(Files.isSymbolicLink(child))continue;
            DefaultMutableTreeNode next=node(parent,child.getFileName().toString(),child);
            if(Files.isDirectory(child))addFileNodes(next,child,depth+1);
        }} catch(IOException ex){log("File tree: "+ex.getMessage());}
    }
    private void handleTreeSelection() {
        Object value=explorer.getLastSelectedPathComponent(); if(!(value instanceof DefaultMutableTreeNode selected))return;
        Object user=selected.getUserObject();
        if(user instanceof Path path) {
            if(Files.isRegularFile(path)&&path.toString().endsWith(".rbis"))openScript(path);
            showInspector(new NodeRef("file",path.toString())); return;
        }
        if(user instanceof NodeRef ref)showInspector(ref);
    }
    private void showInspector(NodeRef ref) {
        selectedDataType=ref.kind().startsWith("data_")?ref.kind():null; selectedDataId=selectedDataType==null?null:ref.id(); selectedEntity=ref.id();
        inspectorTitle.setText(ref.id()); selectedProperties.clear();
        if(selectedDataType!=null&&runtime!=null)runtime.registry().find(selectedDataType,selectedDataId).ifPresent(entry->selectedProperties.putAll(entry.components()));
        else {
            selectedProperties.put("Transform.position",selectedEntity.equals("Player")&&runtime!=null?(runtime.snapshot().playerX()+", 0, "+runtime.snapshot().playerZ()):"0, 0, 0");
            selectedProperties.put("Transform.rotation","0, 0, 0");
            if(selectedEntity.equals("Player")){selectedProperties.put("Health",100);selectedProperties.put("Score",runtime==null?0:runtime.snapshot().score());}
            if(selectedEntity.equals("Village Anvil"))selectedProperties.put("Interaction","mobsi.anvil");
        }
        inspectorModel.setRowCount(0); selectedProperties.forEach((key,value)->inspectorModel.addRow(new Object[]{key,String.valueOf(value)}));
    }
    private void addComponent() {
        String name=JOptionPane.showInputDialog(frame,"Component name","Add Component",JOptionPane.PLAIN_MESSAGE);
        if(name==null||name.isBlank())return;
        selectedProperties.put(name.trim(),""); inspectorModel.addRow(new Object[]{name.trim(),""}); commitInspectorEdit(inspectorModel.getRowCount()-1);
    }
    private void commitInspectorEdit(int ignoredRow) {
        if(selectedDataType==null||runtime==null)return;
        Map<String,Object> next=new LinkedHashMap<>();
        for(int row=0;row<inspectorModel.getRowCount();row++)next.put(String.valueOf(inspectorModel.getValueAt(row,0)),inspectorModel.getValueAt(row,1));
        runtime.registry().register(selectedDataType,selectedDataId,next);
    }

    private void openProjectDialog() {
        JFileChooser chooser=new JFileChooser(projectPath.toFile());chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if(chooser.showOpenDialog(frame)==JFileChooser.APPROVE_OPTION) {
            projectPath=chooser.getSelectedFile().toPath();
            try { runtime=new FirstGameRuntime(projectPath);currentFile=null;if(viewport!=null){viewport.setEntities(runtime.snapshot().entities());viewport.setMovementInput(runtime::move);viewport.setSceneBackground(runtime.snapshot().background());}refreshExplorer();log("Opened project "+projectPath); }
            catch(IOException ex){log("Open failed: "+ex.getMessage());}
        }
    }
    private void openScript(Path path) {
        try {currentFile=path;if(editor==null){workspaces.setSelectedIndex(0);}
            if(editor!=null)editor.loadSource(Files.readString(path,StandardCharsets.UTF_8));
            status.setText("Editing "+path);log("Opened "+path.getFileName());
        } catch(IOException ex){log("Cannot open "+path+": "+ex.getMessage());}
    }
    private void saveScript() {
        if(editor==null)return;
        if(currentFile==null){JFileChooser chooser=new JFileChooser(projectPath.toFile());chooser.setSelectedFile(projectPath.resolve("main.rbis").toFile());if(chooser.showSaveDialog(frame)!=JFileChooser.APPROVE_OPTION)return;currentFile=chooser.getSelectedFile().toPath();}
        try {Files.writeString(currentFile,editor.source(),StandardCharsets.UTF_8);status.setText("Saved "+currentFile);log("Saved "+currentFile.getFileName());}
        catch(IOException ex){log("Save failed: "+ex.getMessage());}
    }
    private void packProject() {
        JFileChooser chooser=new JFileChooser(projectPath.toAbsolutePath().getParent().toFile());chooser.setSelectedFile(new java.io.File(projectPath.getFileName().toString()+".rbicrate"));
        if(chooser.showSaveDialog(frame)!=JFileChooser.APPROVE_OPTION)return;
        Path target=chooser.getSelectedFile().toPath();if(!target.toString().endsWith(".rbicrate"))target=Path.of(target+".rbicrate");
        try {new CrateProjectManager().packCrate(projectPath,target);status.setText("Packed "+target.getFileName());log("Created "+target);}
        catch(IOException|RuntimeException ex){log("Crate pack failed: "+ex.getMessage());}
    }
    private void toggleTheme() { theme=workspaceState.toggleTheme().darkTheme()?StudioTheme.ROSE_DARK:StudioTheme.ROSE_DAWN;applyTheme(theme); }
    private void applyTheme(StudioTheme value) {
        theme=value;recolor(frame.getContentPane());
        if(editor!=null)editor.setTheme(value);if(texturePanel!=null)texturePanel.setTheme(value);if(viewport!=null)viewport.setTheme(value);
        if(cuboidWorkspace!=null)cuboidWorkspace.setTheme(value);if(logicWorkspace!=null)logicWorkspace.setTheme(value);if(kernelWorkbench!=null)kernelWorkbench.setTheme(value);
        frame.getContentPane().repaint();
    }
    private void recolor(Component component) {
        if(component instanceof JComponent c) {
            if(c instanceof JPanel||c instanceof JTabbedPane||c instanceof JSplitPane||c instanceof JToolBar) c.setBackground(Color.decode(theme.background()));
            if(c instanceof JLabel||c instanceof JCheckBox||c instanceof JRadioButton) c.setForeground(Color.decode(theme.text()));
        }
        if(component instanceof Container container)for(Component child:container.getComponents())recolor(child);
    }
    private void log(String text) { if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(()->log(text));return;}terminal.append("[EDX] "+text+"\n");terminal.setCaretPosition(terminal.getDocument().getLength()); }
    private void close() { if(simulationTimer!=null)simulationTimer.stop();if(viewport!=null)viewport.stop();if(kernelWorkbench!=null)kernelWorkbench.close();frame.dispose(); }

    private static JPanel titled(String title,JComponent content) { JPanel p=new JPanel(new BorderLayout());JLabel heading=new JLabel(title);heading.setBorder(BorderFactory.createEmptyBorder(8,10,8,6));p.add(heading,BorderLayout.NORTH);p.add(content,BorderLayout.CENTER);return p; }
    private static boolean available(ProjectHub.ProjectProfile p,WorkspaceState.Workspace w) { return switch(w) {
        case CODE_AI -> true;
        case HAMMER_WORLD -> p==ProjectHub.ProjectProfile.GAME_3D||p==ProjectHub.ProjectProfile.ALL_IN_ONE;
        case MODELER_VOXEL,QUEST_LOGIC -> p==ProjectHub.ProjectProfile.GAME_3D||p==ProjectHub.ProjectProfile.MODDING||p==ProjectHub.ProjectProfile.ALL_IN_ONE;
        case KERNEL_OS -> p==ProjectHub.ProjectProfile.KERNEL_OS||p==ProjectHub.ProjectProfile.ALL_IN_ONE;
    }; }
    private static String workspaceTitle(WorkspaceState.Workspace w) { return switch(w){case CODE_AI->"Code & AI";case HAMMER_WORLD->"World & Hammer";case MODELER_VOXEL->"Modeler & 2D Studio";case QUEST_LOGIC->"Quest & Logic";case KERNEL_OS->"Kernel & OS";}; }
    private WorkspaceState.Workspace workspaceForTitle(String title) { for(var w:workspaceOrder)if(workspaceTitle(w).equals(title))return w;return null; }
    private int indexOfWorkspace(WorkspaceState.Workspace workspace) { for(int i=0;i<workspaces.getTabCount();i++)if(workspace.equals(workspaceForTitle(workspaces.getTitleAt(i))))return i;return -1; }
}
