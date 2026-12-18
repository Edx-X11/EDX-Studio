package xyz.etworks.studio.viewport;

import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.data.FirstGameRuntime;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.BiConsumer;

/** Swing host that selects a real OpenGL core canvas or a clearly labeled CPU fallback. */
public final class ViewportWidget extends JPanel {
    private final JPanel renderHost = new JPanel(new BorderLayout());
    private final JLabel hud = new JLabel("Stopped", SwingConstants.CENTER);
    private final Consumer<String> log;
    private final Consumer<Integer> selection;
    private ViewportRenderer renderer;
    private Timer frameTimer;
    private StudioTheme theme;
    private List<String> entities = List.of("Terrain", "Rose Shrine", "Village Anvil", "Player");
    private int selected;

    public ViewportWidget(StudioTheme theme, Consumer<String> log, Consumer<Integer> selection) {
        super(new BorderLayout()); this.theme=theme;this.log=log==null?ignored->{}:log;this.selection=selection==null?ignored->{}:selection;
        renderHost.setBackground(Color.decode(theme.background()));
        JLabel legend=new JLabel("Right-drag: orbit · WASD: fly · Middle-drag: pan · Wheel: zoom · Click: select",SwingConstants.CENTER);
        legend.setForeground(Color.decode(theme.text()));legend.setBorder(BorderFactory.createEmptyBorder(6,8,6,8));
        hud.setOpaque(true);hud.setBackground(Color.decode(theme.surface()));hud.setForeground(Color.decode(theme.text()));
        add(legend,BorderLayout.NORTH);add(renderHost,BorderLayout.CENTER);add(hud,BorderLayout.SOUTH);
        try { renderer=new ViewportRenderer(this.selection);renderer.setEntities(entities);renderHost.add(renderer,BorderLayout.CENTER);frameTimer=new Timer(16,e->renderFrame());frameTimer.start();this.log.accept("OpenGL 3.3 core viewport requested; Vulkan capabilities are reported separately."); }
        catch(Exception|LinkageError failure){installSoftwareFallback("OpenGL unavailable: "+safeMessage(failure));}
    }
    public void setEntities(List<String> value){if(value!=null&&!value.isEmpty()){entities=List.copyOf(value);if(renderer!=null)renderer.setEntities(entities);}}
    public void setHud(FirstGameRuntime.Snapshot runtime,double fps){String text=String.format("%s  |  %02d:%02d  |  %s  |  HP %d  |  Score %d  |  Tick %d  |  %.0f FPS",runtime.playing()?"PLAY":"STOPPED",runtime.gameMinute()/60,runtime.gameMinute()%60,runtime.biome(),runtime.playerHp(),runtime.score(),runtime.ticks(),fps);hud.setText(text);if(renderer!=null){renderer.setHud(text);renderer.setOrbitPhase(runtime.gameMinute()*((float)Math.PI*2/1440f));}renderHost.repaint();}
    public void applyLightmap(BakeryLightmapper.Result result){if(renderer!=null)renderer.applyLightmap(result);renderHost.repaint();}
    public void setMovementInput(BiConsumer<Float,Float> listener){if(renderer!=null)renderer.setMovementInput(listener);}
    public void setSceneBackground(String color){if(renderer!=null)renderer.setSceneBackground(color);renderHost.repaint();}
    public void setTheme(StudioTheme value){theme=value;setBackground(Color.decode(value.background()));renderHost.setBackground(Color.decode(value.background()));hud.setBackground(Color.decode(value.surface()));hud.setForeground(Color.decode(value.text()));repaint();}
    public void stop(){if(frameTimer!=null)frameTimer.stop();if(renderer!=null)try{renderer.disposeCanvas();}catch(RuntimeException ignored){}}
    private void renderFrame(){if(renderer==null||!renderer.isDisplayable())return;try{renderer.render();}catch(RuntimeException|LinkageError failure){if(frameTimer!=null)frameTimer.stop();installSoftwareFallback("OpenGL context failed: "+safeMessage(failure));}}
    private void installSoftwareFallback(String reason){if(frameTimer!=null)frameTimer.stop();if(renderer!=null){renderHost.remove(renderer);renderer=null;}renderHost.add(new SoftwarePreview(),BorderLayout.CENTER);renderHost.revalidate();renderHost.repaint();log.accept(reason+"; using deterministic CPU scene preview.");}
    private static String safeMessage(Throwable t){return t.getMessage()==null?t.getClass().getSimpleName():t.getMessage();}

    private final class SoftwarePreview extends JPanel {
        SoftwarePreview(){setBackground(Color.decode(theme.background()));addMouseListener(new MouseAdapter(){@Override public void mousePressed(MouseEvent e){if(e.getButton()==MouseEvent.BUTTON1){selected=(selected+1)%entities.size();selection.accept(selected);repaint();}}});}
        @Override protected void paintComponent(Graphics g){super.paintComponent(g);Graphics2D g2=(Graphics2D)g.create();g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);int w=getWidth(),h=getHeight(),horizon=h/2;g2.setColor(Color.decode("#120F17"));g2.fillRect(0,0,w,horizon);g2.setColor(Color.decode("#35283D"));g2.fillRect(0,horizon,w,h-horizon);g2.setColor(Color.decode("#59436A"));for(int i=-12;i<=12;i++){int x=w/2+i*w/36;g2.drawLine(w/2,horizon,x,h);}for(int y=horizon;y<h;y+=Math.max(12,(y-horizon)/4))g2.drawLine(0,y,w,y);drawDiamond(g2,w/2-42,horizon-16,selected==1);drawBlock(g2,w/2+54,horizon+2,selected==2);drawBlock(g2,w/2-8,horizon+44,selected==3);g2.setColor(Color.decode(theme.accent()));g2.drawString("CPU scene preview · OpenGL context unavailable",12,20);g2.dispose();}
        private void drawDiamond(Graphics2D g,int x,int y,boolean active){Polygon p=new Polygon(new int[]{x,x+26,x,x-26},new int[]{y-44,y,y+44,y},4);g.setColor(active?Color.decode("#F472B6"):Color.decode("#C084FC"));g.fillPolygon(p);g.setColor(Color.decode("#FDF7FA"));g.drawPolygon(p);}
        private void drawBlock(Graphics2D g,int x,int y,boolean active){g.setColor(active?Color.decode("#F472B6"):Color.decode("#98744B"));g.fillRect(x,y,42,30);g.setColor(Color.decode("#FDF7FA"));g.drawRect(x,y,42,30);}
    }
}
