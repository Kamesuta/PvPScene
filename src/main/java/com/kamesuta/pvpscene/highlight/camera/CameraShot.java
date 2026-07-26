package com.kamesuta.pvpscene.highlight.camera;

import java.util.List;

/** Inclusive start and exclusive end ticks with fully evaluated per-tick samples. */
public record CameraShot(String id, CameraDefinition.Beat beat, int startTick, int endTick,
                         List<CameraPoint> points) {
    public CameraShot {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("shot id is required");
        if (endTick <= startTick) throw new IllegalArgumentException("empty shot");
        points = List.copyOf(points);
        if (points.size() != endTick - startTick) throw new IllegalArgumentException("shot sample count mismatch");
    }

    CameraPoint pointAt(int tick) {
        return points.get(Math.max(0, Math.min(points.size() - 1, tick - startTick)));
    }
}
