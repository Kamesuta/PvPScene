package com.kamesuta.pvpscene.highlight;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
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

/** Asynchronous conversion of a saved AdvancedReplay recording into a PvPScene highlight. */
public final class HighlightController implements AutoCloseable {
    private static final Pattern SAFE_REPLAY_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");
    private static final long SAVE_CONFIRM_TIMEOUT_MILLIS = 10_000;
    private static final long SAVE_CONFIRM_INTERVAL_MILLIS = 50;

    public enum State { LOADING, ANALYZING, COMPOSING, SAVING, COMPLETED, FAILED }

    /** A terminal job remains available to {@code highlight status} until the plugin is reloaded. */
    public record Job(String replayId, String outputId, State state, String detail,
                      int startTick, int endTick, double score) { }

    private final JavaPlugin plugin;
    private final Logger logger;
    private final ReplayService replayService;
    private final ReplayAnalyzer analyzer;
    private final CameraDirector director;
    private final HighlightReplayComposer composer;
    private final ExecutorService worker;
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile PvPSceneConfig config;

    public HighlightController(JavaPlugin plugin, Logger logger, ReplayService replayService,
                               PvPSceneConfig config) {
        this(plugin, logger, replayService, config, new ReplayAnalyzer(), new CameraDirector(),
                new HighlightReplayComposer(), Executors.newSingleThreadExecutor(r -> {
                    Thread thread = new Thread(r, "PvPScene-highlight");
                    thread.setDaemon(true);
                    return thread;
                }));
    }

    HighlightController(JavaPlugin plugin, Logger logger, ReplayService replayService, PvPSceneConfig config,
                        ReplayAnalyzer analyzer, CameraDirector director, HighlightReplayComposer composer,
                        ExecutorService worker) {
        this.plugin = plugin;
        this.logger = logger;
        this.replayService = replayService;
        this.config = config;
        this.analyzer = analyzer;
        this.director = director;
        this.composer = composer;
        this.worker = worker;
    }

    public void setConfig(PvPSceneConfig config) {
        this.config = config;
    }

    public CommandResult create(CommandSender sender, String replayId) {
        if (replayId == null || replayId.isBlank()) return CommandResult.fail("変換するリプレイIDを指定してください。");
        if (!isSafeReplayId(replayId)) {
            return CommandResult.fail("リプレイIDが不正です。英数字、'.'、'_'、'-' のみ使用できます（最大128文字）。");
        }
        if (closed.get()) return CommandResult.fail("ハイライト機能は停止中です。");
        if (!replayService.isAvailable()) return CommandResult.fail("AdvancedReplay がロードされていません。");
        String outputId = replayId + "_highlight";
        if (jobs.containsKey(outputId)) return CommandResult.fail("このハイライトは既に処理中または完了しています: " + outputId);

        Job loading = new Job(replayId, outputId, State.LOADING, "入力と出力を確認中", -1, -1, 0);
        if (jobs.putIfAbsent(outputId, loading) != null) return CommandResult.fail("このハイライトは既に処理中です: " + outputId);
        try {
            // ReplaySaver implementations may perform filesystem/database I/O in exists().
            worker.execute(() -> beginLoad(sender, replayId, outputId));
        } catch (RejectedExecutionException error) {
            fail(outputId, "プラグイン停止により中断", error, null);
            return CommandResult.fail("ハイライト機能は停止中です。");
        }
        return CommandResult.ok("ハイライト変換を開始しました: " + replayId + " → " + outputId);
    }

    private void beginLoad(CommandSender sender, String replayId, String outputId) {
        try {
            if (closed.get()) {
                fail(outputId, "プラグイン停止により中断", null, null);
                return;
            }
            if (!replayService.exists(replayId)) {
                fail(outputId, "リプレイが見つかりません: " + replayId, null, sender);
                return;
            }
            if (replayService.exists(outputId)) {
                fail(outputId, "出力リプレイが既に存在します（上書きしません）", null, sender);
                return;
            }
            update(outputId, State.LOADING, "ロード中", -1, -1, 0);
            ReplaySaver.load(replayId, replay -> {
                if (closed.get()) {
                    fail(outputId, "プラグイン停止により中断", null, null);
                    return;
                }
                try {
                    worker.execute(() -> process(sender, replay, outputId));
                } catch (RejectedExecutionException error) {
                    fail(outputId, "プラグイン停止により中断", error, null);
                }
            });
        } catch (Throwable error) {
            fail(outputId, "ロード開始失敗", error, sender);
        }
    }

    public CommandResult status(String replayId) {
        if (replayId != null && !replayId.isBlank()) {
            if (!isSafeReplayId(replayId)) return CommandResult.fail("リプレイIDが不正です。");
            String outputId = replayId.endsWith("_highlight") ? replayId : replayId + "_highlight";
            Job job = jobs.get(outputId);
            return job == null ? CommandResult.ok("ハイライトジョブはありません: " + outputId) : CommandResult.ok(describe(job));
        }
        if (jobs.isEmpty()) return CommandResult.ok("ハイライトジョブなし。");
        return CommandResult.ok(String.join(" | ", jobs.values().stream().map(HighlightController::describe).toList()));
    }

    public Map<String, Job> jobs() {
        return Map.copyOf(new LinkedHashMap<>(jobs));
    }

    private void process(CommandSender sender, Replay source, String outputId) {
        if (closed.get()) {
            fail(outputId, "プラグイン停止により中断", null, null);
            return;
        }
        if (source == null || source.getData() == null) {
            fail(outputId, "リプレイデータが空です", null, sender);
            return;
        }
        try {
            PvPSceneConfig jobConfig = config;
            update(outputId, State.ANALYZING, "戦闘を解析中", -1, -1, 0);
            ReplayAnalysis analysis = analyzer.analyze(source.getData(),
                    jobConfig.highlightDurationTicks(), jobConfig.highlightMinimumDurationTicks());
            HighlightSelection selection = analysis.selection();
            if (!selection.selected()) {
                fail(outputId, selection.status().name(), null, sender);
                return;
            }
            update(outputId, State.COMPOSING, "カメラを構成中", selection.startTick(), selection.endTick(), selection.score());
            CameraPlan camera = director.compose(source.getId(), selection, analysis.playerTracks(),
                    jobConfig.highlightMinimumShots(), jobConfig.highlightMaximumShots());
            Replay output = composer.compose(outputId, source, selection.startTick(), selection.endTick(), camera);
            update(outputId, State.SAVING, "保存中", selection.startTick(), selection.endTick(), selection.score());
            // A file/database may have appeared since create() performed its first check.
            if (replayService.exists(outputId)) {
                fail(outputId, "出力リプレイが保存前に作成されました（上書きしません）", null, sender);
                return;
            }
            if (closed.get()) {
                fail(outputId, "プラグイン停止により中断", null, null);
                return;
            }
            ReplaySaver.save(output);
            if (!awaitSaved(outputId)) {
                fail(outputId, "保存完了を確認できませんでした", null, sender);
                return;
            }
            update(outputId, State.COMPLETED, "完了", selection.startTick(), selection.endTick(), selection.score());
            String shots = String.join(",", camera.shots().stream().map(shot -> shot.type().name()).toList());
            logger.info("Highlight completed: input=" + source.getId() + " output=" + outputId
                    + " range=" + selection.startTick() + ".." + selection.endTick() + " score=" + selection.score()
                    + " shots=" + shots + " collisionFallbacks=0");
            notify(sender, "§aハイライトを保存しました: " + outputId + " (" + selection.startTick() + ".." + selection.endTick() + ")");
        } catch (Throwable error) {
            fail(outputId, "変換失敗", error, sender);
        }
    }

    private void update(String outputId, State state, String detail, int start, int end, double score) {
        Job old = jobs.get(outputId);
        if (old != null) jobs.put(outputId, new Job(old.replayId(), outputId, state, detail, start, end, score));
    }

    private void fail(String outputId, String detail, Throwable error, CommandSender sender) {
        Job old = jobs.get(outputId);
        if (old != null) jobs.put(outputId, new Job(old.replayId(), outputId, State.FAILED, detail, old.startTick(), old.endTick(), old.score()));
        if (error != null) logger.warning("Highlight failed: output=" + outputId + " detail=" + detail + " error=" + error);
        else logger.warning("Highlight failed: output=" + outputId + " detail=" + detail);
        notify(sender, "§cハイライト変換に失敗しました: " + outputId + " (" + detail + ")");
    }

    private void notify(CommandSender sender, String message) {
        if (sender == null || closed.get()) return;
        Runnable send = () -> sender.sendMessage(message);
        try {
            if (Bukkit.isPrimaryThread()) send.run(); else Bukkit.getScheduler().runTask(plugin, send);
        } catch (IllegalStateException ignored) {
            // The scheduler rejects tasks while the plugin/server is shutting down.
        }
    }

    private boolean awaitSaved(String outputId) {
        long deadline = System.nanoTime() + SAVE_CONFIRM_TIMEOUT_MILLIS * 1_000_000L;
        while (!closed.get() && System.nanoTime() < deadline) {
            if (replayService.exists(outputId)) return true;
            try {
                Thread.sleep(SAVE_CONFIRM_INTERVAL_MILLIS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    static boolean isSafeReplayId(String replayId) {
        return replayId != null && SAFE_REPLAY_ID.matcher(replayId).matches()
                && !replayId.equals(".") && !replayId.equals("..");
    }

    private static String describe(Job job) {
        String range = job.startTick() < 0 ? "" : " range=" + job.startTick() + ".." + job.endTick() + " score=" + job.score();
        return job.outputId() + ":" + job.state() + " (" + job.detail() + ")" + range;
    }

    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        worker.shutdownNow();
        jobs.replaceAll((outputId, job) -> switch (job.state()) {
            case COMPLETED, FAILED -> job;
            default -> new Job(job.replayId(), outputId, State.FAILED,
                    "プラグイン停止により中断", job.startTick(), job.endTick(), job.score());
        });
    }
}
