package com.kamesuta.pvpscene.highlight.camera;

import static org.junit.jupiter.api.Assertions.*;
import java.io.File;
import org.junit.jupiter.api.Test;

class CameraDefinitionLoaderTest {
    @Test void loadsVersionedEditorDefinition() {
        CameraDefinition definition = new CameraDefinitionLoader()
                .load(new File("src/main/resources/camera-shots.yml"));
        assertEquals(2, definition.schemaVersion());
        assertTrue(definition.shots().containsKey("shoulder-follow"));
        assertEquals(CameraDefinition.Sampling.LIVE,
                definition.shots().get("shoulder-follow").position().sampling());
        assertEquals(CameraDefinition.Sampling.SHOT_START,
                definition.shots().get("aftermath-fixed").position().sampling());
        assertEquals(.06, definition.shots().get("ranged-line").follow().maxAcceleration(), 1e-9);
        assertEquals(4, definition.sequences().size());
    }
}
