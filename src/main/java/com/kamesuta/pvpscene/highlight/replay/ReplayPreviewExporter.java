package com.kamesuta.pvpscene.highlight.replay;

import java.io.FileInputStream;
import java.io.ObjectInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import java.lang.reflect.Field;

import com.kamesuta.pvpscene.highlight.analysis.CombatEvent;
import com.kamesuta.pvpscene.highlight.analysis.HighlightSelection;
import com.kamesuta.pvpscene.highlight.analysis.PlayerTrack;
import com.kamesuta.pvpscene.highlight.analysis.ReplayAnalysis;
import com.kamesuta.pvpscene.highlight.analysis.ReplayAnalyzer;

import me.jumper251.replay.replaysystem.data.ReplayData;
import me.jumper251.replay.ReplaySystem;
import org.bukkit.plugin.java.JavaPlugin;
import sun.misc.Unsafe;

/** Development CLI which converts AdvancedReplay's Java stream into browser-safe JSON. */
public final class ReplayPreviewExporter {
    private ReplayPreviewExporter() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            throw new IllegalArgumentException("usage: ReplayPreviewExporter <input.replay> <output.json>");
        }
        Path input = Path.of(args[0]).toAbsolutePath().normalize();
        Path output = Path.of(args[1]).toAbsolutePath().normalize();
        initialiseOfflineReplaySystem(output.getParent());
        ReplayData replay;
        try (ObjectInputStream stream = new ObjectInputStream(
                new GZIPInputStream(new FileInputStream(input.toFile())))) {
            replay = (ReplayData) stream.readObject();
        }
        ReplayAnalysis analysis = new ReplayAnalyzer().analyze(replay);
        Files.createDirectories(output.getParent());
        Files.writeString(output, toJson(input.getFileName().toString().replaceFirst("\\.replay$", ""), analysis),
                StandardCharsets.UTF_8);
        System.out.println("camera-editor replay written: " + output);
    }

    /**
     * AdvancedReplay's serialized ReplayQuality enum reads its language bundle during class
     * initialisation. The normal server singleton is unavailable to this development CLI, so
     * provide the smallest inert instance needed for getDataFolder().
     */
    private static void initialiseOfflineReplaySystem(Path dataFolder) throws Exception {
        Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Unsafe unsafe = (Unsafe) unsafeField.get(null);
        ReplaySystem replaySystem = (ReplaySystem) unsafe.allocateInstance(ReplaySystem.class);
        Field folder = JavaPlugin.class.getDeclaredField("dataFolder");
        unsafe.putObject(replaySystem, unsafe.objectFieldOffset(folder), dataFolder.toFile());
        ReplaySystem.instance = replaySystem;
    }

    static String toJson(String replayId, ReplayAnalysis analysis) {
        HighlightSelection selection = analysis.selection();
        StringBuilder out = new StringBuilder(256_000);
        out.append("{\n  \"schemaVersion\": 1,\n  \"replayId\": ").append(quote(replayId))
                .append(",\n  \"durationTicks\": ").append(analysis.durationTicks()).append(",\n");
        out.append("  \"selection\": {\"status\": ").append(quote(selection.status().name()))
                .append(", \"startTick\": ").append(selection.startTick())
                .append(", \"endTick\": ").append(selection.endTick())
                .append(", \"focusTick\": ").append(selection.focusTick()).append("},\n");
        Roles roles = roles(analysis);
        out.append("  \"roles\": {\"attacker\": ").append(quote(roles.attacker()))
                .append(", \"defender\": ").append(quote(roles.defender())).append("},\n");
        out.append("  \"players\": [\n");
        for (int playerIndex = 0; playerIndex < analysis.playerTracks().size(); playerIndex++) {
            PlayerTrack track = analysis.playerTracks().get(playerIndex);
            if (playerIndex > 0) out.append(",\n");
            out.append("    {\"id\": ").append(quote(track.player())).append(", \"samples\": [");
            List<PlayerTrack.PositionSample> samples = dense(track, analysis.durationTicks());
            for (int index = 0; index < samples.size(); index++) {
                if (index > 0) out.append(',');
                PlayerTrack.PositionSample sample = samples.get(index);
                out.append('[').append(sample.tick()).append(',')
                        .append(number(sample.x())).append(',').append(number(sample.y())).append(',')
                        .append(number(sample.z())).append(',').append(number(sample.yaw())).append(',')
                        .append(number(sample.pitch())).append(']');
            }
            out.append("]}");
        }
        out.append("\n  ],\n  \"events\": [");
        for (int index = 0; index < analysis.events().size(); index++) {
            if (index > 0) out.append(',');
            CombatEvent event = analysis.events().get(index);
            out.append("\n    {\"tick\": ").append(event.tick()).append(", \"type\": ")
                    .append(quote(event.type().name())).append(", \"subject\": ")
                    .append(event.subject().map(ReplayPreviewExporter::quote).orElse("null"))
                    .append(", \"magnitude\": ").append(number(event.magnitude())).append('}');
        }
        out.append("\n  ]\n}\n");
        return out.toString();
    }

    private static List<PlayerTrack.PositionSample> dense(PlayerTrack track, int duration) {
        List<PlayerTrack.PositionSample> result = new ArrayList<>(duration);
        if (track.samples().isEmpty()) return result;
        PlayerTrack.PositionSample held = track.samples().get(0);
        int cursor = 0;
        for (int tick = 0; tick < duration; tick++) {
            while (cursor < track.samples().size() && track.samples().get(cursor).tick() <= tick) {
                held = track.samples().get(cursor++);
            }
            result.add(new PlayerTrack.PositionSample(tick, held.x(), held.y(), held.z(), held.yaw(), held.pitch()));
        }
        return result;
    }

    private static Roles roles(ReplayAnalysis analysis) {
        List<String> names = analysis.playerTracks().stream().map(PlayerTrack::player).toList();
        String primary = names.isEmpty() ? "primary" : names.get(0);
        String secondary = names.size() < 2 ? primary : names.get(1);
        Optional<String> defender = analysis.selection().focusEvent().flatMap(CombatEvent::subject)
                .filter(names::contains);
        if (defender.isPresent()) {
            secondary = defender.get();
            String finalSecondary = secondary;
            primary = names.stream().filter(name -> !name.equals(finalSecondary)).findFirst().orElse(secondary);
        }
        return new Roles(primary, secondary);
    }

    private static String quote(String value) {
        if (value == null) return "null";
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r") + "\"";
    }

    private static String number(double value) {
        if (!Double.isFinite(value)) return "0";
        return Double.toString(value);
    }

    private record Roles(String attacker, String defender) {}
}
