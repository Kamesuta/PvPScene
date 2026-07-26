package com.kamesuta.pvpscene.highlight.camera;

/** Runtime boundary which keeps the procedural director free of Bukkit. */
@FunctionalInterface
public interface CameraCollisionResolver {
    CameraPoint resolve(CameraPoint camera, CameraPoint lookAt, CameraDefinition.Constraints constraints);
    default int adjustments() { return 0; }

    CameraCollisionResolver NONE = (camera, lookAt, constraints) -> camera;
}
