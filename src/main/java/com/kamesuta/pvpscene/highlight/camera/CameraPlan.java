package com.kamesuta.pvpscene.highlight.camera;

import java.util.*;

public final class CameraPlan {
    private final List<CameraShot> shots;
    private final int duration;
    public CameraPlan(int duration, List<CameraShot> shots) {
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
    }
    public int duration() { return duration; }
    public List<CameraShot> shots() { return shots; }
    public CameraPoint pointAt(int tick) {
        tick = Math.max(0, Math.min(duration - 1, tick));
        CameraShot shot = shots.get(shots.size()-1);
        for (CameraShot candidate : shots) if (tick < candidate.endTick()) { shot = candidate; break; }
        double progress = (tick-shot.startTick()) / (double) Math.max(1, shot.endTick()-shot.startTick());
        // smoothstep avoids mechanical linear starts/stops.
        progress = progress * progress * (3 - 2 * progress);
        return CameraPoint.lerp(shot.start(), shot.end(), progress);
    }
}
