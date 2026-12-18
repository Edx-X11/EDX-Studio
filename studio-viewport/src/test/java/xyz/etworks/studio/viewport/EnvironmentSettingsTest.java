package xyz.etworks.studio.viewport;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class EnvironmentSettingsTest {
    @Test void clampsValuesAndPersistsReadableEnvironmentBlock(){var e=EnvironmentSettings.defaults().withTime(1450);assertEquals(10,e.minuteOfDay());assertTrue(e.toRbi().startsWith("environment {"));assertEquals(3,e.colorAtElevation(.5f).length);assertTrue(e.sunColor()[0]>=0);}
}
