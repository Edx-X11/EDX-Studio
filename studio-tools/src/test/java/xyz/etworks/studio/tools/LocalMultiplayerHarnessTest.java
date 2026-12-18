package xyz.etworks.studio.tools;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LocalMultiplayerHarnessTest {
    @Test void serverAppliesInputAtConfiguredTickAndKeepsClientCamerasIndependent(){
        var harness=new LocalMultiplayerHarness();harness.start();harness.setLatencyMillis(100);harness.submitMove(0,1,0);harness.rotateCamera(1,1.25f);
        var first=harness.tick();assertEquals(-2,first.get(0).x());assertEquals(1.25f,first.get(1).cameraYaw());
        var second=harness.tick();assertEquals(-1,second.get(0).x());assertEquals(2,second.get(1).playerId());harness.close();assertFalse(harness.running());
    }
}
