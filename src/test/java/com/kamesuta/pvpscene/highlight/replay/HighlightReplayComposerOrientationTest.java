package com.kamesuta.pvpscene.highlight.replay;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.kamesuta.pvpscene.highlight.camera.CameraPoint;
import me.jumper251.replay.replaysystem.data.types.LocationData;
import me.jumper251.replay.replaysystem.data.types.MovingData;
import org.junit.jupiter.api.Test;

class HighlightReplayComposerOrientationTest {
    @Test
    void cameraMoveMapsBukkitYawAndPitchToAdvancedReplayOrder() {
        CameraPoint point = new CameraPoint(12.5, 72, -4, 135, -22, "world");

        MovingData move = HighlightReplayComposer.cameraMove(point);

        assertEquals(12.5, move.getX());
        assertEquals(72 - HighlightReplayComposer.CAMERA_NPC_EYE_HEIGHT, move.getY(), 1e-9);
        assertEquals(-4, move.getZ());
        assertEquals(135, move.getYaw());
        assertEquals(-22, move.getPitch());
    }

    @Test
    void cameraSpawnUsesNpcFeetSoTheSpectatorEyeMatchesTheWebLensPosition() {
        CameraPoint point = new CameraPoint(12.5, 72, -4, 135, -22, "world");

        LocationData location = HighlightReplayComposer.cameraLocation(point, "world");

        assertEquals(12.5, location.getX());
        assertEquals(72 - HighlightReplayComposer.CAMERA_NPC_EYE_HEIGHT, location.getY(), 1e-9);
        assertEquals(-4, location.getZ());
        assertEquals(135, location.getYaw());
        assertEquals(-22, location.getPitch());
    }
}
