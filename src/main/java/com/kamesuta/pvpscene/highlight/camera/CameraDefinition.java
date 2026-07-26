package com.kamesuta.pvpscene.highlight.camera;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable, editor-friendly description of procedural camera rigs. */
public record CameraDefinition(
        int schemaVersion,
        Constraints constraints,
        Map<String, Shot> shots,
        Map<Scene, Sequence> sequences) {

    public enum Scene { MELEE, RANGED, COMBO, FINISHER }
    public enum Beat { ESTABLISH, APPROACH, EXCHANGE, IMPACT, AFTERMATH }
    public enum Anchor { WORLD, SUBJECT, FIGHT_MIDPOINT, EVENT_POSITION }
    public enum Sampling { LIVE, SHOT_START, BEAT }
    public enum Role { ATTACKER, DEFENDER, PRIMARY, SECONDARY }
    public enum AxisSampling { LIVE, SHOT_START }

    public CameraDefinition {
        if (schemaVersion != 2) throw new IllegalArgumentException("camera schema-version must be 2");
        constraints = Objects.requireNonNull(constraints, "constraints");
        shots = Map.copyOf(shots);
        sequences = Map.copyOf(sequences);
        if (shots.isEmpty()) throw new IllegalArgumentException("at least one camera shot is required");
        for (Map.Entry<String, Shot> entry : shots.entrySet()) {
            if (!entry.getKey().equals(entry.getValue().id())) {
                throw new IllegalArgumentException("shot map key must match id: " + entry.getKey());
            }
            String fallback = entry.getValue().fallback();
            if (fallback != null && !fallback.isBlank() && !shots.containsKey(fallback)) {
                throw new IllegalArgumentException("unknown fallback shot: " + fallback);
            }
        }
        for (Scene scene : Scene.values()) {
            Sequence sequence = sequences.get(scene);
            if (sequence == null) throw new IllegalArgumentException("missing sequence: " + scene);
            for (Slot slot : sequence.slots()) {
                for (Candidate candidate : slot.candidates()) {
                    if (!shots.containsKey(candidate.shot())) {
                        throw new IllegalArgumentException("unknown sequence shot: " + candidate.shot());
                    }
                }
            }
        }
        validateFallbacks(shots);
    }

    private static void validateFallbacks(Map<String, Shot> shots) {
        for (Shot shot : shots.values()) {
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            String cursor = shot.id();
            while (cursor != null && !cursor.isBlank()) {
                if (!seen.add(cursor)) throw new IllegalArgumentException("cyclic fallback at shot: " + shot.id());
                Shot next = shots.get(cursor);
                cursor = next == null ? null : next.fallback();
            }
        }
    }

    public record Constraints(
            double minimumSubjectDistance,
            double maximumSubjectDistance,
            double collisionClearance,
            double maximumMovePerTick,
            double maximumYawPerTick,
            boolean lockSide) {
        public Constraints {
            finitePositive(minimumSubjectDistance, "minimum-subject-distance");
            finitePositive(maximumSubjectDistance, "maximum-subject-distance");
            finitePositive(collisionClearance, "collision-clearance");
            finitePositive(maximumMovePerTick, "maximum-move-per-tick");
            finitePositive(maximumYawPerTick, "maximum-yaw-per-tick");
            if (maximumSubjectDistance < minimumSubjectDistance) {
                throw new IllegalArgumentException("maximum-subject-distance must be >= minimum-subject-distance");
            }
        }
    }

    public record Follow(int lagTicks, double smoothing, double deadZone,
                         double maxSpeed, double maxAcceleration) {
        public Follow {
            if (lagTicks < 0) throw new IllegalArgumentException("lag-ticks must be >= 0");
            if (!Double.isFinite(smoothing) || smoothing <= 0 || smoothing > 1) {
                throw new IllegalArgumentException("smoothing must be in (0, 1]");
            }
            if (!Double.isFinite(deadZone) || deadZone < 0) throw new IllegalArgumentException("dead-zone must be >= 0");
            finitePositive(maxSpeed, "max-speed");
            finitePositive(maxAcceleration, "max-acceleration");
        }
    }

    public record AnchorSpec(Anchor anchor, Sampling sampling, Role role, Vec3 offset) {
        public AnchorSpec {
            Objects.requireNonNull(anchor, "anchor");
            Objects.requireNonNull(sampling, "sampling");
            role = role == null ? Role.PRIMARY : role;
            offset = offset == null ? Vec3.ZERO : offset;
        }
    }

    /** forward/right/up components in the fight-relative basis. */
    public record Vec3(double forward, double right, double up) {
        public static final Vec3 ZERO = new Vec3(0, 0, 0);
        public Vec3 {
            if (!Double.isFinite(forward) || !Double.isFinite(right) || !Double.isFinite(up)) {
                throw new IllegalArgumentException("relative coordinates must be finite");
            }
        }
        public static Vec3 lerp(Vec3 a, Vec3 b, double t) {
            return new Vec3(a.forward + (b.forward-a.forward)*t,
                    a.right + (b.right-a.right)*t, a.up + (b.up-a.up)*t);
        }
    }

    public record Keyframe(double time, Vec3 positionOffset, Vec3 lookOffset) {
        public Keyframe {
            if (!Double.isFinite(time) || time < 0 || time > 1) {
                throw new IllegalArgumentException("keyframe time must be in [0, 1]");
            }
            positionOffset = Objects.requireNonNull(positionOffset, "position-offset");
            lookOffset = lookOffset == null ? Vec3.ZERO : lookOffset;
        }
    }

    public record Shot(
            String id,
            List<Beat> beats,
            int preferredTicks,
            AnchorSpec position,
            AnchorSpec lookAt,
            AxisSampling axisSampling,
            Follow follow,
            List<Keyframe> keyframes,
            String fallback) {
        public Shot {
            if (id == null || !id.matches("[a-z][a-z0-9_-]{0,63}")) {
                throw new IllegalArgumentException("invalid shot id: " + id);
            }
            beats = List.copyOf(beats);
            if (beats.isEmpty()) throw new IllegalArgumentException("shot beats must not be empty: " + id);
            if (preferredTicks < 1) throw new IllegalArgumentException("preferred-ticks must be positive: " + id);
            Objects.requireNonNull(position, "position");
            Objects.requireNonNull(lookAt, "look-at");
            axisSampling = axisSampling == null ? AxisSampling.SHOT_START : axisSampling;
            follow = follow == null ? new Follow(0, 1, 0, 100, 100) : follow;
            keyframes = keyframes.stream().sorted(java.util.Comparator.comparingDouble(Keyframe::time)).toList();
            if (keyframes.size() < 2 || keyframes.get(0).time() != 0 || keyframes.get(keyframes.size()-1).time() != 1) {
                throw new IllegalArgumentException("shot needs keyframes at time 0 and 1: " + id);
            }
        }
    }

    public record Candidate(String shot, int weight) {
        public Candidate {
            if (shot == null || shot.isBlank()) throw new IllegalArgumentException("candidate shot is required");
            if (weight < 1) throw new IllegalArgumentException("candidate weight must be positive");
        }
    }

    public record Slot(Beat beat, List<Candidate> candidates) {
        public Slot {
            Objects.requireNonNull(beat, "beat");
            candidates = List.copyOf(candidates);
            if (candidates.isEmpty()) throw new IllegalArgumentException("slot candidates must not be empty");
        }
    }

    public record Sequence(List<Slot> slots) {
        public Sequence {
            slots = List.copyOf(slots);
            if (slots.size() < 3 || slots.size() > 5) {
                throw new IllegalArgumentException("sequences must contain 3..5 slots");
            }
        }
    }

    private static void finitePositive(double value, String name) {
        if (!Double.isFinite(value) || value <= 0) throw new IllegalArgumentException(name + " must be positive");
    }
}
