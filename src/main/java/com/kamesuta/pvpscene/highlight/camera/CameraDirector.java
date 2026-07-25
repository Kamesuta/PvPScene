package com.kamesuta.pvpscene.highlight.camera;

import java.util.*;
import com.kamesuta.pvpscene.highlight.analysis.HighlightSelection;
import com.kamesuta.pvpscene.highlight.analysis.PlayerTrack;

/** Deterministic, Bukkit-free camera composer. Tracks are indexed by highlight-relative tick. */
public final class CameraDirector {
    /** Adapter for the analyser output; samples are rebased to the selected highlight. */
    public CameraPlan compose(String replayId, HighlightSelection selection, List<PlayerTrack> playerTracks) {
        return compose(replayId, selection, playerTracks, 3, 5);
    }

    public CameraPlan compose(String replayId, HighlightSelection selection, List<PlayerTrack> playerTracks,
                              int minimumShots, int maximumShots) {
        if (selection == null || !selection.selected()) throw new IllegalArgumentException("selected highlight required");
        Map<String, List<CameraPoint>> tracks = new LinkedHashMap<>();
        for (PlayerTrack track : playerTracks == null ? List.<PlayerTrack>of() : playerTracks) {
            List<CameraPoint> points = new ArrayList<>();
            PlayerTrack.PositionSample first = track.samples().stream()
                .filter(sample -> sample.tick() >= selection.startTick()).findFirst().orElse(null);
            for (int tick = selection.startTick(); tick < selection.endTick(); tick++) {
                final int sourceTick = tick;
                PlayerTrack.PositionSample sample = track.samples().stream().filter(s -> s.tick() <= sourceTick)
                        .reduce((left, right) -> right).orElse(first);
                if (sample != null) points.add(new CameraPoint(sample.x(), sample.y(), sample.z(), sample.yaw(), sample.pitch(), "world"));
            }
            if (!points.isEmpty()) tracks.put(track.player(), points);
        }
        return compose(replayId, selection.startTick(), selection.endTick() - selection.startTick(),
                tracks, minimumShots, maximumShots);
    }
    public CameraPlan compose(String replayId, int startTick, int duration, Map<String, List<CameraPoint>> tracks) {
        return compose(replayId, startTick, duration, tracks, 3, 5);
    }

    public CameraPlan compose(String replayId, int startTick, int duration,
                              Map<String, List<CameraPoint>> tracks, int minimumShots, int maximumShots) {
        if (duration < 1) throw new IllegalArgumentException("duration");
        if (minimumShots < 1 || maximumShots < minimumShots || maximumShots > duration) {
            throw new IllegalArgumentException("shots must satisfy 1 <= minimum <= maximum <= duration");
        }
        List<List<CameraPoint>> usable = tracks == null ? List.of() : tracks.values().stream().filter(l -> l != null && !l.isEmpty()).toList();
        CameraPoint fallback = new CameraPoint(0, 80, 0, 0, 75, "world");
        List<CameraPoint> a = usable.size() > 0 ? usable.get(0) : List.of(fallback);
        List<CameraPoint> b = usable.size() > 1 ? usable.get(1) : a;
        int count = Math.min(maximumShots, Math.max(minimumShots, duration / 55 + 2));
        Random random = new Random(31L * startTick + (replayId == null ? 0 : replayId.hashCode()));
        CameraShotType[] palette = {CameraShotType.WIDE, CameraShotType.OVER_SHOULDER, CameraShotType.SIDE_TRACK,
                CameraShotType.RANGED, CameraShotType.LOW_PUSH_IN, CameraShotType.ARC_OVERHEAD};
        List<CameraShot> shots = new ArrayList<>();
        int cursor = 0;
        CameraShotType previous = null;
        for (int i=0; i<count; i++) {
            int end = i == count-1 ? duration : Math.max(cursor+1, Math.round(duration * (i+1f) / count));
            CameraShotType type;
            if (i == 0) type = CameraShotType.WIDE;
            else {
                do type = palette[random.nextInt(palette.length)]; while (type == previous);
            }
            CameraPoint p0 = midpoint(at(a,cursor), at(b,cursor));
            CameraPoint p1 = midpoint(at(a,Math.min(duration-1,end)), at(b,Math.min(duration-1,end)));
            shots.add(new CameraShot(type, cursor, end, position(type, p0, at(a,cursor), at(b,cursor), i),
                    position(type, p1, at(a,Math.min(duration-1,end)), at(b,Math.min(duration-1,end)), i)));
            cursor=end; previous=type;
        }
        return new CameraPlan(duration, shots);
    }
    private static CameraPoint at(List<CameraPoint> values, int tick) { return values.get(Math.max(0, Math.min(values.size()-1,tick))); }
    private static CameraPoint midpoint(CameraPoint a, CameraPoint b) { return new CameraPoint((a.x()+b.x())/2, (a.y()+b.y())/2, (a.z()+b.z())/2, 0, 0, a.world()); }
    private static CameraPoint position(CameraShotType type, CameraPoint mid, CameraPoint a, CameraPoint b, int sequence) {
        double dx=b.x()-a.x(), dz=b.z()-a.z(), len=Math.hypot(dx,dz); if(len < .01) { dx=1; dz=0; len=1; }
        dx/=len; dz/=len; double side = (sequence & 1) == 0 ? 1 : -1; // preserve side over each shot; no random axis flip
        double back=9, lateral=0, height=3;
        switch(type) { case WIDE -> {back=11;height=6;} case OVER_SHOULDER -> {back=4;height=2;lateral=1.5*side;}
            case SIDE_TRACK -> {back=1;lateral=8*side;height=3;} case RANGED -> {back=14;height=7;}
            case LOW_PUSH_IN -> {back=5;height=1;} case ARC_OVERHEAD -> {back=7;lateral=5*side;height=10;} }
        double x=mid.x()-dx*back-dz*lateral, z=mid.z()-dz*back+dx*lateral;
        return new CameraPoint(x, mid.y()+height, z, yawTo(x,z,mid.x(),mid.z()), pitchTo(x,mid.y()+height,z,mid.x(),mid.y()+1,z), mid.world());
    }
    private static float yawTo(double x,double z,double tx,double tz) { return (float)Math.toDegrees(Math.atan2(-(tx-x), tz-z)); }
    private static float pitchTo(double x,double y,double z,double tx,double ty,double tz) { return (float)-Math.toDegrees(Math.atan2(ty-y, Math.hypot(tx-x,tz-z))); }
}
