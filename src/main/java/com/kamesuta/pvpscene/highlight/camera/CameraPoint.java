package com.kamesuta.pvpscene.highlight.camera;

/** A world-space camera (or subject) sample. */
public record CameraPoint(double x, double y, double z, float yaw, float pitch, String world) {
    public CameraPoint {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("camera coordinates must be finite");
        }
        world = world == null ? "world" : world;
    }
    public static CameraPoint lerp(CameraPoint a, CameraPoint b, double t) {
        t = Math.max(0, Math.min(1, t));
        return new CameraPoint(a.x + (b.x-a.x)*t, a.y + (b.y-a.y)*t, a.z + (b.z-a.z)*t,
                lerpAngle(a.yaw, b.yaw, t), (float) (a.pitch + (b.pitch-a.pitch)*t), a.world);
    }

    private static float lerpAngle(float from, float to, double t) {
        float delta = (to - from) % 360.0f;
        if (delta > 180.0f) delta -= 360.0f;
        if (delta < -180.0f) delta += 360.0f;
        float value = (float) (from + delta * t);
        value %= 360.0f;
        return value > 180.0f ? value - 360.0f : (value <= -180.0f ? value + 360.0f : value);
    }
}
