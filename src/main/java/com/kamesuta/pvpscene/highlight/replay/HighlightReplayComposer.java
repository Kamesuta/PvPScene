package com.kamesuta.pvpscene.highlight.replay;

import com.kamesuta.pvpscene.highlight.camera.CameraPlan;
import com.kamesuta.pvpscene.highlight.camera.CameraPoint;
import java.util.*;
import me.jumper251.replay.replaysystem.Replay;
import me.jumper251.replay.replaysystem.data.*;
import me.jumper251.replay.replaysystem.data.types.*;

/** Creates a separate, rebased AdvancedReplay data set. It never mutates source data. */
public final class HighlightReplayComposer {
    /** Base name only; a suffix is added when a source replay already owns this name. */
    public static final String CAMERA_NAME = "PvPSceneCam";
    /** Prefix rather than an exact marker, so the replay hook can select a collision-free camera. */
    public static final String CAMERA_MARKER = "pvpscene:camera:v1";
    /**
     * CameraPoint is an optical/lens position, while AdvancedReplay moves a standing player NPC
     * by its feet. Minecraft spectates that NPC from its eye, 1.62 blocks above its feet.
     */
    static final double CAMERA_NPC_EYE_HEIGHT = 1.62;

    public Replay compose(String outputId, Replay source, int startTick, int endTick, CameraPlan camera) {
        if (source == null) throw new IllegalArgumentException("source");
        return new Replay(outputId, compose(source.getData(), startTick, endTick, camera));
    }
    public ReplayData compose(ReplayData source, int startTick, int endTick, CameraPlan camera) {
        if (source == null || camera == null || endTick <= startTick) throw new IllegalArgumentException("invalid selection");
        int duration = Math.min(endTick - startTick, camera.duration());
        ReplayData out = new ReplayData();
        out.setDuration(duration);
        out.setCreator(source.getCreator());
        out.setWatchers(new HashMap<>(source.getWatchers()));
        Map<String, ActionData> spawns = new LinkedHashMap<>();
        Map<String, ActionData> state = new LinkedHashMap<>();
        for (Map.Entry<Integer, List<ActionData>> e : source.getActions().entrySet()) {
            if (e.getKey() >= startTick) continue;
            for (ActionData action : e.getValue()) {
                if (action.getType() == ActionType.SPAWN && action.getPacketData() instanceof SpawnData) spawns.put(action.getName(), action);
                if (action.getType() == ActionType.DESPAWN) {
                    spawns.remove(action.getName());
                    state.remove(action.getName());
                }
                if (action.getPacketData() instanceof MovingData || action.getPacketData() instanceof InvData || action.getPacketData() instanceof MetadataUpdate) state.put(action.getName(), action);
            }
        }
        // A spawn must precede all restored state at tick zero.
        for (ActionData action : spawns.values()) add(out, 0, new ActionData(0, action.getType(), action.getName(), action.getPacketData()));
        for (ActionData action : state.values()) add(out, 0, new ActionData(0, action.getType(), action.getName(), action.getPacketData()));
        for (Map.Entry<Integer, List<ActionData>> e : source.getActions().entrySet()) {
            int tick=e.getKey(); if (tick < startTick || tick >= startTick + duration) continue;
            for (ActionData action : e.getValue()) add(out, tick-startTick, new ActionData(tick-startTick, action.getType(), action.getName(), action.getPacketData()));
        }
        String cameraName = cameraName(source);
        CameraPoint first = camera.pointAt(0);
        String world = activeWorld(spawns, first.world());
        UUID cameraUuid = cameraUuid(source, cameraName, world);
        LocationData location = cameraLocation(first, world);
        add(out, 0, new ActionData(0, ActionType.SPAWN, cameraName, new SpawnData(cameraUuid, location, new SignatureData(cameraName, "", ""))));
        add(out, 0, new ActionData(0, ActionType.CUSTOM, cameraName, new ChatData(CAMERA_MARKER + ":" + cameraName)));
        for (int tick=0; tick<duration; tick++) {
            CameraPoint p=camera.pointAt(tick);
            add(out,tick,new ActionData(tick,ActionType.PACKET,cameraName,cameraMove(p)));
        }
        return out;
    }

    static MovingData cameraMove(CameraPoint point) {
        // AdvancedReplay's constructor order is pitch, then yaw.  CameraPoint deliberately
        // follows Bukkit's yaw, then pitch convention, so keep the conversion explicit.
        return new MovingData(point.x(), npcFeetY(point), point.z(), point.pitch(), point.yaw());
    }

    static LocationData cameraLocation(CameraPoint point, String world) {
        LocationData location = new LocationData(point.x(), npcFeetY(point), point.z(), world);
        location.setYaw(point.yaw());
        location.setPitch(point.pitch());
        return location;
    }

    private static double npcFeetY(CameraPoint point) {
        return point.y() - CAMERA_NPC_EYE_HEIGHT;
    }

    private static String cameraName(ReplayData source) {
        Set<String> names = new HashSet<>();
        for (List<ActionData> actions : source.getActions().values()) {
            for (ActionData action : actions) if (action.getName() != null) names.add(action.getName());
        }
        String candidate = CAMERA_NAME;
        for (int suffix = 1; names.contains(candidate); suffix++) candidate = CAMERA_NAME + "_" + suffix;
        return candidate;
    }

    private static UUID cameraUuid(ReplayData source, String name, String world) {
        Set<UUID> used = new HashSet<>();
        for (List<ActionData> actions : source.getActions().values()) for (ActionData action : actions) {
            if (action.getPacketData() instanceof SpawnData spawn) used.add(spawn.getUuid());
        }
        for (int suffix = 0; ; suffix++) {
            String seed = name + ':' + world + ':' + suffix;
            UUID candidate = UUID.nameUUIDFromBytes(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if (!used.contains(candidate)) return candidate;
        }
    }

    private static String activeWorld(Map<String, ActionData> activeSpawns, String fallback) {
        return activeSpawns.values().stream().map(ActionData::getPacketData)
            .filter(SpawnData.class::isInstance).map(SpawnData.class::cast)
            .map(spawn -> spawn.getLocation().getWorld()).filter(Objects::nonNull).findFirst().orElse(fallback);
    }
    private static void add(ReplayData data, int tick, ActionData action) { data.getActions().computeIfAbsent(tick, k -> new ArrayList<>()).add(action); }
}
