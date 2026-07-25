package com.kamesuta.pvpscene.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.bukkit.configuration.MemoryConfiguration;
import org.junit.jupiter.api.Test;

class PvPSceneConfigTest {
    @Test
    void invalidAndUnsafeValuesFallBackToSafeDefaults() {
        MemoryConfiguration root = new MemoryConfiguration();
        root.set("replay.name-prefix", "../escape");
        root.set("bot.name", " ");
        root.set("cinematic.duration", -2);
        root.set("highlight.duration-ticks", 20);
        root.set("highlight.minimum-duration-ticks", 2000);
        root.set("highlight.minimum-shots", 99);
        root.set("highlight.maximum-shots", -1);

        PvPSceneConfig config = new PvPSceneConfig(root);
        assertEquals("pvpscene", config.replayNamePrefix());
        assertEquals("CinemaBot", config.botName());
        assertEquals(10, config.cinematicDuration());
        assertEquals(200, config.highlightDurationTicks());
        assertEquals(60, config.highlightMinimumDurationTicks());
        assertEquals(3, config.highlightMinimumShots());
        assertEquals(5, config.highlightMaximumShots());
    }

    @Test
    void correlatedValuesAreNormalized() {
        MemoryConfiguration root = new MemoryConfiguration();
        root.set("highlight.duration-ticks", 100);
        root.set("highlight.minimum-duration-ticks", 180);
        root.set("highlight.minimum-shots", 4);
        root.set("highlight.maximum-shots", 3);

        PvPSceneConfig config = new PvPSceneConfig(root);
        assertEquals(100, config.highlightDurationTicks());
        assertEquals(100, config.highlightMinimumDurationTicks());
        assertEquals(4, config.highlightMinimumShots());
        assertEquals(4, config.highlightMaximumShots());
    }
}
