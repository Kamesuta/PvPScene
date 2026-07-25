package com.kamesuta.pvpscene.play;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import com.kamesuta.pvpscene.command.CommandResult;
import com.kamesuta.pvpscene.replay.ReplayService;

import me.jumper251.replay.api.ReplaySessionFinishEvent;

/**
 * リプレイ再生ライフサイクル (play 系).
 *
 * <p>再生は watcher (再生視点プレイヤー) <b>個人単位</b> で管理する。
 * 同一 replayId を複数人に再生しても、それぞれ独立の再生として扱いグループ管理はしない。
 *
 * <p>権限モデル:
 * <ul>
 *   <li>{@code pvpscene.admin} (OP) は任意の watcher を指定可能</li>
 *   <li>一般権限は自分自身の視点のみ</li>
 *   <li>コンソール/RCON/コマブロは実行者が Player でないため watcher 引数が必須</li>
 * </ul>
 *
 * <p>再生終了は {@link ReplaySessionFinishEvent} で検知し、対応するセッションを破棄する。
 *
 * <pre>
 *         start (playReplay)            onFinish event / stop
 *  なし ─────────────────► PLAYING ──────────────────► なし
 * </pre>
 */
public final class PlayController implements Listener {

    /** 試合状態 (play 系は PLAYING のみ)。 */
    public enum State {
        PLAYING
    }

    /** 1再生セッションの情報 (watcher 個人単位)。 */
    public record PlaySession(String replayId, UUID watcher, State state) {
    }

    private final Logger logger;
    private final ReplayService replayService;

    /** watcher UUID → セッション (1プレイヤー1再生)。 */
    private final Map<UUID, PlaySession> sessions = new LinkedHashMap<>();

    public PlayController(Logger logger, ReplayService replayService) {
        this.logger = logger;
        this.replayService = replayService;
    }

    /** 全再生中セッション (読み取り専用)。 */
    public List<PlaySession> sessions() {
        return List.copyOf(sessions.values());
    }

    /** コマンド補完向けの保存済みリプレイID一覧。 */
    public List<String> replayIds() {
        return replayService.listReplays();
    }

    /** 指定 watcher のセッション。無ければ null。 */
    public PlaySession session(Player watcher) {
        return watcher == null ? null : sessions.get(watcher.getUniqueId());
    }

    /**
     * リプレイを再生する.
     *
     * @param sender   コマンド実行者 (権限チェックと watcher 解決の基準)
     * @param replayId 再生するリプレイID
     * @param watcher  再生視点プレイヤー。null の場合は sender が Player ならその人、
     *                 そうでなければエラー。admin 以外が他人を指定した場合もエラー。
     */
    public CommandResult start(org.bukkit.command.CommandSender sender, String replayId, Player watcher) {
        if (replayId == null || replayId.isBlank()) {
            return CommandResult.fail("再生するリプレイIDを指定してください。");
        }
        if (!replayService.isAvailable()) {
            return CommandResult.fail("AdvancedReplay がロードされていません。plugins/ に AdvancedReplay.jar と ProtocolLib.jar が必要です。");
        }

        // watcher 解決: 指定なければ sender 自身。sender が Player でなければエラー。
        Player target = watcher;
        boolean explicit = watcher != null;
        if (target == null) {
            if (!(sender instanceof Player p)) {
                return CommandResult.fail("再生視点プレイヤーを指定してください (コンソール/RCON/コマブロでは省略できません)。");
            }
            target = p;
        } else {
            // 他人指定は admin 権限が必要
            boolean isAdmin = sender.hasPermission("pvpscene.admin");
            boolean isSelf = (sender instanceof Player sp) && sp.getUniqueId().equals(target.getUniqueId());
            if (!isAdmin && !isSelf) {
                return CommandResult.fail("他のプレイヤーを再生視点にする権限がありません。");
            }
        }
        if (!target.isOnline()) {
            return CommandResult.fail("再生視点プレイヤーがオンラインではありません: " + target.getName());
        }
        if (!replayService.exists(replayId)) {
            return CommandResult.fail("リプレイが見つかりません: " + replayId
                    + " (/pvpscene play list で確認してください)。");
        }

        // AdvancedReplay は同一 watcher の playReplay を黙って無視する。そのため
        // PvPScene が管理している既存セッションは先に実際に停止する。停止できない
        // ときは状態の食い違いを避けて開始しない。
        PlaySession previous = sessions.get(target.getUniqueId());
        if (previous != null && !replayService.stopPlayback(target)) {
            return CommandResult.fail("既存のリプレイ再生を停止できませんでした: watcher="
                    + target.getName() + " id=" + previous.replayId());
        }
        if (previous != null) {
            sessions.remove(target.getUniqueId());
        }
        boolean playing = replayService.playTo(target, replayId);
        if (!playing) {
            return CommandResult.fail("リプレイの再生開始に失敗しました: id=" + replayId + " watcher=" + target.getName());
        }

        sessions.put(target.getUniqueId(), new PlaySession(replayId, target.getUniqueId(), State.PLAYING));

        return CommandResult.ok("リプレイを再生しました: id=" + replayId + " watcher=" + target.getName()
                + (explicit ? "" : " (自分視点)"));
    }

    /**
     * 指定 watcher の再生を停止する.
     *
     * @param sender  コマンド実行者 (権限チェック基準)
     * @param watcher 停止対象。null の場合は sender 自身。
     */
    public CommandResult stop(org.bukkit.command.CommandSender sender, Player watcher) {
        Player target = watcher;
        if (target == null) {
            if (!(sender instanceof Player p)) {
                return CommandResult.fail("停止するプレイヤーを指定してください (コンソール/RCON/コマブロでは省略できません)。");
            }
            target = p;
        } else {
            boolean isAdmin = sender.hasPermission("pvpscene.admin");
            boolean isSelf = (sender instanceof Player sp) && sp.getUniqueId().equals(target.getUniqueId());
            if (!isAdmin && !isSelf) {
                return CommandResult.fail("他のプレイヤーの再生を停止する権限がありません。");
            }
        }

        PlaySession s = sessions.get(target.getUniqueId());
        if (s == null) {
            return CommandResult.fail(target.getName() + " は再生中ではありません。");
        }
        // stopPlayback は Replayer.stop() を通じて AdvancedReplay の ReplaySession と
        // watcher の視点を復帰する。失敗時は状態を残し、再試行や自然終了イベントに委ねる。
        if (!replayService.stopPlayback(target)) {
            return CommandResult.fail("実際のリプレイ再生を停止できませんでした: watcher=" + target.getName()
                    + " id=" + s.replayId());
        }
        sessions.remove(target.getUniqueId());
        return CommandResult.ok("再生セッションを終了しました: watcher=" + target.getName() + " id=" + s.replayId());
    }

    /**
     * {@code watcher} の再生状態を返す。未指定なら全一覧文字列。
     */
    public CommandResult status(Player watcher) {
        if (watcher != null) {
            PlaySession s = sessions.get(watcher.getUniqueId());
            if (s == null) {
                return CommandResult.ok(watcher.getName() + " は再生中ではありません。");
            }
            return CommandResult.ok(describe(s));
        }
        if (sessions.isEmpty()) {
            return CommandResult.ok("再生中セッションなし。");
        }
        StringBuilder sb = new StringBuilder();
        for (PlaySession s : sessions.values()) {
            if (sb.length() > 0) {
                sb.append(" | ");
            }
            sb.append(describe(s));
        }
        return CommandResult.ok(sb.toString());
    }

    /** 保存済みリプレイ一覧。 */
    public CommandResult list() {
        List<String> ids = replayService.listReplays();
        if (ids.isEmpty()) {
            return CommandResult.ok("保存済みリプレイなし。");
        }
        return CommandResult.ok("(" + ids.size() + ") " + String.join(", ", ids));
    }

    /** 再生中セッション一覧の短縮表示。 */
    public CommandResult listPlaying() {
        if (sessions.isEmpty()) {
            return CommandResult.ok("再生中セッションなし。");
        }
        StringBuilder sb = new StringBuilder("(" + sessions.size() + ") ");
        boolean first = true;
        for (PlaySession s : sessions.values()) {
            if (!first) {
                sb.append(", ");
            }
            first = false;
            Player p = Bukkit.getPlayer(s.watcher());
            sb.append(s.replayId()).append("→").append(p != null ? p.getName() : s.watcher());
        }
        return CommandResult.ok(sb.toString());
    }

    // ---- helpers ----

    private static String describe(PlaySession s) {
        return s.replayId() + "→" + s.watcher() + ":" + s.state();
    }

    /**
     * 再生終了イベントでセッションを破棄する.
     *
     * <p>AdvancedReplay は softdepend のため、リスナー登録は AdvancedReplay 有効時のみ
     * (PvPScene.onEnable で判定して登録する)。
     */
    @EventHandler
    public void onFinish(ReplaySessionFinishEvent event) {
        Player watcher = event.getPlayer();
        if (watcher == null) {
            return;
        }
        PlaySession s = sessions.get(watcher.getUniqueId());
        // 同じ watcher が短時間に別リプレイを開始した場合、古い終了イベントで
        // 新しいPvPSceneセッションを消さない。イベントには replay が含まれるため
        // IDを照合してから除去する。
        if (s != null && event.getReplay() != null && s.replayId().equals(event.getReplay().getId())) {
            sessions.remove(watcher.getUniqueId());
            logger.info("リプレイ再生が終了しました: watcher=" + watcher.getName() + " id=" + s.replayId());
        }
    }
}
