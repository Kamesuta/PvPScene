package com.kamesuta.pvpscene.config;

import java.util.Locale;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;

/**
 * config.yml の型安全な読込結果.
 *
 * <p>生の {@link org.bukkit.configuration.file.FileConfiguration} から値を取り出して
 * デフォルト付きで保持する。リロード時に再生成する。
 */
public final class PvPSceneConfig {
    private static final int DEFAULT_HIGHLIGHT_DURATION_TICKS = 200;
    private static final int DEFAULT_HIGHLIGHT_MINIMUM_DURATION_TICKS = 60;
    private static final int MINIMUM_HIGHLIGHT_TICKS = 60;
    private static final int MAXIMUM_HIGHLIGHT_TICKS = 1200;
    private static final Pattern SAFE_REPLAY_PREFIX = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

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
    private final int highlightDurationTicks;
    private final int highlightMinimumDurationTicks;
    private final int highlightMinimumShots;
    private final int highlightMaximumShots;
    private final boolean cameraCollisionEnabled;

    public PvPSceneConfig(ConfigurationSection root) {
        ConfigurationSection replay = root == null ? null : root.getConfigurationSection("replay");
        this.replayNamePrefix = safeReplayPrefix(
                replay != null ? replay.getString("name-prefix", "pvpscene") : "pvpscene");

        ConfigurationSection bot = root == null ? null : root.getConfigurationSection("bot");
        this.botName = nonBlank(bot != null ? bot.getString("name") : null, "CinemaBot");
        this.botCommandMarker = nonBlank(bot != null ? bot.getString("command-marker") : null, "[PVPSCENE]");

        ConfigurationSection cinematic = root == null ? null : root.getConfigurationSection("cinematic");
        this.cinematicDuration = positive(cinematic, "duration", 10);
        this.cinematicMode = parseEnum(
                cinematic != null ? cinematic.getString("mode") : null,
                CinematicMode.ORBIT,
                CinematicMode.class);

        ConfigurationSection highlight = root == null ? null : root.getConfigurationSection("highlight");
        this.highlightDurationTicks = bounded(highlight, "duration-ticks",
                DEFAULT_HIGHLIGHT_DURATION_TICKS, MINIMUM_HIGHLIGHT_TICKS, MAXIMUM_HIGHLIGHT_TICKS);
        int configuredMinimumDuration = bounded(highlight, "minimum-duration-ticks",
                DEFAULT_HIGHLIGHT_MINIMUM_DURATION_TICKS, MINIMUM_HIGHLIGHT_TICKS, MAXIMUM_HIGHLIGHT_TICKS);
        this.highlightMinimumDurationTicks = Math.min(configuredMinimumDuration, this.highlightDurationTicks);
        this.highlightMinimumShots = bounded(highlight, "minimum-shots", 3, 3, 5);
        this.highlightMaximumShots = Math.max(this.highlightMinimumShots,
                bounded(highlight, "maximum-shots", 5, 3, 5));
        ConfigurationSection camera = highlight == null ? null : highlight.getConfigurationSection("camera");
        this.cameraCollisionEnabled = camera == null || camera.getBoolean("collision-enabled", true);
    }

    private static int positive(ConfigurationSection section, String path, int defaultValue) {
        if (section == null) {
            return defaultValue;
        }
        int value = section.getInt(path, defaultValue);
        return value > 0 ? value : defaultValue;
    }

    private static int bounded(ConfigurationSection section, String path, int defaultValue, int minimum, int maximum) {
        int value = positive(section, path, defaultValue);
        return value < minimum || value > maximum ? defaultValue : value;
    }

    private static String safeReplayPrefix(String value) {
        return value != null && SAFE_REPLAY_PREFIX.matcher(value).matches() ? value : "pvpscene";
    }

    private static String nonBlank(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value;
    }

    private static <E extends Enum<E>> E parseEnum(String value, E defaultValue, Class<E> type) {
        if (value == null) {
            return defaultValue;
        }
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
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

    public int highlightDurationTicks() {
        return highlightDurationTicks;
    }

    public int highlightMinimumDurationTicks() {
        return highlightMinimumDurationTicks;
    }

    public int highlightMinimumShots() {
        return highlightMinimumShots;
    }

    public int highlightMaximumShots() {
        return highlightMaximumShots;
    }

    public boolean cameraCollisionEnabled() {
        return cameraCollisionEnabled;
    }
}
