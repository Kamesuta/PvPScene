# PvPScene Camera Lab

開発者とLLMが `src/main/resources/camera-shots.yml` を調整するためのローカル専用エディタです。
本番サーバーへデプロイするものではありません。

## Setup

```bash
cd tools/camera-editor
npm install
npm run import-replay -- ../../run/plugins/AdvancedReplay/replays/pvp_sample1.replay
npm run dev
```

開発サーバーは `0.0.0.0:4173` で待ち受けます。起動ログに表示されるTailscale IPのURLからも
アクセスできます。認証はないため、信頼できる開発ネットワーク内だけで使用してください。

## Minecraftへの同時反映

デフォルトではSave時に `src/main/resources/camera-shots.yml` だけを書き換えます。ローカルPaper
サーバーにもコピーする場合は、プロジェクトルートからの相対パスを指定します。

```bash
PVPSCENE_DEV_CAMERA_TARGET=run/plugins/PvPScene/camera-shots.yml npm run dev
```

保存後、Minecraftで `/pvpscene reload` を実行すると新しい定義が原子的に反映されます。
定義が不正な場合、プラグインは直前の正常な定義を維持します。

## Authoring model

- `position` と `look-at` は独立したアンカーとサンプリング方式を持ちます。
- `LIVE` は毎tick追従、`SHOT_START` はカット開始時の値を固定、`BEAT` は最大インパクト時の値を固定します。
- `WORLD`、`SUBJECT`、`FIGHT_MIDPOINT`、`EVENT_POSITION` をアンカーに使用できます。
- `lag-ticks`、`smoothing`、`dead-zone`、`max-speed`、`max-acceleration` で追従レスポンスを調整します。
- `max-acceleration` はtick間の速度変化を制限します。低いほど滑らかですが、移動対象への追従は遅くなります。
- Shot rigを選ぶと `SELECTED SHOT` モードへ切り替わり、右インスペクターの変更をそのショット単体で即時確認できます。
- 完成したカット構成を確認するときは、Preview modeを `FULL SEQUENCE` に戻します。
- Webプレビューにはプレイヤー軌跡とイベントを再現します。Minecraft地形と最終衝突補正は実再生で確認します。

## Tests

```bash
npm test
npm run test:contract
npm run test:e2e
```

E2EテストはPlaywrightとローカルChromeを使い、ショット選択と追従パラメータの反映を検証します。
`test:contract` はJava実行系とTypeScriptプレビューを同じ入力・全tickで比較します。意図した仕様変更で
両実装を更新した場合だけ `npm run test:contract:update` でgolden fixtureを更新してください。
