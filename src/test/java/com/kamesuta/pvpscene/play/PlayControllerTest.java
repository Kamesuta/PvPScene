package com.kamesuta.pvpscene.play;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import com.kamesuta.pvpscene.replay.ReplayService;

class PlayControllerTest {
    @Test
    void startStatusStopStatusDelegatesActualStopBeforeRemovingSession() {
        FakeReplayService replay = new FakeReplayService(true);
        PlayController controller = new PlayController(Logger.getLogger("test"), replay);
        Player watcher = player("watcher");

        assertTrue(controller.start(watcher, "pvp_sample1_highlight", null).success());
        assertTrue(controller.status(watcher).message().contains("pvp_sample1_highlight"));
        assertTrue(controller.stop(watcher, null).success());
        assertTrue(replay.stopCalled.get());
        assertTrue(controller.status(watcher).message().contains("再生中ではありません"));
    }

    @Test
    void failedActualStopKeepsSessionForRetry() {
        FakeReplayService replay = new FakeReplayService(false);
        PlayController controller = new PlayController(Logger.getLogger("test"), replay);
        Player watcher = player("watcher");

        assertTrue(controller.start(watcher, "pvp_sample1_highlight", null).success());
        assertFalse(controller.stop(watcher, null).success());
        assertTrue(replay.stopCalled.get());
        assertTrue(controller.status(watcher).message().contains("pvp_sample1_highlight"));
    }

    @Test
    void startReplacesManagedSessionOnlyAfterActualStop() {
        FakeReplayService replay = new FakeReplayService(true);
        PlayController controller = new PlayController(Logger.getLogger("test"), replay);
        Player watcher = player("watcher");

        assertTrue(controller.start(watcher, "pvp_sample1_highlight", null).success());
        assertTrue(controller.start(watcher, "pvp_sample1_highlight", null).success());
        assertTrue(replay.stopCalled.get());
        assertTrue(controller.status(watcher).message().contains("pvp_sample1_highlight"));
    }

    @Test
    void startDoesNotReplaceManagedSessionWhenActualStopFails() {
        FakeReplayService replay = new FakeReplayService(false);
        PlayController controller = new PlayController(Logger.getLogger("test"), replay);
        Player watcher = player("watcher");

        assertTrue(controller.start(watcher, "pvp_sample1_highlight", null).success());
        assertFalse(controller.start(watcher, "pvp_sample1_highlight", null).success());
        assertTrue(replay.stopCalled.get());
        assertTrue(controller.status(watcher).message().contains("pvp_sample1_highlight"));
    }

    private static Player player(String name) {
        UUID id = UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return (Player) Proxy.newProxyInstance(PlayControllerTest.class.getClassLoader(),
                new Class<?>[] {Player.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "getUniqueId" -> id;
                    case "isOnline", "hasPermission" -> true;
                    case "toString" -> name;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) return null;
        if (type == boolean.class) return false;
        if (type == char.class) return '\0';
        if (type == byte.class || type == short.class || type == int.class || type == long.class) return 0;
        if (type == float.class) return 0F;
        if (type == double.class) return 0D;
        return null;
    }

    private static final class FakeReplayService extends ReplayService {
        private final boolean stopResult;
        private final AtomicBoolean stopCalled = new AtomicBoolean();

        FakeReplayService(boolean stopResult) {
            super(Logger.getLogger("test"), "test");
            this.stopResult = stopResult;
        }

        @Override public boolean isAvailable() { return true; }
        @Override public boolean exists(String id) { return "pvp_sample1_highlight".equals(id); }
        @Override public boolean playTo(Player bot, String id) { return true; }
        @Override public boolean stopPlayback(Player watcher) { stopCalled.set(true); return stopResult; }
        @Override public List<String> listReplays() { return List.of("pvp_sample1_highlight"); }
    }
}
