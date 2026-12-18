package xyz.etworks.studio.tools;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VoxelSoundEngineTest {

    @Test
    void synthesizedPcmIsDeterministicAndNonEmpty() {
        VoxelSoundEngine engine = new VoxelSoundEngine();

        byte[] first = engine.synthesize(VoxelSoundEngine.Sfx.BLOCK_BREAK);
        byte[] second = engine.synthesize(VoxelSoundEngine.Sfx.BLOCK_BREAK);

        assertTrue(first.length > 0);
        assertArrayEquals(first, second);
        assertTrue(engine.synthesize(VoxelSoundEngine.Sfx.ROSE_CRYSTAL_CHIME).length > first.length);
        assertEquals(0, engine.synthesize(null).length);
        assertEquals(8000.0f, VoxelSoundEngine.FORMAT.getSampleRate());
    }

    @Test
    void volumeAndMuteAreClampedAndPlayNeverRequiresAudioHardware() {
        VoxelSoundEngine engine = new VoxelSoundEngine();
        engine.setVolume(5.0f);
        assertEquals(1.0f, engine.getVolume());
        engine.setVolume(-2.0f);
        assertEquals(0.0f, engine.getVolume());

        engine.setVolume(0.5f);
        engine.setMuted(true);
        assertTrue(engine.isMuted());
        assertDoesNotThrow(() -> {
            engine.play(VoxelSoundEngine.Sfx.UI_CLICK);
            engine.playNamed("rose_crystal_chime");
            engine.playNamed("unknown");
        });
    }
}
