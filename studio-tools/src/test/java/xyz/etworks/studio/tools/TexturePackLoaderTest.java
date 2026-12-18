package xyz.etworks.studio.tools;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import xyz.etworks.studio.crate.CrateProjectManager;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class TexturePackLoaderTest {
    @TempDir Path temp;

    @Test
    void loadsValidZipAndRbicratePacksWithRbitexFormat01() throws Exception {
        Path staging = temp.resolve("pack-src");
        Files.createDirectories(staging.resolve("textures"));
        Files.writeString(staging.resolve("rbitex.json"),
            "{\"format\": \"0.1\", \"name\": \"Rose Pack\", \"description\": \"Clean-room pack\"}");
        BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
        img.setRGB(0, 0, 0xFFF472B6);
        ImageIO.write(img, "png", staging.resolve("textures/rose.png").toFile());

        Path crate = temp.resolve("rose-pack.rbicrate");
        new CrateProjectManager().packCrate(staging, crate);

        TexturePackLoader loader = new TexturePackLoader();
        var fromCrate = loader.load(crate);
        assertEquals("Rose Pack", fromCrate.name());
        assertEquals("0.1", fromCrate.format());
        assertTrue(fromCrate.textures().containsKey("textures/rose.png"));
        assertEquals(0xFFF472B6, fromCrate.textures().get("textures/rose.png").pixels()[0]);

        Path zipPath = temp.resolve("rose-pack.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(zipPath))) {
            zip.putNextEntry(new ZipEntry("rbitex.json"));
            zip.write(Files.readAllBytes(staging.resolve("rbitex.json")));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("textures/rose.png"));
            zip.write(Files.readAllBytes(staging.resolve("textures/rose.png")));
            zip.closeEntry();
        }
        var fromZip = loader.load(zipPath);
        assertEquals("0.1", fromZip.format());
        assertEquals(1, fromZip.textures().size());
    }

    @Test
    void rejectsPacksMissingRbitexOrWrongFormatOrZipSlip() throws Exception {
        TexturePackLoader loader = new TexturePackLoader();
        Path badFormat = temp.resolve("bad-format.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(badFormat))) {
            zip.putNextEntry(new ZipEntry("rbitex.json"));
            zip.write("{\"format\": \"9.9\"}".getBytes());
            zip.closeEntry();
        }
        assertThrows(IOException.class, () -> loader.load(badFormat));

        Path missingManifest = temp.resolve("missing.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(missingManifest))) {
            zip.putNextEntry(new ZipEntry("readme.txt"));
            zip.write("no manifest".getBytes());
            zip.closeEntry();
        }
        assertThrows(IOException.class, () -> loader.load(missingManifest));

        Path zipSlip = temp.resolve("slip.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(zipSlip))) {
            zip.putNextEntry(new ZipEntry("../evil.png"));
            zip.write(new byte[]{1, 2, 3});
            zip.closeEntry();
        }
        assertThrows(SecurityException.class, () -> loader.load(zipSlip));
    }
}
