package com.kamesuta.pvpscene.command;

/**
 * コマンド実行結果 (フィードバック用の success + message).
 *
 * <p>{@link com.kamesuta.pvpscene.match.MatchController} と
 * {@link com.kamesuta.pvpscene.play.PlayController} の両方から返される共通型。
 */
public record CommandResult(boolean success, String message) {

    public static CommandResult ok(String message) {
        return new CommandResult(true, message);
    }

    public static CommandResult fail(String message) {
        return new CommandResult(false, message);
    }
}
