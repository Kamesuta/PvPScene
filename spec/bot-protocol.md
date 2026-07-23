# Bot (撮影クライアント) とのプロトコル

## 前提

- Bot は **HeadlessMc 製マイクラクライアント**。サーバーに **1プレイヤーとして常時接続** している。
- クライアント側の実装 (視線スクリプト・画面録画・Discord 投稿) は **別途 Docker 等で設計** する。本ドキュメントは「サーバー(Bot)間の通信約束」のみを定義する。
- 通信路は **シンプルにチャット系パケット (tellraw / title)** を使う。専用ソケットや Plugin Messaging は使わない (ユーザー指示)。

## なぜ tellraw か

- 追加ポート・追加プロトコルが不要。Bot は普通のマイクラクライアントとしてメッセージを受信できる。
- マーカー文字列でBot専用コマンドと通常チャットを区別する。
- Bot 側はチャット受信イベントをフックして JSON を parse すればよい。

## メッセージフォーマット

すべて **JSON 内の `text`** にマーカー付きプレーン文字列を埋める。Bot は `text` が特定プレフィックスで始まるかで判定する。

### 共通ヘッダ

```
[PVPSCENE]
```

config `bot.command-marker` で変更可能 (デフォルト `[PVPSCENE]`)。

### 1. 録画開始通知 (任意・Bot はスタンバイ)

試合開始時に Bot に「まもなく試合録画開始」を伝える。Bot はカメラ位置の初期化等を行ってもよい。

```json
tellraw <botName> {"text":"[PVPSCENE] RECORD_START arena=<arenaId> matchId=<matchId>"}
```

### 2. ハイライト撮影指示 (試合終了後・メイン)

録画が保存され、Bot にリプレイ再生を開始した直後に送る。
Bot はこれを受けて **画面録画を開始** し、指定パラメータで **視線をシネマティックに動かす**。

```json
tellraw <botName> {"text":"[PVPSCENE] CAPTURE matchId=<matchId> replayId=<replayId> duration=<秒> mode=<ORBIT|GLIDE|FIXED>"}
```

- `duration`: ハイライト尺 (デフォルト 10)。config `cinematic.duration`。
- `mode`: 視線の動き (デフォルト `ORBIT`)。config `cinematic.mode`。
- サーバー側は同時に `AdvancedReplay.playReplay(replayId, bot)` を呼んでおり、Bot はその再生を見ながらカメラを動かす。

### 3. 撮影終了通知 (Bot → サーバー、任意)

Bot が録画を完了したら、Bot 側からチャットで報告してもよい (Discord 投稿トリガにする等)。

```
[PVPSCENE] CAPTURE_DONE matchId=<matchId>
```

サーバー側はこのメッセージを `AsyncPlayerChatEvent` で listen して状態を進める設計にする。

## Bot 側が持つべき機能 (要件定義・後日実装)

1. チャット受信で `[PVPSCENE]` プレフィックスを parse。
2. `CAPTURE` 受信で:
   - クライアント画面録画開始 (例: OBS CLI / ffmpeg pipe / HeadlessMc の録画機能)
   - 視線制御ループ: `mode` に応じて yaw/pitch を滑らかに補間 (ORBIT=被写体周回, GLIDE=直線スムーズ移動, FIXED=固定)
   - `duration` 秒後に録画停止 → mp4 保存
3. (将来) 保存した mp4 を Discord Webhook に POST。

## カメラ制御の責務分担

| 項目 | サーバー | Bot |
|---|---|---|
| リプレイの再生 (NPC 再演) | ○ AdvancedReplay | — |
| カメラ位置・視線の移動 | × | ○ クライアント制御 |
| 画面録画 | × | ○ クライアント |
| 尺・モードの指定 | ○ (チャットで送る) | 受信して適用 |

> サーバーは「何を・どくらい・どう」を指示するだけで、**動きそのものはBot側が作る**。
> これにより、サーバーのティックレートやパケット量に依存せず滑らかなシネマティックが作れる。
