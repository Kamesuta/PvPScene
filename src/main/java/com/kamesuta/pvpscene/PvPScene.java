package com.kamesuta.pvpscene;

import org.bukkit.plugin.java.JavaPlugin;

/**
 * PvPScene プラグイン本体.
 *
 * <p>アリーナの試合を AdvancedReplay で自動録画し、試合終了後に Bot アカウント
 * (HeadlessMc 製マイクラクライアント) にリプレイを再生させてシネマティックに撮影する。
 *
 * <p>詳細な設計は spec/ を参照。
 */
public final class PvPScene extends JavaPlugin {

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getLogger().info("PvPScene enabled.");
    }

    @Override
    public void onDisable() {
        getLogger().info("PvPScene disabled.");
    }
}
