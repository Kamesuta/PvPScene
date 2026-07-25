package com.kamesuta.pvpscene.match;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import com.kamesuta.pvpscene.command.CommandResult;
import com.kamesuta.pvpscene.replay.ReplayService;

/**
 * 試合録画ライフサイクルの状態機械 (record 系).
 *
 * <p>複数セッションを同時に進行できる。セッション名 (任意の文字列・コマブロにハードコード想定) を
 * キーに {@link MatchSession} を管理する。{@code start} で名付け、{@code stop} で同名を指定して閉じる。
 *
 * <p>同名セッションの {@code start} は <b>エラー</b> になる。これによりコマブロの条件付きチェーン
 * (conditional) が失敗し、意図せぬ上書きを検知できる。
 *
 * <p>本クラスは録画の開始/停止+保存 までを担い、Bot への再生は行わない (再生は {@code play} 系 /
 * {@code PlayController} の責務)。{@code stop} は保存完了でセッションを破棄する。
 *
 * <pre>
 *           start                 stop (+保存)
 *  IDLE ──────────────► RECORDING ────────────► IDLE
 *                         │
 *                         └─ 空録画なら保存スキップして IDLE
 * </pre>
 */
public final class MatchController {

    /** 試合状態。 */
    public enum State {
        IDLE,
        RECORDING
    }

    /** 1セッションの情報。 */
    public record MatchSession(String name, String replayId, State state) {
    }

    private final ReplayService replayService;

    /** セッション名 → セッション。 */
    private final Map<String, MatchSession> sessions = new LinkedHashMap<>();

    public MatchController(ReplayService replayService) {
        this.replayService = replayService;
    }

    /** 全セッション (読み取り専用)。 */
    public List<MatchSession> sessions() {
        return List.copyOf(sessions.values());
    }

    /** 指定セッション。無ければ null。 */
    public MatchSession session(String name) {
        return sessions.get(name);
    }

    /**
     * 録画を開始する.
     *
     * <p>録画対象は {@code selector} を {@link Bukkit#selectEntities(CommandSender, String)} で解決し、
     * {@link Player} のみを抽出する。コンソール/RCON/コマブロいずれでも解決可能。
     *
     * <p>同名セッションが既に存在する場合はエラー (コマブロのチェーンを失敗させる)。
     *
     * @param sender   コマンド実行者 (セレクター解決の基準)
     * @param name     セッション名 (任意の文字列・一意キー)
     * @param selector 対象セレクター文字列。空白区切りで複数指定可能
     *                 (例: {@code PlayerA PlayerB})
     */
    public CommandResult start(CommandSender sender, String name, String selector) {
        if (name == null || name.isBlank()) {
            return CommandResult.fail("セッション名を指定してください。");
        }
        if (sessions.containsKey(name)) {
            // コマブロの条件付きチェーンを失敗させるため、明確にエラーにする
            return CommandResult.fail("セッション '" + name + "' は既に存在します (state="
                    + sessions.get(name).state() + ")。先に /pvpscene stop " + name + " してください。");
        }
        if (!replayService.isAvailable()) {
            return CommandResult.fail("AdvancedReplay がロードされていません。plugins/ に AdvancedReplay.jar と ProtocolLib.jar が必要です。");
        }
        if (selector == null || selector.isBlank()) {
            return CommandResult.fail("録画対象を指定してください (例: /pvpscene start " + name + " @a[distance=..5])。");
        }

        List<Player> players;
        try {
            players = selectPlayers(sender, selector);
        } catch (IllegalArgumentException e) {
            return CommandResult.fail("セレクターが不正です: " + selector + " (" + e.getMessage() + ")");
        }
        if (players.isEmpty()) {
            return CommandResult.fail("録画対象プレイヤーが見つかりません: " + selector);
        }

        String replayId = replayService.start(players);
        if (replayId == null) {
            return CommandResult.fail("録画の開始に失敗しました。ログを確認してください。");
        }

        sessions.put(name, new MatchSession(name, replayId, State.RECORDING));

        return CommandResult.ok("録画を開始しました: session=" + name + " id=" + replayId
                + " players=" + players.size()
                + " selector=" + selector);
    }

    /**
     * 指定セッションの録画を停止 + 保存する.
     *
     * <p>Bot への再生は行わない (再生は {@code /pvpscene play} 系の責務)。
     * 保存の成否にかかわらずセッションを破棄する。
     *
     * @param name 停止対象セッション名 (必須)
     */
    public CommandResult stop(String name) {
        if (name == null || name.isBlank()) {
            return CommandResult.fail("停止するセッション名を指定してください。");
        }
        MatchSession session = sessions.get(name);
        if (session == null) {
            return CommandResult.fail("セッション '" + name + "' は存在しません。");
        }
        if (session.state() != State.RECORDING) {
            return CommandResult.fail("セッション '" + name + "' は録画中ではありません (state=" + session.state() + ")。");
        }
        String replayId = session.replayId();

        boolean saved = replayService.stopAndSave(replayId);
        sessions.remove(name);

        if (!saved) {
            return CommandResult.ok("録画を停止しましたが、アクションがないため保存をスキップしました: session=" + name + " id=" + replayId);
        }
        return CommandResult.ok("録画を保存しました: session=" + name + " id=" + replayId
                + " (再生するには /pvpscene play start " + replayId + " [selector...])");
    }

    /**
     * {@code name} のセッション状態を返す。name 未指定なら全一覧文字列。
     */
    public CommandResult status(String name) {
        if (name != null && !name.isBlank()) {
            MatchSession s = sessions.get(name);
            if (s == null) {
                return CommandResult.ok("セッション '" + name + "' は存在しません。");
            }
            return CommandResult.ok(describe(s));
        }
        if (sessions.isEmpty()) {
            return CommandResult.ok("セッションなし。");
        }
        StringBuilder sb = new StringBuilder();
        for (MatchSession s : sessions.values()) {
            if (sb.length() > 0) {
                sb.append(" | ");
            }
            sb.append(describe(s));
        }
        return CommandResult.ok(sb.toString());
    }

    /** セッション一覧の短縮表示。 */
    public CommandResult list() {
        if (sessions.isEmpty()) {
            return CommandResult.ok("セッションなし。");
        }
        StringBuilder sb = new StringBuilder("(" + sessions.size() + ") ");
        boolean first = true;
        for (MatchSession s : sessions.values()) {
            if (!first) {
                sb.append(", ");
            }
            first = false;
            sb.append(s.name()).append("[").append(s.state()).append("]");
        }
        return CommandResult.ok(sb.toString());
    }

    // ---- helpers ----

    private static String describe(MatchSession s) {
        return s.name() + ":" + s.state() + "(" + s.replayId() + ")";
    }

    /**
     * セレクター (or プレイヤー名) を解決して Player のみを抽出する.
     * 空白区切りの各トークンを個別に解決し、同じプレイヤーは一度だけ返す。
     *
     * @throws IllegalArgumentException セレクター構文が不正な場合。
     */
    private static List<Player> selectPlayers(CommandSender sender, String selector) {
        List<Player> players = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (String target : selector.trim().split("\\s+")) {
            for (org.bukkit.entity.Entity e : Bukkit.selectEntities(sender, target)) {
                if (e instanceof Player p && seen.add(p.getUniqueId())) {
                    players.add(p);
                }
            }
        }
        return players;
    }
}
