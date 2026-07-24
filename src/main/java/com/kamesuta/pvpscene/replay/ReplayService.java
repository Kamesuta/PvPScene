package com.kamesuta.pvpscene.replay;

import java.util.List;
import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.jumper251.replay.api.ReplayAPI;
import me.jumper251.replay.filesystem.saving.ReplaySaver;
import me.jumper251.replay.replaysystem.Replay;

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
public final class ReplayService {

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
            ReplayAPI.getInstance().playReplay(id, bot);
            return true;
        } catch (Throwable t) {
            logger.severe("リプレイ再生で例外: " + t);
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
