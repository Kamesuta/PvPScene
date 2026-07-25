package com.kamesuta.pvpscene.highlight;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.logging.Logger;

import org.junit.jupiter.api.Test;

class HighlightControllerTest {
    @Test
    void statusWithoutJobsIsReadable() {
        HighlightController controller = new HighlightController(null, Logger.getLogger("test"), null, null,
                null, null, null, java.util.concurrent.Executors.newSingleThreadExecutor());
        try {
            assertTrue(controller.status(null).success());
            assertTrue(controller.status(null).message().contains("なし"));
        } finally {
            controller.close();
        }
    }

    @Test
    void replayIdValidationBlocksTraversalAndControlCharacters() {
        assertTrue(HighlightController.isSafeReplayId("pvp_sample1"));
        assertTrue(HighlightController.isSafeReplayId("arena.01-highlight"));
        assertFalse(HighlightController.isSafeReplayId("../pvp_sample1"));
        assertFalse(HighlightController.isSafeReplayId("folder/replay"));
        assertFalse(HighlightController.isSafeReplayId("replay§c"));
        assertFalse(HighlightController.isSafeReplayId(".."));
        assertFalse(HighlightController.isSafeReplayId("x".repeat(129)));
    }

    @Test
    void closedControllerRejectsNewJobsBeforeAccessingBukkitOrReplayService() {
        HighlightController controller = new HighlightController(null, Logger.getLogger("test"), null, null,
                null, null, null, java.util.concurrent.Executors.newSingleThreadExecutor());
        controller.close();
        assertFalse(controller.create(null, "pvp_sample1").success());
        assertTrue(controller.create(null, "pvp_sample1").message().contains("停止"));
    }
}
