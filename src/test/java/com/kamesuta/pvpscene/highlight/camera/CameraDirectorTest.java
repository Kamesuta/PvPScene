package com.kamesuta.pvpscene.highlight.camera;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.kamesuta.pvpscene.highlight.analysis.HighlightSelection;
import com.kamesuta.pvpscene.highlight.analysis.PlayerTrack;

class CameraDirectorTest {
    @Test void deterministicFiniteAndVaried() {
        Map<String,List<CameraPoint>> tracks = Map.of("a", samples(0), "b", samples(4));
        CameraDirector director = new CameraDirector();
        CameraPlan first = director.compose("sample", 20, 200, tracks);
        CameraPlan second = director.compose("sample", 20, 200, tracks);
        assertTrue(first.shots().size() >= 3 && first.shots().size() <= 5);
        assertEquals(first.shots(), second.shots());
        for (int tick=0;tick<200;tick++) { CameraPoint p=first.pointAt(tick); assertTrue(Double.isFinite(p.x()) && Double.isFinite(p.y()) && Double.isFinite(p.z())); }
        for (int i=1;i<first.shots().size();i++) assertNotEquals(first.shots().get(i-1).type(),first.shots().get(i).type());
    }
    private static List<CameraPoint> samples(double offset) { List<CameraPoint> r=new ArrayList<>(); for(int i=0;i<200;i++)r.add(new CameraPoint(i*.03+offset,64,i*.02,0,0,"world")); return r; }

    @Test void interpolatesYawAcrossTheShortArcAndClampsOutOfRangeTicks() {
        CameraPlan plan = new CameraPlan(2, List.of(new CameraShot(CameraShotType.WIDE, 0, 2,
            new CameraPoint(0, 64, 0, 350, 0, "world"), new CameraPoint(2, 64, 0, 10, 0, "world"))));
        assertTrue(Math.abs(plan.pointAt(1).yaw()) < 15, "350 to 10 must not spin through 180 degrees");
        assertEquals(plan.pointAt(0), plan.pointAt(-10));
        assertEquals(plan.pointAt(1), plan.pointAt(20));
    }

    @Test void rebasedSparseTracksRemainTickAligned() {
        PlayerTrack sparse = new PlayerTrack("a", List.of(
            new PlayerTrack.PositionSample(105, 5, 64, 0, 0, 0),
            new PlayerTrack.PositionSample(150, 50, 64, 0, 0, 0)));
        HighlightSelection selection = new HighlightSelection(HighlightSelection.Status.SELECTED, 100, 200, 150, 1, Optional.empty());
        CameraPlan plan = new CameraDirector().compose("sparse", selection, List.of(sparse));
        // The first sample is held only until its own tick, rather than being shifted by the
        // number of missing starting samples (the old compressed representation did that).
        assertTrue(plan.pointAt(0).x() < 30);
        assertTrue(plan.pointAt(80).x() > 30);
    }

    @Test void configuredShotBoundsAreApplied() {
        Map<String,List<CameraPoint>> tracks = Map.of("a", samples(0), "b", samples(4));
        CameraDirector director = new CameraDirector();
        assertEquals(4, director.compose("sample", 0, 200, tracks, 4, 4).shots().size());
        assertEquals(3, director.compose("sample", 0, 200, tracks, 3, 3).shots().size());
        assertThrows(IllegalArgumentException.class,
                () -> director.compose("sample", 0, 2, tracks, 3, 5));
    }
}
