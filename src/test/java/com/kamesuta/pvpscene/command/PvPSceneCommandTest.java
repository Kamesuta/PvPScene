package com.kamesuta.pvpscene.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import org.junit.jupiter.api.Test;
import org.bukkit.command.CommandSender;

import com.kamesuta.pvpscene.match.MatchController;
import com.kamesuta.pvpscene.play.PlayController;

class PvPSceneCommandTest {
    @Test
    void topLevelCompletionIncludesHighlightCommands() {
        PvPSceneCommand command = new PvPSceneCommand(new MatchController(null),
                new PlayController(Logger.getLogger("test"), null), () -> { });
        assertEquals(List.of("highlight"), command.onTabComplete(null, null, "pvpscene", new String[] {"high"}));
        assertEquals(List.of(), command.onTabComplete(null, null, "pvpscene", new String[] {"create"}));
    }

    @Test
    void highlightCompletionIncludesOnlyCreate() {
        PvPSceneCommand command = new PvPSceneCommand(new MatchController(null),
                new PlayController(Logger.getLogger("test"), null), () -> { });
        assertEquals(List.of("create"), command.onTabComplete(null, null, "pvpscene",
                new String[] {"highlight", "cr"}));
        assertEquals(List.of(), command.onTabComplete(null, null, "pvpscene",
                new String[] {"highlight", "st"}));
        assertEquals(List.of("-f"), command.onTabComplete(null, null, "pvpscene",
                new String[] {"highlight", "create", "pvp_sample1", "-"}));
    }

    @Test
    void oldCreateHighlightIsUnknownButNewCreateHasNewUsage() {
        PvPSceneCommand command = new PvPSceneCommand(new MatchController(null),
                new PlayController(Logger.getLogger("test"), null), () -> { });
        List<String> messages = new ArrayList<>();
        CommandSender sender = capturingSender(messages);

        command.onCommand(sender, null, "pvpscene", new String[] {"create_highlight", "pvp_sample1"});
        assertTrue(messages.stream().anyMatch(message -> message.contains("不明なサブコマンド: create_highlight")));

        messages.clear();
        command.onCommand(sender, null, "pvpscene", new String[] {"highlight", "create"});
        assertEquals(List.of("§c使い方: /pvpscene highlight create <replayId> [-f]"), messages);

        messages.clear();
        command.onCommand(sender, null, "pvpscene", new String[] {"highlight", "create", "one", "--force"});
        assertEquals(List.of("§c使い方: /pvpscene highlight create <replayId> [-f]"), messages);
    }

    private static CommandSender capturingSender(List<String> messages) {
        return (CommandSender) Proxy.newProxyInstance(
                PvPSceneCommandTest.class.getClassLoader(),
                new Class<?>[] {CommandSender.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("sendMessage") && args != null && args.length == 1) {
                        if (args[0] instanceof String message) messages.add(message);
                        return null;
                    }
                    if (method.getName().equals("isPermissionSet") || method.getName().equals("hasPermission")) {
                        return true;
                    }
                    if (method.getReturnType() == boolean.class) return false;
                    if (method.getReturnType() == int.class) return 0;
                    return null;
                });
    }
}
