package com.kamesuta.pvpscene.highlight.camera;

/** Inclusive start and exclusive end ticks. */
public record CameraShot(CameraShotType type, int startTick, int endTick, CameraPoint start, CameraPoint end) {
    public CameraShot {
        if (endTick <= startTick) throw new IllegalArgumentException("empty shot");
    }
}
