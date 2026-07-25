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
        Runnable work=() -> { INPC npc=replayer.getNPCList().get(cameraName); if (npc != null) camera(watcher,npc.getId()); };
        if (Bukkit.isPrimaryThread()) work.run(); else Bukkit.getScheduler().runTask(Bukkit.getPluginManager().getPlugin("PvPScene"), work);
    }
    public void restore(Player watcher) { if (watcher == null) return; Runnable work=() -> camera(watcher, watcher.getEntityId()); if (Bukkit.isPrimaryThread()) work.run(); else Bukkit.getScheduler().runTask(Bukkit.getPluginManager().getPlugin("PvPScene"),work); }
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
            for (Method method : manager.getClass().getMethods()) if (method.getName().equals("sendServerPacket") && method.getParameterCount() >= 2) {
                Object[] args=new Object[method.getParameterCount()]; args[0]=player; args[1]=packet;
                for(int i=2;i<args.length;i++) args[i]=Boolean.FALSE; method.invoke(manager,args); break;
            }
        } catch (ReflectiveOperationException ignored) { /* ProtocolLib absence must not break replay playback. */ }
    }
}
