# PvPScene — 設計・計画 (spec/)

PvP アリーナの試合を **AdvancedReplay** で自動録画し、試合終了後に **Bot アカウント (HeadlessMc 製マイクラクライアント)** にリプレイを再生させて、**シネマティックな視線移動で 10 秒程度のハイライトを撮影**、最終的に **Discord に投稿** する Paper プラグイン。

## ファイル構成

| ファイル | 内容 |
|---|---|
| [overview.md](overview.md) | 全体アーキテクチャ・データフロー・コンポーネント一覧 |
| [api-advancedreplay.md](api-advancedreplay.md) | AdvancedReplay API の使い方 (録画/停止/再生) と注意点 |
| [bot-protocol.md](bot-protocol.md) | Bot (撮影クライアント) とのプロトコル — tellraw ベースの命令フォーマット |
| [commands.md](commands.md) | `/pvpscene` コマンド仕様 (試合開始/終了のトリガ) |
| [dependencies.md](dependencies.md) | 依存ライブラリの取得手順 (AdvancedReplay のローカルビルド等) |
| [milestones.md](milestones.md) | 実装マイルストーン (今回 = M0 環境、以降 M1〜M4) |
| [env-verification.md](env-verification.md) | 環境検証結果・既知の問題 (ProtocolLib 1.21.11 対応など) |
| [patches/](patches/) | AdvancedReplay 1.21.11 再生パッチ (PR 用メモ + .patch) |

## 現状 (M0: 環境構築 DONE)

- Maven プロジェクト構成 (HoloMenu と同様、Java 21 / Paper 1.21.11 / shade / JUnit5)
- `paper-dev-server` スキルで `run/` を展開済み
- AdvancedReplay (ローカルビルド版) + ProtocolLib を `run/plugins/` に配置済み
- 最小プラグイン `PvPScene` がロード・有効化されることをサーバー実機で確認済み

詳細は各 md へ。
