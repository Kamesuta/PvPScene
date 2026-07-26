package com.kamesuta.pvpscene.highlight.replay;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.kamesuta.pvpscene.highlight.camera.CameraPoint;
import me.jumper251.replay.replaysystem.data.types.MovingData;
import org.junit.jupiter.api.Test;

class HighlightReplayComposerOrientationTest {
    @Test
    void cameraMoveMapsBukkitYawAndPitchToAdvancedReplayOrder() {
        CameraPoint point = new CameraPoint(12.5, 72, -4, 135, -22, "world");

        MovingData move = HighlightReplayComposer.cameraMove(point);

        assertEquals(135, move.getYaw());
        assertEquals(-22, move.getPitch());
    }
}
