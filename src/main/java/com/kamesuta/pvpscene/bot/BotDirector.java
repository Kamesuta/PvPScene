package com.kamesuta.pvpscene.bot;

import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import com.kamesuta.pvpscene.config.PvPSceneConfig;

/**
 * Bot (撮影クライアント) への指示を送るコンポーネント.
 *
 * <p>通信路はチャット系パケット (tellraw) のみ (ユーザー決定)。専用ソケット / Plugin Messaging は使わない。
 * Bot はサーバーに入っている1プレイヤーとして、チャットの {@code text} が
 * {@code command-marker} プレフィックスで始まるかで命令を判別する。
 *
 * <p>プロトコル詳細は {@code spec/bot-protocol.md} 参照。
 *
 * <p>視線制御・画面録画は Bot 側の責務。本クラスは「何を・どれくらい・どう」を送るだけ。
 */
public final class BotDirector {

    private final Logger logger;
    private PvPSceneConfig config;

    public BotDirector(Logger logger, PvPSceneConfig config) {
        this.logger = logger;
        this.config = config;
    }

    /** リロードで設定を差し替える。 */
    public void setConfig(PvPSceneConfig config) {
        this.config = config;
    }

    /** 設定された bot 名。Bot が接続しているかは {@link #findBot()} で判定する。 */
    public String botName() {
        return config.botName();
    }

    /** 接続中の bot プレイヤー。未接続なら null。 */
    public Player findBot() {
        return Bukkit.getPlayerExact(config.botName());
    }

    /**
     * 試合録画開始を Bot に通知する (スタンバイ用・任意).
     *
     * @return 送信した場合 true。Bot 未接続なら false。
     */
    public boolean notifyRecordStart(Player bot, String arenaId, String matchId) {
        if (bot == null || !bot.isOnline()) {
            return false;
        }
        String msg = config.botCommandMarker()
                + " RECORD_START arena=" + nullSafe(arenaId)
                + " matchId=" + matchId;
        sendRaw(bot, msg);
        return true;
    }

    /**
     * ハイライト撮影を Bot に指示する.
     *
     * <p>サーバー側は同時に {@code ReplayService.playTo(bot, replayId)} を呼んでおり、
     * Bot はリプレイ再生を見ながらカメラを動かす。
     *
     * @return 送信した場合 true。Bot 未接続なら false。
     */
    public boolean requestCapture(Player bot, String matchId, String replayId) {
        if (bot == null || !bot.isOnline()) {
            return false;
        }
        String msg = config.botCommandMarker()
                + " CAPTURE matchId=" + matchId
                + " replayId=" + replayId
                + " duration=" + config.cinematicDuration()
                + " mode=" + config.cinematicMode().name();
        sendRaw(bot, msg);
        return true;
    }

    /**
     * マーカー付きの生文字列を tellraw で Bot だけに送る.
     *
     * <p>{@code Bukkit.dispatchCommand} 経由で tellraw を実行する (JSON を組み立てず、
     * 単純な text を JSON の text フィールドに埋める)。
     */
    private void sendRaw(Player bot, String text) {
        // JSON として妥当な text-only メッセージを組み立てる
        String json = "{\"text\":\"" + escapeJson(text) + "\"}";
        String command = "tellraw " + bot.getName() + " " + json;
        if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)) {
            logger.warning("tellraw の実行に失敗しました: " + command);
        }
    }

    private static String nullSafe(String s) {
        return s == null ? "" : s;
    }

    private static String escapeJson(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }
}
