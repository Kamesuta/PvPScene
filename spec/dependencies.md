# 依存ライブラリの取得手順

## Paper API

```xml
<dependency>
  <groupId>io.papermc.paper</groupId>
  <artifactId>paper-api</artifactId>
  <version>1.21.11-R0.1-SNAPSHOT</version>
  <scope>provided</scope>
</dependency>
```
PaperMC リポジトリ (`https://repo.papermc.io/repository/maven-public/`) から解決。

## AdvancedReplay

### なぜ JitPack を使わないか

AdvancedReplay は `legacy` サブプロジェクトを含む Gradle マルチモジュールで、
かつ `com.alessiodp.libby:libby-bukkit:2.0.0-SNAPSHOT` への `implementation` 依存がある。
JitPack 経由 (`com.github.Jumper251:AdvancedReplay`) で取得しようとすると、
この libby の SNAPSHOT が解決できず **ビルドが失敗する** (実検証済み)。

### 代わりの手順: GitHub ソースを Java 21 でビルドし、ローカル Maven リポジトリへ install

```sh
# 1. Java 21 を使う (Gradle 8.5 は Java 25 非対応 → "Unsupported class file major version 69")
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"

# 2. クローン
cd /tmp
git clone --depth 1 https://github.com/Jumper251/AdvancedReplay.git
cd AdvancedReplay

# 3. ⚠️ 1.21.11 再生パッチを当てる (必須。詳細は env-verification.md / patches/)
git apply /path/to/PvPScene/spec/patches/advancedreplay-1.21.11-npc.patch

# 4. ビルド (shadowJar で fat jar を生成)
./gradlew :shadowJar
# → build/libs/Replay.jar

# 5. ローカル Maven リポジトリへ install (コンパイル用)
mvn install:install-file \
  -Dfile=build/libs/Replay.jar \
  -DgroupId=me.jumper251 -DartifactId=AdvancedReplay \
  -Dversion=local-1.21 -Dpackaging=jar

# 6. 実行時用にサーバー plugins へ配置
cp build/libs/Replay.jar /path/to/PvPScene/run/plugins/AdvancedReplay.jar
```

Paper 1.21.8 + ProtocolLib 5.5 では、同梱の
`spec/patches/advancedreplay-1.21.11-npc.patch` と
`spec/patches/advancedreplay-1.21.8-entity-position-sync.patch` を順に適用してから
ビルドする。後者は数値IDではなく `ENTITY_POSITION_SYNC` を使用し、初期化途中の
Replayer停止もnull-safeにする。

> パッチ無しでビルドすると、サーバー起動時に再生パス(NPC生成)で例外が出る。
> パッチの根拠は [env-verification.md](env-verification.md) の issue/PR 調査結果。

pom.xml では次で参照 (scope=provided):

```xml
<dependency>
  <groupId>me.jumper251</groupId>
  <artifactId>AdvancedReplay</artifactId>
  <version>local-1.21</version>
  <scope>provided</scope>
</dependency>
```

> `local-1.21` はローカル環境のバージョンタグ。CI で再現する場合は同じ手順で install するステップを入れる。

### 実行時

サーバーの `plugins/` に **AdvancedReplay.jar と ProtocolLib.jar の両方** を配置する必要がある。

## ProtocolLib

AdvancedReplay の hard-depend。1.21.11 に対応する **dev-build (5.5.0-SNAPSHOT)** を使う。

```sh
curl -L -o ProtocolLib.jar \
  https://github.com/dmulloy2/ProtocolLib/releases/download/dev-build/ProtocolLib.jar
# → run/plugins/ProtocolLib.jar
```

> ⚠️ dev-build は **Java 25 バイトコード** (class file 69)。
> Paper サーバーは **Java 25** で起動しないと `UnsupportedClassVersionError` でロード不可
> (Java 21 では 5.4.0 しか動かないが、それは 1.21.11 非対応)。
> よって JVM は **サーバー実行 = Java 25 / ビルド = Java 21** の使い分けになる。
> 詳細は [env-verification.md](env-verification.md)。

## 実行時に必要なプラグイン (run/plugins/)

| プラグイン | 役割 | 必須/推奨 |
|---|---|---|
| AdvancedReplay.jar | リプレイ録画/再生 API | 必須 |
| ProtocolLib.jar | AdvancedReplay の依存 | 必須 |
| PlugManX | 開発時リロード | 推奨 |
| autoreload | jar 差し替え自動検知 | 推奨 |
| Geyser / Floodgate / Via* | (スキル同梱、今回は不要なら削除可) | 任意 |

## ビルド

```sh
mvn package
# → target/PvPScene-1.0-SNAPSHOT.jar を run/plugins/PvPScene.jar にコピー
```

`run/start.sh` (Java 21 必須) でサーバー起動。
