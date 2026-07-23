# 全体アーキテクチャ

## 目的

アリーナの試合を:
1. 試合開始で **AdvancedReplay にパケット録画** させる (サーバー側)
2. 試合終了で録画を **保存** し、Bot に **再生** を指示
3. Bot (HeadlessMc クライアント) がサーバーに入った1プレイヤーとしてリプレイを視聴し、**シネマティックに視線を動かして画面録画**
4. 録画したハイライト動画を **Discord に投稿**

## 構成要素

```
┌─────────────────────────────────────────────────────────────┐
│  Paper サーバー (プラグイン群)                                │
│                                                              │
│  PvPScene (本プラグイン)                                      │
│   ├─ MatchController   試合ライフサイクル (コマンド起点)        │
│   ├─ ReplayService     AdvancedReplay API のラッパ           │
│   │    ├─ recordReplay(name, players)  → 開始                │
│   │    └─ stopReplay(name, save=true)  → 停止＋保存          │
│   ├─ BotDirector       Bot への指示 (tellraw/title/チャット)   │
│   └─ (将来) DiscordPublisher  Webhook 投稿                   │
│                                                              │
│  AdvancedReplay (soft-depend)  ← 実行時に必要                 │
│  ProtocolLib (AdvancedReplay の依存)                          │
└───────────────────────────────┬──────────────────────────────┘
                                │ tellraw / title パケット
                                ▼
┌─────────────────────────────────────────────────────────────┐
│  Bot アカウント (HeadlessMc マイクラクライアント / Docker 想定) │
│   ・サーバーに1プレイヤーとして常時接続                        │
│   ・PvPScene からのチャット命令を監視                         │
│   ・リプレイ再生中に視線(yaw/pitch)・位置をシネマティックに動かす│
│   ・クライアント側で画面録画 → mp4                            │
│   ・(将来) mp4 を Discord に投稿                              │
└─────────────────────────────────────────────────────────────┘
```

## データフロー (1試合)

```
管理者: /pvpscene start arena1
   │
   ▼
MatchController.start()
   ├─ ReplayService.record("pvpscene_<ts>", arenaPlayers)   ← AdvancedReplay 録画開始
   └─ (状態を RECORDING に)

   … 試合中 (AdvancedReplay がパケットを記録) …

管理者: /pvpscene stop
   │
   ▼
MatchController.stop()
   ├─ ReplayService.stop("pvpscene_<ts>", save=true)        ← 停止 + 保存
   └─ BotDirector.playTo(bot, "pvpscene_<ts>")
         ├─ AdvancedReplay.playReplay(name, bot)            ← Bot にリプレイ再生
         └─ tellraw で Bot に「視線スクリプト開始・尺10s」を通知
               ↓
         (Bot 側: クライアント録画を開始し、視線を動かす)
```

## 責務の分離

| レイヤ | 責務 | Bot側かサーバー側か |
|---|---|---|
| 試合ライフサイクル | 開始/終了の受付・状態管理 | サーバー |
| パケット録画 | 試合中のアクション記録 | サーバー (AdvancedReplay) |
| リプレイ再生 | 記録を NPC アクションとして再演 | サーバー (AdvancedReplay) → Bot が視聴 |
| 視線制御 | シネマティックなカメラ動作 | **Bot 側** (クライアント) |
| 画面録画 | mp4 書き出し | **Bot 側** (クライアント) |
| Discord 投稿 | 動画/通知の送信 | 後で決定 (Bot 側 or プラグイン) |

> **重要**: 視線の動かし方と画面録画は **Bot (クライアント) 側の責務**。
> サーバーからは tellraw 等で「何秒間・どのモードで」を指示するだけ。
> Bot 側の実装は別途 Docker 等で設計する (今回はサーバー側プラグインとプロトコル定義まで)。

## パッケージ構成 (予定)

```
com.kamesuta.pvpscene
├─ PvPScene.java              プラグイン本体 (JavaPlugin)
├─ config/                    設定読込
├─ match/                     試合ライフサイクル
│   └─ MatchController.java
├─ replay/                    AdvancedReplay ラッパ
│   └─ ReplayService.java
├─ bot/                       Bot 指示
│   └─ BotDirector.java
├─ command/                   /pvpscene コマンド
└─ (将来) discord/
```
