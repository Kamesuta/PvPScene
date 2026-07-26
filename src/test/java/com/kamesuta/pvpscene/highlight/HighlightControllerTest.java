package com.kamesuta.pvpscene.highlight;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class HighlightControllerTest {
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
}
