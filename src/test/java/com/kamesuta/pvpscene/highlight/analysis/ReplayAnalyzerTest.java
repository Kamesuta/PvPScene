package com.kamesuta.pvpscene.highlight.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import me.jumper251.replay.replaysystem.data.ActionData;
import me.jumper251.replay.replaysystem.data.ActionType;
import me.jumper251.replay.replaysystem.data.ReplayData;
import me.jumper251.replay.replaysystem.data.types.AnimationData;
import me.jumper251.replay.replaysystem.data.types.MovingData;

class ReplayAnalyzerTest {
    private final ReplayAnalyzer analyzer = new ReplayAnalyzer();

    @Test
    void rejectsReplaysShorterThanThreeSeconds() {
        HighlightSelection selection = analyzer.select(59, List.of(hurt(30, "red")));
        assertEquals(HighlightSelection.Status.TOO_SHORT, selection.status());
        assertFalse(selection.selected());
    }

    @Test
    void reportsNoCombatForMotionOrAttackOnly() {
        HighlightSelection selection = analyzer.select(240, List.of(attack(50, "red"), attack(60, "blue")));
        assertEquals(HighlightSelection.Status.NO_COMBAT, selection.status());
    }

    @Test
    void centersStrongestBeatAtSeventyPercentWhenThereIsRoom() {
        HighlightSelection selection = analyzer.select(600, List.of(hurt(210, "red"), death(350, "blue")));
        assertTrue(selection.selected());
        assertEquals(210, selection.startTick(), "death tick 350 should be placed at tick 140");
        assertEquals(410, selection.endTick());
        assertEquals(350, selection.focusTick());
        assertEquals(CombatEvent.Type.DEATH, selection.focusEvent().orElseThrow().type());
    }

    @Test
    void clampsAtReplayEdges() {
        HighlightSelection early = analyzer.select(400, List.of(death(20, "red")));
        assertEquals(0, early.startTick());
        HighlightSelection late = analyzer.select(400, List.of(death(390, "red")));
        assertEquals(200, late.startTick());
        assertEquals(400, late.endTick());
    }

    @Test
    void rewardsCombosAndReversalsAndBreaksTiesTowardEarlierSegment() {
        List<CombatEvent> events = List.of(
            hurt(50, "red"), hurt(60, "red"), hurt(70, "blue"),
            hurt(300, "red"), hurt(310, "blue"));
        HighlightSelection selection = analyzer.select(520, events);
        assertTrue(selection.selected());
        assertTrue(selection.startTick() < 100, "the denser combo wins despite an equally valid later exchange");
        HighlightSelection tie = analyzer.select(450, List.of(hurt(30, "red"), hurt(250, "blue")));
        assertEquals(0, tie.startTick(), "identical scores must be deterministic and choose the earlier window");
    }

    @Test
    void recognizesProjectileAsCombatAtLongRange() {
        HighlightSelection selection = analyzer.select(360, List.of(event(180, CombatEvent.Type.PROJECTILE, "archer", 1)));
        assertTrue(selection.selected());
        assertEquals(40, selection.startTick());
        assertEquals(CombatEvent.Type.PROJECTILE, selection.focusEvent().orElseThrow().type());
    }

    @Test
    void extractsOrderedPlayerTracksAndAnimationEvents() {
        Map<Integer, List<ActionData>> actions = Map.of(7, List.of(
            action(70, "red", new MovingData(7, 64, 2, 15, 0)),
            action(40, "red", new MovingData(1, 64, 2, 5, 1)),
            action(100, "blue", new AnimationData(1)),
            action(110, "blue", new AnimationData(4)),
            action(120, "red", new AnimationData(0))));
        ReplayAnalysis analysis = analyzer.analyze(300, actions);
        assertEquals(1, analysis.playerTracks().size());
        assertEquals(List.of(40, 70), analysis.playerTracks().get(0).samples().stream().map(PlayerTrack.PositionSample::tick).toList());
        assertEquals(List.of(CombatEvent.Type.HURT, CombatEvent.Type.CRITICAL, CombatEvent.Type.ATTACK),
            analysis.events().stream().map(CombatEvent::type).toList());
        assertTrue(analysis.selection().selected());
    }

    @Test
    void configurableWindowAndMinimumDurationAreApplied() {
        HighlightSelection selected = analyzer.select(300, List.of(death(150, "blue")), 100, 80);
        assertTrue(selected.selected());
        assertEquals(100, selected.endTick() - selected.startTick());
        assertEquals(80, selected.startTick(), "focus must land at 70% of the configured window");

        HighlightSelection tooShort = analyzer.select(79, List.of(death(40, "blue")), 100, 80);
        assertEquals(HighlightSelection.Status.TOO_SHORT, tooShort.status());
    }

    private static CombatEvent hurt(int tick, String player) { return event(tick, CombatEvent.Type.HURT, player, 1); }
    private static CombatEvent attack(int tick, String player) { return event(tick, CombatEvent.Type.ATTACK, player, 1); }
    private static CombatEvent death(int tick, String player) { return event(tick, CombatEvent.Type.DEATH, player, 1); }
    private static CombatEvent event(int tick, CombatEvent.Type type, String player, double magnitude) {
        return new CombatEvent(tick, type, Optional.of(player), magnitude);
    }
    private static ActionData action(int tick, String player, me.jumper251.replay.replaysystem.data.types.PacketData packet) {
        return new ActionData(tick, ActionType.PACKET, player, packet);
    }
}
