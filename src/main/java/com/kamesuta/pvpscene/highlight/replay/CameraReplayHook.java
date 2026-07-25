package com.kamesuta.pvpscene.highlight.replay;

import java.lang.reflect.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import me.jumper251.replay.api.IReplayHook;
import me.jumper251.replay.replaysystem.data.ActionData;
import me.jumper251.replay.replaysystem.data.ActionType;
import me.jumper251.replay.replaysystem.data.types.ChatData;
import me.jumper251.replay.replaysystem.data.types.PacketData;
import me.jumper251.replay.replaysystem.replaying.Replayer;
import me.jumper251.replay.replaysystem.utils.entities.INPC;

/** Activates the fake camera only for replays carrying the explicit PvPScene marker. */
public final class CameraReplayHook implements IReplayHook {
    @Override public java.util.List<PacketData> onRecord(String replayId) { return java.util.List.of(); }
    @Override public void onPlay(ActionData action, Replayer replayer) {
        if (action.getType() != ActionType.CUSTOM || !(action.getPacketData() instanceof ChatData chat)
                || !chat.getMessage().startsWith(HighlightReplayComposer.CAMERA_MARKER + ":")) return;
        String cameraName = chat.getMessage().substring((HighlightReplayComposer.CAMERA_MARKER + ":").length());
        if (cameraName.isBlank() || !cameraName.equals(action.getName())) return;
        Player watcher=replayer.getWatchingPlayer();
        if (watcher == null || !watcher.isOnline()) return;
        Runnable work=() -> { INPC npc=replayer.getNPCList().get(cameraName); if (npc != null) camera(watcher,npc.getId()); };
        runOnPrimaryThread(work);
    }
    public void restore(Player watcher) {
        if (watcher == null || !watcher.isOnline()) return;
        runOnPrimaryThread(() -> camera(watcher, watcher.getEntityId()));
    }

    private static void runOnPrimaryThread(Runnable work) {
        try {
            if (Bukkit.isPrimaryThread()) {
                work.run();
                return;
            }
            org.bukkit.plugin.Plugin plugin = Bukkit.getPluginManager().getPlugin("PvPScene");
            if (plugin != null && plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, work);
        } catch (RuntimeException ignored) {
            // A replay finish during server shutdown must not make AdvancedReplay fail its cleanup.
        }
    }

    private static void camera(Player player, int entityId) {
        // ProtocolLib is a runtime soft-dependency and is deliberately accessed reflectively so
        // PvPScene can still compile/load on servers where it is absent.
        try {
            Class<?> library=Class.forName("com.comphenix.protocol.ProtocolLibrary");
            Object manager=library.getMethod("getProtocolManager").invoke(null);
            Class<?> type=Class.forName("com.comphenix.protocol.PacketType$Play$Server");
            Object camera=type.getField("CAMERA").get(null);
            Object packet=manager.getClass().getMethod("createPacket", Class.forName("com.comphenix.protocol.PacketType")).invoke(manager,camera);
            Object integers=packet.getClass().getMethod("getIntegers").invoke(packet);
            integers.getClass().getMethod("write", int.class, Object.class).invoke(integers,0,Integer.valueOf(entityId));
            Method send = selectSendServerPacketMethod(manager.getClass(), player, packet);
            if (send != null) send.invoke(manager, sendServerPacketArguments(send, player, packet));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            // ProtocolLib absence/version skew must not break AdvancedReplay start or finish.
        }
    }

    /**
     * Select only the two ProtocolLib PacketStream overloads which can send a camera packet.
     * In particular, do not call the four-argument overload: its third parameter is a
     * NetworkMarker, not a boolean.  getMethods() does not guarantee an overload order.
     */
    static Method selectSendServerPacketMethod(Class<?> managerClass, Object player, Object packet) {
        Method twoArgument = null;
        for (Method method : managerClass.getMethods()) {
            if (!method.getName().equals("sendServerPacket") || !acceptsPlayerAndPacket(method, player, packet)) continue;
            Class<?>[] parameters = method.getParameterTypes();
            if (parameters.length == 3 && isBoolean(parameters[2])) return method;
            if (parameters.length == 2) twoArgument = method;
        }
        return twoArgument;
    }

    static Object[] sendServerPacketArguments(Method method, Object player, Object packet) {
        return method.getParameterCount() == 3
                ? new Object[] { player, packet, Boolean.FALSE }
                : new Object[] { player, packet };
    }

    private static boolean acceptsPlayerAndPacket(Method method, Object player, Object packet) {
        Class<?>[] parameters = method.getParameterTypes();
        return parameters.length >= 2
                && parameters[0].isInstance(player)
                && parameters[1].isInstance(packet);
    }

    private static boolean isBoolean(Class<?> type) {
        return type == boolean.class || type == Boolean.class;
    }
}
