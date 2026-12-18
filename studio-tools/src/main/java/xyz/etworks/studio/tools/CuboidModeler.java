package xyz.etworks.studio.tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Non-destructive cuboid model with bone groups, atlas UVs, and preview modifiers. */
public final class CuboidModeler {
    public record Vec3(double x, double y, double z) {
        public Vec3 {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
                throw new IllegalArgumentException("Vector values must be finite");
        }
        public Vec3 add(Vec3 other) { return new Vec3(x + other.x, y + other.y, z + other.z); }
        public Vec3 subtract(Vec3 other) { return new Vec3(x - other.x, y - other.y, z - other.z); }
        public Vec3 scale(double factor) { return new Vec3(x * factor, y * factor, z * factor); }
    }

    public record Group(String id, String name, String parentId, Vec3 pivot, Vec3 rotation) {}
    public record Cuboid(String id, String name, String groupId, Vec3 origin, Vec3 size, Vec3 rotation) {
        public Cuboid {
            Objects.requireNonNull(id); Objects.requireNonNull(name); Objects.requireNonNull(origin);
            Objects.requireNonNull(size); Objects.requireNonNull(rotation);
            if (size.x() <= 0 || size.y() <= 0 || size.z() <= 0)
                throw new IllegalArgumentException("Cuboid dimensions must be positive");
        }
    }
    public record UvRect(int u, int v, int width, int height) {}
    public record UvLayout(Map<String, UvRect> faces) {
        public UvLayout { faces = Map.copyOf(faces); }
        public UvRect face(String name) { return faces.get(name); }
    }
    public record PreviewInstance(Cuboid source, Vec3 origin, Vec3 rotation,
                                  boolean mirrorX, boolean mirrorY, boolean mirrorZ, int arrayIndex) {}
    public record ExportedFiles(Path model, Path texture) {}

    private static final int ATLAS_PADDING = 2;
    private static final int PIXELS_PER_UNIT = 1;
    private final LinkedHashMap<String, Group> groups = new LinkedHashMap<>();
    private final LinkedHashMap<String, Cuboid> cuboids = new LinkedHashMap<>();
    private final TextureStudio texture;
    private boolean mirrorX, mirrorY, mirrorZ;
    private int arrayCount = 1;
    private Vec3 arrayOffset = new Vec3(0, 0, 0);

    public CuboidModeler() { this(new TextureStudio(512, 512)); }
    public CuboidModeler(TextureStudio texture) {
        this.texture = Objects.requireNonNull(texture, "texture");
        String root = "root";
        groups.put(root, new Group(root, "Root", null, new Vec3(0, 0, 0), new Vec3(0, 0, 0)));
    }

    public synchronized String addGroup(String name, String parentId, Vec3 pivot) {
        validateName(name);
        if (parentId != null && !groups.containsKey(parentId)) throw new IllegalArgumentException("Unknown parent group: " + parentId);
        String id = UUID.randomUUID().toString();
        groups.put(id, new Group(id, name, parentId == null ? "root" : parentId,
            Objects.requireNonNull(pivot), new Vec3(0, 0, 0)));
        return id;
    }

    public synchronized void setGroupTransform(String groupId, Vec3 pivot, Vec3 rotation) {
        Group old = requireGroup(groupId);
        groups.put(groupId, new Group(old.id(), old.name(), old.parentId(),
            Objects.requireNonNull(pivot), Objects.requireNonNull(rotation)));
    }

    public synchronized String addCuboid(String name, String groupId, Vec3 origin, Vec3 size) {
        validateName(name);
        if (!groups.containsKey(groupId)) throw new IllegalArgumentException("Unknown group: " + groupId);
        String id = UUID.randomUUID().toString();
        cuboids.put(id, new Cuboid(id, name, groupId, origin, size, new Vec3(0, 0, 0)));
        return id;
    }

    public synchronized void updateCuboid(String id, Vec3 origin, Vec3 size, Vec3 rotation) {
        Cuboid old = requireCuboid(id);
        cuboids.put(id, new Cuboid(old.id(), old.name(), old.groupId(), origin, size, rotation));
    }

    public synchronized void removeCuboid(String id) { cuboids.remove(id); }
    public synchronized List<Group> groups() { return List.copyOf(groups.values()); }
    public synchronized List<Cuboid> cuboids() { return List.copyOf(cuboids.values()); }
    public TextureStudio texture() { return texture; }

    public synchronized void setMirrorAxes(boolean x, boolean y, boolean z) {
        mirrorX = x; mirrorY = y; mirrorZ = z;
    }

    public synchronized void setArrayModifier(int count, Vec3 offset) {
        if (count < 1 || count > 256) throw new IllegalArgumentException("Array count must be between 1 and 256");
        arrayCount = count;
        arrayOffset = Objects.requireNonNull(offset);
    }

    /** Packs all cuboids into a padded, non-overlapping cross-layout texture atlas. */
    public synchronized Map<String, UvLayout> autoUnwrap() {
        Map<String, UvLayout> result = new LinkedHashMap<>();
        int cursorX = ATLAS_PADDING, cursorY = ATLAS_PADDING, rowHeight = 0;
        List<Cuboid> ordered = cuboids.values().stream().sorted(Comparator
            .comparingInt((Cuboid c) -> (int)Math.ceil(2 * (c.size().x() + c.size().z())))
            .reversed()).toList();
        for (Cuboid cuboid : ordered) {
            int x = pixels(cuboid.size().x()), y = pixels(cuboid.size().y()), z = pixels(cuboid.size().z());
            int width = 2 * (x + z);
            int height = y + 2 * z;
            if (cursorX + width + ATLAS_PADDING > texture.width()) {
                cursorX = ATLAS_PADDING;
                cursorY += rowHeight + ATLAS_PADDING;
                rowHeight = 0;
            }
            if (cursorY + height + ATLAS_PADDING > texture.height())
                throw new IllegalStateException("UV atlas is full; export or create a larger texture atlas");
            result.put(cuboid.id(), layoutAt(cuboid, cursorX, cursorY));
            cursorX += width + ATLAS_PADDING;
            rowHeight = Math.max(rowHeight, height);
        }
        return Map.copyOf(result);
    }

    public synchronized Map<String, UvLayout> uvLayouts() { return autoUnwrap(); }

    /** Returns each base cuboid after its parent bone transforms, mirrors, and array modifier. */
    public synchronized List<PreviewInstance> previewInstances() {
        List<PreviewInstance> result = new ArrayList<>();
        for (Cuboid cuboid : cuboids.values()) {
            Vec3 center = cuboid.origin().add(cuboid.size().scale(.5));
            Vec3 rotation = cuboid.rotation();
            for (Group group : groupChain(cuboid.groupId())) {
                center = rotateAround(center, group.pivot(), group.rotation());
                rotation = rotation.add(group.rotation());
            }
            Vec3 worldOrigin = center.subtract(cuboid.size().scale(.5));
            for (int copy = 0; copy < arrayCount; copy++) {
                Vec3 origin = worldOrigin.add(arrayOffset.scale(copy));
                result.add(new PreviewInstance(cuboid, origin, rotation, false, false, false, copy));
                if (mirrorX) result.add(new PreviewInstance(cuboid, new Vec3(-origin.x() - cuboid.size().x(), origin.y(), origin.z()),
                    new Vec3(rotation.x(), -rotation.y(), -rotation.z()), true, false, false, copy));
                if (mirrorY) result.add(new PreviewInstance(cuboid, new Vec3(origin.x(), -origin.y() - cuboid.size().y(), origin.z()),
                    new Vec3(-rotation.x(), rotation.y(), -rotation.z()), false, true, false, copy));
                if (mirrorZ) result.add(new PreviewInstance(cuboid, new Vec3(origin.x(), origin.y(), -origin.z() - cuboid.size().z()),
                    new Vec3(-rotation.x(), -rotation.y(), rotation.z()), false, false, true, copy));
                if (mirrorX && mirrorY) result.add(new PreviewInstance(cuboid,
                    new Vec3(-origin.x() - cuboid.size().x(), -origin.y() - cuboid.size().y(), origin.z()),
                    new Vec3(rotation.x(), -rotation.y(), rotation.z()), true, true, false, copy));
                if (mirrorX && mirrorZ) result.add(new PreviewInstance(cuboid,
                    new Vec3(-origin.x() - cuboid.size().x(), origin.y(), -origin.z() - cuboid.size().z()),
                    new Vec3(rotation.x(), rotation.y(), -rotation.z()), true, false, true, copy));
                if (mirrorY && mirrorZ) result.add(new PreviewInstance(cuboid,
                    new Vec3(origin.x(), -origin.y() - cuboid.size().y(), -origin.z() - cuboid.size().z()),
                    new Vec3(-rotation.x(), rotation.y(), rotation.z()), false, true, true, copy));
                if (mirrorX && mirrorY && mirrorZ) result.add(new PreviewInstance(cuboid,
                    new Vec3(-origin.x() - cuboid.size().x(), -origin.y() - cuboid.size().y(), -origin.z() - cuboid.size().z()),
                    new Vec3(rotation.x(), rotation.y(), rotation.z()), true, true, true, copy));
            }
        }
        return List.copyOf(result);
    }

    /** Creates a versioned zip container; a project crate can pack this file unchanged. */
    public synchronized void exportRbiMesh(Path target) throws IOException {
        Objects.requireNonNull(target, "target");
        Path parent = target.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Map<String, UvLayout> uv = autoUnwrap();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(target))) {
            put(zip, "mimetype", "application/x-edx-rbimesh\n".getBytes(StandardCharsets.UTF_8));
            put(zip, "model.json", nativeModelJson(uv).getBytes(StandardCharsets.UTF_8));
            put(zip, "textures/albedo.png", texture.pngBytes());
        }
    }

    /** Writes a vanilla Java block/item model JSON and its referenced PNG texture. */
    public synchronized ExportedFiles exportMinecraftBlockJson(Path output, String textureId) throws IOException {
        Objects.requireNonNull(output, "output");
        if (textureId == null || !textureId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
            throw new IllegalArgumentException("Texture id must be a namespaced Minecraft resource location");
        Map<String, UvLayout> uv = autoUnwrap();
        Path texturePath = texturePathFor(output);
        if (texturePath.getParent() != null) Files.createDirectories(texturePath.getParent());
        Files.write(texturePath, texture.pngBytes());
        Files.writeString(output, minecraftBlockJson(textureId, uv), StandardCharsets.UTF_8);
        return new ExportedFiles(output, texturePath);
    }

    /** Writes GeckoLib's Java entity geometry JSON; vanilla Java resource packs do not load entity models. */
    public synchronized ExportedFiles exportMinecraftEntityJson(Path output, String textureId) throws IOException {
        Objects.requireNonNull(output, "output");
        if (textureId == null || !textureId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
            throw new IllegalArgumentException("Texture id must be a namespaced Minecraft resource location");
        Path texturePath = texturePathFor(output);
        if (texturePath.getParent() != null) Files.createDirectories(texturePath.getParent());
        Files.write(texturePath, texture.pngBytes());
        Files.writeString(output, entityJson(textureId, autoUnwrap()), StandardCharsets.UTF_8);
        return new ExportedFiles(output, texturePath);
    }

    public synchronized String minecraftBlockJson(String textureId) {
        return minecraftBlockJson(textureId, autoUnwrap());
    }

    public synchronized String geckolibEntityJson(String textureId) { return entityJson(textureId, autoUnwrap()); }

    private String minecraftBlockJson(String textureId, Map<String, UvLayout> uv) {
        StringBuilder json = new StringBuilder("{\n  \"textures\": {\"all\": \"")
            .append(escape(textureId)).append("\"},\n  \"elements\": [\n");
        List<PreviewInstance> instances = previewInstances();
        for (int i = 0; i < instances.size(); i++) {
            PreviewInstance instance = instances.get(i);
            Cuboid cuboid = instance.source();
            validateBlockRotation(instance.rotation());
            if (i > 0) json.append(",\n");
            Vec3 origin = instance.origin(), size = cuboid.size();
            json.append("    {\"name\":\"").append(escape(cuboid.name())).append("\",\"from\":[")
                .append(number(origin.x())).append(',').append(number(origin.y())).append(',').append(number(origin.z()))
                .append("],\"to\":[").append(number(origin.x() + size.x())).append(',')
                .append(number(origin.y() + size.y())).append(',').append(number(origin.z() + size.z())).append(']');
            if (hasRotation(instance.rotation())) {
                String axis = instance.rotation().x() != 0 ? "x" : instance.rotation().y() != 0 ? "y" : "z";
                double angle = instance.rotation().x() != 0 ? instance.rotation().x()
                    : instance.rotation().y() != 0 ? instance.rotation().y() : instance.rotation().z();
                json.append(",\"rotation\":{\"origin\":[").append(number(origin.x() + size.x() / 2))
                    .append(',').append(number(origin.y() + size.y() / 2)).append(',')
                    .append(number(origin.z() + size.z() / 2)).append("],\"axis\":\"")
                    .append(axis).append("\",\"angle\":").append(number(angle)).append('}');
            }
            json.append(",\"faces\":{");
            String[] faceNames = {"north", "south", "east", "west", "up", "down"};
            for (int f = 0; f < faceNames.length; f++) {
                if (f > 0) json.append(',');
                UvRect rect = uv.get(cuboid.id()).face(faceNames[f]);
                json.append('\"').append(faceNames[f]).append("\":{\"uv\":[")
                    .append(number(rect.u() / (double)texture.width() * 16)).append(',')
                    .append(number(rect.v() / (double)texture.height() * 16)).append(',')
                    .append(number((rect.u() + rect.width()) / (double)texture.width() * 16)).append(',')
                    .append(number((rect.v() + rect.height()) / (double)texture.height() * 16))
                    .append("],\"texture\":\"#all\"}");
            }
            json.append("}}");
        }
        return json.append("\n  ]\n}\n").toString();
    }

    private String entityJson(String textureId, Map<String, UvLayout> uv) {
        StringBuilder json = new StringBuilder("{\n  \"format_version\": \"1.12.0\",\n  \"minecraft:geometry\": [{\n")
            .append("    \"description\": {\"identifier\": \"geometry.edx.model\", \"texture_width\": ")
            .append(texture.width()).append(", \"texture_height\": ").append(texture.height())
            .append(", \"visible_bounds_width\": 4, \"visible_bounds_height\": 4, \"visible_bounds_offset\": [0, 1, 0]},\n")
            .append("    \"bones\": [\n");
        List<Group> orderedGroups = groups.values().stream().sorted(Comparator.comparingInt(this::groupDepth)).toList();
        for (int i = 0; i < orderedGroups.size(); i++) {
            Group group = orderedGroups.get(i);
            if (i > 0) json.append(",\n");
            json.append("      {\"name\":\"").append(escape(resourceName(group.name()))).append('\"');
            if (group.parentId() != null) json.append(",\"parent\":\"").append(escape(resourceName(groups.get(group.parentId()).name()))).append('\"');
            json.append(",\"pivot\":[").append(number(group.pivot().x())).append(',').append(number(group.pivot().y()))
                .append(',').append(number(group.pivot().z())).append(']');
            if (hasRotation(group.rotation())) json.append(",\"rotation\":[")
                .append(number(group.rotation().x())).append(',').append(number(group.rotation().y())).append(',')
                .append(number(group.rotation().z())).append(']');
            List<Cuboid> children = cuboids.values().stream().filter(c -> group.id().equals(c.groupId())).toList();
            if (!children.isEmpty()) {
                json.append(",\"cubes\":[");
                for (int j = 0; j < children.size(); j++) {
                    if (j > 0) json.append(',');
                    Cuboid c = children.get(j);
                    json.append("{\"origin\":[").append(number(c.origin().x())).append(',').append(number(c.origin().y()))
                        .append(',').append(number(c.origin().z())).append("],\"size\":[").append(number(c.size().x()))
                        .append(',').append(number(c.size().y())).append(',').append(number(c.size().z()))
                        .append("],\"uv\":[").append(uv.get(c.id()).face("north").u()).append(',')
                        .append(uv.get(c.id()).face("north").v()).append(']');
                    if (hasRotation(c.rotation())) json.append(",\"rotation\":[").append(number(c.rotation().x())).append(',')
                        .append(number(c.rotation().y())).append(',').append(number(c.rotation().z())).append(']');
                    json.append('}');
                }
                json.append(']');
            }
            json.append('}');
        }
        return json.append("\n    ]\n  }]\n}\n").toString();
    }

    private String nativeModelJson(Map<String, UvLayout> uv) {
        StringBuilder out = new StringBuilder("{\"format\":\"rbimesh\",\"version\":1,\"texture\":\"textures/albedo.png\",\"groups\":[");
        int index = 0;
        for (Group group : groups.values()) {
            if (index++ > 0) out.append(',');
            out.append("{\"id\":\"").append(escape(group.id())).append("\",\"name\":\"").append(escape(group.name()))
                .append("\",\"parent\":").append(group.parentId() == null ? "null" : "\"" + escape(group.parentId()) + "\"")
                .append(",\"pivot\":").append(vecJson(group.pivot())).append(",\"rotation\":").append(vecJson(group.rotation())).append('}');
        }
        out.append("],\"cuboids\":["); index = 0;
        for (Cuboid cuboid : cuboids.values()) {
            if (index++ > 0) out.append(',');
            out.append("{\"id\":\"").append(escape(cuboid.id())).append("\",\"name\":\"").append(escape(cuboid.name()))
                .append("\",\"group\":\"").append(escape(cuboid.groupId())).append("\",\"origin\":")
                .append(vecJson(cuboid.origin())).append(",\"size\":").append(vecJson(cuboid.size()))
                .append(",\"rotation\":").append(vecJson(cuboid.rotation())).append(",\"uv\":{");
            int f = 0;
            for (var face : uv.get(cuboid.id()).faces().entrySet()) {
                if (f++ > 0) out.append(',');
                UvRect r = face.getValue();
                out.append('\"').append(face.getKey()).append("\":[").append(r.u()).append(',').append(r.v()).append(',')
                    .append(r.width()).append(',').append(r.height()).append(']');
            }
            out.append("}}");
        }
        return out.append("],\"modifiers\":{\"mirror\":[").append(mirrorX).append(',').append(mirrorY).append(',')
            .append(mirrorZ).append("],\"arrayCount\":").append(arrayCount).append(",\"arrayOffset\":")
            .append(vecJson(arrayOffset)).append("}}\n").toString();
    }

    private UvLayout layoutAt(Cuboid c, int u, int v) {
        int x = pixels(c.size().x()), y = pixels(c.size().y()), z = pixels(c.size().z());
        Map<String, UvRect> faces = new LinkedHashMap<>();
        faces.put("west", new UvRect(u, v + z, z, y));
        faces.put("north", new UvRect(u + z, v + z, x, y));
        faces.put("east", new UvRect(u + z + x, v + z, z, y));
        faces.put("south", new UvRect(u + 2 * z + x, v + z, x, y));
        faces.put("up", new UvRect(u + z, v, x, z));
        faces.put("down", new UvRect(u + z, v + z + y, x, z));
        return new UvLayout(faces);
    }

    private List<Group> groupChain(String groupId) {
        List<Group> chain = new ArrayList<>();
        Group current = requireGroup(groupId);
        while (true) {
            chain.add(0, current);
            if (current.parentId() == null) break;
            current = requireGroup(current.parentId());
        }
        return chain;
    }
    private int groupDepth(Group group) { return groupChain(group.id()).size(); }
    private Group requireGroup(String id) { Group group = groups.get(id); if (group == null) throw new IllegalArgumentException("Unknown group: " + id); return group; }
    private Cuboid requireCuboid(String id) { Cuboid cuboid = cuboids.get(id); if (cuboid == null) throw new IllegalArgumentException("Unknown cuboid: " + id); return cuboid; }
    private static Vec3 rotateAround(Vec3 point, Vec3 pivot, Vec3 degrees) {
        double x = point.x() - pivot.x(), y = point.y() - pivot.y(), z = point.z() - pivot.z();
        double rx = Math.toRadians(degrees.x()), ry = Math.toRadians(degrees.y()), rz = Math.toRadians(degrees.z());
        double y1 = y * Math.cos(rx) - z * Math.sin(rx), z1 = y * Math.sin(rx) + z * Math.cos(rx);
        double x2 = x * Math.cos(ry) + z1 * Math.sin(ry), z2 = -x * Math.sin(ry) + z1 * Math.cos(ry);
        double x3 = x2 * Math.cos(rz) - y1 * Math.sin(rz), y3 = x2 * Math.sin(rz) + y1 * Math.cos(rz);
        return new Vec3(x3 + pivot.x(), y3 + pivot.y(), z2 + pivot.z());
    }
    private static int pixels(double units) { return Math.max(1, (int)Math.ceil(units * PIXELS_PER_UNIT)); }
    private static void validateName(String name) { if (name == null || name.isBlank()) throw new IllegalArgumentException("Name is required"); }
    private static boolean hasRotation(Vec3 r) { return Math.abs(r.x()) > 1e-8 || Math.abs(r.y()) > 1e-8 || Math.abs(r.z()) > 1e-8; }
    private static void validateBlockRotation(Vec3 r) {
        int nonZero = (Math.abs(r.x()) > 1e-8 ? 1 : 0) + (Math.abs(r.y()) > 1e-8 ? 1 : 0) + (Math.abs(r.z()) > 1e-8 ? 1 : 0);
        double angle = r.x() != 0 ? r.x() : r.y() != 0 ? r.y() : r.z();
        if (nonZero > 1 || Math.abs(angle) > 45 || Math.abs(angle / 22.5 - Math.rint(angle / 22.5)) > 1e-8)
            throw new IllegalStateException("Minecraft block elements support one 22.5-degree rotation axis up to 45 degrees");
    }
    private static Path texturePathFor(Path output) {
        String fileName = output.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        return output.resolveSibling((dot < 0 ? fileName : fileName.substring(0, dot)) + ".png");
    }
    private static String resourceName(String name) { return name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_.-]+", "_"); }
    private static String vecJson(Vec3 v) { return "[" + number(v.x()) + "," + number(v.y()) + "," + number(v.z()) + "]"; }
    private static String number(double number) { return String.format(java.util.Locale.ROOT, "%.4f", number).replaceAll("0+$", "").replaceAll("\\.$", ""); }
    private static String escape(String value) { return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n"); }
    private static void put(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name)); zip.write(bytes); zip.closeEntry();
    }
}
