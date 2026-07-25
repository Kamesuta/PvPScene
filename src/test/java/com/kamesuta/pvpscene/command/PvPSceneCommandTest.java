package com.kamesuta.pvpscene.command;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.logging.Logger;

import org.junit.jupiter.api.Test;

import com.kamesuta.pvpscene.match.MatchController;
import com.kamesuta.pvpscene.play.PlayController;

class PvPSceneCommandTest {
    @Test
    void topLevelCompletionIncludesHighlightCommands() {
        PvPSceneCommand command = new PvPSceneCommand(new MatchController(null),
                new PlayController(Logger.getLogger("test"), null), () -> { });
        assertEquals(List.of("create_highlight"), command.onTabComplete(null, null, "pvpscene", new String[] {"create"}));
        assertEquals(List.of("highlight"), command.onTabComplete(null, null, "pvpscene", new String[] {"high"}));
    }
}
