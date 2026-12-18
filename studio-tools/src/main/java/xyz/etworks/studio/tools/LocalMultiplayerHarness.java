package xyz.etworks.studio.tools;

import java.util.*;

/** Deterministic authoritative local server with two independently viewed client snapshots. */
public final class LocalMultiplayerHarness implements AutoCloseable {
    public record ClientSnapshot(int playerId,float x,float z,float cameraYaw,int latencyMillis,int tick,String hud) {}
    private record Input(int dueTick,int client,float dx,float dz) {}
    private final float[] x={-2,2},z={0,0},yaw={0,0};
    private final PriorityQueue<Input> queue=new PriorityQueue<>(Comparator.comparingInt(Input::dueTick));
    private int latencyMillis,tick;private boolean running;
    public synchronized void setLatencyMillis(int latency){if(latency<0||latency>150)throw new IllegalArgumentException("Latency must be 0–150 ms");latencyMillis=latency;}
    public synchronized int latencyMillis(){return latencyMillis;}
    public synchronized void start(){running=true;}
    public synchronized void stop(){running=false;queue.clear();}
    public synchronized boolean running(){return running;}
    public synchronized void submitMove(int playerId,float dx,float dz){checkPlayer(playerId);if(!Float.isFinite(dx)||!Float.isFinite(dz))throw new IllegalArgumentException("Movement must be finite");int delayTicks=(latencyMillis+49)/50;queue.add(new Input(tick+delayTicks,playerId,Math.clamp(dx,-1,1),Math.clamp(dz,-1,1)));}
    public synchronized void rotateCamera(int playerId,float yaw){checkPlayer(playerId);this.yaw[playerId]=Float.isFinite(yaw)?yaw:0;}
    /** Advances exactly one 20 Hz authoritative server tick. */
    public synchronized List<ClientSnapshot> tick(){if(!running)throw new IllegalStateException("Playtest is stopped");tick++;while(!queue.isEmpty()&&queue.peek().dueTick()<=tick){Input input=queue.remove();x[input.client()]+=input.dx();z[input.client()]+=input.dz();}return snapshots();}
    public synchronized List<ClientSnapshot> snapshots(){List<ClientSnapshot> clients=new ArrayList<>(2);for(int i=0;i<2;i++)clients.add(new ClientSnapshot(i+1,x[i],z[i],yaw[i],latencyMillis,tick,"Player "+(i+1)+" · HP 100 · Tick "+tick));return List.copyOf(clients);}
    @Override public synchronized void close(){stop();}
    private static void checkPlayer(int player){if(player<0||player>1)throw new IllegalArgumentException("Client index must be 0 or 1");}
}
