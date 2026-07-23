package com.kamesuta.pvpscene.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import com.kamesuta.pvpscene.match.MatchController;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * {@code /pvpscene} コマンドの実装.
 *
 * <pre>
 * /pvpscene start &lt;name&gt; &lt;selector...&gt;   セッション名を付けて試合録画を開始
 * /pvpscene stop &lt;name&gt;                   指定セッションを停止+保存し Bot に再生・撮影を指示
 * /pvpscene status [name]                  セッション状態 (省略時は全一覧)
 * /pvpscene list                           セッション一覧
 * /pvpscene reload                         config.yml を再読込
 * </pre>
 *
 * <p>{@code name} は任意の文字列で、コマブロにハードコードすることを想定した一時セッション識別子。
 * {@code start} で名付け {@code stop} で同名を指定して閉じる。同名の {@code start} はエラーになり、
 * コマブロの条件付きチェーン (conditional) を失敗させる。
 *
 * <p>権限 {@code pvpscene.admin} (デフォルト OP)。usage は plugin.yml 参照。
 */
public final class PvPSceneCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS =
            Arrays.asList("start", "stop", "status", "list", "reload");

    private final MatchController controller;
    private final Runnable onReload;

    /**
     * @param controller 試合ライフサイクル
     * @param onReload   reload サブコマンドで呼ばれる config 再読込処理
     */
    public PvPSceneCommand(MatchController controller, Runnable onReload) {
        this.controller = controller;
        this.onReload = onReload;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command,
                             String label, String[] args) {
        if (args.length == 0) {
            send(sender, "使い方: /pvpscene <start <name> <selector...>|stop <name>|status [name]|list|reload>");
            send(sender, "§7例: /pvpscene start match001 @a[distance=..5]");
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "start" -> {
                if (args.length < 3) {
                    send(sender, "§c使い方: /pvpscene start <name> <selector...>");
                    send(sender, "§7例: /pvpscene start match001 @a[distance=..5]");
                    return true;
                }
                String name = args[1];
                // セレクターはスペースを含みうるので第3引数以降を結合する
                String selector = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                MatchController.Result r = controller.start(sender, name, selector);
                send(sender, (r.success() ? "§a" : "§c") + r.message());
            }
            case "stop" -> {
                if (args.length < 2) {
                    send(sender, "§c使い方: /pvpscene stop <name>");
                    return true;
                }
                MatchController.Result r = controller.stop(args[1]);
                send(sender, (r.success() ? "§a" : "§c") + r.message());
            }
            case "status" -> {
                // status はセッション名を省略すると全一覧
                String name = args.length >= 2 ? args[1] : null;
                MatchController.Result r = controller.status(name);
                send(sender, "§7" + r.message());
            }
            case "list" -> {
                MatchController.Result r = controller.list();
                send(sender, "§7" + r.message());
            }
            case "reload" -> {
                onReload.run();
                send(sender, "§aconfig.yml を再読込しました。");
            }
            default -> {
                send(sender, "§c不明なサブコマンド: " + args[0]);
                send(sender, "使い方: /pvpscene <start <name> <selector...>|stop <name>|status [name]|list|reload>");
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command,
                                      String label, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> matches = new ArrayList<>();
            for (String sub : SUBCOMMANDS) {
                if (sub.startsWith(prefix)) {
                    matches.add(sub);
                }
            }
            return matches;
        }
        // stop/status の第2引数でセッション名を補完
        if (args.length == 2 && (args[0].equalsIgnoreCase("stop") || args[0].equalsIgnoreCase("status"))) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            List<String> matches = new ArrayList<>();
            for (MatchController.MatchSession s : controller.sessions()) {
                if (s.name().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    matches.add(s.name());
                }
            }
            return matches;
        }
        // start の第2引数 (name) は自由入力 → 補完なし
        return List.of();
    }

    private static void send(CommandSender sender, String message) {
        sender.sendMessage(message);
    }
}
