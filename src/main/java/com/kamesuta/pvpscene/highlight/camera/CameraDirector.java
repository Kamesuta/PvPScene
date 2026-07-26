package com.kamesuta.pvpscene.highlight.camera;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import com.kamesuta.pvpscene.highlight.analysis.CombatEvent;
import com.kamesuta.pvpscene.highlight.analysis.HighlightSelection;
import com.kamesuta.pvpscene.highlight.analysis.PlayerTrack;
import com.kamesuta.pvpscene.highlight.analysis.ReplayAnalysis;

/** Deterministic, data-driven camera composer. */
public final class CameraDirector {
    private static final double PREVIEW_VERTICAL_FOV = 55;
    private static final double SUBJECT_BODY_RADIUS = 1.05;
    private static final double FRAMING_PADDING = 1.12;
    private volatile CameraDefinition definition;

    public CameraDirector(CameraDefinition definition) {
        this.definition = Objects.requireNonNull(definition);
    }

    public void setDefinition(CameraDefinition definition) {
        this.definition = Objects.requireNonNull(definition);
    }

    public CameraPlan compose(String replayId, ReplayAnalysis analysis) {
        return compose(replayId, analysis, CameraCollisionResolver.NONE);
    }

    public CameraPlan compose(String replayId, ReplayAnalysis analysis, CameraCollisionResolver collision) {
        if (analysis == null || !analysis.selection().selected()) {
            throw new IllegalArgumentException("selected replay analysis required");
        }
        HighlightSelection selection = analysis.selection();
        int duration = selection.endTick() - selection.startTick();
        Map<String, List<CameraPoint>> tracks = rebase(selection, analysis.playerTracks());
        List<CombatEvent> events = analysis.events().stream()
                .filter(event -> event.tick() >= selection.startTick() && event.tick() < selection.endTick())
                .map(event -> new CombatEvent(event.tick() - selection.startTick(), event.type(), event.subject(), event.magnitude()))
                .toList();
        int focusTick = Math.max(0, Math.min(duration - 1, selection.focusTick() - selection.startTick()));
        return compose(replayId, selection.startTick(), duration, tracks, events, focusTick, collision);
    }

    CameraPlan compose(String replayId, int sourceStart, int duration, Map<String, List<CameraPoint>> tracks,
                       List<CombatEvent> events, int focusTick, CameraCollisionResolver collision) {
        if (duration < 1) throw new IllegalArgumentException("duration");
        CameraDefinition config = definition;
        List<Map.Entry<String, List<CameraPoint>>> usable = tracks.entrySet().stream()
                .filter(entry -> entry.getValue() != null && !entry.getValue().isEmpty())
                .sorted(Map.Entry.comparingByKey()).toList();
        CameraPoint fallback = new CameraPoint(0, 80, 0, 0, 75, "world");
        SubjectContext subjects = subjects(usable, events, focusTick, fallback);
        CameraDefinition.Scene scene = classify(subjects, events);
        CameraDefinition.Sequence sequence = config.sequences().get(scene);
        List<SelectedShot> selected = sequence.slots().stream()
                .map(slot -> new SelectedShot(slot.beat(), select(slot.candidates(), config)))
                .toList();
        int[] boundaries = boundaries(duration, selected, focusTick);
        List<CameraShot> shots = new ArrayList<>();
        int fixedSide = sideFor(subjects, focusTick);
        for (int index = 0; index < selected.size(); index++) {
            int start = boundaries[index], end = boundaries[index + 1];
            SelectedShot selectedShot = selected.get(index);
            CameraDefinition.Shot shot = selectedShot.shot();
            List<CameraPoint> samples = new ArrayList<>(end - start);
            CameraPoint filtered = null;
            CameraPoint filteredLookAt = null;
            Motion cameraVelocity = Motion.ZERO;
            Motion lookVelocity = Motion.ZERO;
            double framingDistance = Double.NaN;
            for (int tick = start; tick < end; tick++) {
                double progress = (tick - start) / (double) Math.max(1, end - start - 1);
                CameraDefinition.Vec3 keyPosition = keyframe(shot, progress, true);
                CameraDefinition.Vec3 keyLook = keyframe(shot, progress, false);
                int positionTick = sampleTick(shot.position().sampling(), tick, start, focusTick, shot.follow().lagTicks());
                int lookTick = sampleTick(shot.lookAt().sampling(), tick, start, focusTick, shot.follow().lagTicks());
                int axisTick = shot.axisSampling() == CameraDefinition.AxisSampling.LIVE ? tick : start;
                Basis basis = basis(subjects, axisTick, fixedSide);
                CameraPoint positionAnchor = anchor(shot.position(), subjects, positionTick, focusTick);
                CameraPoint lookAnchor = anchor(shot.lookAt(), subjects, lookTick, focusTick);
                CameraDefinition.Vec3 positionOffset = add(shot.position().offset(), keyPosition);
                CameraDefinition.Vec3 lookOffset = add(shot.lookAt().offset(), keyLook);
                CameraPoint rawPosition = offset(positionAnchor, basis, positionOffset);
                CameraPoint rawLookAt = offset(lookAnchor, basis, lookOffset);
                FollowResult lookFollow = follow(filteredLookAt, lookVelocity, rawLookAt,
                        shot.follow(), config.constraints());
                CameraPoint lookAt = lookFollow.point();
                CameraPoint distanceTarget = constrainDistance(rawPosition, lookAt, config.constraints());
                FramingResult framing = frameGroupShot(distanceTarget, lookAt, shot, subjects, tick, framingDistance);
                FollowResult positionFollow = follow(filtered, cameraVelocity, framing.camera(),
                        shot.follow(), config.constraints());
                CameraPoint followed = positionFollow.point();
                CameraPoint oriented = constrainOrientation(oriented(followed, lookAt),
                        filtered, config.constraints());
                CameraPoint resolved = collision.resolve(oriented, lookAt, config.constraints());
                samples.add(resolved);
                cameraVelocity = filtered == null ? Motion.ZERO : Motion.between(filtered, resolved);
                lookVelocity = lookFollow.velocity();
                filtered = resolved;
                filteredLookAt = lookAt;
                framingDistance = framing.distance();
            }
            shots.add(new CameraShot(shot.id(), selectedShot.beat(), start, end, samples));
        }
        return new CameraPlan(duration, shots, collision.adjustments());
    }

    private static Map<String, List<CameraPoint>> rebase(HighlightSelection selection, List<PlayerTrack> playerTracks) {
        Map<String, List<CameraPoint>> tracks = new LinkedHashMap<>();
        int duration = selection.endTick() - selection.startTick();
        for (PlayerTrack track : playerTracks) {
            List<CameraPoint> points = new ArrayList<>(duration);
            PlayerTrack.PositionSample first = track.samples().stream()
                    .filter(sample -> sample.tick() >= selection.startTick()).findFirst().orElse(null);
            PlayerTrack.PositionSample held = track.samples().stream()
                    .filter(sample -> sample.tick() < selection.startTick()).reduce((a, b) -> b).orElse(first);
            int cursor = 0;
            for (int tick = selection.startTick(); tick < selection.endTick(); tick++) {
                while (cursor < track.samples().size() && track.samples().get(cursor).tick() <= tick) {
                    held = track.samples().get(cursor++);
                }
                if (held != null) points.add(new CameraPoint(held.x(), held.y(), held.z(), held.yaw(), held.pitch(), "world"));
                else points.add(new CameraPoint(0, 64, 0, 0, 0, "world"));
            }
            tracks.put(track.player(), points);
        }
        return tracks;
    }

    private static CameraDefinition.Shot select(List<CameraDefinition.Candidate> candidates,
                                                 CameraDefinition config) {
        CameraDefinition.Candidate selected = candidates.stream()
                .sorted(Comparator.comparingInt(CameraDefinition.Candidate::weight).reversed()
                        .thenComparing(CameraDefinition.Candidate::shot))
                .findFirst().orElseThrow();
        return config.shots().get(selected.shot());
    }

    private static int[] boundaries(int duration, List<SelectedShot> selected, int focusTick) {
        int[] result = new int[selected.size() + 1];
        int total = selected.stream().mapToInt(value -> value.shot().preferredTicks()).sum();
        int impact = java.util.stream.IntStream.range(0, selected.size())
                .filter(index -> selected.get(index).beat() == CameraDefinition.Beat.IMPACT)
                .findFirst().orElse(-1);
        if (impact < 0) {
            proportional(result, selected, 0, selected.size(), 0, duration);
            return result;
        }
        int impactDuration = Math.max(1, Math.round(duration
                * selected.get(impact).shot().preferredTicks() / (float) total));
        int impactStart = Math.max(impact, Math.min(duration - (selected.size() - impact),
                focusTick - impactDuration / 2));
        int impactEnd = Math.max(impactStart + 1, Math.min(duration - (selected.size() - impact - 1),
                impactStart + impactDuration));
        proportional(result, selected, 0, impact, 0, impactStart);
        result[impact] = impactStart;
        result[impact + 1] = impactEnd;
        proportional(result, selected, impact + 1, selected.size(), impactEnd, duration);
        return result;
    }

    private static void proportional(int[] result, List<SelectedShot> selected,
                                     int from, int to, int startTick, int endTick) {
        result[from] = startTick;
        if (to <= from) return;
        int total = selected.subList(from, to).stream()
                .mapToInt(value -> value.shot().preferredTicks()).sum();
        int cursor = 0;
        for (int index = from + 1; index < to; index++) {
            cursor += selected.get(index - 1).shot().preferredTicks();
            int minimum = result[index - 1] + 1;
            int maximum = endTick - (to - index);
            result[index] = Math.max(minimum,
                    Math.min(maximum, startTick + Math.round((endTick - startTick) * cursor / (float) total)));
        }
        result[to] = endTick;
    }

    private static CameraDefinition.Scene classify(SubjectContext subjects, List<CombatEvent> events) {
        if (events.stream().anyMatch(event -> event.type() == CombatEvent.Type.DEATH)) return CameraDefinition.Scene.FINISHER;
        long projectiles = events.stream().filter(event -> event.type() == CombatEvent.Type.PROJECTILE).count();
        long impacts = events.stream().filter(event -> event.type() == CombatEvent.Type.HURT
                || event.type() == CombatEvent.Type.CRITICAL).count();
        double averageDistance = 0;
        int samples = Math.min(subjects.primary().size(), subjects.secondary().size());
        if (samples > 0) {
            averageDistance = java.util.stream.IntStream.range(0, samples)
                    .mapToDouble(i -> distance(subjects.primary().get(i), subjects.secondary().get(i))).average().orElse(0);
        }
        if (projectiles >= 2 && averageDistance >= 6) return CameraDefinition.Scene.RANGED;
        if (impacts >= 6) return CameraDefinition.Scene.COMBO;
        return CameraDefinition.Scene.MELEE;
    }

    private static SubjectContext subjects(List<Map.Entry<String, List<CameraPoint>>> tracks,
                                           List<CombatEvent> events, int focusTick, CameraPoint fallback) {
        Map.Entry<String, List<CameraPoint>> primary = tracks.isEmpty()
                ? Map.entry("primary", List.of(fallback)) : tracks.get(0);
        Map.Entry<String, List<CameraPoint>> secondary = tracks.size() < 2 ? primary : tracks.get(1);
        Optional<String> defenderName = events.stream().filter(event -> event.tick() == focusTick)
                .map(CombatEvent::subject).flatMap(Optional::stream).findFirst();
        if (defenderName.isPresent()) {
            for (Map.Entry<String, List<CameraPoint>> entry : tracks) {
                if (entry.getKey().equals(defenderName.get())) {
                    secondary = entry;
                    primary = tracks.stream().filter(value -> !value.getKey().equals(entry.getKey())).findFirst().orElse(entry);
                    break;
                }
            }
        }
        return new SubjectContext(primary.getKey(), primary.getValue(), secondary.getKey(), secondary.getValue());
    }

    private static int sampleTick(CameraDefinition.Sampling sampling, int tick, int start, int focus, int lag) {
        int sampled = switch (sampling) {
            case LIVE -> tick;
            case SHOT_START -> start;
            case BEAT -> focus;
        };
        return Math.max(0, sampled - lag);
    }

    private static CameraPoint anchor(CameraDefinition.AnchorSpec spec, SubjectContext subjects,
                                      int tick, int focusTick) {
        CameraPoint primary = at(subjects.primary(), tick), secondary = at(subjects.secondary(), tick);
        return switch (spec.anchor()) {
            case WORLD -> new CameraPoint(0, 0, 0, 0, 0, primary.world());
            case FIGHT_MIDPOINT -> midpoint(primary, secondary);
            case EVENT_POSITION -> midpoint(at(subjects.primary(), focusTick), at(subjects.secondary(), focusTick));
            case SUBJECT -> switch (spec.role()) {
                case ATTACKER, PRIMARY -> primary;
                case DEFENDER, SECONDARY -> secondary;
            };
        };
    }

    private static Basis basis(SubjectContext subjects, int tick, int side) {
        CameraPoint a = at(subjects.primary(), tick), b = at(subjects.secondary(), tick);
        double dx = b.x() - a.x(), dz = b.z() - a.z(), length = Math.hypot(dx, dz);
        if (length < .001) { dx = 1; dz = 0; length = 1; }
        dx /= length; dz /= length;
        return new Basis(dx, dz, -dz * side, dx * side);
    }

    private static int sideFor(SubjectContext subjects, int focusTick) {
        CameraPoint a = at(subjects.primary(), focusTick), b = at(subjects.secondary(), focusTick);
        long hash = Double.doubleToLongBits(a.x() + b.z());
        return (hash & 1) == 0 ? 1 : -1;
    }

    private static CameraDefinition.Vec3 keyframe(CameraDefinition.Shot shot, double progress, boolean position) {
        List<CameraDefinition.Keyframe> values = shot.keyframes();
        CameraDefinition.Keyframe before = values.get(0), after = values.get(values.size()-1);
        for (int index = 1; index < values.size(); index++) {
            if (progress <= values.get(index).time()) {
                before = values.get(index - 1); after = values.get(index); break;
            }
        }
        double local = (progress - before.time()) / Math.max(.00001, after.time() - before.time());
        local = Math.max(0, Math.min(1, local));
        local = local * local * (3 - 2 * local);
        return CameraDefinition.Vec3.lerp(position ? before.positionOffset() : before.lookOffset(),
                position ? after.positionOffset() : after.lookOffset(), local);
    }

    private static CameraPoint offset(CameraPoint anchor, Basis basis, CameraDefinition.Vec3 offset) {
        return new CameraPoint(anchor.x() + basis.forwardX()*offset.forward() + basis.rightX()*offset.right(),
                anchor.y() + offset.up(),
                anchor.z() + basis.forwardZ()*offset.forward() + basis.rightZ()*offset.right(),
                0, 0, anchor.world());
    }

    private static FollowResult follow(CameraPoint previous, Motion velocity, CameraPoint target,
                                       CameraDefinition.Follow follow,
                                       CameraDefinition.Constraints constraints) {
        if (previous == null) return new FollowResult(target, Motion.ZERO);
        Motion error = Motion.between(previous, target);
        Motion desiredVelocity = error.length() <= follow.deadZone()
                ? Motion.ZERO : error.scale(follow.smoothing());
        double maximumSpeed = Math.min(follow.maxSpeed(), constraints.maximumMovePerTick());
        desiredVelocity = desiredVelocity.limit(maximumSpeed);
        Motion acceleration = desiredVelocity.subtract(velocity).limit(follow.maxAcceleration());
        Motion nextVelocity = velocity.add(acceleration).limit(maximumSpeed);
        return new FollowResult(new CameraPoint(previous.x()+nextVelocity.x(),
                previous.y()+nextVelocity.y(), previous.z()+nextVelocity.z(),
                previous.yaw(), previous.pitch(), target.world()), nextVelocity);
    }

    private static CameraPoint constrainDistance(CameraPoint camera, CameraPoint target,
                                                 CameraDefinition.Constraints constraints) {
        double dx = camera.x()-target.x(), dy = camera.y()-target.y(), dz = camera.z()-target.z();
        double distance = Math.sqrt(dx*dx+dy*dy+dz*dz);
        if (distance < .001) { dx = 0; dy = 0; dz = -1; distance = 1; }
        double wanted = Math.max(constraints.minimumSubjectDistance(),
                Math.min(constraints.maximumSubjectDistance(), distance));
        if (Math.abs(wanted-distance) < .001) return camera;
        double ratio = wanted/distance;
        return new CameraPoint(target.x()+dx*ratio, target.y()+dy*ratio, target.z()+dz*ratio,
                camera.yaw(), camera.pitch(), camera.world());
    }

    private static FramingResult frameGroupShot(CameraPoint camera, CameraPoint lookAt,
                                                CameraDefinition.Shot shot, SubjectContext subjects,
                                                int tick, double previousDistance) {
        if (shot.position().anchor() != CameraDefinition.Anchor.FIGHT_MIDPOINT
                || shot.lookAt().anchor() != CameraDefinition.Anchor.FIGHT_MIDPOINT) {
            return new FramingResult(camera, Double.NaN);
        }
        CameraPoint primary = at(subjects.primary(), tick);
        CameraPoint secondary = at(subjects.secondary(), tick);
        double primaryRadius = Math.sqrt(Math.pow(primary.x()-lookAt.x(), 2)
                + Math.pow(primary.y()+.9-lookAt.y(), 2) + Math.pow(primary.z()-lookAt.z(), 2));
        double secondaryRadius = Math.sqrt(Math.pow(secondary.x()-lookAt.x(), 2)
                + Math.pow(secondary.y()+.9-lookAt.y(), 2) + Math.pow(secondary.z()-lookAt.z(), 2));
        double radius = Math.max(primaryRadius, secondaryRadius) + SUBJECT_BODY_RADIUS;
        double required = radius / Math.sin(Math.toRadians(PREVIEW_VERTICAL_FOV / 2)) * FRAMING_PADDING;
        double held = Double.isFinite(previousDistance)
                ? Math.max(required, previousDistance * .985) : required;
        double dx = camera.x()-lookAt.x(), dy = camera.y()-lookAt.y(), dz = camera.z()-lookAt.z();
        double distance = Math.sqrt(dx*dx+dy*dy+dz*dz);
        if (distance >= held) return new FramingResult(camera, held);
        if (distance < .0001) {
            dx = 0; dy = .2; dz = -1;
            distance = Math.sqrt(1.04);
        }
        double ratio = held / distance;
        return new FramingResult(new CameraPoint(lookAt.x()+dx*ratio, lookAt.y()+dy*ratio,
                lookAt.z()+dz*ratio, camera.yaw(), camera.pitch(), camera.world()), held);
    }

    private static CameraPoint constrainOrientation(CameraPoint current, CameraPoint previous,
                                                    CameraDefinition.Constraints constraints) {
        if (previous == null) return current;
        float delta = angleDelta(previous.yaw(), current.yaw());
        float maximum = (float) constraints.maximumYawPerTick();
        float yaw = previous.yaw() + Math.max(-maximum, Math.min(maximum, delta));
        return new CameraPoint(current.x(), current.y(), current.z(), yaw, current.pitch(), current.world());
    }

    private static float angleDelta(float from, float to) {
        float delta = (to-from)%360;
        if (delta > 180) delta -= 360;
        if (delta < -180) delta += 360;
        return delta;
    }

    private static CameraPoint oriented(CameraPoint camera, CameraPoint target) {
        double dx = target.x()-camera.x(), dy = target.y()-camera.y(), dz = target.z()-camera.z();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        return new CameraPoint(camera.x(), camera.y(), camera.z(), yaw, pitch, camera.world());
    }

    private static CameraDefinition.Vec3 add(CameraDefinition.Vec3 a, CameraDefinition.Vec3 b) {
        return new CameraDefinition.Vec3(a.forward()+b.forward(), a.right()+b.right(), a.up()+b.up());
    }
    private static CameraPoint at(List<CameraPoint> values, int tick) {
        return values.get(Math.max(0, Math.min(values.size()-1, tick)));
    }
    private static CameraPoint midpoint(CameraPoint a, CameraPoint b) {
        return new CameraPoint((a.x()+b.x())/2, (a.y()+b.y())/2, (a.z()+b.z())/2, 0, 0, a.world());
    }
    private static double distance(CameraPoint a, CameraPoint b) {
        return Math.sqrt(Math.pow(a.x()-b.x(),2)+Math.pow(a.y()-b.y(),2)+Math.pow(a.z()-b.z(),2));
    }

    private record SubjectContext(String primaryName, List<CameraPoint> primary,
                                  String secondaryName, List<CameraPoint> secondary) {}
    private record Basis(double forwardX, double forwardZ, double rightX, double rightZ) {}
    private record SelectedShot(CameraDefinition.Beat beat, CameraDefinition.Shot shot) {}
    private record FramingResult(CameraPoint camera, double distance) {}
    private record FollowResult(CameraPoint point, Motion velocity) {}
    private record Motion(double x, double y, double z) {
        private static final Motion ZERO = new Motion(0, 0, 0);
        private static Motion between(CameraPoint from, CameraPoint to) {
            return new Motion(to.x()-from.x(), to.y()-from.y(), to.z()-from.z());
        }
        private Motion add(Motion other) {
            return new Motion(x+other.x, y+other.y, z+other.z);
        }
        private Motion subtract(Motion other) {
            return new Motion(x-other.x, y-other.y, z-other.z);
        }
        private Motion scale(double amount) {
            return new Motion(x*amount, y*amount, z*amount);
        }
        private double length() {
            return Math.sqrt(x*x+y*y+z*z);
        }
        private Motion limit(double maximum) {
            double size = length();
            return size <= maximum || size < 1e-12 ? this : scale(maximum/size);
        }
    }
}
