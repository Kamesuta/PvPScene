# 実装マイルストーン

## M0: 環境構築 ✅ (今回完了)

- [x] Maven プロジェクト (pom.xml / plugin.yml / 最小プラグイン)
- [x] AdvancedReplay をローカルビルドして Maven ローカルへ install
- [x] ProtocolLib 配置
- [x] paper-dev-server スキルで `run/` 展開
- [x] サーバー起動検証 — 3 プラグインが有効化されることを確認
- [x] spec/ 計画ドキュメント
- [x] run スキル (プロジェクトローカル)

## M1: 録画パスの実装 (次)

目標: `/pvpscene start` → `stop` でリプレイがファイル保存されるまで。

- [ ] `MatchController` (状態機械 IDLE/RECORDING/PLAYING)
- [ ] `ReplayService` (AdvancedReplay ラッパ)
- [ ] `/pvpscene` コマンド (start/stop/status/reload)
- [ ] 設定読込 (`config/PvPSceneConfig`)
- [ ] **ProtocolLib 1.21.11 対応問題の解決** (env-verification.md 問題1) ← 要
- [ ] 実機: 録画→`replays/` にファイルができることを確認

## M2: Bot への再生 + 撮影プロトコル

目標: stop 後、Bot アカウントにリプレイが再生される。

- [ ] `BotDirector` (tellraw で CAPTURE 命令を送る)
- [ ] `AdvancedReplay.playReplay(replayId, bot)` の呼び出し
- [ ] Bot が接続している前提で、再生が Bot 視点で始まるか検証
- [ ] `ReplaySessionFinishEvent` のリッスン

## M3: Bot クライアント (別リポジトリ/別設計)

目標: HeadlessMc クライアントがシネマティック視線で録画する。

- [ ] Bot が `[PVPSCENE]` チャット命令を parse
- [ ] 視線制御 (ORBIT/GLIDE/FIXED) のクライアント実装
- [ ] 画面録画 → mp4
- [ ] Docker 化

## M4: Discord 投稿

目標: ハイライトを Discord に投稿。

- [ ] 投稿経路の決定 (Bot 側 or プラグイン Webhook) — 後で決める
- [ ] 実装

## 今回のスコープ外 (メモ)

- Bot クライアント実装本体 (Docker 設計含む)
- Discord 投稿の実装
- 複数アリーナの同時進行
- アリーナプラグインの自動イベント検知 (必要になれば追加)
