package com.kamesuta.pvpscene;

import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import com.kamesuta.pvpscene.bot.BotDirector;
import com.kamesuta.pvpscene.command.PvPSceneCommand;
import com.kamesuta.pvpscene.config.PvPSceneConfig;
import com.kamesuta.pvpscene.match.MatchController;
import com.kamesuta.pvpscene.play.PlayController;
import com.kamesuta.pvpscene.replay.ReplayService;
import com.kamesuta.pvpscene.highlight.HighlightController;
import com.kamesuta.pvpscene.highlight.camera.CameraDefinition;
import com.kamesuta.pvpscene.highlight.camera.CameraDefinitionLoader;
import com.kamesuta.pvpscene.highlight.replay.CameraReplayHook;

import me.jumper251.replay.api.ReplayAPI;
import me.jumper251.replay.api.ReplaySessionFinishEvent;

/**
 * PvPScene プラグイン本体.
 *
 * <p>アリーナの試合を AdvancedReplay で自動録画し、試合終了後に Bot アカウント
 * (HeadlessMc 製マイクラクライアント) にリプレイを再生させてシネマティックに撮影する。
 *
 * <p>コンポーネント構成とデータフローは {@code spec/overview.md} 参照。
 *
 * <pre>
 *  PvPScene (本プラグイン)
 *   ├─ MatchController   試合ライフサイクル (コマンド起点)
 *   ├─ ReplayService     AdvancedReplay API のラッパ
 *   ├─ BotDirector       Bot への指示 (tellraw)
 *   └─ PvPSceneConfig    config.yml 読込
 * </pre>
 */
public final class PvPScene extends JavaPlugin {

    private PvPSceneConfig config;
    private ReplayService replayService;
    private BotDirector botDirector;
    private MatchController matchController;
    private PlayController playController;
    private HighlightController highlightController;
    private CameraDefinition cameraDefinition;
    private CameraReplayHook cameraReplayHook;
    private Listener cameraFinishListener;
    private boolean cameraHookRegistered;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        saveResource("camera-shots.yml", false);
        this.config = loadConfig0();
        this.cameraDefinition = loadCameraDefinition();

        this.replayService = new ReplayService(getLogger(), config.replayNamePrefix());
        this.botDirector = new BotDirector(getLogger(), config);
        this.matchController = new MatchController(replayService);
        this.playController = new PlayController(getLogger(), replayService);

        // 再生終了イベントリスナー (AdvancedReplay 有効時のみ。softdepend なので存在チェック必須)
        if (replayService.isAvailable()) {
            getServer().getPluginManager().registerEvents(playController, this);
            this.highlightController = new HighlightController(this, getLogger(), replayService, config, cameraDefinition);
            this.cameraReplayHook = new CameraReplayHook();
            try {
                ReplayAPI.getInstance().registerHook(cameraReplayHook);
                this.cameraHookRegistered = true;
                this.cameraFinishListener = new Listener() { };
                getServer().getPluginManager().registerEvent(ReplaySessionFinishEvent.class, cameraFinishListener,
                        EventPriority.MONITOR, (listener, event) -> {
                            if (event instanceof ReplaySessionFinishEvent finished && cameraReplayHook != null) {
                                cameraReplayHook.restore(finished.getPlayer());
                            }
                        }, this, true);
            } catch (Throwable error) {
                // Highlight generation can still run; only automatic camera attachment is unavailable.
                this.cameraHookRegistered = false;
                getLogger().warning("カメラHookを登録できませんでした。通常視点で再生します: " + error);
            }
        }

        // コマンド登録
        PvPSceneCommand executor = new PvPSceneCommand(matchController, playController, highlightController, this::reloadConfig0);
        if (getCommand("pvpscene") != null) {
            getCommand("pvpscene").setExecutor(executor);
            getCommand("pvpscene").setTabCompleter(executor);
        } else {
            getLogger().severe("plugin.yml に pvpscene コマンドが定義されていません。");
        }

        // AdvancedReplay の状態を起動時にログ
        if (replayService.isAvailable()) {
            getLogger().info("AdvancedReplay を検出しました。録画機能が利用可能です。");
        } else {
            getLogger().warning("AdvancedReplay が見つかりません。録画機能は無効です "
                    + "(softdepend: plugins/ に AdvancedReplay.jar + ProtocolLib.jar が必要)。");
        }

        getLogger().info("PvPScene enabled.");
    }

    @Override
    public void onDisable() {
        if (cameraReplayHook != null) {
            try {
                if (playController != null) {
                    for (PlayController.PlaySession session : playController.sessions()) {
                        cameraReplayHook.restore(getServer().getPlayer(session.watcher()));
                    }
                }
                ReplayAPI api = ReplayAPI.getInstance();
                if (cameraHookRegistered && api != null) {
                    api.unregisterHook(cameraReplayHook);
                }
            } catch (Throwable t) {
                getLogger().warning("カメラHookの解除で例外: " + t);
            } finally {
                cameraHookRegistered = false;
            }
        }
        // 進行中の録画があれば安全のため停止 (保存はしない)
        if (matchController != null) {
            for (MatchController.MatchSession s : matchController.sessions()) {
                if (s.state() == MatchController.State.RECORDING) {
                    getLogger().info("プラグイン無効化のため進行中の録画を停止します: session="
                            + s.name() + " id=" + s.replayId());
                    try {
                        replayService.stopAndSave(s.replayId());
                    } catch (Throwable t) {
                        getLogger().warning("無効化時の録画停止で例外 (session=" + s.name() + "): " + t);
                    }
                }
            }
        }
        getLogger().info("PvPScene disabled.");
    }

    /** config.yml を再読込し、各コンポーネントへ差し替える。 */
    private void reloadConfig0() {
        reloadConfig();
        this.config = loadConfig0();
        botDirector.setConfig(config);
        if (highlightController != null) {
            highlightController.setConfig(config);
            try {
                CameraDefinition candidate = loadCameraDefinition();
                this.cameraDefinition = candidate;
                highlightController.setCameraDefinition(candidate);
            } catch (IllegalArgumentException error) {
                getLogger().warning("camera-shots.yml が不正なため直前の定義を維持します: " + error.getMessage());
            }
        }
        // replayService (namePrefix) / MatchController は config に依存しないので差し替え不要。
        // prefix を変更した場合は再起動で反映される。
    }

    private PvPSceneConfig loadConfig0() {
        return new PvPSceneConfig(getConfig());
    }

    private CameraDefinition loadCameraDefinition() {
        return new CameraDefinitionLoader().load(new java.io.File(getDataFolder(), "camera-shots.yml"));
    }
}
