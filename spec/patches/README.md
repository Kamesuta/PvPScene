# AdvancedReplay 1.21.11 再生パッチ (PR 用メモ)

AdvancedReplay が Paper 1.21.9+ / ProtocolLib 5.5 で**再生時の NPC 生成に失敗する**問題を直すローカルパッチ。
後日、AdvancedReplay 本家へ PR として提出するための完全な情報をここにまとめる。

- パッチファイル: [advancedreplay-1.21.11-npc.patch](advancedreplay-1.21.11-npc.patch)
- Paper 1.21.8 の EntityPositionSync / 安全停止: [advancedreplay-1.21.8-entity-position-sync.patch](advancedreplay-1.21.8-entity-position-sync.patch)
- 関連: 上流の調査経緯は [../env-verification.md](../env-verification.md)

---

## 概要 (PR description に使える要約)

AdvancedReplay 1.8.19 (master, 2026-07-22 時点) は、Minecraft 1.21.9+ でリプレイ**再生時の NPC 生成**で例外を投げて失敗する。原因は2つ:

1. `PlayerInfoData` コンストラクタが 1.21.9 で変更され、`listed` フラグが必須になったのに、`PacketNPC` / `PacketNPCOld` が旧4引数シグネチャ `(profile, latency, gamemode, name)` を使っている。
2. バンドル `WrapperPlayServerPlayerInfo.setData` が `getPlayerInfoDataLists().write(1, value)` を使うが、1.21.9+ のパケット構造では data リストは index 0 単一であり、`write(0, value)` が正しい。

[PR #253](https://github.com/Jumper251/AdvancedReplay/pull/253) は (1) を直すが **(2) を直していない**ため、単独では例外が残る。本パッチは (1)(2) の両方を直す。

検証: Paper 1.21.11 + Java 25 + ProtocolLib 5.5.0-SNAPSHOT (dev-build) で、サーバー起動後の NPC 初期化例外が 1件 → 0件になり、`/replay start` → `stop` → `play` パスが例外なく完了することを確認した。

## 影響範囲

- **録画 (record)** — 影響なし (元から動作)。
- **再生 (play)** — 修正前は NPC 生成で例外 → リプレイ内容が視聴者に映らない。修正後は正常。

## 修正前のスタックトレース (再現)

```
[AdvancedReplay] Plugin AdvancedReplay v1.8.19 generated an exception while executing task 5
	at ...packetwrapper.WrapperPlayServerPlayerInfo.setData(WrapperPlayServerPlayerInfo.java:63)
	at ...replaysystem.utils.entities.PacketNPC.getInfoAddPacket(PacketNPC.java:328)
	at ...utils.ProtocolLibUtil.prepare(ProtocolLibUtil.java:15)
	at ...utils.ReplayManager.delayedInit(ReplayManager.java:38)
```

## 既知の問題か (issue/PR 調査)

はい。コミュニティ既知の未解決バグ。

- [issue #164](https://github.com/Jumper251/AdvancedReplay/issues/164)「replays not working on 1.20.5/6 or 1.21」
- [issue #187](https://github.com/Jumper251/AdvancedReplay/issues/187)「NoSuchMethodError on ProtocolLib」(`WrappedDataWatcher.setByte` 系。同根の ProtocolLib API 変更問題)
- [PR #253](https://github.com/Jumper251/AdvancedReplay/pull/253)「update to 26.1.2」— (1) の修正を含むが **未マージ (CLOSED)**。所有者 Jumper251 は「build.gradle/version の修正は push した」とコメントしたが、`PacketNPC.java` の `PlayerInfoData` シグネチャは master に反映されていない (2026-07-22 の master で実確認)。

## 変更内容 (3ファイル)

## Paper 1.21.8 の追加修正

`WrapperPlayServerEntityTeleport` は 1.21.2+ で `EntityPositionSync` を使う必要が
あります。数値パケットIDを手で指定すると Paper 1.21.8 では別パケットに解決され、
`setEntityID` が `FieldAccessException` を投げます。`PacketType.Play.Server.ENTITY_POSITION_SYNC`
を使い、ProtocolLibが現在のスキーマを選ぶようにします。

また `Replayer.start()` は最初の tick がスケジュールタスク生成前に失敗し得るため、
`Replayer.stop()` を冪等・null-safeにし、tick実行を同期タスクにします。失敗時も
ReplaySession、NPC、カメラ、watcher 状態を通常の stop 経路で復帰します。

### 1. `WrapperPlayServerPlayerInfo.java` (バンドル PacketWrapper)

`setData` の data リスト書き込みインデックスを `1` → `0` に。

```diff
     public void setData(List<PlayerInfoData> value) {
-        if (VersionUtil.isAbove(VersionUtil.VersionEnum.V1_19)) {
-            handle.getPlayerInfoDataLists().write(1, value);
-        } else {
-            handle.getPlayerInfoDataLists().write(0, value);
-        }
+        handle.getPlayerInfoDataLists().write(0, value);
     }
```

根拠: 1.21.9+ の `ClientboundPlayerInfoUpdatePacket` では data リストは単一 (index 0)。
ProtocolLib 5.5 の自前テスト `PacketContainerTest` (L851-853) が `getPlayerInfoDataLists().write(0, ...)` を使うことで確証。
`getData` は既に `read(0)` なので対称になった。

> メモ: 上流が 1.19〜1.20 の旧構造 (action リスト + data リストの2フィールド) を踏襲している可能性がある。
> その場合 `write(1)` は 1.19/1.20 向けに残すべきだが、本プロジェクトは 1.21.11 専用なので単純化している。
> PR ではバージョン分岐を残すほうが安全 (下記「PR を出すときの注意」参照)。

### 2. `PacketNPC.java` (PR #253 と同じ)

```diff
-    PlayerInfoData data = new PlayerInfoData(profile, 1, EnumWrappers.NativeGameMode.CREATIVE, WrappedChatComponent.fromText(this.name));
+    PlayerInfoData data = new PlayerInfoData(this.uuid, 1, false, EnumWrappers.NativeGameMode.CREATIVE, profile, WrappedChatComponent.fromText(this.name));
```

`getInfoAddPacket` / `getInfoRemovePacket` の2箇所。

### 3. `PacketNPCOld.java` (PR #253 と同じ)

PacketNPC と同一の差分。`getInfoAddPacket` / `getInfoRemovePacket` の2箇所。

## ProtocolLib 5.5 の正しい API (参考)

`PacketContainer` (`AbstractStructure`) のアクセサ:

- `getPlayerInfoDataLists()` → `StructureModifier<List<PlayerInfoData>>` (index 0 が data)
- `getPlayerInfoActions()` → `StructureModifier<Set<PlayerInfoAction>>` (1.19+)
- `getPlayerInfoAction()` → `StructureModifier<PlayerInfoAction>` (1.18 以下)

`PlayerInfoData` コンストラクタ (1.21.9+ 推奨):

```java
new PlayerInfoData(
    UUID profileId, int latency, boolean listed,
    NativeGameMode gameMode, WrappedGameProfile profile,
    WrappedChatComponent displayName);
```

`listed = false` でリスト表示しない NPC としてスポーンさせる (リプレイの NPC は TAB リストに出さない)。

## 検証手順

```sh
# Java 21 でビルド (Gradle 8.5 は Java25 非対応)
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
cd /tmp/AdvancedReplay
git apply PvPScene/spec/patches/advancedreplay-1.21.11-npc.patch
./gradlew :shadowJar
cp build/libs/Replay.jar <server>/plugins/AdvancedReplay.jar
```

サーバー: Paper 1.21.11 / Java 25 / ProtocolLib 5.5.0-SNAPSHOT (dev-build)。
起動ログで `generated an exception` が 0 件であること、`/replay start` → `stop` → `play` が通ることを確認。

## PR を出すときの注意

- **バージョン分岐**: 上流は複数 MC バージョンをサポートするので、`setData` の `write(0/1)` は `VersionUtil` で 1.21.9 境界で分岐させたほうが安全。本パッチは 1.21.11 専用に単純化してある。
- **PR #253 との関係**: 本パッチは #253 の (1) を含む上で (2) を追加した上位互換。#253 の作者 (JulianPacy) に言及 / cc するとよい。
- **PacketNPCOld**: レガシー (1.8 等の古いバージョン) 向けクラス。1.21.11 では使われないパスだが、PR では一貫性のため同じ修正を入れている。
- テスト: AdvancedReplay に E2E テストが無いので、検証は実機ログの例外カウントで示す。
