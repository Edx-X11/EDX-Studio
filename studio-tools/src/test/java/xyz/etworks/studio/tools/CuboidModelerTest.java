package xyz.etworks.studio.tools;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.util.zip.ZipFile;
import static org.junit.jupiter.api.Assertions.*;

class CuboidModelerTest {
    @Test void boxUvUnwrapsAllSixFacesIntoNonOverlappingAtlasSpace() {
        var model = new CuboidModeler(new TextureStudio(64, 64));
        String a = model.addCuboid("Body", "root", new CuboidModeler.Vec3(0, 0, 0), new CuboidModeler.Vec3(8, 8, 8));
        String b = model.addCuboid("Arm", "root", new CuboidModeler.Vec3(0, 0, 0), new CuboidModeler.Vec3(3, 6, 3));
        var uv = model.autoUnwrap();
        assertEquals(6, uv.get(a).faces().size());
        assertEquals(6, uv.get(b).faces().size());
        var body = uv.get(a).face("north");
        var arm = uv.get(b).face("north");
        assertTrue(body.u() + body.width() + 2 <= arm.u() || arm.u() + arm.width() + 2 <= body.u()
            || body.v() + body.height() + 2 <= arm.v() || arm.v() + arm.height() + 2 <= body.v());
        assertTrue(uv.values().stream().flatMap(v -> v.faces().values().stream())
            .allMatch(r -> r.u() >= 0 && r.v() >= 0 && r.u() + r.width() <= 64 && r.v() + r.height() <= 64));
    }

    @Test void modifiersAndBoneHierarchyRemainNonDestructiveAndExportable() throws Exception {
        var model = new CuboidModeler(new TextureStudio(128, 128));
        String arm = model.addGroup("Arm", "root", new CuboidModeler.Vec3(4, 4, 4));
        String cube = model.addCuboid("Hand", arm, new CuboidModeler.Vec3(2, 2, 2), new CuboidModeler.Vec3(3, 3, 3));
        model.setMirrorAxes(true, false, false);
        model.setArrayModifier(2, new CuboidModeler.Vec3(4, 0, 0));
        assertEquals(4, model.previewInstances().size());
        assertEquals(1, model.cuboids().size(), "Modifiers must not duplicate source geometry");
        var mesh = Files.createTempFile("edx-model", ".rbimesh");
        assertTrue(model.cuboids().stream().anyMatch(c -> c.id().equals(cube)));
        model.exportRbiMesh(mesh);
        try (var zip = new ZipFile(mesh.toFile())) {
            assertNotNull(zip.getEntry("model.json"));
            assertNotNull(zip.getEntry("textures/albedo.png"));
            assertEquals("application/x-edx-rbimesh\n", new String(zip.getInputStream(zip.getEntry("mimetype")).readAllBytes()));
        } finally { Files.deleteIfExists(mesh); }
    }

    @Test void exportsJavaBlockJsonAndGeckoLibEntityJsonWithPngTexture() throws Exception {
        var model = new CuboidModeler(new TextureStudio(64, 64));
        model.addCuboid("Cube", "root", new CuboidModeler.Vec3(0, 0, 0), new CuboidModeler.Vec3(8, 8, 8));
        var dir = Files.createTempDirectory("edx-minecraft-model");
        try {
            var block = dir.resolve("block.json");
            var blockFiles = model.exportMinecraftBlockJson(block, "edx:block/test");
            String blockJson = Files.readString(block);
            assertTrue(blockJson.contains("\"elements\""));
            assertTrue(blockJson.contains("\"north\""));
            assertTrue(blockJson.contains("\"texture\":\"#all\""));
            assertTrue(Files.size(blockFiles.texture()) > 0);

            var entity = dir.resolve("entity.geo.json");
            var entityFiles = model.exportMinecraftEntityJson(entity, "edx:entity/test");
            String entityJson = Files.readString(entity);
            assertTrue(entityJson.contains("\"minecraft:geometry\""));
            assertTrue(entityJson.contains("\"bones\""));
            assertTrue(Files.size(entityFiles.texture()) > 0);
        } finally {
            try (var paths = Files.walk(dir)) { for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path); }
        }
    }
}
