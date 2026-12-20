package xyz.etworks.studio.viewport;

import xyz.etworks.studio.viewport.VoxelChunkEngine.ChunkMesh;
import xyz.etworks.studio.viewport.VoxelChunkEngine.FaceAxis;
import xyz.etworks.studio.viewport.VoxelChunkEngine.GreedyQuad;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * Draws a voxel world from the player's eyes on the CPU: the chunks' greedy quads, depth-tested,
 * with a block grid, face shading, distance fog and a sky. Pure Java, no OpenGL, so the world is
 * visible on every computer (and in tests). It draws into a caller-owned {@code int[]} of RGB
 * pixels; {@link VoxelWorldView} shows that on screen.
 *
 * <p>The camera follows {@link VoxelPlayerController}: yaw 0 looks along -Z, positive yaw turns
 * left, positive pitch looks up.
 */
public final class VoxelSoftwareRenderer {
    private static final float NEAR = 0.08f;

    /** Where the eye is and where it looks. */
    public record Camera(double x, double y, double z, float yawDeg, float pitchDeg, float fovDeg) {}

    /** A solid box (a mob), in world coordinates. */
    public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, int rgb) {}

    /** A chunk's quads, unpacked once so drawing a frame allocates nothing. */
    public static final class PreparedMesh {
        final int count;
        final float[] corners;   // 12 floats per quad: 4 corners, world x y z
        final float[] uv;        // 8 floats per quad: block coordinates along the face, per corner
        final int[] rgb;         // shaded base colour
        final byte[] axis;       // FaceAxis ordinal
        final boolean[] water;
        final boolean[] emissive;

        PreparedMesh(int count) {
            this.count = count;
            corners = new float[count * 12];
            uv = new float[count * 8];
            rgb = new int[count];
            axis = new byte[count];
            water = new boolean[count];
            emissive = new boolean[count];
        }

        public int quadCount() { return count; }
    }

    private int width, height;
    private int[] pixels;
    private float[] depth = new float[0];
    private float focal;
    private double eyeX, eyeY, eyeZ;
    private double rX, rZ, uX, uY, uZ, fX, fY, fZ;
    private int fogRgb;
    private float fogStart = 28f, fogEnd = 62f;
    private int skyZenith = 0x4C7FD0, skyHorizon = 0xF2C6D8, voidRgb = 0x2A2130;

    // scratch for clipping: up to 6 vertices of (camX, camY, camZ, u, v)
    private final float[] in = new float[6 * 5];
    private final float[] out = new float[6 * 5];

    /** Sky colours (RGB): straight up, at the horizon (also the fog colour), and below the world. */
    public void setSky(int zenithRgb, int horizonRgb, int belowRgb) {
        skyZenith = zenithRgb;
        skyHorizon = horizonRgb;
        voidRgb = belowRgb;
    }

    /** Distances, in blocks, where fog starts and where the world disappears into it. */
    public void setFog(float start, float end) {
        fogStart = Math.max(1f, start);
        fogEnd = Math.max(fogStart + 1f, end);
    }

    public float fogEnd() { return fogEnd; }

    /** Unpacks a chunk mesh into world-space quads. */
    public static PreparedMesh prepare(ChunkMesh mesh) {
        List<GreedyQuad> quads = mesh.quads();
        PreparedMesh p = new PreparedMesh(quads.size());
        float ox = mesh.chunkX() * VoxelChunkEngine.CHUNK_WIDTH;
        float oz = mesh.chunkZ() * VoxelChunkEngine.CHUNK_DEPTH;
        for (int i = 0; i < quads.size(); i++) {
            GreedyQuad q = quads.get(i);
            int d = switch (q.axis()) { case POS_X, NEG_X -> 0; case POS_Y, NEG_Y -> 1; default -> 2; };
            boolean positive = q.axis() == FaceAxis.POS_X || q.axis() == FaceAxis.POS_Y || q.axis() == FaceAxis.POS_Z;
            int u = (d + 1) % 3, v = (d + 2) % 3;
            float[] base = {q.x() + ox, q.y(), q.z() + oz};
            base[d] += positive ? 1 : 0;
            // water sits a little below the top of its block, like a surface
            if (q.blockId() == VoxelChunkEngine.BLOCK_WATER && q.axis() == FaceAxis.POS_Y) base[1] -= 0.12f;
            float[][] offsets = {{0, 0}, {q.width(), 0}, {q.width(), q.height()}, {0, q.height()}};
            for (int c = 0; c < 4; c++) {
                float[] pos = base.clone();
                pos[u] += offsets[c][0];
                pos[v] += offsets[c][1];
                p.corners[i * 12 + c * 3] = pos[0];
                p.corners[i * 12 + c * 3 + 1] = pos[1];
                p.corners[i * 12 + c * 3 + 2] = pos[2];
                p.uv[i * 8 + c * 2] = pos[u];
                p.uv[i * 8 + c * 2 + 1] = pos[v];
            }
            float[] rgb = q.colorRgb();
            float shade = q.emissive() ? 1f : switch (q.axis()) {
                case POS_Y -> 1.00f;
                case NEG_Y -> 0.50f;
                case POS_X, NEG_X -> 0.80f;
                default -> 0.66f;
            };
            p.rgb[i] = pack(rgb[0] * shade, rgb[1] * shade, rgb[2] * shade);
            p.axis[i] = (byte) q.axis().ordinal();
            p.water[i] = q.blockId() == VoxelChunkEngine.BLOCK_WATER;
            p.emissive[i] = q.emissive();
        }
        return p;
    }

    /**
     * Draws one frame into {@code target} ({@code w * h} RGB pixels, row by row).
     */
    public void render(int[] target, int w, int h, Camera cam, Collection<PreparedMesh> meshes, List<Box> boxes) {
        width = w;
        height = h;
        pixels = target;
        if (depth.length < w * h) depth = new float[w * h];
        Arrays.fill(depth, 0, w * h, 0f);
        setCamera(cam);
        fogRgb = skyHorizon;
        paintSky(cam);

        for (PreparedMesh mesh : meshes) drawMesh(mesh, false);
        if (boxes != null) for (Box box : boxes) drawBox(box);
        for (PreparedMesh mesh : meshes) drawMesh(mesh, true);
    }

    private void setCamera(Camera cam) {
        eyeX = cam.x();
        eyeY = cam.y();
        eyeZ = cam.z();
        double yaw = Math.toRadians(cam.yawDeg()), pitch = Math.toRadians(cam.pitchDeg());
        fX = -Math.sin(yaw) * Math.cos(pitch);
        fY = Math.sin(pitch);
        fZ = -Math.cos(yaw) * Math.cos(pitch);
        rX = Math.cos(yaw);
        rZ = -Math.sin(yaw);
        uX = -rZ * fY;
        uY = rZ * fX - rX * fZ;
        uZ = rX * fY;
        focal = (float) ((height / 2.0) / Math.tan(Math.toRadians(Math.clamp(cam.fovDeg(), 30f, 110f)) / 2.0));
    }

    private void paintSky(Camera cam) {
        double pitch = Math.toRadians(cam.pitchDeg());
        for (int y = 0; y < height; y++) {
            double elevation = Math.atan((height / 2.0 - y - 0.5) / focal) + pitch;
            int rgb;
            if (elevation >= 0) {
                float t = (float) Math.min(1.0, elevation / 1.1);
                rgb = mix(skyHorizon, skyZenith, (float) Math.sqrt(t));
            } else {
                float t = (float) Math.min(1.0, -elevation / 0.5);
                rgb = mix(skyHorizon, voidRgb, t);
            }
            Arrays.fill(pixels, y * width, (y + 1) * width, rgb);
        }
    }

    private void drawMesh(PreparedMesh mesh, boolean waterPass) {
        for (int i = 0; i < mesh.count; i++) {
            if (mesh.water[i] != waterPass) continue;
            int c = i * 12;
            // face the camera?
            FaceAxis axis = FaceAxis.values()[mesh.axis[i]];
            double toEye = axis.nx * (eyeX - mesh.corners[c]) + axis.ny * (eyeY - mesh.corners[c + 1]) + axis.nz * (eyeZ - mesh.corners[c + 2]);
            if (toEye <= 0) continue;
            boolean anyInFront = false;
            float nearest = Float.MAX_VALUE;
            for (int k = 0; k < 4; k++) {
                double dx = mesh.corners[c + k * 3] - eyeX, dy = mesh.corners[c + k * 3 + 1] - eyeY, dz = mesh.corners[c + k * 3 + 2] - eyeZ;
                float cz = (float) (dx * fX + dy * fY + dz * fZ);
                in[k * 5] = (float) (dx * rX + dz * rZ);
                in[k * 5 + 1] = (float) (dx * uX + dy * uY + dz * uZ);
                in[k * 5 + 2] = cz;
                in[k * 5 + 3] = mesh.uv[i * 8 + k * 2];
                in[k * 5 + 4] = mesh.uv[i * 8 + k * 2 + 1];
                if (cz > NEAR) anyInFront = true;
                nearest = Math.min(nearest, cz);
            }
            if (!anyInFront || nearest > fogEnd) continue;
            fillPolygon(4, mesh.rgb[i], !waterPass, mesh.emissive[i], waterPass);
        }
    }

    private void drawBox(Box b) {
        double[][] p = {
            {b.minX(), b.minY(), b.minZ()}, {b.maxX(), b.minY(), b.minZ()}, {b.maxX(), b.maxY(), b.minZ()}, {b.minX(), b.maxY(), b.minZ()},
            {b.minX(), b.minY(), b.maxZ()}, {b.maxX(), b.minY(), b.maxZ()}, {b.maxX(), b.maxY(), b.maxZ()}, {b.minX(), b.maxY(), b.maxZ()}};
        int[][] faces = {{0, 1, 2, 3}, {5, 4, 7, 6}, {4, 0, 3, 7}, {1, 5, 6, 2}, {3, 2, 6, 7}, {4, 5, 1, 0}};
        float[] shades = {0.66f, 0.66f, 0.8f, 0.8f, 1f, 0.5f};
        for (int f = 0; f < 6; f++) {
            boolean anyInFront = false;
            for (int k = 0; k < 4; k++) {
                double[] v = p[faces[f][k]];
                double dx = v[0] - eyeX, dy = v[1] - eyeY, dz = v[2] - eyeZ;
                float cz = (float) (dx * fX + dy * fY + dz * fZ);
                in[k * 5] = (float) (dx * rX + dz * rZ);
                in[k * 5 + 1] = (float) (dx * uX + dy * uY + dz * uZ);
                in[k * 5 + 2] = cz;
                in[k * 5 + 3] = 0;
                in[k * 5 + 4] = 0;
                if (cz > NEAR) anyInFront = true;
            }
            if (!anyInFront) continue;
            int rgb = b.rgb();
            fillPolygon(4, pack(((rgb >> 16) & 255) / 255f * shades[f], ((rgb >> 8) & 255) / 255f * shades[f], (rgb & 255) / 255f * shades[f]),
                false, false, false);
        }
    }

    /** Clips the polygon in {@code in} to the near plane and fills it as a triangle fan. */
    private void fillPolygon(int n, int rgb, boolean grid, boolean emissive, boolean blend) {
        int m = 0;
        for (int i = 0; i < n; i++) {
            int a = i * 5, b = ((i + 1) % n) * 5;
            float za = in[a + 2], zb = in[b + 2];
            boolean ina = za >= NEAR, inb = zb >= NEAR;
            if (ina) {
                System.arraycopy(in, a, out, m * 5, 5);
                m++;
            }
            if (ina != inb) {
                float t = (NEAR - za) / (zb - za);
                for (int k = 0; k < 5; k++) out[m * 5 + k] = in[a + k] + (in[b + k] - in[a + k]) * t;
                m++;
            }
        }
        if (m < 3) return;
        // to screen: x, y, 1/z, u/z, v/z
        for (int i = 0; i < m; i++) {
            float iz = 1f / out[i * 5 + 2];
            out[i * 5] = width / 2f + out[i * 5] * iz * focal;
            out[i * 5 + 1] = height / 2f - out[i * 5 + 1] * iz * focal;
            out[i * 5 + 2] = iz;
            out[i * 5 + 3] *= iz;
            out[i * 5 + 4] *= iz;
        }
        for (int i = 1; i + 1 < m; i++) fillTriangle(0, i * 5, (i + 1) * 5, rgb, grid, emissive, blend);
    }

    private void fillTriangle(int a, int b, int c, int rgb, boolean grid, boolean emissive, boolean blend) {
        float ax = out[a], ay = out[a + 1], bx = out[b], by = out[b + 1], cx = out[c], cy = out[c + 1];
        float area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
        if (area == 0f) return;
        if (area < 0f) {
            int t = b; b = c; c = t;
            bx = out[b]; by = out[b + 1]; cx = out[c]; cy = out[c + 1];
            area = -area;
        }
        int minX = Math.max(0, (int) Math.floor(Math.min(ax, Math.min(bx, cx))));
        int maxX = Math.min(width - 1, (int) Math.ceil(Math.max(ax, Math.max(bx, cx))));
        int minY = Math.max(0, (int) Math.floor(Math.min(ay, Math.min(by, cy))));
        int maxY = Math.min(height - 1, (int) Math.ceil(Math.max(ay, Math.max(by, cy))));
        if (minX > maxX || minY > maxY) return;

        float inv = 1f / area;
        float iza = out[a + 2], izb = out[b + 2], izc = out[c + 2];
        float ua = out[a + 3], ub = out[b + 3], uc = out[c + 3];
        float va = out[a + 4], vb = out[b + 4], vc = out[c + 4];
        // edge functions: w0 opposite a, w1 opposite b, w2 opposite c
        float w0dx = -(cy - by), w0dy = (cx - bx);
        float w1dx = -(ay - cy), w1dy = (ax - cx);
        float w2dx = -(by - ay), w2dy = (bx - ax);
        float px = minX + 0.5f, py = minY + 0.5f;
        float w0row = (cx - bx) * (py - by) - (cy - by) * (px - bx);
        float w1row = (ax - cx) * (py - cy) - (ay - cy) * (px - cx);
        float w2row = (bx - ax) * (py - ay) - (by - ay) * (px - ax);
        int baseR = (rgb >> 16) & 255, baseG = (rgb >> 8) & 255, baseB = rgb & 255;
        int fogR = (fogRgb >> 16) & 255, fogG = (fogRgb >> 8) & 255, fogB = fogRgb & 255;
        float fogScale = 1f / (fogEnd - fogStart);

        for (int y = minY; y <= maxY; y++) {
            float w0 = w0row, w1 = w1row, w2 = w2row;
            int row = y * width;
            for (int x = minX; x <= maxX; x++) {
                if (w0 >= 0 && w1 >= 0 && w2 >= 0) {
                    float b0 = w0 * inv, b1 = w1 * inv, b2 = w2 * inv;
                    float iz = b0 * iza + b1 * izb + b2 * izc;
                    int idx = row + x;
                    if (iz > depth[idx]) {
                        float z = 1f / iz;
                        int r = baseR, g = baseG, bl = baseB;
                        if (grid && z < 40f) {
                            float u = (b0 * ua + b1 * ub + b2 * uc) * z;
                            float v = (b0 * va + b1 * vb + b2 * vc) * z;
                            float fu = u - (float) Math.floor(u), fv = v - (float) Math.floor(v);
                            // a faint line round each block, fading with distance, and a little
                            // variation from block to block so large faces don't look flat
                            float edge = 0.028f + z * 0.003f;
                            int cell = ((int) Math.floor(u) * 73856093) ^ ((int) Math.floor(v) * 19349663);
                            int vary = emissive ? 0 : ((cell >>> 8) & 15) - 7;
                            float k = (fu < edge || fv < edge || fu > 1f - edge || fv > 1f - edge) ? 0.86f + Math.min(0.14f, z * 0.006f) : 1f;
                            r = clamp255((int) ((r + vary) * k));
                            g = clamp255((int) ((g + vary) * k));
                            bl = clamp255((int) ((bl + vary) * k));
                        }
                        float fog = (z - fogStart) * fogScale;
                        if (fog > 0f) {
                            if (fog > 1f) fog = 1f;
                            r += (int) ((fogR - r) * fog);
                            g += (int) ((fogG - g) * fog);
                            bl += (int) ((fogB - bl) * fog);
                        }
                        if (blend) {
                            int under = pixels[idx];
                            r = (r * 5 + ((under >> 16) & 255) * 3) >> 3;
                            g = (g * 5 + ((under >> 8) & 255) * 3) >> 3;
                            bl = (bl * 5 + (under & 255) * 3) >> 3;
                        } else {
                            depth[idx] = iz;
                        }
                        pixels[idx] = (r << 16) | (g << 8) | bl;
                    }
                }
                w0 += w0dx;
                w1 += w1dx;
                w2 += w2dx;
            }
            w0row += w0dy;
            w1row += w1dy;
            w2row += w2dy;
        }
    }

    /**
     * Where a world point lands on the last frame's screen: {@code {x, y}}, or null when it is
     * behind the eye.
     */
    public float[] project(double x, double y, double z) {
        double dx = x - eyeX, dy = y - eyeY, dz = z - eyeZ;
        double cz = dx * fX + dy * fY + dz * fZ;
        if (cz < NEAR) return null;
        double cx = dx * rX + dz * rZ, cy = dx * uX + dy * uY + dz * uZ;
        return new float[]{(float) (width / 2.0 + cx / cz * focal), (float) (height / 2.0 - cy / cz * focal)};
    }

    /**
     * A world line as it appears on the last frame's screen, clipped in front of the eye:
     * {@code {x1, y1, x2, y2}}, or null when all of it is behind.
     */
    public float[] projectSegment(double x1, double y1, double z1, double x2, double y2, double z2) {
        double[] a = toCamera(x1, y1, z1), b = toCamera(x2, y2, z2);
        if (a[2] < NEAR && b[2] < NEAR) return null;
        if (a[2] < NEAR) clipTo(a, b);
        else if (b[2] < NEAR) clipTo(b, a);
        return new float[]{
            (float) (width / 2.0 + a[0] / a[2] * focal), (float) (height / 2.0 - a[1] / a[2] * focal),
            (float) (width / 2.0 + b[0] / b[2] * focal), (float) (height / 2.0 - b[1] / b[2] * focal)};
    }

    private double[] toCamera(double x, double y, double z) {
        double dx = x - eyeX, dy = y - eyeY, dz = z - eyeZ;
        return new double[]{dx * rX + dz * rZ, dx * uX + dy * uY + dz * uZ, dx * fX + dy * fY + dz * fZ};
    }

    private static void clipTo(double[] behind, double[] front) {
        double t = (NEAR - behind[2]) / (front[2] - behind[2]);
        for (int k = 0; k < 3; k++) behind[k] += (front[k] - behind[k]) * t;
    }

    private static int clamp255(int v) { return v < 0 ? 0 : Math.min(v, 255); }

    private static int pack(float r, float g, float b) {
        return (clamp255(Math.round(r * 255)) << 16) | (clamp255(Math.round(g * 255)) << 8) | clamp255(Math.round(b * 255));
    }

    static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = (int) ((a & 255) + ((b & 255) - (a & 255)) * t);
        return (r << 16) | (g << 8) | bl;
    }
}
