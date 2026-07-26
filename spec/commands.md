# /pvpscene コマンド仕様

試合の録画 (record) と再生 (play) を **専用コマンド** で明示的に制御する。
将来的にアリーナプラグインのイベントをフックする場合も、最終的にこのコマンドと同等の処理を呼ぶ設計にする。

第1引数で `record` / `play` / `highlight` / `reload` に分岐する。record と play は **責務を完全に分離**:
record は録画の開始/停止+保存まで、play は保存済みリプレイの再生/停止まで。record stop が Bot 再生を兼ねることはない (再生は play 任せ)。

## 権限

`pvpscene.admin` (デフォルト OP)。

- record 系は admin 専用。
- play 系は watcher 個人単位。`player` 引数の明示指定 (他人を再生視点にする) には `pvpscene.admin` が必要。
  一般権限は自分視点のみ。コンソール/RCON/コマブロは実行者が Player でないため `player` 引数が必須。
- ハイライト生成系も admin 専用。変換は非同期で行われる。

## コマンド

### record 系 (録画ライフサイクル)

| サブコマンド | 引数 | 動作 |
|---|---|---|
| `record start` | `<name> <selector...>` | セッション名を付けて試合録画を開始。`name` は任意の文字列 (コマブロにハードコード想定の一時識別子)。`selector` は録画対象 (`@a[distance=..5]` 等のセレクター or プレイヤー名)。`Bukkit.selectEntities` で解決し Player のみ抽出。コンソール/RCON/コマブロいずれでも解決可能 (`give @a` と同パス)。 |
| `record stop` | `<name>` | 指定セッションの録画を停止 + 保存する。**Bot への再生はしない** (再生は `play` 系で明示)。 |
| `record status` | `[name]` | 録画セッション状態 (省略時は全一覧)。 |
| `record list` | — | 録画中セッション一覧 (短縮形 `name[STATE], ...`)。 |

> 同名 `record start` は **エラー** になる。コマブロの条件付きチェーン (conditional) を失敗させ、意図せぬ上書きを検知する。

### play 系 (再生ライフサイクル)

| サブコマンド | 引数 | 動作 |
|---|---|---|
| `play list` | — | 保存済みリプレイ一覧 (`ReplaySaver.getReplays()`。ディスク/DB/S3 いずれのバックエンドでも動作)。 |
| `play start` | `<replayId> [selector...]` | 指定したリプレイを対象プレイヤーへ再生。複数のプレイヤー名や `@a` などのセレクターを指定できる。対象省略時は自分。 |
| `play stop` | `[selector...]` | 対象プレイヤーの再生を停止。複数指定可能。対象省略時は自分。 |
| `play status` | `[selector...]` | 対象プレイヤーの再生状態。省略時は全一覧。 |

> 再生は **watcher 個人単位**。同一 replayId を複数人に再生しても、それぞれ独立の再生として扱いグループ管理はしない。

### highlight 系（自動抽出・カメラ付与）

| サブコマンド | 引数 | 動作 |
|---|---|---|
| `highlight create` | `<replayId> [-f]` | 元リプレイを解析し、最大約200 tickの戦闘ハイライトと `PvPSceneCam` を含む `<replayId>_highlight` を生成する。`-f` 指定時は同名出力を上書きする。元リプレイは変更しない。 |

出力IDがすでに存在する場合は `-f` なしでは拒否する。`-f` 指定時のみ既存の出力リプレイを削除してから保存する。
`replayId` は英数字で始まる最大128文字の識別子とし、英数字・`.`・`_`・`-` のみ許可する。
パス区切り、`..` 単体、制御文字や装飾コードは保存バックエンドへ渡す前に拒否する。

### 共通

| サブコマンド | 引数 | 動作 |
|---|---|---|
| `reload` | — | `config.yml` を再読込。 |

## 例

```
# 録画
/pvpscene record start match001 @a[distance=..5]
/pvpscene record start match001 @a
/pvpscene record stop match001
/pvpscene record status
/pvpscene record list

# 再生
/pvpscene play list
/pvpscene play start pvpscene_1784820398445 CinemaBot
/pvpscene play start pvpscene_1784820398445 @a[tag=spectator]
/pvpscene play stop CinemaBot
/pvpscene play status

# 自動ハイライト
/pvpscene highlight create pvp_sample1
/pvpscene highlight create pvp_sample1 -f  # 既存の pvp_sample1_highlight を上書き
```

> **録画対象はコマンドで毎回明示** (セレクター)。旧 `config.replay.scope` (WORLD/ALL フォールバック) は廃止した。

## 状態機械

### record 系 (`MatchController`)

```
          start                 stop (+保存)
 IDLE ──────────────► RECORDING ────────────► IDLE
                        │
                        └─ (空録画なら保存スキップして IDLE)
```

- セッション名 (任意文字列) をキーに複数同時録画可能。
- `stop` は保存の成否にかかわらずセッションを破棄。Bot 再生は行わない。

### play 系 (`PlayController`)

```
        start (playReplay)        onFinish event / stop
 なし ─────────────────► PLAYING ──────────────────► なし
```

- watcher (Player) 個人単位の Map で管理 (1プレイヤー1再生)。
- 再生終了は `ReplaySessionFinishEvent` (`getPlayer()` で watcher 取得) で検知して破棄。

### highlight 系 (`HighlightController`)

- `ReplaySaver.load` の完了コールバックで解析・カメラ構成・リプレイ合成・保存まで実行する。PvPScene側でジョブや状態は保持しない。
- 保存完了または失敗は送信者へ通知する。通知は必要に応じてBukkitメインスレッドへ戻す。
- `-f` 指定時は保存前に既存の `<replayId>_highlight` を削除する。
- 抽出窓、最小入力尺、ショット数は `highlight.duration-ticks`、
  `minimum-duration-ticks`、`minimum-shots`、`maximum-shots` を使用する。
  抽出窓と最小尺は60..1200 tick、ショット数は3..5へ検証され、
  最小尺は抽出窓以下、最大ショット数は最小ショット数以上へ正規化される。

## 実装メモ

- `command/PvPSceneCommand.java` が `record` / `play` ルータ。共通戻り値型は `command/CommandResult.java`。
- `match/MatchController.java` — record 系。BotDirector 非依存。
- `play/PlayController.java` — play 系。`ReplaySessionFinishEvent` の `Listener` を兼ねる (AdvancedReplay 有効時のみ登録)。
- 引数のバリデーションとメッセージは §-color で色付け。
- ハイライト再生には `CameraReplayHook` を登録し、マーカーを持つリプレイだけ `PvPSceneCam` 視点に切り替える。終了イベントで watcher 視点へ復帰する。
