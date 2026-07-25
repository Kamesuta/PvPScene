package com.kamesuta.pvpscene.highlight.analysis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import me.jumper251.replay.replaysystem.data.ActionData;
import me.jumper251.replay.replaysystem.data.ActionType;
import me.jumper251.replay.replaysystem.data.ReplayData;
import me.jumper251.replay.replaysystem.data.types.AnimationData;
import me.jumper251.replay.replaysystem.data.types.ExplosionData;
import me.jumper251.replay.replaysystem.data.types.MovingData;
import me.jumper251.replay.replaysystem.data.types.PacketData;
import me.jumper251.replay.replaysystem.data.types.ProjectileData;
import me.jumper251.replay.replaysystem.data.types.VelocityData;

/**
 * Converts AdvancedReplay actions into an immutable analysis without Bukkit/world access.
 * Scoring deliberately has no random component: ties select the earliest segment.
 */
public final class ReplayAnalyzer {
    public static final int TICKS_PER_SECOND = 20;
    public static final int MINIMUM_DURATION_TICKS = 3 * TICKS_PER_SECOND;
    public static final int WINDOW_TICKS = 10 * TICKS_PER_SECOND;

    public ReplayAnalysis analyze(ReplayData replay) {
        if (replay == null) throw new IllegalArgumentException("replay must not be null");
        return analyze(replay.getDuration(), replay.getActions());
    }

    public ReplayAnalysis analyze(ReplayData replay, int windowTicks, int minimumDurationTicks) {
        if (replay == null) throw new IllegalArgumentException("replay must not be null");
        return analyze(replay.getDuration(), replay.getActions(), windowTicks, minimumDurationTicks);
    }

    /**
     * Analyses an action map without constructing a {@link ReplayData}.  Keeping this entry
     * point free of the AdvancedReplay singleton is important both for deterministic tests and
     * for offline conversion tools.
     */
    public ReplayAnalysis analyze(int durationTicks, Map<Integer, ? extends List<ActionData>> actionsByTick) {
        return analyze(durationTicks, actionsByTick, WINDOW_TICKS, MINIMUM_DURATION_TICKS);
    }

    public ReplayAnalysis analyze(int durationTicks, Map<Integer, ? extends List<ActionData>> actionsByTick,
                                  int windowTicks, int minimumDurationTicks) {
        if (durationTicks < 0 || actionsByTick == null) throw new IllegalArgumentException("invalid replay data");
        validateDurations(windowTicks, minimumDurationTicks);
        Map<String, List<PlayerTrack.PositionSample>> tracks = new HashMap<>();
        List<CombatEvent> events = new ArrayList<>();
        for (List<ActionData> actions : actionsByTick.values()) {
            if (actions == null) continue;
            for (ActionData action : actions) {
                int tick = action.getTickIndex();
                if (tick < 0) continue;
                String name = action.getName();
                Optional<String> subject = name == null || name.isBlank() ? Optional.empty() : Optional.of(name);
                PacketData packet = action.getPacketData();
                if (packet instanceof MovingData moving && subject.isPresent()) {
                    tracks.computeIfAbsent(subject.get(), unused -> new ArrayList<>()).add(
                        new PlayerTrack.PositionSample(tick, moving.getX(), moving.getY(), moving.getZ(), moving.getYaw(), moving.getPitch()));
                }
                CombatEvent event = eventFor(action, packet, subject);
                if (event != null) events.add(event);
            }
        }
        List<PlayerTrack> playerTracks = tracks.entrySet().stream()
            .map(entry -> new PlayerTrack(entry.getKey(), entry.getValue().stream()
                .sorted(Comparator.comparingInt(PlayerTrack.PositionSample::tick)).toList()))
            .sorted(Comparator.comparing(PlayerTrack::player)).toList();
        events.sort(Comparator.comparingInt(CombatEvent::tick).thenComparing(event -> event.type().ordinal())
            .thenComparing(event -> event.subject().orElse("")));
        return new ReplayAnalysis(durationTicks, playerTracks, events,
                select(durationTicks, events, windowTicks, minimumDurationTicks));
    }

    private CombatEvent eventFor(ActionData action, PacketData packet, Optional<String> subject) {
        int tick = action.getTickIndex();
        if (action.getType() == ActionType.DEATH) return new CombatEvent(tick, CombatEvent.Type.DEATH, subject, 1);
        if (packet instanceof AnimationData animation) {
            return switch (animation.getId()) {
                case 0 -> new CombatEvent(tick, CombatEvent.Type.ATTACK, subject, 1);
                case 1 -> new CombatEvent(tick, CombatEvent.Type.HURT, subject, 1);
                case 4 -> new CombatEvent(tick, CombatEvent.Type.CRITICAL, subject, 1);
                default -> null;
            };
        }
        if (packet instanceof ProjectileData) return new CombatEvent(tick, CombatEvent.Type.PROJECTILE, subject, 1);
        if (packet instanceof VelocityData velocity) {
            double horizontal = Math.hypot(velocity.getX(), velocity.getZ());
            return new CombatEvent(tick, CombatEvent.Type.VELOCITY, subject, horizontal);
        }
        if (packet instanceof ExplosionData) return new CombatEvent(tick, CombatEvent.Type.EXPLOSION, subject, 1);
        return null;
    }

    /** Visible for synthetic unit tests and for future telemetry-only inputs. */
    public HighlightSelection select(int durationTicks, List<CombatEvent> unsortedEvents) {
        return select(durationTicks, unsortedEvents, WINDOW_TICKS, MINIMUM_DURATION_TICKS);
    }

    public HighlightSelection select(int durationTicks, List<CombatEvent> unsortedEvents,
                                     int windowTicks, int minimumDurationTicks) {
        validateDurations(windowTicks, minimumDurationTicks);
        if (durationTicks < minimumDurationTicks) return HighlightSelection.tooShort();
        List<CombatEvent> events = unsortedEvents.stream().filter(event -> event.tick() >= 0 && event.tick() < durationTicks)
            .sorted(Comparator.comparingInt(CombatEvent::tick).thenComparing(event -> event.type().ordinal())).toList();
        if (events.stream().noneMatch(this::isCombat)) return HighlightSelection.noCombat();
        int window = Math.min(windowTicks, durationTicks);
        int maxStart = durationTicks - window;
        Candidate best = null;
        for (int start = 0; start <= maxStart; start++) {
            final int candidateStart = start;
            int end = start + window;
            List<CombatEvent> within = events.stream().filter(event -> event.tick() >= candidateStart && event.tick() < end).toList();
            double score = score(start, end, within);
            CombatEvent focus = within.stream().filter(this::isCombat).max(focusOrder()).orElse(null);
            Candidate candidate = new Candidate(start, score, focus);
            if (best == null || candidate.betterThan(best)) best = candidate;
        }
        if (best == null || best.focus == null || best.score <= 0) return HighlightSelection.noCombat();

        // Reframe the chosen scene so its strongest beat lands at 70%, retaining clamp safety.
        int focusOffsetTicks = Math.round(window * 0.70f);
        int framedStart = Math.max(0, Math.min(maxStart, best.focus.tick() - focusOffsetTicks));
        int framedEnd = framedStart + window;
        List<CombatEvent> framed = events.stream().filter(event -> event.tick() >= framedStart && event.tick() < framedEnd).toList();
        CombatEvent framedFocus = framed.stream().filter(this::isCombat).max(focusOrder()).orElse(best.focus);
        return new HighlightSelection(HighlightSelection.Status.SELECTED, framedStart, framedEnd, framedFocus.tick(),
            score(framedStart, framedEnd, framed), Optional.of(framedFocus));
    }

    private static void validateDurations(int windowTicks, int minimumDurationTicks) {
        if (windowTicks <= 0 || minimumDurationTicks <= 0 || minimumDurationTicks > windowTicks) {
            throw new IllegalArgumentException("minimumDurationTicks must be positive and <= windowTicks");
        }
    }

    private boolean isCombat(CombatEvent event) { return event.type() != CombatEvent.Type.ATTACK; }

    private double score(int start, int end, List<CombatEvent> events) {
        double value = events.stream().mapToDouble(this::baseScore).sum();
        List<CombatEvent> hurts = events.stream().filter(event -> event.type() == CombatEvent.Type.HURT).toList();
        for (int index = 1; index < hurts.size(); index++)
            if (hurts.get(index).tick() - hurts.get(index - 1).tick() <= 24) value += 8;
        // A switch in the named hurt subject within two seconds is a useful proxy for a reversal.
        for (int index = 1; index < hurts.size(); index++) {
            CombatEvent before = hurts.get(index - 1), current = hurts.get(index);
            if (current.tick() - before.tick() <= 40 && !before.subject().equals(current.subject())) value += 10;
        }
        // Empty stretches distinguish exchanges with several beats.  Do not use them to move a
        // single decisive event toward the middle of a clip: in that case all equally impactful
        // windows deliberately tie and the outer selector chooses the earliest one.
        long combatCount = events.stream().filter(this::isCombat).count();
        if (combatCount < 2) return value;
        int lastCombat = start;
        for (CombatEvent event : events) {
            if (!isCombat(event)) continue;
            int idle = Math.max(0, event.tick() - lastCombat - 40);
            // Do not let the intentionally broad ten-second framing make a lone but decisive
            // projectile/death score below zero.  This is a pacing tiebreaker, not a veto.
            value -= idle * 0.03;
            lastCombat = event.tick();
        }
        value -= Math.max(0, end - lastCombat - 40) * 0.03;
        // A beat cut almost exactly at either edge has no usable anticipation/follow-through.
        // Penalise it symmetrically for multi-beat exchanges only; one-beat windows returned
        // above retain deterministic earliest-window tie-breaking.
        CombatEvent first = events.stream().filter(this::isCombat).findFirst().orElse(null);
        CombatEvent last = events.stream().filter(this::isCombat).reduce((before, after) -> after).orElse(null);
        if (first != null) value -= Math.max(0, 40 - (first.tick() - start)) * 0.04;
        if (last != null) value -= Math.max(0, 40 - (end - 1 - last.tick())) * 0.04;
        return value;
    }

    private double baseScore(CombatEvent event) {
        return switch (event.type()) {
            case HURT -> 15;
            case CRITICAL -> 12;
            case PROJECTILE, EXPLOSION -> 15;
            case DEATH -> 100;
            case VELOCITY -> Math.min(12, Math.max(0, event.magnitude()) * 10);
            case ATTACK -> 0;
        };
    }

    private Comparator<CombatEvent> focusOrder() {
        // With equal impact, choosing the earlier event preserves earliest-window tie breaking.
        return Comparator.comparingDouble(this::baseScore)
            .thenComparing(Comparator.comparingInt(CombatEvent::tick).reversed());
    }

    private record Candidate(int start, double score, CombatEvent focus) {
        boolean betterThan(Candidate other) {
            return score > other.score || (Double.compare(score, other.score) == 0 && start < other.start);
        }
    }
}
