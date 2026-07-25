# 実装マイルストーン

## M0: 環境構築 ✅ (今回完了)

- [x] Maven プロジェクト (pom.xml / plugin.yml / 最小プラグイン)
- [x] AdvancedReplay をローカルビルドして Maven ローカルへ install
- [x] ProtocolLib 配置
- [x] paper-dev-server スキルで `run/` 展開
- [x] サーバー起動検証 — 3 プラグインが有効化されることを確認
- [x] spec/ 計画ドキュメント
- [x] run スキル (プロジェクトローカル)

## M1: 録画パスの実装 ✅ (完了)

目標: `/pvpscene record start` → `stop` でリプレイがファイル保存されるまで。

- [x] `MatchController` (状態機械 IDLE/RECORDING)
- [x] `ReplayService` (AdvancedReplay ラッパ)
- [x] `/pvpscene` コマンド (record/play 2層ルータ)
- [x] 設定読込 (`config/PvPSceneConfig`)
- [x] `BotDirector` (tellraw で CAPTURE 命令・最小実装・play系 Bot 連携で後述)
- [x] **ProtocolLib 1.21.11 対応問題の解決** (env-verification.md 問題1) ✅ ローカルパッチ済み
- [x] 実機: 録画→`replays/` にファイルができることを確認 ✅
  (`pvpscene_<ts>.replay` が生成、例外 0、状態遷移 IDLE→RECORDING→IDLE を確認)

> **コマンド体系の分離 (record / play)**: record 系と play 系は責務を完全に分離した。
> `record stop` は保存まで (Bot 再生はしない)、再生は `play start` で明示する。
> `play list` は `ReplaySaver.getReplays()` で保存済みリプレイを一覧 (バックエンド非依存)。
> `PlayController` が watcher 個人単位で再生を管理し、`ReplaySessionFinishEvent` で終了検知。

> **API 精査メモ (実装時に判明)**: `IReplayHook` の実シグネチャは
> `onRecord(String)→List<PacketData>` / `onPlay(ActionData, Replayer)` であり、
> spec 記載の `onStop`/`onFinish` は存在しない。
> 再生終了の検知は `ReplaySessionFinishEvent` (Bukkit Event, `getPlayer()` で watcher 取得可) を使う。`PlayController` に実装済み。

## M2: Bot への再生 + 撮影プロトコル

目標: stop 後、Bot アカウントにリプレイが再生される。

- [ ] `BotDirector` (tellraw で CAPTURE 命令を送る)
- [ ] `AdvancedReplay.playReplay(replayId, bot)` の呼び出し
- [ ] Bot が接続している前提で、再生が Bot 視点で始まるか検証
- [ ] `ReplaySessionFinishEvent` のリッスン

## M2.5: 自動ハイライト変換（実装中）

目標: 保存済みのPvPリプレイから、約10秒の戦闘ハイライトと自動カメラを持つ別リプレイを作る。

- [x] `/pvpscene create_highlight <replayId>` と `highlight status` の非同期ジョブ状態
- [x] 出力ID `<replayId>_highlight`、重複・既存出力の拒否
- [x] ReplayAnalyzer / CameraDirector / HighlightReplayComposer の変換パイプライン
- [x] CameraReplayHook の登録と再生終了時の視点復帰
- [x] リプレイIDのpath traversal防止、保存完了確認、停止時の非同期ジョブ打ち切り
- [ ] `pvp_sample1`〜`pvp_sample3` 実機変換・スクリーンショットQA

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
