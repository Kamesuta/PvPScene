package com.kamesuta.pvpscene.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import com.kamesuta.pvpscene.match.MatchController;
import com.kamesuta.pvpscene.play.PlayController;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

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
 * /pvpscene play start &lt;replayId&gt; [player]       リプレイを再生 (player 省略時は自分、admin は他人指定可)
 * /pvpscene play stop [player]                    再生を停止 (省略時は自分)
 * /pvpscene play status [player]                  再生状態 (省略時は全一覧)
 * /pvpscene reload                                config.yml を再読込
 * </pre>
 *
 * <p>{@code record} 系: {@code name} は任意の文字列で、コマブロにハードコードすることを想定した一時セッション識別子。
 * {@code start} で名付け {@code stop} で同名を指定して閉じる。同名の {@code start} はエラーになり、
 * コマブロの条件付きチェーン (conditional) を失敗させる。{@code stop} は保存まで (Bot 再生はしない)。
 *
 * <p>{@code play} 系: 再生は watcher 個人単位。{@code player} の明示指定は {@code pvpscene.admin} 権限が必要
 * (一般は自分視点のみ)。コンソール/RCON/コマブロは実行者が Player でないため {@code player} 引数が必須。
 *
 * <p>権限 {@code pvpscene.admin} (デフォルト OP)。usage は plugin.yml 参照。
 */
public final class PvPSceneCommand implements CommandExecutor, TabCompleter {

    private static final List<String> TOP_COMMANDS =
            Arrays.asList("record", "play", "reload");
    private static final List<String> RECORD_SUBS =
            Arrays.asList("start", "stop", "status", "list");
    private static final List<String> PLAY_SUBS =
            Arrays.asList("list", "start", "stop", "status");

    private final MatchController recordController;
    private final PlayController playController;
    private final Runnable onReload;

    /**
     * @param recordController 録画ライフサイクル
     * @param playController   再生ライフサイクル
     * @param onReload         reload サブコマンドで呼ばれる config 再読込処理
     */
    public PvPSceneCommand(MatchController recordController,
                           PlayController playController,
                           Runnable onReload) {
        this.recordController = recordController;
        this.playController = playController;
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
            send(sender, "§7使い方: /pvpscene play <list|start <replayId> [player]|stop [player]|status [player]>");
            return;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "list" -> reply(sender, playController.list());
            case "start" -> {
                if (a.length < 2) {
                    send(sender, "§c使い方: /pvpscene play start <replayId> [player]");
                    return;
                }
                String replayId = a[1];
                Player watcher = a.length >= 3 ? Bukkit.getPlayerExact(a[2]) : null;
                if (a.length >= 3 && watcher == null) {
                    send(sender, "§cプレイヤーが見つかりません: " + a[2]);
                    return;
                }
                reply(sender, playController.start(sender, replayId, watcher));
            }
            case "stop" -> {
                Player watcher = a.length >= 2 ? Bukkit.getPlayerExact(a[1]) : null;
                if (a.length >= 2 && watcher == null) {
                    send(sender, "§cプレイヤーが見つかりません: " + a[1]);
                    return;
                }
                reply(sender, playController.stop(sender, watcher));
            }
            case "status" -> {
                Player watcher = a.length >= 2 ? Bukkit.getPlayerExact(a[1]) : null;
                if (a.length >= 2 && watcher == null) {
                    send(sender, "§cプレイヤーが見つかりません: " + a[1]);
                    return;
                }
                reply(sender, playController.status(watcher));
            }
            default -> send(sender, "§c不明な play サブコマンド: " + a[0]);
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
            // play stop/status の第3引数 = プレイヤー名
            if (top.equals("play") && (sub.equals("stop") || sub.equals("status"))) {
                return onlinePlayerNames(args[2]);
            }
        }
        // play start の第4引数 = 再生視点プレイヤー名
        if (args.length == 4
                && args[0].equalsIgnoreCase("play")
                && args[1].equalsIgnoreCase("start")) {
            return onlinePlayerNames(args[3]);
        }
        return List.of();
    }

    // ---- helpers ----

    private static void reply(CommandSender sender, CommandResult r) {
        send(sender, (r.success() ? "§a" : "§c") + r.message());
    }

    private static void usage(CommandSender sender) {
        send(sender, "使い方: /pvpscene <record ...|play ...|reload>");
        send(sender, "§7record: start <name> <selector...> | stop <name> | status [name] | list");
        send(sender, "§7play: list | start <replayId> [player] | stop [player] | status [player]");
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

    private static List<String> onlinePlayerNames(String prefix) {
        List<String> names = new ArrayList<>();
        String p = prefix.toLowerCase(Locale.ROOT);
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getName().toLowerCase(Locale.ROOT).startsWith(p)) {
                names.add(player.getName());
            }
        }
        return names;
    }

    private static void send(CommandSender sender, String message) {
        sender.sendMessage(message);
    }
}
