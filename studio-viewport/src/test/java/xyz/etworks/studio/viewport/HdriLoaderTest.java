package xyz.etworks.studio.viewport;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class HdriLoaderTest {
    @TempDir Path temp;

    @Test
    void loadsRadianceHdrAndPngEquirectangularMaps() throws Exception {
        Path hdr = temp.resolve("sky.hdr");
        byte[] header = "#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n-Y 2 +X 2\n".getBytes(StandardCharsets.US_ASCII);
        // Uncompressed 2x2 RGBE pixels (width < 8 uses raw scanlines)
        byte[] pixels = new byte[]{
            (byte) 200, (byte) 128, (byte) 180, (byte) 129,
            (byte) 200, (byte) 128, (byte) 180, (byte) 129,
            (byte) 100, (byte) 140, (byte) 220, (byte) 128,
            (byte) 100, (byte) 140, (byte) 220, (byte) 128
        };
        byte[] full = new byte[header.length + pixels.length];
        System.arraycopy(header, 0, full, 0, header.length);
        System.arraycopy(pixels, 0, full, header.length, pixels.length);
        Files.write(hdr, full);

        HdriLoader loader = new HdriLoader();
        var map = loader.load(hdr);
        assertEquals(2, map.width());
        assertEquals(2, map.height());
        float[] sampled = map.sampleDirection(0, 1, 0, 45f, 1.2f);
        assertEquals(3, sampled.length);
        assertTrue(sampled[0] > 0f);

        Path png = temp.resolve("sky.png");
        BufferedImage img = new BufferedImage(4, 2, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, 0xF472B6);
        ImageIO.write(img, "png", png.toFile());
        var pngMap = loader.load(png);
        assertEquals(4, pngMap.width());
        assertEquals(2, pngMap.height());
    }
}
