package com.kamesuta.pvpscene.highlight.camera;

import java.io.File;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/** Strict loader for the shared Java/Web camera definition. */
public final class CameraDefinitionLoader {
    public CameraDefinition load(File file) {
        if (file == null || !file.isFile()) throw new IllegalArgumentException("camera definition does not exist");
        return parse(YamlConfiguration.loadConfiguration(file));
    }

    CameraDefinition parse(ConfigurationSection root) {
        int version = root.getInt("schema-version", -1);
        ConfigurationSection c = required(root, "constraints");
        CameraDefinition.Constraints constraints = new CameraDefinition.Constraints(
                c.getDouble("minimum-subject-distance", 3),
                c.getDouble("maximum-subject-distance", 18),
                c.getDouble("collision-clearance", .4),
                c.getDouble("maximum-move-per-tick", 1.5),
                c.getDouble("maximum-yaw-per-tick", 18),
                c.getBoolean("lock-side", true));

        Map<String, CameraDefinition.Shot> shots = new LinkedHashMap<>();
        ConfigurationSection shotSection = required(root, "shots");
        for (String id : shotSection.getKeys(false)) {
            ConfigurationSection s = required(shotSection, id);
            List<CameraDefinition.Beat> beats = enumList(s.getStringList("beats"), CameraDefinition.Beat.class);
            CameraDefinition.AnchorSpec position = anchor(required(s, "position"));
            CameraDefinition.AnchorSpec lookAt = anchor(required(s, "look-at"));
            ConfigurationSection f = s.getConfigurationSection("follow");
            CameraDefinition.Follow follow = f == null
                    ? new CameraDefinition.Follow(0, 1, 0, 100, 100)
                    : new CameraDefinition.Follow(f.getInt("lag-ticks", 0), f.getDouble("smoothing", 1),
                            f.getDouble("dead-zone", 0), f.getDouble("max-speed", 100),
                            f.getDouble("max-acceleration", f.getDouble("max-speed", 100)));
            List<CameraDefinition.Keyframe> keyframes = new ArrayList<>();
            for (Map<?, ?> raw : s.getMapList("keyframes")) {
                keyframes.add(new CameraDefinition.Keyframe(number(raw, "time"),
                        vector(map(raw, "position")), vectorOrZero(raw.get("look"))));
            }
            shots.put(id, new CameraDefinition.Shot(id, beats, s.getInt("preferred-ticks", 40),
                    position, lookAt, enumValue(s.getString("axis-sampling", "SHOT_START"),
                    CameraDefinition.AxisSampling.class), follow, keyframes, s.getString("fallback")));
        }

        Map<CameraDefinition.Scene, CameraDefinition.Sequence> sequences =
                new EnumMap<>(CameraDefinition.Scene.class);
        ConfigurationSection sequenceSection = required(root, "sequences");
        for (CameraDefinition.Scene scene : CameraDefinition.Scene.values()) {
            List<CameraDefinition.Slot> slots = new ArrayList<>();
            for (Map<?, ?> rawSlot : sequenceSection.getMapList(scene.name())) {
                CameraDefinition.Beat beat = enumValue(String.valueOf(rawSlot.get("beat")), CameraDefinition.Beat.class);
                List<CameraDefinition.Candidate> candidates = new ArrayList<>();
                Object rawCandidates = rawSlot.get("candidates");
                if (!(rawCandidates instanceof List<?> values)) {
                    throw new IllegalArgumentException("candidates must be a list: " + scene);
                }
                for (Object value : values) {
                    if (value instanceof String id) candidates.add(new CameraDefinition.Candidate(id, 1));
                    else if (value instanceof Map<?, ?> map) candidates.add(new CameraDefinition.Candidate(
                            String.valueOf(map.get("shot")), integer(map.get("weight"), 1)));
                    else throw new IllegalArgumentException("invalid sequence candidate: " + value);
                }
                slots.add(new CameraDefinition.Slot(beat, candidates));
            }
            sequences.put(scene, new CameraDefinition.Sequence(slots));
        }
        return new CameraDefinition(version, constraints, shots, sequences);
    }

    private static CameraDefinition.AnchorSpec anchor(ConfigurationSection section) {
        return new CameraDefinition.AnchorSpec(
                enumValue(section.getString("anchor"), CameraDefinition.Anchor.class),
                enumValue(section.getString("sampling", "LIVE"), CameraDefinition.Sampling.class),
                enumValue(section.getString("role", "PRIMARY"), CameraDefinition.Role.class),
                new CameraDefinition.Vec3(section.getDouble("offset.forward", 0),
                        section.getDouble("offset.right", 0), section.getDouble("offset.up", 0)));
    }

    private static CameraDefinition.Vec3 vector(Map<?, ?> value) {
        return new CameraDefinition.Vec3(number(value, "forward"), number(value, "right"), number(value, "up"));
    }

    private static CameraDefinition.Vec3 vectorOrZero(Object value) {
        return value instanceof Map<?, ?> map ? vector(map) : CameraDefinition.Vec3.ZERO;
    }

    private static Map<?, ?> map(Map<?, ?> parent, String key) {
        Object value = parent.get(key);
        if (!(value instanceof Map<?, ?> result)) throw new IllegalArgumentException("missing map: " + key);
        return result;
    }

    private static double number(Map<?, ?> map, String key) {
        Object value = map.get(key);
        if (!(value instanceof Number number)) throw new IllegalArgumentException("missing number: " + key);
        return number.doubleValue();
    }

    private static int integer(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private static ConfigurationSection required(ConfigurationSection section, String path) {
        ConfigurationSection result = section.getConfigurationSection(path);
        if (result == null) throw new IllegalArgumentException("missing camera section: " + path);
        return result;
    }

    private static <E extends Enum<E>> E enumValue(String value, Class<E> type) {
        if (value == null) throw new IllegalArgumentException("missing " + type.getSimpleName());
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("invalid " + type.getSimpleName() + ": " + value);
        }
    }

    private static <E extends Enum<E>> List<E> enumList(List<String> values, Class<E> type) {
        return values.stream().map(value -> enumValue(value, type)).toList();
    }
}
