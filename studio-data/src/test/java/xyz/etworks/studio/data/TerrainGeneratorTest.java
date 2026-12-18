package xyz.etworks.studio.data;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class TerrainGeneratorTest {
    @Test void seededHeightfieldIsDeterministicAndBiomeBounded(){var generator=new TerrainGenerator();var a=generator.generate(1234,0,0,32,32,TerrainGenerator.Biome.HIGHLANDS);var b=generator.generate(1234,0,0,32,32,TerrainGenerator.Biome.HIGHLANDS);assertArrayEquals(a.heights(),b.heights());assertArrayEquals(a.moisture(),b.moisture());assertTrue(java.util.Arrays.stream(a.heights()).allMatch(h->h>=1&&h<=255));var other=generator.generate(1235,0,0,32,32,TerrainGenerator.Biome.HIGHLANDS);assertFalse(java.util.Arrays.equals(a.heights(),other.heights()));}
}
