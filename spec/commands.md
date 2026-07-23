# /pvpscene コマンド仕様

試合の開始/終了は **専用コマンド** で明示的に制御する (ユーザー決定)。
将来的にアリーナプラグインのイベントをフックする場合も、最終的にこのコマンドと同等の処理を呼ぶ設計にする。

## コマンド

権限 `pvpscene.admin` (デフォルト OP)。

| サブコマンド | 引数 | 動作 |
|---|---|---|
| `start` | `[arena]` | 試合録画を開始する。`arena` は識別子(任意)。現在のワールドのプレイヤー(config `replay.scope`)を録画対象にする。matchId を採番して返す。 |
| `stop` | — | 進行中の試合録画を停止 + 保存し、Bot に再生・撮影を指示する。 |
| `status` | — | 現在の録画状態 (IDLE / RECORDING) と直近の matchId を表示。 |
| `reload` | — | `config.yml` を再読み込み。 |

## 例

```
/pvpscene start arena1
/pvpscene stop
/pvpscene status
```

## 状態機械

```
            start                       stop
 IDLE ─────────────────► RECORDING ───────────► PLAYING ─► IDLE
  ▲                         │                      │
  │                         └─ (空録画なら保存スキップ)        │
  └──────────────────────────────────────────────────┘
                        (Bot 撮影完了 or タイムアウト)
```

- `MatchController` が単一の現在状態 (`IDLE` / `RECORDING` / `PLAYING`) を持つ。
  シンプルに「1アリーナ=1セッション」想定。複数同時試合対応は必要になったら拡張。
- `start` 受け付け時に `ReplayService.start(players)` を呼び、戻り値の replayId を保持。
- `stop` で `ReplayService.stopAndSave(replayId)` → `BotDirector.playTo(bot, replayId)`。

## 実装メモ

- `CommandExecutor` を `command/PvPSceneCommand.java` に置く。
- 引数のバリデーションとメッセージは MiniMessage で色付け。
- 二重 start / 未録画での stop は警告して弾く。
