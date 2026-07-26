package com.kamesuta.pvpscene.highlight;

import java.util.logging.Logger;
import java.util.regex.Pattern;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import com.kamesuta.pvpscene.command.CommandResult;
import com.kamesuta.pvpscene.config.PvPSceneConfig;
import com.kamesuta.pvpscene.highlight.analysis.HighlightSelection;
import com.kamesuta.pvpscene.highlight.analysis.ReplayAnalysis;
import com.kamesuta.pvpscene.highlight.analysis.ReplayAnalyzer;
import com.kamesuta.pvpscene.highlight.camera.CameraDirector;
import com.kamesuta.pvpscene.highlight.camera.CameraPlan;
import com.kamesuta.pvpscene.highlight.replay.HighlightReplayComposer;
import com.kamesuta.pvpscene.replay.ReplayService;

import me.jumper251.replay.filesystem.saving.ReplaySaver;
import me.jumper251.replay.replaysystem.Replay;

/** Converts a saved AdvancedReplay recording into a PvPScene highlight. */
public final class HighlightController {
    private static final Pattern SAFE_REPLAY_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");

    private final JavaPlugin plugin;
    private final Logger logger;
    private final ReplayService replayService;
    private final ReplayAnalyzer analyzer;
    private final CameraDirector director;
    private final HighlightReplayComposer composer;
    private volatile PvPSceneConfig config;

    public HighlightController(JavaPlugin plugin, Logger logger, ReplayService replayService,
                               PvPSceneConfig config) {
        this(plugin, logger, replayService, config, new ReplayAnalyzer(), new CameraDirector(),
                new HighlightReplayComposer());
    }

    HighlightController(JavaPlugin plugin, Logger logger, ReplayService replayService, PvPSceneConfig config,
                        ReplayAnalyzer analyzer, CameraDirector director, HighlightReplayComposer composer) {
        this.plugin = plugin;
        this.logger = logger;
        this.replayService = replayService;
        this.config = config;
        this.analyzer = analyzer;
        this.director = director;
        this.composer = composer;
    }

    public void setConfig(PvPSceneConfig config) {
        this.config = config;
    }

    public CommandResult create(CommandSender sender, String replayId, boolean force) {
        if (replayId == null || replayId.isBlank()) return CommandResult.fail("変換するリプレイIDを指定してください。");
        if (!isSafeReplayId(replayId)) {
            return CommandResult.fail("リプレイIDが不正です。英数字、'.'、'_'、'-' のみ使用できます（最大128文字）。");
        }
        if (!replayService.isAvailable()) return CommandResult.fail("AdvancedReplay がロードされていません。");

        String outputId = replayId + "_highlight";
        try {
            if (!replayService.exists(replayId)) return CommandResult.fail("リプレイが見つかりません: " + replayId);
            if (replayService.exists(outputId)) {
                if (!force) return CommandResult.fail("出力リプレイが既に存在します。上書きするには -f を指定してください: " + outputId);
                ReplaySaver.delete(outputId);
                if (replayService.exists(outputId)) return CommandResult.fail("既存の出力リプレイを削除できませんでした: " + outputId);
            }
            ReplaySaver.load(replayId, source -> process(sender, source, outputId));
            return CommandResult.ok("ハイライトを作成しています: " + replayId + " → " + outputId);
        } catch (Throwable error) {
            logger.warning("Highlight load failed: input=" + replayId + " error=" + error);
            return CommandResult.fail("ハイライトの作成を開始できませんでした: " + replayId);
        }
    }

    private void process(CommandSender sender, Replay source, String outputId) {
        if (source == null || source.getData() == null) {
            fail(sender, outputId, "リプレイデータが空です", null);
            return;
        }
        try {
            PvPSceneConfig currentConfig = config;
            ReplayAnalysis analysis = analyzer.analyze(source.getData(),
                    currentConfig.highlightDurationTicks(), currentConfig.highlightMinimumDurationTicks());
            HighlightSelection selection = analysis.selection();
            if (!selection.selected()) {
                fail(sender, outputId, selection.status().name(), null);
                return;
            }
            CameraPlan camera = director.compose(source.getId(), selection, analysis.playerTracks(),
                    currentConfig.highlightMinimumShots(), currentConfig.highlightMaximumShots());
            Replay output = composer.compose(outputId, source, selection.startTick(), selection.endTick(), camera);
            ReplaySaver.save(output);
            String shots = String.join(",", camera.shots().stream().map(shot -> shot.type().name()).toList());
            logger.info("Highlight completed: input=" + source.getId() + " output=" + outputId
                    + " range=" + selection.startTick() + ".." + selection.endTick() + " score=" + selection.score()
                    + " shots=" + shots + " collisionFallbacks=0");
            notify(sender, "§aハイライトを保存しました: " + outputId + " (" + selection.startTick() + ".." + selection.endTick() + ")");
        } catch (Throwable error) {
            fail(sender, outputId, "変換失敗", error);
        }
    }

    private void fail(CommandSender sender, String outputId, String detail, Throwable error) {
        if (error != null) logger.warning("Highlight failed: output=" + outputId + " detail=" + detail + " error=" + error);
        else logger.warning("Highlight failed: output=" + outputId + " detail=" + detail);
        notify(sender, "§cハイライト変換に失敗しました: " + outputId + " (" + detail + ")");
    }

    private void notify(CommandSender sender, String message) {
        if (sender == null) return;
        Runnable send = () -> sender.sendMessage(message);
        try {
            if (Bukkit.isPrimaryThread()) send.run(); else Bukkit.getScheduler().runTask(plugin, send);
        } catch (IllegalStateException ignored) {
            // The scheduler rejects tasks while the plugin/server is shutting down.
        }
    }

    static boolean isSafeReplayId(String replayId) {
        return replayId != null && SAFE_REPLAY_ID.matcher(replayId).matches()
                && !replayId.equals(".") && !replayId.equals("..");
    }
}
