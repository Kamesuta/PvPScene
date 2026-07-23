# AdvancedReplay API

参照元: [Jumper251/AdvancedReplay](https://github.com/Jumper251/AdvancedReplay) (clone してソース精査、バージョン 1.8.19)。
エントリポイント: `me.jumper251.replay.api.ReplayAPI`。

## 取得

```java
import me.jumper251.replay.api.ReplayAPI;

ReplayAPI api = ReplayAPI.getInstance();
```

`ReplayAPI` はシングルトン。AdvancedReplay が有効化済みなら即座に使える。
本プラグインは `softdepend: [AdvancedReplay]` 宣言済み。起動順序の問題を避けるため、最初のAPI呼び出し前に `Bukkit.getPluginManager().getPlugin("AdvancedReplay") != null` で存在確認する。

## 録画 (record)

```java
// 指定プレイヤー群を録画開始。name = リプレイID (保存名)
Replay replay = api.recordReplay("pvpscene_1719000000", players);

// オーバーロード
api.recordReplay(String name, CommandSender sender, List<Player> players);
api.recordReplay(String name, Player... players);   // players 省略で全オンライン
```

- 戻り値 `Replay` に `replay.getId()` で ID が取れる (name を省略した場合は自動採番)。
- 内部で `ReplayManager.activeReplays` に ID → Replay が登録される。

## 停止 + 保存 (stop)

```java
// name で停止。save=true でファイル/DBへ保存 (デフォルト saver = ファイル)
api.stopReplay("pvpscene_1719000000", true);

// 空録画をスキップしたい場合
api.stopReplay(name, true, true);  // ignoreEmpty=true → アクション0件なら保存しない
```

保存先は AdvancedReplay の `config.yml` (`saving_mode`) で FILE / MYSQL / S3 から選択。
本プラグインはデフォルト FILE を想定 (`run/plugins/AdvancedReplay/replays/`)。

## 再生 (Bot への再生)

```java
// watcher (Bot) の視点でリプレイを再生
api.playReplay("pvpscene_1719000000", botPlayer);
```

- `ReplaySaver.load(name, consumer)` で非同期ロード後、`replay.play(watcher)` を呼ぶ。
- 再生セッション (`ReplaySession`) が開始され、watcher は:
  - フライト許可 (`setAllowFlight(true)` / `setFlying(true)`)
  - インベントリ退避・クリア
  - (`ConfigManager.HIDE_PLAYERS` が true なら) 他プレイヤーを非表示
  - NPC として録画内容が再演されるのを ** spectator 的に視聴** する状態になる
- 進捗ジャンプ: `api.jumpToReplayTime(botPlayer, second)` で指定秒へスキップ可能。

## Hook (拡張ポイント)

```java
import me.jumper251.replay.api.IReplayHook;
import me.jumper251.replay.api.ReplaySessionFinishEvent;

api.registerHook(new IReplayHook() {
    @Override public void onRecord(Replay replay) { }
    @Override public void onStop(Replay replay) { }
    @Override public void onPlay(Replay replay) { }
    @Override public void onFinish(Replay replay) { }
});
```

- `onStop` で「録画終了 → Bot 再生」を自動連鎖させられる。
- `ReplaySessionFinishEvent` (Bukkit Event) もあるので、Bot の再生終了をイベントで検知可能。

## 注意点・既知の問題

1. **ProtocolLib 依存**: AdvancedReplay は ProtocolLib を hard-depend に要求する。
   `run/plugins/` に ProtocolLib.jar が必須 (配置済み)。
2. **ProtocolLib vs MC 1.21.11**: 現状 ProtocolLib 5.4.0 は 1.21.11 を「未テスト」と警告する。
   再生時の NPC 生成パス (`PacketNPC.getInfoAddPacket` → `WrappedGameProfile.getUUID`) で例外が発生することを env-verification.md に記録済み。
   **録画(record) は動くが、再生(play) で NPC が絡むと失敗する可能性がある。** M1 で実機検証し、必要なら ProtocolLib を更新 or パッチ。
3. **スレッド**: `playReplay` 内の `ReplaySaver.load` は非同期。ロード完了コールバックの中でメインスレッドに戻してから Bot へ tellraw すること。
4. **ID 衝突**: 同一 name で録画すると上書きされるので、タイムスタンプや UUID 接尾辞で一意にする。

## 参考実装スケッチ

```java
public final class ReplayService {
    private final ReplayAPI api = ReplayAPI.getInstance();

    public String start(List<Player> players) {
        String id = "pvpscene_" + System.currentTimeMillis();
        api.recordReplay(id, players);
        return id;
    }

    public void stopAndSave(String id) {
        api.stopReplay(id, true, true);
    }

    public void playTo(Player bot, String id) {
        if (!ReplaySaver.exists(id)) return;
        api.playReplay(id, bot);  // 非同期ロード後、bot 視点で再生
    }
}
```
