package com.kamesuta.pvpscene.highlight.camera;

import static org.junit.jupiter.api.Assertions.*;
import java.io.File;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.kamesuta.pvpscene.highlight.analysis.CombatEvent;
import com.kamesuta.pvpscene.highlight.analysis.HighlightSelection;
import com.kamesuta.pvpscene.highlight.analysis.PlayerTrack;
import com.kamesuta.pvpscene.highlight.analysis.ReplayAnalysis;

class CameraDirectorTest {
    @Test void deterministicFiniteAndVaried() {
        ReplayAnalysis analysis = analysis(samples("a", 0), samples("b", 7));
        CameraDirector director = director();
        CameraPlan first = director.compose("sample", analysis);
        CameraPlan second = director.compose("sample", analysis);
        assertTrue(first.shots().size() >= 3 && first.shots().size() <= 5);
        assertEquals(first.shots(), second.shots());
        for (int tick=0; tick<200; tick++) {
            CameraPoint p = first.pointAt(tick);
            assertTrue(Double.isFinite(p.x()) && Double.isFinite(p.y()) && Double.isFinite(p.z()));
        }
        assertTrue(first.shots().stream().map(CameraShot::id).distinct().count() >= 3);
    }

    @Test void interpolatesYawAcrossTheShortArc() {
        CameraPoint point = CameraPoint.lerp(new CameraPoint(0, 64, 0, 350, 0, "world"),
                new CameraPoint(2, 64, 0, 10, 0, "world"), .5);
        assertTrue(Math.abs(point.yaw()) < 15, "350 to 10 must not spin through 180 degrees");
    }

    @Test void rebasedSparseTracksRemainTickAligned() {
        PlayerTrack sparse = new PlayerTrack("a", List.of(
            new PlayerTrack.PositionSample(105, 5, 64, 0, 0, 0),
            new PlayerTrack.PositionSample(150, 50, 64, 0, 0, 0)));
        PlayerTrack other = new PlayerTrack("b", List.of(
            new PlayerTrack.PositionSample(100, 8, 64, 0, 0, 0)));
        HighlightSelection selection = selected();
        ReplayAnalysis analysis = new ReplayAnalysis(300, List.of(sparse, other),
                List.of(new CombatEvent(170, CombatEvent.Type.HURT, Optional.of("b"), 1)), selection);
        CameraPlan plan = director().compose("sparse", analysis);
        assertEquals(200, plan.duration());
        assertNotEquals(plan.pointAt(0), plan.pointAt(100));
    }

    @Test void fixedPositionCanTrackMovingLookTarget() {
        ReplayAnalysis analysis = analysis(samples("a", 0), samples("b", 6));
        CameraPlan plan = director().compose("fixed-look", analysis);
        CameraShot establishing = plan.shots().get(0);
        CameraPoint start = establishing.points().get(0);
        CameraPoint end = establishing.points().get(establishing.points().size()-1);
        assertTrue(Math.abs(start.x() - end.x()) < 3, "SHOT_START position remains near its anchor");
        assertNotEquals(start.yaw(), end.yaw(), "LIVE look-at tracks the moving fight");
    }

    @Test void accelerationIsLimitedInsideEveryShot() {
        CameraDefinition definition = new CameraDefinitionLoader()
                .load(new File("src/main/resources/camera-shots.yml"));
        CameraPlan plan = new CameraDirector(definition)
                .compose("acceleration", analysis(samples("a", 0), samples("b", 7)));
        for (CameraShot shot : plan.shots()) {
            double maximum = definition.shots().get(shot.id()).follow().maxAcceleration();
            List<CameraPoint> points = shot.points();
            for (int tick = 2; tick < points.size(); tick++) {
                CameraPoint a = points.get(tick-2), b = points.get(tick-1), c = points.get(tick);
                double acceleration = Math.sqrt(
                        Math.pow((c.x()-b.x())-(b.x()-a.x()), 2)
                        + Math.pow((c.y()-b.y())-(b.y()-a.y()), 2)
                        + Math.pow((c.z()-b.z())-(b.z()-a.z()), 2));
                assertTrue(acceleration <= maximum + 1e-8,
                        shot.id() + " tick " + tick + " acceleration " + acceleration);
            }
        }
    }

    private static CameraDirector director() {
        return new CameraDirector(new CameraDefinitionLoader()
                .load(new File("src/main/resources/camera-shots.yml")));
    }
    private static ReplayAnalysis analysis(PlayerTrack a, PlayerTrack b) {
        List<CombatEvent> events = List.of(
                new CombatEvent(155, CombatEvent.Type.HURT, Optional.of(b.player()), 1),
                new CombatEvent(170, CombatEvent.Type.CRITICAL, Optional.of(b.player()), 1));
        return new ReplayAnalysis(300, List.of(a, b), events, selected());
    }
    private static HighlightSelection selected() {
        CombatEvent focus = new CombatEvent(170, CombatEvent.Type.CRITICAL, Optional.of("b"), 1);
        return new HighlightSelection(HighlightSelection.Status.SELECTED, 100, 300, 170, 42, Optional.of(focus));
    }
    private static PlayerTrack samples(String name, double offset) {
        List<PlayerTrack.PositionSample> values = new ArrayList<>();
        for (int tick=0; tick<300; tick++) {
            values.add(new PlayerTrack.PositionSample(tick, tick*.03+offset, 64, tick*.02, 0, 0));
        }
        return new PlayerTrack(name, values);
    }
}
