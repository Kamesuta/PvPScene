package com.kamesuta.pvpscene.highlight.camera;

import java.util.List;

public final class CameraPlan {
    private final List<CameraShot> shots;
    private final int duration;
    private final int collisionAdjustments;
    public CameraPlan(int duration, List<CameraShot> shots) {
        this(duration, shots, 0);
    }
    public CameraPlan(int duration, List<CameraShot> shots, int collisionAdjustments) {
        if (duration < 1 || shots == null || shots.isEmpty()) throw new IllegalArgumentException("non-empty camera plan required");
        if (shots.get(0).startTick() != 0 || shots.get(shots.size() - 1).endTick() != duration) {
            throw new IllegalArgumentException("shots must cover the complete plan");
        }
        int expected = 0;
        for (CameraShot shot : shots) {
            if (shot.startTick() != expected || shot.endTick() > duration) throw new IllegalArgumentException("shots must be contiguous");
            expected = shot.endTick();
        }
        this.duration = duration;
        this.shots = List.copyOf(shots);
        this.collisionAdjustments = Math.max(0, collisionAdjustments);
    }
    public int duration() { return duration; }
    public List<CameraShot> shots() { return shots; }
    public int collisionAdjustments() { return collisionAdjustments; }
    public CameraPoint pointAt(int tick) {
        tick = Math.max(0, Math.min(duration - 1, tick));
        for (CameraShot shot : shots) if (tick < shot.endTick()) return shot.pointAt(tick);
        return shots.get(shots.size() - 1).pointAt(tick);
    }
}
