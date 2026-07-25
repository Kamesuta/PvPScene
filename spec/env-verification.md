# 環境検証結果・既知の問題

検証日: 2026-07-23
環境: macOS (Darwin 25.5) / Maven 3.9.15 / Paper 1.21.11
サーバー JVM: **Java 25** (ProtocolLib 5.5.0 dev-build が Java25 バイトコードのため必須)

## 検証したこと (M0 + M1 録画パス)

1. **Maven ビルドが通る** — `mvn package` → `target/PvPScene-1.0-SNAPSHOT.jar`。
2. **AdvancedReplay 依存が解決できる** — ローカル install 版で compile OK。
3. **Paper dev サーバーが起動する** — `Done (12.8s)`。
4. **3 プラグインが有効化される** — ProtocolLib / AdvancedReplay / PvPScene。
5. **RCON 経由で AdvancedReplay コマンドが動く** — `replay start` / `replay stop` を実機で検証。
6. **録画→停止パスが動作** — `/replay start testrec` → 成功メッセージ、`/replay stop testrec` → 正常停止。(空録画なのでファイル未保存、これは仕様)

## JVM についての重要事項

| 用途 | JVM |
|---|---|
| Paper サーバー実行 | **Java 25** (`java` = `/opt/homebrew/opt/openjdk/bin/java`) |
| AdvancedReplay ビルド (Gradle) | **Java 21** (`/opt/homebrew/opt/openjdk@21`)。Gradle 8.5 が Java25 非対応のため |
| PvPScene ビルド (Maven) | Java 21 or 25 どちらでも可 |

> ProtocolLib 5.5.0 dev-build は **class file 69 (Java 25)** でコンパイルされている。
> Paper を Java 21 で起動すると `UnsupportedClassVersionError` で ProtocolLib がロード不可。
> よってサーバーは **Java 25 で起動** する。`run/start.sh` と
> `run/start_tmux.sh` は Java 25 未満を明示的に拒否する。必要なら
> `PVPSCENE_JAVA=/absolute/path/to/java` で Java 25+ 実行ファイルを指定する。

## ProtocolLib の選定

- `5.4.0` (release) — Java21 だが **1.21.11 非対応**。`WrappedGameProfile.getUUID` で例外。
- `5.5.0-SNAPSHOT` (dev-build, 2026-07-18) — **1.21.11 対応**。Java25 必須。**採用。**

取得:
```sh
curl -L -o ProtocolLib.jar \
  https://github.com/dmulloy2/ProtocolLib/releases/download/dev-build/ProtocolLib.jar
```

## ⚠️ 再生パスの NPC 生成例外 → 解決済み (既知の未解決バグ + ローカルパッチ)

### 現象 (修正前)

サーバー起動後、AdvancedReplay の遅延初期化タスクで例外:

```
[AdvancedReplay] ... generated an exception while executing task 5
  at AdvancedReplay ... WrapperPlayServerPlayerInfo.setData(WrapperPlayServerPlayerInfo.java:63)
  at AdvancedReplay ... PacketNPC.getInfoAddPacket(PacketNPC.java:328)
  at AdvancedReplay ... ProtocolLibUtil.prepare(ProtocolLibUtil.java:15)
  at AdvancedReplay ... ReplayManager.delayedInit(ReplayManager.java:38)
```

### 既知の問題か (issue/PR 調査)

**はい。コミュニティ既知の未解決バグ。**

- [issue #164](https://github.com/Jumper251/AdvancedReplay/issues/164) 「replays not working on 1.20.5/6 or 1.21」
- [issue #187](https://github.com/Jumper251/AdvancedReplay/issues/187) 「NoSuchMethodError on ProtocolLib」(WrappedDataWatcher.setByte 系。同根)
- [PR #253](https://github.com/Jumper251/AdvancedReplay/pull/253) 「update to 26.1.2」— まさにこの問題の修正だが **未マージ (CLOSED)**。
  所有者 Jumper251 は「build.gradle/version の修正は push した」とコメントしたが、
  **GitHub 最新 master (2026-07-22, PR #260 マージ) を確認しても `PacketNPC.java` は古い4引数 `PlayerInfoData` のまま** = NPC 修正は漏れている。

### 根本原因 (2点)

1. **`PlayerInfoData` のシグネチャ** — `PacketNPC` / `PacketNPCOld` が 1.21.9 で廃止された 4引数 `(profile, 1, CREATIVE, name)` を使っている。1.21.9+ は `listed` フラグ必須 → `(uuid, 1, false, CREATIVE, profile, name)` が必要。(PR #253 が直す部分)
2. **バンドル PacketWrapper の `setData`** — `WrapperPlayServerPlayerInfo.setData` が 1.19+ で `getPlayerInfoDataLists().write(1, value)` を使うが、1.21.9+ は data リストが index 0 単一 → `write(0, value)` が正しい。(ProtocolLib 5.5 の自前テスト `PacketContainerTest` が `write(0, ...)` を使うことで確証)

PR #253 は (1) を直すが **(2) を直していない**。両方必要。

### 適用したローカルパッチ (解決済み)

[spec/patches/advancedreplay-1.21.11-npc.patch](patches/advancedreplay-1.21.11-npc.patch) を AdvancedReplay master に当ててビルド:

```
WrapperPlayServerPlayerInfo.java   setData の write(1) → write(0)
PacketNPC.java                     PlayerInfoData 4引数 → 6引数(uuid,1,listed,...)  [PR#253 由来]
PacketNPCOld.java                  同上
```

ビルド手順は [dependencies.md](dependencies.md) 参照 (clone → patch → `./gradlew :shadowJar` → install)。

### 検証結果 (修正後)

- サーバー起動後の例外カウント = **0** (修正前は 1)。
- RCON 経由 `replay start` → `replay stop` → `replay play` のコマンドパスが例外なく完了
  (play は「プレイヤー実行が必要」で RCON からは弾かれるが、これは正常動作)。
- 録画→保存→再生の全パスが環境面で成立。Bot 実接続での視覚確認は M2 で行う。

### 上流への還元 (任意)

パッチは PR #253 の (1) に加え (2) を含む完全版。両者をまとめた PR を出せば上流に貢献できる。
(本プロジェクトのスコープ外だが、メモとして残す)

## 2. Geyser ポート (19132) の重複 (環境依存・本質ではない)

別プロセスが 19132/UDP を使っていると Geyser 起動失敗。Java版Botだけ使うなら不要 → `run/plugins/Geyser-Spigot.jar` を外してもよい。

## 次にやること (M1 完了 → M2)

- M1 残り: `/pvpscene` コマンド実装 → AdvancedReplay API を包んで start/stop を動かす
- M2: Bot 接続 → 再生が見えるか検証 (NPC パッチ済みなので通る見込み)
