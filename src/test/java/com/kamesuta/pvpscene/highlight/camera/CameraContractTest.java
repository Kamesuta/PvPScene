package com.kamesuta.pvpscene.highlight.camera;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.kamesuta.pvpscene.highlight.analysis.CombatEvent;
import com.kamesuta.pvpscene.highlight.analysis.HighlightSelection;
import com.kamesuta.pvpscene.highlight.analysis.PlayerTrack;
import com.kamesuta.pvpscene.highlight.analysis.ReplayAnalysis;

/**
 * Golden contract shared with tools/camera-editor/src/camera-contract.test.ts.
 * Update intentionally with: mvn -Dcamera.contract.update=true -Dtest=CameraContractTest test
 */
class CameraContractTest {
    private static final Path INPUT = Path.of("src/test/resources/camera-contract/input.json");
    private static final Path EXPECTED = Path.of("src/test/resources/camera-contract/expected.json");
    private static final double TOLERANCE = 1e-5;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    @Test
    void javaEvaluatorMatchesSharedGoldenContract() throws Exception {
        ContractInput input = GSON.fromJson(Files.readString(INPUT), ContractInput.class);
        CameraDefinition definition = new CameraDefinitionLoader()
                .load(new File("src/main/resources/camera-shots.yml"));
        CameraPlan plan = new CameraDirector(definition).compose(input.replayId(), analysis(input));
        ContractOutput actual = output(plan);

        if (Boolean.getBoolean("camera.contract.update")) {
            Files.createDirectories(EXPECTED.getParent());
            Files.writeString(EXPECTED, GSON.toJson(actual) + System.lineSeparator());
            return;
        }

        ContractOutput expected = GSON.fromJson(Files.readString(EXPECTED), ContractOutput.class);
        assertEquals(expected.schemaVersion(), actual.schemaVersion());
        assertEquals(expected.shots().size(), actual.shots().size());
        for (int shotIndex = 0; shotIndex < expected.shots().size(); shotIndex++) {
            ContractShot wanted = expected.shots().get(shotIndex);
            ContractShot found = actual.shots().get(shotIndex);
            assertEquals(wanted.id(), found.id());
            assertEquals(wanted.beat(), found.beat());
            assertEquals(wanted.startTick(), found.startTick());
            assertEquals(wanted.endTick(), found.endTick());
            assertEquals(wanted.samples().size(), found.samples().size());
            for (int tick = 0; tick < wanted.samples().size(); tick++) {
                double[] expectedPoint = wanted.samples().get(tick);
                double[] actualPoint = found.samples().get(tick);
                for (int value = 0; value < expectedPoint.length; value++) {
                    assertEquals(expectedPoint[value], actualPoint[value], TOLERANCE,
                            wanted.id() + " tick " + tick + " component " + value);
                }
            }
        }
    }

    private static ReplayAnalysis analysis(ContractInput input) {
        List<PlayerTrack> tracks = input.tracks().stream().map(spec -> {
            List<PlayerTrack.PositionSample> samples = new ArrayList<>(input.durationTicks());
            for (int tick = 0; tick < input.durationTicks(); tick++) {
                double[] origin = spec.origin(), velocity = spec.velocity();
                double y = origin[1] + spec.verticalPattern()[tick % spec.verticalPattern().length];
                samples.add(new PlayerTrack.PositionSample(tick,
                        origin[0] + velocity[0] * tick, y, origin[2] + velocity[2] * tick, 0, 0));
            }
            return new PlayerTrack(spec.id(), samples);
        }).toList();
        List<CombatEvent> events = input.events().stream().map(event -> new CombatEvent(event.tick(),
                CombatEvent.Type.valueOf(event.type()), Optional.ofNullable(event.subject()), event.magnitude())).toList();
        EventSpec focusSpec = input.events().stream().filter(event -> event.tick() == input.selection().focusTick())
                .findFirst().orElseThrow();
        CombatEvent focus = new CombatEvent(focusSpec.tick(), CombatEvent.Type.valueOf(focusSpec.type()),
                Optional.ofNullable(focusSpec.subject()), focusSpec.magnitude());
        HighlightSelection selection = new HighlightSelection(HighlightSelection.Status.SELECTED,
                input.selection().startTick(), input.selection().endTick(), input.selection().focusTick(),
                1, Optional.of(focus));
        return new ReplayAnalysis(input.durationTicks(), tracks, events, selection);
    }

    private static ContractOutput output(CameraPlan plan) {
        return new ContractOutput(1, plan.shots().stream().map(shot ->
                new ContractShot(shot.id(), shot.beat().name(), shot.startTick(), shot.endTick(),
                        shot.points().stream().map(point -> new double[] {
                                point.x(), point.y(), point.z(), point.yaw(), point.pitch()
                        }).toList())).toList());
    }

    private record ContractInput(int schemaVersion, String replayId, int durationTicks, Selection selection,
                                 Roles roles, List<TrackSpec> tracks, List<EventSpec> events) {}
    private record Selection(int startTick, int endTick, int focusTick) {}
    private record Roles(String attacker, String defender) {}
    private record TrackSpec(String id, double[] origin, double[] velocity, double[] verticalPattern) {}
    private record EventSpec(int tick, String type, String subject, double magnitude) {}
    private record ContractOutput(int schemaVersion, List<ContractShot> shots) {}
    private record ContractShot(String id, String beat, int startTick, int endTick, List<double[]> samples) {}
}
