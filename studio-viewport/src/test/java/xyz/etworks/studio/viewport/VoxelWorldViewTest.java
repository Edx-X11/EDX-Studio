package xyz.etworks.studio.viewport;

import org.junit.jupiter.api.Test;

import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** The play view's controls, without a display: keys, and looking by dragging. */
class VoxelWorldViewTest {
    private static final class Recorder implements VoxelWorldView.Actions {
        float yaw, pitch;
        final List<String> log = new ArrayList<>();
        @Override public void look(float dy, float dp) { yaw += dy; pitch += dp; }
        @Override public void breakBlock() { log.add("break"); }
        @Override public void placeBlock() { log.add("place"); }
        @Override public void selectSlot(int slot) { log.add("slot " + slot); }
        @Override public void nextSlot(int delta) { log.add("next " + delta); }
    }

    private static final VoxelWorldView.World EMPTY = new VoxelWorldView.World() {
        @Override public Collection<VoxelChunkEngine.ChunkMesh> meshes() { return List.of(); }
        @Override public VoxelSoftwareRenderer.Camera camera() { return new VoxelSoftwareRenderer.Camera(0, 2, 0, 0, 0, 75); }
        @Override public Optional<VoxelPlayerController.RaycastHit> target() { return Optional.empty(); }
        @Override public List<VoxelSoftwareRenderer.Box> mobs() { return List.of(); }
        @Override public List<String> hotbarNames() { return List.of("Stone", "Grass"); }
        @Override public int[] hotbarColors() { return new int[]{0x808080, 0x40C040}; }
        @Override public int selectedSlot() { return 1; }
        @Override public String statusLine() { return "Test world"; }
    };

    private static VoxelWorldView view(Recorder recorder) {
        System.setProperty("edx.studio.noMouseCapture", "true");
        VoxelWorldView view = new VoxelWorldView();
        view.setSize(400, 300);
        view.attach(EMPTY, recorder);
        return view;
    }

    private static void key(VoxelWorldView view, int id, int code) {
        // straight to the view's listeners: the focus system only delivers keys to a focused window
        KeyEvent event = new KeyEvent(view, id, 0, 0, code, KeyEvent.CHAR_UNDEFINED);
        for (java.awt.event.KeyListener listener : view.getKeyListeners()) {
            if (id == KeyEvent.KEY_PRESSED) listener.keyPressed(event);
            else listener.keyReleased(event);
        }
    }

    private static void mouse(VoxelWorldView view, int id, int x, int y, int button) {
        int mask = button == MouseEvent.BUTTON1 ? MouseEvent.BUTTON1_DOWN_MASK : button == MouseEvent.BUTTON3 ? MouseEvent.BUTTON3_DOWN_MASK : 0;
        view.dispatchEvent(new MouseEvent(view, id, 0, id == MouseEvent.MOUSE_RELEASED ? 0 : mask, x, y, 1, false, button));
    }

    @Test
    void movementKeysAreHeldWhileDown() {
        VoxelWorldView view = view(new Recorder());
        key(view, KeyEvent.KEY_PRESSED, KeyEvent.VK_W);
        key(view, KeyEvent.KEY_PRESSED, KeyEvent.VK_SHIFT);
        assertTrue(view.forward() && view.sprint());
        assertFalse(view.backward() || view.left() || view.right() || view.jump());
        key(view, KeyEvent.KEY_RELEASED, KeyEvent.VK_W);
        assertFalse(view.forward());
        key(view, KeyEvent.KEY_PRESSED, KeyEvent.VK_LEFT);
        assertTrue(view.left(), "the arrow keys walk too");
    }

    @Test
    void numberKeysAndTheWheelChooseABlock() {
        Recorder recorder = new Recorder();
        VoxelWorldView view = view(recorder);
        key(view, KeyEvent.KEY_PRESSED, KeyEvent.VK_3);
        view.dispatchEvent(new java.awt.event.MouseWheelEvent(view, MouseEvent.MOUSE_WHEEL, 0, 0, 10, 10, 0, false,
            java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1));
        assertEquals(List.of("slot 2", "next 1"), recorder.log);
    }

    @Test
    void draggingRightTurnsRightAndDraggingUpLooksUp() {
        Recorder recorder = new Recorder();
        VoxelWorldView view = view(recorder);
        assertFalse(view.canCaptureMouse());
        mouse(view, MouseEvent.MOUSE_PRESSED, 100, 100, MouseEvent.BUTTON1);
        mouse(view, MouseEvent.MOUSE_DRAGGED, 150, 80, MouseEvent.BUTTON1);
        mouse(view, MouseEvent.MOUSE_RELEASED, 150, 80, MouseEvent.BUTTON1);
        assertTrue(recorder.yaw < 0, "yaw grows to the left, so turning right lowers it");
        assertTrue(recorder.pitch > 0, "moving the mouse up looks up");
        assertTrue(recorder.log.isEmpty(), "a drag looks around; it doesn't break a block");
    }

    @Test
    void aClickWithoutDraggingBreaksOrPlaces() {
        Recorder recorder = new Recorder();
        VoxelWorldView view = view(recorder);
        mouse(view, MouseEvent.MOUSE_PRESSED, 100, 100, MouseEvent.BUTTON1);
        mouse(view, MouseEvent.MOUSE_RELEASED, 100, 100, MouseEvent.BUTTON1);
        mouse(view, MouseEvent.MOUSE_PRESSED, 100, 100, MouseEvent.BUTTON3);
        mouse(view, MouseEvent.MOUSE_RELEASED, 100, 100, MouseEvent.BUTTON3);
        assertEquals(List.of("break", "place"), recorder.log);
    }

    @Test
    void paintsTheWorldWithItsHotbarWithoutADisplay() {
        VoxelWorldView view = view(new Recorder());
        BufferedImage image = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
        view.paint(image.getGraphics());
        int sky = image.getRGB(380, 130);   // clear of the help box and the status line
        assertTrue((sky & 255) > 100, "the sky is drawn");
        int slot = image.getRGB(200 + 28, 300 - 14 - 26);
        assertNotEquals(sky, slot, "the hotbar is drawn over the world");
    }
}
