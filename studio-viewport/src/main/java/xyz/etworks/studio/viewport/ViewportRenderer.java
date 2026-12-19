package xyz.etworks.studio.viewport;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.awt.AWTGLCanvas;
import org.lwjgl.opengl.awt.GLData;

import java.awt.event.*;
import java.nio.FloatBuffer;
import java.util.List;
import java.util.function.BiConsumer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;

/** OpenGL 3.3 core scene canvas. Created only for profiles with a 3D workspace. */
public final class ViewportRenderer extends AWTGLCanvas {
    private record Mesh(int vao, int count, int mode) {}
    private int program, vpLocation, modelLocation, colorLocation, lineLocation, lightmapLocation, lightmapTexture;
    private int fogColorLocation, fogDensityLocation, unlitLocation;
    private Mesh grid, terrain, cube, crystal, skyQuad;
    private float yaw = 0.7f, pitch = 0.35f, distance = 20f, targetX, targetZ;
    private float flySpeed = 0.45f;
    private int selectedIndex;
    private volatile String hud = "Stopped";
    private volatile BakeryLightmapper.Result pendingBake;
    private BakeryLightmapper.Result uploadedBake;
    private volatile BiConsumer<Float, Float> movementInput = (x, z) -> {};
    private volatile boolean voxelPlayMode;
    private volatile float orbitPhase;
    private volatile float[] lastViewProjection;
    private volatile float[] clearColor = {.075f, .055f, .09f};
    private volatile EnvironmentSettings environment = EnvironmentSettings.defaults();
    private volatile ViewportWidget.ShadingMode shadingMode = ViewportWidget.ShadingMode.LIT_GI;
    private volatile ViewportWidget.GizmoMode gizmoMode = ViewportWidget.GizmoMode.MOVE;
    private volatile boolean showSkybox = true;
    private volatile boolean showGrid = true;
    private volatile boolean showProbes = true;
    private volatile boolean gridSnap;
    private int dragButton;
    private int lastX, lastY;
    private final java.util.function.Consumer<Integer> entitySelected;
    private volatile List<String> entities = List.of("Terrain", "Rose Shrine", "Village Anvil", "Player");

    public ViewportRenderer(java.util.function.Consumer<Integer> entitySelected) {
        super(coreProfile());
        this.entitySelected = entitySelected == null ? ignored -> {} : entitySelected;
        setFocusable(true);
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (voxelPlayMode) return;
                requestFocusInWindow();
                dragButton = e.getButton();
                lastX = e.getX();
                lastY = e.getY();
                if (dragButton == MouseEvent.BUTTON1) {
                    int picked = pickEntity(e.getX(), e.getY());
                    if (picked >= 0) {
                        selectedIndex = picked % entities.size();
                        ViewportRenderer.this.entitySelected.accept(selectedIndex);
                    }
                }
            }
            @Override public void mouseReleased(MouseEvent e) { dragButton = 0; }
        });
        addMouseMotionListener(new MouseMotionAdapter() {
            @Override public void mouseDragged(MouseEvent e) {
                if (voxelPlayMode) return;
                int dx = e.getX() - lastX, dy = e.getY() - lastY;
                lastX = e.getX();
                lastY = e.getY();
                if (dragButton == MouseEvent.BUTTON3) {
                    yaw += dx * .008f;
                    pitch = Math.clamp(pitch - dy * .008f, -.2f, 1.25f);
                } else if (dragButton == MouseEvent.BUTTON2) {
                    targetX -= dx * .025f;
                    targetZ += dy * .025f;
                }
            }
        });
        addMouseWheelListener(e -> {
            if (voxelPlayMode) return;
            distance = Math.clamp(distance + (float) e.getPreciseWheelRotation(), 5f, 60f);
        });
        addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                if (voxelPlayMode) return;
                float step = (e.isShiftDown() ? 2.2f : 1.0f) * flySpeed;
                float forwardX = (float) Math.sin(yaw), forwardZ = (float) Math.cos(yaw);
                if (e.getKeyCode() == KeyEvent.VK_W) { targetX += forwardX * step; targetZ += forwardZ * step; }
                if (e.getKeyCode() == KeyEvent.VK_S) { targetX -= forwardX * step; targetZ -= forwardZ * step; }
                if (e.getKeyCode() == KeyEvent.VK_A) { targetX -= forwardZ * step; targetZ += forwardX * step; }
                if (e.getKeyCode() == KeyEvent.VK_D) { targetX += forwardZ * step; targetZ -= forwardX * step; }
                float dx = 0, dz = 0;
                if (e.getKeyCode() == KeyEvent.VK_W) dz = step;
                if (e.getKeyCode() == KeyEvent.VK_S) dz = -step;
                if (e.getKeyCode() == KeyEvent.VK_A) dx = -step;
                if (e.getKeyCode() == KeyEvent.VK_D) dx = step;
                if (dx != 0 || dz != 0) movementInput.accept(dx, dz);
            }
        });
    }

    /**
     * A canvas that never got a drawing surface (never shown, or shown on a desktop without
     * OpenGL) throws from lwjgl3-awt's dispose on Windows; closing a window must not fail.
     */
    @Override public void removeNotify() {
        try {
            super.removeNotify();
        } catch (RuntimeException | LinkageError ignored) {
            // Nothing was created, so there is nothing to release.
        }
    }

    private static GLData coreProfile() {
        GLData data = new GLData();
        data.majorVersion = 3;
        data.minorVersion = 3;
        data.profile = GLData.Profile.CORE;
        // Drivers return their newest compatible core context for a 3.3 core request.
        data.doubleBuffer = true;
        data.depthSize = 24;
        data.samples = 4;
        return data;
    }

    @Override public void initGL() {
        GL.createCapabilities();
        glEnable(GL_DEPTH_TEST);
        glEnable(GL_MULTISAMPLE);
        program = createProgram();
        vpLocation = glGetUniformLocation(program, "uViewProjection");
        modelLocation = glGetUniformLocation(program, "uModel");
        colorLocation = glGetUniformLocation(program, "uColor");
        lineLocation = glGetUniformLocation(program, "uLine");
        lightmapLocation = glGetUniformLocation(program, "uLightmap");
        fogColorLocation = glGetUniformLocation(program, "uFogColor");
        fogDensityLocation = glGetUniformLocation(program, "uFogDensity");
        unlitLocation = glGetUniformLocation(program, "uUnlit");
        lightmapTexture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, lightmapTexture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        FloatBuffer white = BufferUtils.createFloatBuffer(4).put(new float[]{1, 1, 1, 1});
        white.flip();
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA32F, 1, 1, 0, GL_RGBA, GL_FLOAT, white);
        glUniform1i(lightmapLocation, 0);
        grid = upload(gridVertices(), GL_LINES);
        terrain = upload(terrainVertices(), GL_TRIANGLES);
        cube = upload(cubeVertices(), GL_TRIANGLES);
        crystal = upload(crystalVertices(), GL_TRIANGLES);
        skyQuad = upload(cubeVertices(), GL_TRIANGLES);
    }

    @Override public void paintGL() {
        int w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
        glViewport(0, 0, w, h);
        EnvironmentSettings env = environment;
        float[] horizon = showSkybox ? env.horizonRgb() : clearColor;
        glClearColor(horizon[0], horizon[1], horizon[2], 1f);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        glUseProgram(program);

        float eyeX = targetX + (float) Math.sin(yaw) * distance * (float) Math.cos(pitch);
        float eyeY = 3f + (float) Math.sin(pitch) * distance;
        float eyeZ = targetZ + (float) Math.cos(yaw) * distance * (float) Math.cos(pitch);
        float[] vp = multiply(perspective((float) Math.toRadians(55), (float) w / h, .1f, 250f),
            lookAt(eyeX, eyeY, eyeZ, targetX, 0, targetZ));
        lastViewProjection = vp;
        glUniformMatrix4fv(vpLocation, false, floats(vp));
        glUniform3f(fogColorLocation, horizon[0], horizon[1], horizon[2]);
        glUniform1f(fogDensityLocation, env.fogDensity());

        uploadPendingLightmap();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, lightmapTexture);
        glUniform1i(lightmapLocation, 0);

        if (showSkybox) {
            float[] zenith = env.zenithRgb();
            glDepthMask(false);
            glUniform1i(lineLocation, 1);
            glUniform1i(unlitLocation, 1);
            glUniform4f(colorLocation, zenith[0], zenith[1], zenith[2], 1f);
            draw(skyQuad, model(eyeX, eyeY + 30f, eyeZ, 90f));
            glDepthMask(true);
        }

        glPolygonMode(GL_FRONT_AND_BACK, shadingMode == ViewportWidget.ShadingMode.WIREFRAME ? GL_LINE : GL_FILL);
        glUniform1i(unlitLocation, shadingMode == ViewportWidget.ShadingMode.SHADED ? 1 : 0);
        glUniform1i(lineLocation, 0);
        drawObject(terrain, identity(), .28f, .35f, .29f, 0f, 0f);
        glPolygonMode(GL_FRONT_AND_BACK, GL_FILL);

        if (showGrid) {
            glUniform1i(lineLocation, 1);
            glUniform4f(colorLocation, .35f, .24f, .40f, 1f);
            draw(grid, identity());
        }

        glPolygonMode(GL_FRONT_AND_BACK, shadingMode == ViewportWidget.ShadingMode.WIREFRAME ? GL_LINE : GL_FILL);
        glUniform1i(lineLocation, 0);
        drawObject(crystal, modelRotateY(-1.5f, 1.4f, 0f, 1.6f, orbitPhase), selectedIndex == 1 ? 1f : .72f, .30f, .68f, -1.5f, 0f);
        drawObject(cube, model(3f, -.25f, 0f, 1.2f), selectedIndex == 2 ? 1f : .55f, .30f, .18f, 3f, 0f);
        drawObject(cube, model(0f, -.1f, -3.5f, .62f), selectedIndex == 3 ? 1f : .82f, .42f, .62f, 0f, -3.5f);
        glPolygonMode(GL_FRONT_AND_BACK, GL_FILL);

        if (showProbes && uploadedBake != null) {
            glUniform1i(lineLocation, 1);
            for (var p : uploadedBake.probes()) {
                float[] l0 = p.l0();
                glUniform4f(colorLocation, Math.clamp(l0[0], 0.2f, 1f), Math.clamp(l0[1], 0.2f, 1f), Math.clamp(l0[2], 0.2f, 1f), 1f);
                draw(cube, model(p.x(), p.y(), p.z(), 0.25f));
            }
        }
        glUseProgram(0);
        swapBuffers();
    }

    public void setEntities(List<String> value) { if (value != null && !value.isEmpty()) { entities = List.copyOf(value); selectedIndex %= entities.size(); } }
    public void setHud(String value) { hud = value == null ? "" : value; }
    public String hud() { return hud; }
    public void applyLightmap(BakeryLightmapper.Result result) { if (result != null && result.texels().length >= 4) pendingBake = result; }
    public void setMovementInput(BiConsumer<Float, Float> listener) { movementInput = listener == null ? (x, z) -> {} : listener; }
    public void setVoxelPlayMode(boolean enabled) { voxelPlayMode = enabled; }
    public void setOrbitPhase(float phase) { orbitPhase = phase; }
    public void setEnvironment(EnvironmentSettings value) { if (value != null) environment = value; }
    public void setShadingMode(ViewportWidget.ShadingMode mode) { if (mode != null) shadingMode = mode; }
    public void setGizmoMode(ViewportWidget.GizmoMode mode) { if (mode != null) gizmoMode = mode; }
    public void setShowSkybox(boolean value) { showSkybox = value; }
    public void setShowGrid(boolean value) { showGrid = value; }
    public void setShowProbes(boolean value) { showProbes = value; }
    public void setGridSnap(boolean value) { gridSnap = value; }
    public void setFlySpeed(float speed) { flySpeed = Math.clamp(speed, 0.05f, 3.0f); }
    public void setSceneBackground(String color) {
        if (color == null || !color.matches("#[0-9a-fA-F]{6}")) return;
        clearColor = new float[]{
            Integer.parseInt(color.substring(1, 3), 16) / 255f,
            Integer.parseInt(color.substring(3, 5), 16) / 255f,
            Integer.parseInt(color.substring(5, 7), 16) / 255f
        };
    }

    private int pickEntity(int x, int y) {
        float[] vp = lastViewProjection;
        if (vp == null) return -1;
        int[][] points = {{0, 0, 0}, {-2, 1, 0}, {3, 0, 0}, {0, 0, -4}};
        int best = -1;
        float bestDistance = 65 * 65;
        for (int i = 1; i < points.length; i++) {
            float[] clip = transform(vp, points[i][0], points[i][1], points[i][2], 1);
            if (clip[3] <= 0) continue;
            float sx = (clip[0] / clip[3] * .5f + .5f) * getWidth(), sy = (1 - (clip[1] / clip[3] * .5f + .5f)) * getHeight();
            float dx = sx - x, dy = sy - y, d = dx * dx + dy * dy;
            if (d < bestDistance) { bestDistance = d; best = i; }
        }
        return best < 0 ? 0 : best;
    }

    private static float[] transform(float[] m, float x, float y, float z, float w) {
        return new float[]{
            m[0] * x + m[4] * y + m[8] * z + m[12] * w,
            m[1] * x + m[5] * y + m[9] * z + m[13] * w,
            m[2] * x + m[6] * y + m[10] * z + m[14] * w,
            m[3] * x + m[7] * y + m[11] * z + m[15] * w
        };
    }

    private void uploadPendingLightmap() {
        BakeryLightmapper.Result result = pendingBake;
        if (result == null || result == uploadedBake) return;
        FloatBuffer pixels = BufferUtils.createFloatBuffer(result.texels().length);
        pixels.put(result.texels()).flip();
        glBindTexture(GL_TEXTURE_2D, lightmapTexture);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA32F, result.resolution(), result.resolution(), 0, GL_RGBA, GL_FLOAT, pixels);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        uploadedBake = result;
    }

    private void drawObject(Mesh mesh, float[] model, float r, float g, float b, float worldX, float worldZ) {
        float[] tint = probeTint(worldX, worldZ);
        glUniform4f(colorLocation, r * tint[0], g * tint[1], b * tint[2], 1);
        draw(mesh, model);
    }

    private float[] probeTint(float x, float z) {
        if (shadingMode != ViewportWidget.ShadingMode.LIT_GI) return new float[]{1, 1, 1};
        BakeryLightmapper.Result result = uploadedBake;
        if (result == null || result.probes().isEmpty()) return new float[]{1, 1, 1};
        BakeryLightmapper.LightProbe nearest = result.probes().get(0);
        float best = Float.MAX_VALUE;
        for (var p : result.probes()) {
            float dx = x - p.x(), dz = z - p.z(), d = dx * dx + dz * dz;
            if (d < best) { best = d; nearest = p; }
        }
        float[] l0 = nearest.l0();
        return new float[]{
            Math.clamp(.8f + l0[0] * .4f, .55f, 1.35f),
            Math.clamp(.8f + l0[1] * .4f, .55f, 1.35f),
            Math.clamp(.8f + l0[2] * .4f, .55f, 1.35f)
        };
    }

    private void draw(Mesh mesh, float[] model) {
        glUniformMatrix4fv(modelLocation, false, floats(model));
        glBindVertexArray(mesh.vao());
        glDrawArrays(mesh.mode(), 0, mesh.count());
        glBindVertexArray(0);
    }

    private static Mesh upload(float[] data, int mode) {
        int vao = glGenVertexArrays(), vbo = glGenBuffers();
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, data, GL_STATIC_DRAW);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 24, 0L);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 24, 12L);
        glEnableVertexAttribArray(1);
        glBindVertexArray(0);
        return new Mesh(vao, data.length / 6, mode);
    }

    private static int createProgram() {
        String vertex = "#version 330 core\nlayout(location=0) in vec3 aPos; layout(location=1) in vec3 aNormal; uniform mat4 uViewProjection; uniform mat4 uModel; uniform int uLine; out float vLight; out vec2 vUv; out float vDist; void main(){ vec4 world=uModel*vec4(aPos,1.0); vec4 view=uViewProjection*world; gl_Position=view; vDist=length(world.xyz); vUv=world.xz/40.0+vec2(0.5); vec3 n=normalize(mat3(uModel)*aNormal); vLight=uLine==1?1.0:(0.38+0.62*max(dot(n,normalize(vec3(-0.4,0.9,0.3))),0.0)); }";
        String fragment = "#version 330 core\nin float vLight; in vec2 vUv; in float vDist; uniform vec4 uColor; uniform sampler2D uLightmap; uniform int uLine; uniform int uUnlit; uniform vec3 uFogColor; uniform float uFogDensity; out vec4 color; void main(){ vec3 lm=(uLine==1||uUnlit==1)?vec3(1.0):texture(uLightmap,vUv).rgb; vec3 base=uColor.rgb*vLight*lm; float fogFactor=clamp(exp(-pow(vDist*uFogDensity*0.18,2.0)),0.0,1.0); color=vec4(mix(uFogColor,base,fogFactor),uColor.a); }";
        int vs = compile(GL_VERTEX_SHADER, vertex), fs = compile(GL_FRAGMENT_SHADER, fragment), p = glCreateProgram();
        glAttachShader(p, vs);
        glAttachShader(p, fs);
        glLinkProgram(p);
        if (glGetProgrami(p, GL_LINK_STATUS) == GL_FALSE) throw new IllegalStateException(glGetProgramInfoLog(p));
        glDeleteShader(vs);
        glDeleteShader(fs);
        return p;
    }

    private static int compile(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE) throw new IllegalStateException(glGetShaderInfoLog(shader));
        return shader;
    }

    private static float[] gridVertices() {
        java.util.ArrayList<Float> v = new java.util.ArrayList<>();
        for (int i = -20; i <= 20; i += 2) {
            vertex(v, i, -.8f, -20, 0, 1, 0); vertex(v, i, -.8f, 20, 0, 1, 0);
            vertex(v, -20, -.8f, i, 0, 1, 0); vertex(v, 20, -.8f, i, 0, 1, 0);
        }
        return toArray(v);
    }

    private static float[] terrainVertices() {
        java.util.ArrayList<Float> out = new java.util.ArrayList<>();
        for (int z = -20; z < 20; z++) for (int x = -20; x < 20; x++) {
            float[] a = point(x, z), b = point(x + 1, z), c = point(x + 1, z + 1), d = point(x, z + 1);
            tri(out, a, c, b);
            tri(out, a, d, c);
        }
        return toArray(out);
    }

    private static float[] point(int x, int z) {
        float y = (float) (Math.sin(x * .23 + z * .08) * .16 + Math.cos(z * .19 - x * .05) * .12);
        return new float[]{x, y - .65f, z};
    }

    private static float[] cubeVertices() {
        float[][] p = {{-1, -1, -1}, {1, -1, -1}, {1, 1, -1}, {-1, 1, -1}, {-1, -1, 1}, {1, -1, 1}, {1, 1, 1}, {-1, 1, 1}};
        int[][] faces = {{0, 1, 2, 3}, {5, 4, 7, 6}, {4, 0, 3, 7}, {1, 5, 6, 2}, {3, 2, 6, 7}, {4, 5, 1, 0}};
        float[][] normals = {{0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
        java.util.ArrayList<Float> out = new java.util.ArrayList<>();
        for (int f = 0; f < faces.length; f++) {
            int[] q = faces[f];
            for (int idx : new int[]{q[0], q[1], q[2], q[0], q[2], q[3]})
                vertex(out, p[idx][0], p[idx][1], p[idx][2], normals[f][0], normals[f][1], normals[f][2]);
        }
        return toArray(out);
    }

    private static float[] crystalVertices() {
        float[][] p = {{0, 1.5f, 0}, {-1, 0, 0}, {0, 0, -1}, {1, 0, 0}, {0, 0, 1}, {0, -1.5f, 0}};
        java.util.ArrayList<Float> out = new java.util.ArrayList<>();
        for (int ring = 1; ring <= 4; ring++) {
            int next = ring == 4 ? 1 : ring + 1;
            tri(out, p[0], p[ring], p[next]);
            tri(out, p[5], p[next], p[ring]);
        }
        return toArray(out);
    }

    private static void tri(java.util.ArrayList<Float> out, float[] a, float[] b, float[] c) {
        float ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
        float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        nx /= len; ny /= len; nz /= len;
        vertex(out, a[0], a[1], a[2], nx, ny, nz);
        vertex(out, b[0], b[1], b[2], nx, ny, nz);
        vertex(out, c[0], c[1], c[2], nx, ny, nz);
    }

    private static void vertex(java.util.ArrayList<Float> o, float x, float y, float z, float nx, float ny, float nz) {
        o.add(x); o.add(y); o.add(z); o.add(nx); o.add(ny); o.add(nz);
    }

    private static float[] toArray(java.util.ArrayList<Float> o) { float[] a = new float[o.size()]; for (int i = 0; i < a.length; i++) a[i] = o.get(i); return a; }
    private static FloatBuffer floats(float[] a) { FloatBuffer b = BufferUtils.createFloatBuffer(a.length); b.put(a).flip(); return b; }
    private static float[] model(float x, float y, float z, float s) { float[] m = identity(); m[0] = m[5] = m[10] = s; m[12] = x; m[13] = y; m[14] = z; return m; }
    private static float[] modelRotateY(float x, float y, float z, float s, float a) { float c = (float) Math.cos(a) * s, n = (float) Math.sin(a) * s; return new float[]{c, 0, -n, 0, 0, s, 0, 0, n, 0, c, 0, x, y, z, 1}; }
    private static float[] identity() { return new float[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1}; }
    private static float[] perspective(float f, float aspect, float n, float far) { float k = 1 / (float) Math.tan(f / 2); return new float[]{k / aspect, 0, 0, 0, 0, k, 0, 0, 0, 0, (far + n) / (n - far), -1, 0, 0, (2 * far * n) / (n - far), 0}; }
    private static float[] lookAt(float ex, float ey, float ez, float cx, float cy, float cz) { float[] f = norm(cx - ex, cy - ey, cz - ez), s = norm(f[2], 0, -f[0]); float[] u = {s[1] * f[2] - s[2] * f[1], s[2] * f[0] - s[0] * f[2], s[0] * f[1] - s[1] * f[0]}; return new float[]{s[0], u[0], -f[0], 0, s[1], u[1], -f[1], 0, s[2], u[2], -f[2], 0, -dot(s, ex, ey, ez), -dot(u, ex, ey, ez), dot(f, ex, ey, ez), 1}; }
    private static float[] norm(float x, float y, float z) { float l = (float) Math.sqrt(x * x + y * y + z * z); return new float[]{x / l, y / l, z / l}; }
    private static float dot(float[] a, float x, float y, float z) { return a[0] * x + a[1] * y + a[2] * z; }
    private static float[] multiply(float[] a, float[] b) { float[] c = new float[16]; for (int col = 0; col < 4; col++) for (int row = 0; row < 4; row++) for (int k = 0; k < 4; k++) c[col * 4 + row] += a[k * 4 + row] * b[col * 4 + k]; return c; }
}
