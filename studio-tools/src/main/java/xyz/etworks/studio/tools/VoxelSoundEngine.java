package xyz.etworks.studio.tools;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.util.Locale;
import java.util.Random;

/**
 * Clean-room procedural retro SFX synthesizer. All buffers are generated from math/noise;
 * no audio files, network access, or external binaries are used. In headless CI, or when no
 * mixer is available, playback silently no-ops while synthesis remains fully testable.
 */
public final class VoxelSoundEngine {

    public enum Sfx {
        BLOCK_BREAK,
        BLOCK_PLACE,
        ROSE_CRYSTAL_CHIME,
        PLAYER_JUMP,
        UI_CLICK
    }

    public static final AudioFormat FORMAT =
            new AudioFormat(8000.0f, 8, 1, true, true);

    private float volume = 0.55f;
    private boolean muted;

    public synchronized void setVolume(float volume) {
        this.volume = Math.clamp(volume, 0.0f, 1.0f);
    }

    public synchronized float getVolume() {
        return volume;
    }

    public synchronized void setMuted(boolean muted) {
        this.muted = muted;
    }

    public synchronized boolean isMuted() {
        return muted;
    }

    /** Deterministic PCM buffer generation; safe to call in any environment. */
    public byte[] synthesize(Sfx sfx) {
        if (sfx == null) return new byte[0];
        int durationMs = switch (sfx) {
            case BLOCK_BREAK -> 110;
            case BLOCK_PLACE -> 90;
            case ROSE_CRYSTAL_CHIME -> 420;
            case PLAYER_JUMP -> 170;
            case UI_CLICK -> 45;
        };
        int samples = Math.round(FORMAT.getSampleRate() / 1000.0f * durationMs);
        byte[] pcm = new byte[samples];
        Random rng = new Random(0x52424953L + sfx.ordinal());

        for (int i = 0; i < samples; i++) {
            double t = i / (double) FORMAT.getSampleRate();
            double progress = samples <= 1 ? 1.0 : i / (double) (samples - 1);
            double envelope = Math.pow(1.0 - progress, 1.6);
            double value;

            switch (sfx) {
                case BLOCK_BREAK -> {
                    double noise = rng.nextDouble() * 2.0 - 1.0;
                    double crunch = Math.sin(2 * Math.PI * (140 + 900 * progress) * t);
                    value = (noise * 0.65 + crunch * 0.35) * envelope;
                }
                case BLOCK_PLACE -> {
                    double thud = Math.sin(2 * Math.PI * (180 - 95 * progress) * t);
                    double click = Math.sin(2 * Math.PI * 720 * t) * Math.exp(-progress * 18.0);
                    value = (thud * 0.8 + click * 0.2) * envelope;
                }
                case ROSE_CRYSTAL_CHIME -> {
                    double bell = Math.sin(2 * Math.PI * 659.25 * t)
                            + 0.5 * Math.sin(2 * Math.PI * 987.77 * t)
                            + 0.25 * Math.sin(2 * Math.PI * 1318.51 * t);
                    value = bell * 0.42 * Math.exp(-progress * 5.0);
                }
                case PLAYER_JUMP -> {
                    double sweep = 220 + 520 * progress;
                    value = Math.sin(2 * Math.PI * sweep * t) * envelope;
                }
                case UI_CLICK -> {
                    value = Math.sin(2 * Math.PI * 1180 * t) * Math.exp(-progress * 24.0);
                }
                default -> value = 0.0;
            }
            pcm[i] = (byte) Math.clamp(Math.round(value * 96.0), -128, 127);
        }
        return pcm;
    }

    /** Silent no-op when muted, headless, or when the platform exposes no mixer. */
    public void play(Sfx sfx) {
        synchronized (this) {
            if (muted || volume <= 0.0f) return;
        }
        byte[] pcm = synthesize(sfx);
        if (pcm.length == 0) return;

        SourceDataLine line = null;
        try {
            if (AudioSystem.getMixerInfo().length == 0) return;
            line = AudioSystem.getSourceDataLine(FORMAT);
            line.open(FORMAT, pcm.length);
            line.start();
            line.write(pcm, 0, pcm.length);
            line.drain();
        } catch (LineUnavailableException | RuntimeException ignored) {
            // Headless CI and minimal JREs have no playable mixer; synthesis still works.
        } finally {
            if (line != null) {
                line.stop();
                line.close();
            }
        }
    }

    /** Convenience used by menu code; unknown IDs are ignored. */
    public void playNamed(String id) {
        if (id == null) return;
        for (Sfx sfx : Sfx.values()) {
            if (sfx.name().equalsIgnoreCase(id.trim().toUpperCase(Locale.ROOT))) {
                play(sfx);
                return;
            }
        }
    }
}
