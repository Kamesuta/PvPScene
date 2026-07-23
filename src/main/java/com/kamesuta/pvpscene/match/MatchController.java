package com.kamesuta.pvpscene.match;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import com.kamesuta.pvpscene.bot.BotDirector;
import com.kamesuta.pvpscene.replay.ReplayService;

/**
 * 試合ライフサイクルの状態機械.
 *
 * <p>複数セッションを同時に進行できる。セッション名 (任意の文字列・コマブロにハードコード想定) を
 * キーに {@link MatchSession} を管理する。{@code start} で名付け、{@code stop} で同名を指定して閉じる。
 *
 * <p>同名セッションの {@code start} は <b>エラー</b> になる。これによりコマブロの条件付きチェーン
 * (conditional) が失敗し、意図せぬ上書きを検知できる。
 *
 * <pre>
 *           start                        stop
 *  IDLE ──────────────► RECORDING ────────────► PLAYING ─► IDLE
 *   ▲                      │                       │
 *   │                      └─ 空録画なら保存スキップ ┘
 *   └────────────────── (Bot 撮影完了 or タイムアウト) ──┘
 * </pre>
 */
public final class MatchController {

    /** 試合状態。 */
    public enum State {
        IDLE,
        RECORDING,
        PLAYING
    }

    /** 1セッションの情報。 */
    public record MatchSession(String name, String replayId, State state) {
    }

    /** コマンド実行結果 (フィードバック用)。 */
    public record Result(boolean success, String message) {
        public static Result ok(String message) {
            return new Result(true, message);
        }

        public static Result fail(String message) {
            return new Result(false, message);
        }
    }

    private final ReplayService replayService;
    private final BotDirector botDirector;

    /** セッション名 → セッション。 */
    private final Map<String, MatchSession> sessions = new LinkedHashMap<>();

    public MatchController(ReplayService replayService, BotDirector botDirector) {
        this.replayService = replayService;
        this.botDirector = botDirector;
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
     * @param selector 対象セレクター文字列 (例: {@code @a[distance=..5]})
     */
    public Result start(CommandSender sender, String name, String selector) {
        if (name == null || name.isBlank()) {
            return Result.fail("セッション名を指定してください。");
        }
        if (sessions.containsKey(name)) {
            // コマブロの条件付きチェーンを失敗させるため、明確にエラーにする
            return Result.fail("セッション '" + name + "' は既に存在します (state="
                    + sessions.get(name).state() + ")。先に /pvpscene stop " + name + " してください。");
        }
        if (!replayService.isAvailable()) {
            return Result.fail("AdvancedReplay がロードされていません。plugins/ に AdvancedReplay.jar と ProtocolLib.jar が必要です。");
        }
        if (selector == null || selector.isBlank()) {
            return Result.fail("録画対象を指定してください (例: /pvpscene start " + name + " @a[distance=..5])。");
        }

        List<Player> players;
        try {
            players = selectPlayers(sender, selector);
        } catch (IllegalArgumentException e) {
            return Result.fail("セレクターが不正です: " + selector + " (" + e.getMessage() + ")");
        }
        if (players.isEmpty()) {
            return Result.fail("録画対象プレイヤーが見つかりません: " + selector);
        }

        String replayId = replayService.start(players);
        if (replayId == null) {
            return Result.fail("録画の開始に失敗しました。ログを確認してください。");
        }

        sessions.put(name, new MatchSession(name, replayId, State.RECORDING));

        // Bot にスタンバイ通知 (任意・未接続でも継続)
        Player bot = botDirector.findBot();
        if (bot != null) {
            botDirector.notifyRecordStart(bot, name, replayId);
        }

        return Result.ok("録画を開始しました: session=" + name + " id=" + replayId
                + " players=" + players.size()
                + " selector=" + selector
                + (bot == null ? " (bot 未接続・スキップ)" : ""));
    }

    /**
     * 指定セッションの録画を停止 + 保存し、Bot に再生・撮影を指示する.
     *
     * @param name 停止対象セッション名 (必須)
     */
    public Result stop(String name) {
        if (name == null || name.isBlank()) {
            return Result.fail("停止するセッション名を指定してください。");
        }
        MatchSession session = sessions.get(name);
        if (session == null) {
            return Result.fail("セッション '" + name + "' は存在しません。");
        }
        if (session.state() != State.RECORDING) {
            return Result.fail("セッション '" + name + "' は録画中ではありません (state=" + session.state() + ")。");
        }
        String replayId = session.replayId();

        boolean saved = replayService.stopAndSave(replayId);

        Player bot = botDirector.findBot();
        if (!saved) {
            // 空録画などで保存されなかった → 再生もしない。セッション破棄。
            sessions.remove(name);
            return Result.ok("録画を停止しましたが、アクションがないため保存をスキップしました: session=" + name + " id=" + replayId);
        }
        if (bot == null) {
            // 保存はしたが Bot がいない → PLAYING には入らずセッション破棄。
            sessions.remove(name);
            return Result.ok("録画を保存しました: session=" + name + " id=" + replayId
                    + " (bot 未接続のため再生をスキップ)");
        }

        // Bot へ再生 + 撮影指示
        boolean playing = replayService.playTo(bot, replayId);
        if (!playing) {
            sessions.remove(name);
            return Result.fail("リプレイは保存しましたが再生開始に失敗しました: session=" + name + " id=" + replayId);
        }
        botDirector.requestCapture(bot, replayId, replayId);

        // M1 では再生完了検知未実装のため PLAYING を経由して即セッション破棄 (次試合をブロックしないため)。
        // M2 で ReplaySessionFinishEvent を実装したら PLAYING を保持するよう切り替える。
        sessions.remove(name);

        return Result.ok("録画を保存し、Bot へ再生・撮影を指示しました: session=" + name + " id=" + replayId + " bot=" + bot.getName());
    }

    /**
     * {@code name} のセッション状態を返す。name 未指定なら全一覧文字列。
     */
    public Result status(String name) {
        if (name != null && !name.isBlank()) {
            MatchSession s = sessions.get(name);
            if (s == null) {
                return Result.ok("セッション '" + name + "' は存在しません。");
            }
            return Result.ok(describe(s));
        }
        if (sessions.isEmpty()) {
            return Result.ok("セッションなし。");
        }
        StringBuilder sb = new StringBuilder();
        for (MatchSession s : sessions.values()) {
            if (sb.length() > 0) {
                sb.append(" | ");
            }
            sb.append(describe(s));
        }
        return Result.ok(sb.toString());
    }

    /** セッション一覧の短縮表示。 */
    public Result list() {
        if (sessions.isEmpty()) {
            return Result.ok("セッションなし。");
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
        return Result.ok(sb.toString());
    }

    // ---- helpers ----

    private static String describe(MatchSession s) {
        return s.name() + ":" + s.state() + "(" + s.replayId() + ")";
    }

    /**
     * セレクター (or プレイヤー名) を解決して Player のみを抽出する.
     *
     * @throws IllegalArgumentException セレクター構文が不正な場合。
     */
    private static List<Player> selectPlayers(CommandSender sender, String selector) {
        List<Player> players = new ArrayList<>();
        for (org.bukkit.entity.Entity e : Bukkit.selectEntities(sender, selector)) {
            if (e instanceof Player p) {
                players.add(p);
            }
        }
        return players;
    }
}
