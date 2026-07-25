package com.kamesuta.pvpscene.replay;

import java.util.List;
import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.jumper251.replay.api.ReplayAPI;
import me.jumper251.replay.filesystem.saving.ReplaySaver;
import me.jumper251.replay.replaysystem.Replay;
import me.jumper251.replay.replaysystem.replaying.ReplayHelper;
import me.jumper251.replay.replaysystem.replaying.Replayer;

/**
 * AdvancedReplay API のラッパ.
 *
 * <p>録画の開始 / 停止+保存 / Bot への再生 をカプセル化する。
 * AdvancedReplay は {@code softdepend} なので、本クラスの全メソッドは
 * AdvancedReplay が未ロードの場合は安全に no-op / false を返す。
 *
 * <p>API の実シグネチャ (1.8.19 local ビルドで確認):
 * <ul>
 *   <li>{@link ReplayAPI#recordReplay(String, List)} → {@code Replay} を返す</li>
 *   <li>{@link ReplayAPI#stopReplay(String, boolean, boolean)} — 第3引数 ignoreEmpty</li>
 *   <li>{@link ReplayAPI#playReplay(String, Player)} — 非同期ロード後に watcher 視点で再生</li>
 *   <li>{@link ReplaySaver#exists(String)} static</li>
 * </ul>
 */
public class ReplayService {

    private final Logger logger;
    private final String namePrefix;

    public ReplayService(Logger logger, String namePrefix) {
        this.logger = logger;
        this.namePrefix = namePrefix;
    }

    /** AdvancedReplay が有効か。 */
    public boolean isAvailable() {
        return Bukkit.getPluginManager().getPlugin("AdvancedReplay") != null
                && ReplayAPI.getInstance() != null;
    }

    /**
     * 録画を開始する.
     *
     * @param players 録画対象プレイヤー (空だと AdvancedReplay が全オンラインを対象にする)
     * @return リプレイID (prefix_タイムスタンプ)。AdvancedReplay 無効なら null。
     */
    public String start(List<Player> players) {
        if (!isAvailable()) {
            logger.warning("AdvancedReplay が見つかりません。録画を開始できません。");
            return null;
        }
        String id = namePrefix + "_" + System.currentTimeMillis();
        try {
            Replay replay = ReplayAPI.getInstance().recordReplay(id, players);
            if (replay == null) {
                logger.warning("recordReplay が null を返しました。id=" + id);
                return null;
            }
            return replay.getId();
        } catch (Throwable t) {
            logger.severe("録画開始で例外: " + t);
            return null;
        }
    }

    /**
     * 録画を停止して保存する.
     *
     * @param id リプレイID
     * @return 保存された (ファイルが存在する) 場合 true。空録画でスキップ / 未保存なら false。
     */
    public boolean stopAndSave(String id) {
        if (!isAvailable()) {
            return false;
        }
        try {
            // ignoreEmpty=true: アクション0件なら保存しない
            ReplayAPI.getInstance().stopReplay(id, true, true);
            return ReplaySaver.exists(id);
        } catch (Throwable t) {
            logger.severe("録画停止で例外: " + t);
            return false;
        }
    }

    /**
     * Bot (watcher) の視点でリプレイを再生する.
     *
     * <p>{@code playReplay} は内部で非同期ロードする。Bot が未接続なら呼ばないこと。
     *
     * @return 再生を開始した (リプレイが存在した) 場合 true。
     */
    public boolean playTo(Player bot, String id) {
        if (!isAvailable()) {
            return false;
        }
        if (bot == null || !bot.isOnline()) {
            return false;
        }
        if (!ReplaySaver.exists(id)) {
            logger.warning("再生対象リプレイが存在しません: " + id);
            return false;
        }
        try {
            // ReplayAPI#playReplay は同一 watcher が再生中の場合に何もせず return
            // する。このケースを成功扱いにすると、呼出し側だけが別 replayId を
            // 記録して実際の映像と状態が食い違うため、明示的に拒否する。
            if (ReplayHelper.replaySessions.containsKey(bot.getName())) {
                logger.warning("再生視点プレイヤーは既にAdvancedReplay再生中です: watcher=" + bot.getName());
                return false;
            }
            ReplayAPI.getInstance().playReplay(id, bot);
            return true;
        } catch (Throwable t) {
            logger.severe("リプレイ再生で例外: " + t);
            return false;
        }
    }

    /**
     * watcher の実際のリプレイ再生を停止し、AdvancedReplay が保存していた視点・
     * インベントリ等を復帰する.
     *
     * <p>AdvancedReplay の公開 {@link ReplayAPI} には再生停止メソッドがないため、
     * 同プラグインが公開している watcher 名 → {@link Replayer} セッション表から
     * {@link Replayer#stop()} を呼ぶ。{@code stop()} はタスクの取消、NPC/Entity の
     * 破棄、ReplaySession の停止と watcher 復帰を一括で実施する。
     *
     * <p>Bukkit/AdvancedReplay の状態を操作するため、呼出し元は必ずメインスレッド
     * (コマンドまたは Bukkit イベント) でなければならない。
     *
     * @return 実セッションを見つけ、停止処理の呼出しに成功した場合 true
     */
    public boolean stopPlayback(Player watcher) {
        if (!isAvailable() || watcher == null || !watcher.isOnline()) {
            return false;
        }
        if (!Bukkit.isPrimaryThread()) {
            logger.warning("リプレイ停止がメインスレッド外から要求されました: watcher=" + watcher.getName());
            return false;
        }
        try {
            Replayer replayer = ReplayHelper.replaySessions.get(watcher.getName());
            if (replayer == null || replayer.getWatchingPlayer() == null
                    || !watcher.getUniqueId().equals(replayer.getWatchingPlayer().getUniqueId())) {
                logger.warning("停止対象のAdvancedReplayセッションが見つかりません: watcher=" + watcher.getName());
                return false;
            }
            replayer.stop();
            // Replayer.stop() → ReplaySession.stopSession() がここでセッション表を除去する。
            if (ReplayHelper.replaySessions.containsKey(watcher.getName())) {
                logger.warning("AdvancedReplayセッションの停止後もセッションが残っています: watcher=" + watcher.getName());
                return false;
            }
            return true;
        } catch (Throwable t) {
            logger.severe("リプレイ再生停止で例外: " + t);
            return false;
        }
    }

    /**
     * 保存済みリプレイのID一覧を返す (ディスク / DB / S3 いずれのバックエンドでも動作).
     *
     * @return リプレイIDのリスト。AdvancedReplay 無効時や例外時は空リスト。
     */
    public List<String> listReplays() {
        if (!isAvailable()) {
            return List.of();
        }
        try {
            return ReplaySaver.getReplays();
        } catch (Throwable t) {
            logger.warning("リプレイ一覧の取得で例外: " + t);
            return List.of();
        }
    }

    /** リプレイが保存されているか。 */
    public boolean exists(String id) {
        if (!isAvailable()) {
            return false;
        }
        try {
            return ReplaySaver.exists(id);
        } catch (Throwable t) {
            return false;
        }
    }
}
