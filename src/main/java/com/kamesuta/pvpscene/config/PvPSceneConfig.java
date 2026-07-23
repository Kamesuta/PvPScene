package com.kamesuta.pvpscene.config;

import org.bukkit.configuration.ConfigurationSection;

/**
 * config.yml の型安全な読込結果.
 *
 * <p>生の {@link org.bukkit.configuration.file.FileConfiguration} から値を取り出して
 * デフォルト付きで保持する。リロード時に再生成する。
 */
public final class PvPSceneConfig {

    public enum CinematicMode {
        ORBIT,
        GLIDE,
        FIXED
    }

    private final String replayNamePrefix;

    private final String botName;
    private final String botCommandMarker;

    private final int cinematicDuration;
    private final CinematicMode cinematicMode;

    public PvPSceneConfig(ConfigurationSection root) {
        ConfigurationSection replay = root.getConfigurationSection("replay");
        this.replayNamePrefix = replay != null ? replay.getString("name-prefix", "pvpscene") : "pvpscene";

        ConfigurationSection bot = root.getConfigurationSection("bot");
        this.botName = bot != null ? bot.getString("name", "CinemaBot") : "CinemaBot";
        this.botCommandMarker = bot != null ? bot.getString("command-marker", "[PVPSCENE]") : "[PVPSCENE]";

        ConfigurationSection cinematic = root.getConfigurationSection("cinematic");
        this.cinematicDuration = cinematic != null ? cinematic.getInt("duration", 10) : 10;
        this.cinematicMode = parseEnum(
                cinematic != null ? cinematic.getString("mode") : null,
                CinematicMode.ORBIT,
                CinematicMode.class);
    }

    private static <E extends Enum<E>> E parseEnum(String value, E defaultValue, Class<E> type) {
        if (value == null) {
            return defaultValue;
        }
        try {
            return Enum.valueOf(type, value.toUpperCase());
        } catch (IllegalArgumentException e) {
            return defaultValue;
        }
    }

    public String replayNamePrefix() {
        return replayNamePrefix;
    }

    public String botName() {
        return botName;
    }

    public String botCommandMarker() {
        return botCommandMarker;
    }

    public int cinematicDuration() {
        return cinematicDuration;
    }

    public CinematicMode cinematicMode() {
        return cinematicMode;
    }
}
