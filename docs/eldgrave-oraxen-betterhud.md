# Eldgrave の MCGUI・BetterHud・Oraxen パック統合

Paper 26.3 と被弾対応版 MC GUI 0.8.8 向けです。Oraxen が生成したパックを既存の Cloudflare R2 経由で配信します。

## 原因と修正

- 上流 `v0.8.8` の `ForeignShaders` は BetterHud 2.2.0 の実ファイルを使った回帰テストを持ち、`betterhud_26_3` の `text.vsh` と `text.fsh` の両方に対応しています。被弾対応のコミット `dcca2ad` は `ViewContent` と `Views` の変更で、当時のパック生成コードは上流と同じです。 [上流ソース](https://github.com/resourcepack-ai/mcgui/tree/v0.8.8) · [被弾対応の差分](https://github.com/EldgraveMC/mcgui/commit/dcca2ad38810b47dc389d0104fd784b9b75d369d)
- BetterHud は自前のシェーダーをバージョン別のオーバーレイに書き、26.3 では形式 97–99 の `betterhud_26_3` に `text.*` を生成します。フォルダーを BetterHud に追加しても、Oraxen の最終 ZIP のメタデータや優先順位は決まりません。 [BetterHud の生成処理](https://github.com/toxicity188/BetterHud/blob/8f4b11dc4ffb30aeb4fb35632bb6ec1734546d76/dist/src/main/kotlin/kr/toxicity/hud/pack/PackGenerator.kt) · [バージョン別定義](https://github.com/toxicity188/BetterHud/blob/8f4b11dc4ffb30aeb4fb35632bb6ec1734546d76/dist/src/main/kotlin/kr/toxicity/hud/pack/PackOverlay.kt)
- Minecraft の有効なオーバーレイは後勝ちです。MC GUI 側のエントリーを落とすと旧クライアントのバージョン別シェーダーが無効になり、BetterHud のエントリーが後ろに来ると未統合の `text.*` が選ばれます。`HEIGHT_BIT` は BetterHud のコードにもある定数で、その警告だけではどの入力 ZIP が古いかは特定できません。
- この改修は `OraxenPackGeneratedEvent` で、現在ロード中の MC GUI が生成したパックと指定した BetterHud 出力からシェーダーを毎回作り直します。Oraxen の既存メタデータを保ち、MC GUI のバージョン別・統合済みエントリーを最後に追加します。Oraxen がその状態で ZIP を生成してアップロードするので、ZIP の差し替えやハッシュの手動更新が不要です。 [Oraxen のイベント](https://github.com/oraxen/oraxen/blob/67799e3285455c8963de7158c763e9a4e495b637/src/main/java/io/th0rgal/oraxen/api/events/OraxenPackGeneratedEvent.java) · [ZIP 生成順序](https://github.com/oraxen/oraxen/blob/67799e3285455c8963de7158c763e9a4e495b637/src/main/java/io/th0rgal/oraxen/pack/generation/ResourcePack.java)

MC GUI の全画面ビュー、被弾対応 API、Oraxen の R2 設定、既存の BetterHud 定義は従来のままです。統合対象は MC GUI と BetterHud の text シェーダーです。Oraxen のアニメーション付きグリフなど、別の有効な text シェーダーを検出した場合は差し込みを中止してログに出します。その場合、Oraxen 自体のパック生成は続くので、ログで成功を確認してから配信用 ZIP を使ってください。

## 導入

1. 検証環境で従来の MCGUI JAR、Oraxen の配信 ZIP と設定を退避します。Paper を停止し、MCGUI JAR を `MCGUI-0.8.8+eldgrave.2.jar` に入れ替えます。MCGUI の JavaScript ページも使う場合は、対応する `MCGUI-scripts-0.8.8+eldgrave.2.jar` を `plugins/MCGUI/libs/` に置きます。
2. BetterHud の生成出力（通常 `plugins/BetterHud/build.zip` または `plugins/BetterHud/build/`）を確認します。Oraxen 側で BetterHud のフォント・画像を取り込む既存設定はそのまま使います。BetterHud が独自配信している場合は Oraxen の ZIP に BetterHud のフォント・画像が含まれる構成を確認してください。
3. 検証環境で古い `MCGUI.zip` を Oraxen の取込フォルダーから退避し、以前に追加した `MCGUI/pack` を BetterHud の `merge-other-folders` から外します。他のフォルダー項目は残します。その後、BetterHud のパックを再生成します。
4. `plugins/MCGUI/config.yml` の既存の `resource-pack` セクションに次を設定します。パスは `plugins/` からの相対パスで、手順2の出力に合わせます。MCGUI の直接配信用 URL 欄だけを空にし、Oraxen の R2 URL・認証・配信設定はそのままにします。

```yaml
resource-pack:
  mode: external
  public-url: ""
  merge-shaders: true
  oraxen-betterhud-source: "BetterHud/build.zip"
```

5. Paper を再起動します。BetterHud の出力が更新されたことを確認してから、既存の Oraxen のパック再生成コマンド（例 `/oraxen reload pack`）を実行します。`Merged MC GUI and BetterHud text shaders into Oraxen's output` を確認し、続いて Oraxen の R2 アップロード成功を確認します。以前の出力が残っている場合は初回生成の順番に関係なく、この順で再生成できます。
6. BetterHud の HUD を編集した場合も BetterHud の出力を更新し、その後 Oraxen を再生成します。生成のたびに同じイベントが統合します。`oraxen-betterhud-source` を空にして再起動すると、MCGUI の通常のパック生成経路に戻ります。

## 実機確認

1. Minecraft 26.3 で再接続し、Oraxen が新しい R2 パックを配信したことを確認します。バニラクライアントのログにシェーダーのコンパイル失敗やリソース再ロード失敗がないことを確認します。
2. 通常画面で BetterHud を表示し、F で EGInventory を開いて描画・カーソル・クリックを確認します。閉じた後に HUD が復帰することも確認します。EGInventory はビューを開いている間に MCGUI の HUD 抑制を使用します。
3. 同じパックで銃のモデル、照準、KbAnimation、BetterModel を確認します。2人で表示・剣と銃の被弾・UI の終了を確認します。
4. Oraxen のパック再生成をもう一度実行し、同じ統合ログが出ることと、再接続後も両方の UI が表示されることを確認します。

ローカルのテストは BetterHud 2.2.0 の生成済みシェーダーを使い、1.21.11、26.1、26.2、26.3 の有効な両ステージ、メタデータ欠落の復元、再生成、追加シェーダー衝突の検出を確認します。実サーバーの生成物、リソースパックの適用、描画は実機確認の対象です。
