package xyz.etworks.studio.app;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.imageio.ImageIO;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;
class StudioIconGeneratorTest {
    @TempDir Path temp;
    @Test void rendersAndWritesPngIcoAndIcnsHeadlessly()throws Exception{
        StudioIconGenerator generator=new StudioIconGenerator();assertEquals(128,generator.render(128).getWidth());generator.writeAll(temp);
        assertEquals(16,ImageIO.read(temp.resolve("edx-studio-16.png").toFile()).getWidth());
        assertTrue(Files.size(temp.resolve("edx-studio.ico"))>100);assertTrue(Files.size(temp.resolve("edx-studio.icns"))>1000);
    }
}
