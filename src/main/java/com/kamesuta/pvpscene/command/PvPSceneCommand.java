package com.kamesuta.pvpscene.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import com.kamesuta.pvpscene.match.MatchController;
import com.kamesuta.pvpscene.play.PlayController;
import com.kamesuta.pvpscene.highlight.HighlightController;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * {@code /pvpscene} コマンドの実装.
 *
 * <p>第1引数で {@code record} (録画ライフサイクル) と {@code play} (再生ライフサイクル) に分岐する。
 *
 * <pre>
 * /pvpscene record start &lt;name&gt; &lt;selector...&gt;   セッション名を付けて試合録画を開始
 * /pvpscene record stop &lt;name&gt;                   指定セッションを停止 + 保存
 * /pvpscene record status [name]                  録画セッション状態 (省略時は全一覧)
 * /pvpscene record list                           録画中セッション一覧
 * /pvpscene play list                             保存済みリプレイ一覧
 * /pvpscene play start &lt;replayId&gt; [selector...]  リプレイを対象プレイヤーへ再生 (省略時は自分)
 * /pvpscene play stop [selector...]                対象プレイヤーの再生を停止 (省略時は自分)
 * /pvpscene play status [selector...]             再生状態 (省略時は全一覧)
 * /pvpscene highlight create <replayId>           ハイライトリプレイを非同期作成
 * /pvpscene highlight status [replayId]           ハイライト作成状態を表示
 * /pvpscene reload                                config.yml を再読込
 * </pre>
 *
 * <p>{@code record} 系: {@code name} は任意の文字列で、コマブロにハードコードすることを想定した一時セッション識別子。
 * {@code start} で名付け {@code stop} で同名を指定して閉じる。同名の {@code start} はエラーになり、
 * コマブロの条件付きチェーン (conditional) を失敗させる。{@code stop} は保存まで (Bot 再生はしない)。
 *
 * <p>{@code play} 系: 再生は watcher 個人単位。プレイヤー名またはセレクターで複数の watcher を指定できる。
 *
 * <p>権限 {@code pvpscene.admin} (デフォルト OP)。usage は plugin.yml 参照。
 */
public final class PvPSceneCommand implements CommandExecutor, TabCompleter {

    private static final List<String> TOP_COMMANDS =
            Arrays.asList("record", "play", "highlight", "reload");
    private static final List<String> HIGHLIGHT_SUBS = List.of("create", "status");
    private static final List<String> RECORD_SUBS =
            Arrays.asList("start", "stop", "status", "list");
    private static final List<String> PLAY_SUBS =
            Arrays.asList("list", "start", "stop", "status");

    private final MatchController recordController;
    private final PlayController playController;
    private final HighlightController highlightController;
    private final Runnable onReload;

    /**
     * @param recordController 録画ライフサイクル
     * @param playController   再生ライフサイクル
     * @param onReload         reload サブコマンドで呼ばれる config 再読込処理
     */
    public PvPSceneCommand(MatchController recordController,
                           PlayController playController,
                           Runnable onReload) {
        this(recordController, playController, null, onReload);
    }

    public PvPSceneCommand(MatchController recordController,
                           PlayController playController,
                           HighlightController highlightController,
                           Runnable onReload) {
        this.recordController = recordController;
        this.playController = playController;
        this.highlightController = highlightController;
        this.onReload = onReload;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command,
                             String label, String[] args) {
        if (args.length == 0) {
            usage(sender);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "record" -> handleRecord(sender, Arrays.copyOfRange(args, 1, args.length));
            case "play" -> handlePlay(sender, Arrays.copyOfRange(args, 1, args.length));
            case "highlight" -> handleHighlight(sender, Arrays.copyOfRange(args, 1, args.length));
            case "reload" -> {
                onReload.run();
                send(sender, "§aconfig.yml を再読込しました。");
            }
            default -> {
                send(sender, "§c不明なサブコマンド: " + args[0]);
                usage(sender);
            }
        }
        return true;
    }

    // ---- highlight ----

    private void handleHighlight(CommandSender sender, String[] a) {
        if (a.length == 0) {
            highlightUsage(sender);
            return;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "create" -> {
                if (a.length != 2) {
                    send(sender, "§c使い方: /pvpscene highlight create <replayId>");
                    return;
                }
                if (highlightController == null) {
                    send(sender, "§cハイライト機能を初期化できませんでした。");
                    return;
                }
                reply(sender, highlightController.create(sender, a[1]));
            }
            case "status" -> {
                if (a.length > 2) {
                    send(sender, "§c使い方: /pvpscene highlight status [replayId]");
                    return;
                }
                if (highlightController == null) {
                    send(sender, "§cハイライト機能を初期化できませんでした。");
                    return;
                }
                reply(sender, highlightController.status(a.length == 2 ? a[1] : null));
            }
            default -> highlightUsage(sender);
        }
    }

    // ---- record ----

    private void handleRecord(CommandSender sender, String[] a) {
        if (a.length == 0) {
            send(sender, "§7使い方: /pvpscene record <start <name> <selector...>|stop <name>|status [name]|list>");
            return;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "start" -> {
                if (a.length < 3) {
                    send(sender, "§c使い方: /pvpscene record start <name> <selector...>");
                    send(sender, "§7例: /pvpscene record start match001 @a[distance=..5]");
                    return;
                }
                String name = a[1];
                String selector = String.join(" ", Arrays.copyOfRange(a, 2, a.length));
                reply(sender, recordController.start(sender, name, selector));
            }
            case "stop" -> {
                if (a.length < 2) {
                    send(sender, "§c使い方: /pvpscene record stop <name>");
                    return;
                }
                reply(sender, recordController.stop(a[1]));
            }
            case "status" -> {
                String name = a.length >= 2 ? a[1] : null;
                reply(sender, recordController.status(name));
            }
            case "list" -> reply(sender, recordController.list());
            default -> send(sender, "§c不明な record サブコマンド: " + a[0]);
        }
    }

    // ---- play ----

    private void handlePlay(CommandSender sender, String[] a) {
        if (a.length == 0) {
            send(sender, "§7使い方: /pvpscene play <list|start <replayId> [selector...]|stop [selector...]|status [selector...]>");
            return;
        }
        try {
            switch (a[0].toLowerCase(Locale.ROOT)) {
            case "list" -> reply(sender, playController.list());
            case "start" -> {
                if (a.length < 2) {
                    send(sender, "§c使い方: /pvpscene play start <replayId> [selector...]");
                    return;
                }
                String replayId = a[1];
                if (a.length == 2) {
                    reply(sender, playController.start(sender, replayId, null));
                    return;
                }
                List<Player> watchers = selectPlayers(sender, a, 2);
                if (watchers.isEmpty()) {
                    send(sender, "§c再生対象プレイヤーが見つかりません: "
                            + String.join(" ", Arrays.copyOfRange(a, 2, a.length)));
                    return;
                }
                for (Player watcher : watchers) {
                    reply(sender, playController.start(sender, replayId, watcher));
                }
            }
            case "stop" -> {
                if (a.length < 2) {
                    reply(sender, playController.stop(sender, null));
                    return;
                }
                List<Player> watchers = selectPlayers(sender, a, 1);
                if (watchers.isEmpty()) {
                    send(sender, "§c停止対象プレイヤーが見つかりません: "
                            + String.join(" ", Arrays.copyOfRange(a, 1, a.length)));
                    return;
                }
                for (Player watcher : watchers) {
                    reply(sender, playController.stop(sender, watcher));
                }
            }
            case "status" -> {
                if (a.length < 2) {
                    reply(sender, playController.status(null));
                    return;
                }
                List<Player> watchers = selectPlayers(sender, a, 1);
                if (watchers.isEmpty()) {
                    send(sender, "§c確認対象プレイヤーが見つかりません: "
                            + String.join(" ", Arrays.copyOfRange(a, 1, a.length)));
                    return;
                }
                for (Player watcher : watchers) {
                    reply(sender, playController.status(watcher));
                }
            }
            default -> send(sender, "§c不明な play サブコマンド: " + a[0]);
            }
        } catch (IllegalArgumentException e) {
            send(sender, "§cプレイヤーセレクターが不正です: " + e.getMessage());
        }
    }

    // ---- tab complete ----

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command,
                                      String label, String[] args) {
        if (args.length == 1) {
            return filterPrefix(args[0], TOP_COMMANDS);
        }
        if (args.length == 2) {
            String top = args[0].toLowerCase(Locale.ROOT);
            if (top.equals("record")) {
                return filterPrefix(args[1], RECORD_SUBS);
            }
            if (top.equals("play")) {
                return filterPrefix(args[1], PLAY_SUBS);
            }
            if (top.equals("highlight")) {
                return filterPrefix(args[1], HIGHLIGHT_SUBS);
            }
            return List.of();
        }
        if (args.length == 3) {
            String top = args[0].toLowerCase(Locale.ROOT);
            String sub = args[1].toLowerCase(Locale.ROOT);
            // record stop/status の第3引数 = セッション名
            if (top.equals("record") && (sub.equals("stop") || sub.equals("status"))) {
                List<String> names = new ArrayList<>();
                for (MatchController.MatchSession s : recordController.sessions()) {
                    if (s.name().toLowerCase(Locale.ROOT).startsWith(args[2].toLowerCase(Locale.ROOT))) {
                        names.add(s.name());
                    }
                }
                return names;
            }
            // play start の第3引数 = 保存済みリプレイID
            if (top.equals("play") && sub.equals("start")) {
                return filterPrefix(args[2], playController.replayIds());
            }
            // highlight create/status の第3引数 = 保存済みリプレイID
            if (top.equals("highlight") && (sub.equals("create") || sub.equals("status"))) {
                return filterPrefix(args[2], playController.replayIds());
            }
            // play stop/status の第3引数以降 = プレイヤーセレクター
            if (top.equals("play") && (sub.equals("stop") || sub.equals("status"))) {
                return playerTargetSuggestions(args[2]);
            }
        }
        // record start の第4引数以降 = 録画対象プレイヤーセレクター
        if (args.length >= 4
                && args[0].equalsIgnoreCase("record")
                && args[1].equalsIgnoreCase("start")) {
            return playerTargetSuggestions(args[args.length - 1]);
        }
        // play start の第4引数以降 = 再生視点プレイヤーセレクター
        if (args.length >= 4
                && args[0].equalsIgnoreCase("play")
                && args[1].equalsIgnoreCase("start")) {
            return playerTargetSuggestions(args[args.length - 1]);
        }
        // play stop/status は複数セレクターを指定可能
        if (args.length >= 4
                && args[0].equalsIgnoreCase("play")
                && (args[1].equalsIgnoreCase("stop")
                    || args[1].equalsIgnoreCase("status"))) {
            return playerTargetSuggestions(args[args.length - 1]);
        }
        return List.of();
    }

    // ---- helpers ----

    private static void reply(CommandSender sender, CommandResult r) {
        send(sender, (r.success() ? "§a" : "§c") + r.message());
    }

    private static void usage(CommandSender sender) {
        send(sender, "使い方: /pvpscene <record ...|play ...|highlight <create <replayId>|status [replayId]>|reload>");
        send(sender, "§7record: start <name> <selector...> | stop <name> | status [name] | list");
        send(sender, "§7play: list | start <replayId> [selector...] | stop [selector...] | status [selector...]");
        send(sender, "§7highlight: create <replayId> | status [replayId]");
    }

    private static void highlightUsage(CommandSender sender) {
        send(sender, "§c使い方: /pvpscene highlight <create <replayId>|status [replayId]>");
    }

    private static List<String> filterPrefix(String prefix, List<String> source) {
        String p = prefix.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String s : source) {
            if (s.toLowerCase(Locale.ROOT).startsWith(p)) {
                matches.add(s);
            }
        }
        return matches;
    }

    private static List<String> playerTargetSuggestions(String prefix) {
        List<String> targets = new ArrayList<>(Arrays.asList("@a", "@p", "@s", "@r"));
        for (Player player : Bukkit.getOnlinePlayers()) {
            targets.add(player.getName());
        }
        return filterPrefix(prefix, targets);
    }

    private static List<Player> selectPlayers(CommandSender sender, String[] args, int fromIndex) {
        Map<UUID, Player> players = new LinkedHashMap<>();
        for (int i = fromIndex; i < args.length; i++) {
            for (org.bukkit.entity.Entity entity : Bukkit.selectEntities(sender, args[i])) {
                if (entity instanceof Player player) {
                    players.putIfAbsent(player.getUniqueId(), player);
                }
            }
        }
        return List.copyOf(players.values());
    }

    private static void send(CommandSender sender, String message) {
        sender.sendMessage(message);
    }
}
