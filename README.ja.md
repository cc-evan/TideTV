# TideTV · 潮汐 TV

[简体中文](README.md) · [English](README.en.md) · **日本語**

テレビのリモコンで操作できる Android TV 向けプレーヤーです。夕暮れの海岸を背景にチャンネルや番組表を選べます。視聴していないときは、テレビをフォトフレームとして使えます。

[![海辺の灯台を背景にした初期画面。QR コード、手動入力、オフライン体験、外観設定を選択できます](docs/screenshots/coast-welcome.png)](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-look.mp4)

**[1.4.2 の APK を入手](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2.apk)**　·　[30 秒のデモ](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-look.mp4)　·　[オフライン版一式](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-complete.zip)　·　[更新内容とチェックサム](https://github.com/cc-evan/TideTV/releases/tag/v1.4.2)

Android 6.0 以降のテレビ、セットトップボックス、プロジェクターに対応しています。**放送の配信元、アカウント、視聴契約は付属しません。** プレイリストがなくても、付属のオリジナル短編映像 6 本で操作を試せます。映像は無音です。アプリの表示言語は簡体字中国語のため、以下では画面上の項目名も併記しています。

## 動画で見る

[![チャンネル選択、再生、壁紙の切り替えを紹介するプレビュー。選択すると 30 秒のデモを開きます](docs/media/tide-preview.webp)](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-look.mp4)

上のプレビューを選ぶと、実際の操作速度でデモを見られます。[リモコン操作ガイド（1 分 57 秒）](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-guide.mp4)には、押すボタンと中国語の字幕が表示されます。オフライン版では動画の下にある「日本語」で字幕を切り替えられます。[日本語字幕](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-guide.ja.vtt)と[リモコン早見表](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-keys.pdf)も用意しました。オフライン版には、章を選んで再生できる HTML ガイドと、端末内で壁紙を切り抜くツールが含まれます。

## はじめに

1. **インストール**　テレビのファイルマネージャーで APK を開きます。同じ鍵で署名された旧版には、一覧や設定を残したまま上書きインストールできます。
2. **操作を試す**　初期画面の「离线体验」を選びます。方向キーで映像を選び、決定キーで再生します。再生中は上下キーでチャンネルを切り替えます。
3. **プレイリストを追加する**　スマートフォンとテレビを信頼できる同じネットワークに接続します。「扫码添加」を選び、テレビの QR コードを読み取って、利用権のある配信 URL、M3U または TXT ファイルを送信します。手動で入力する場合は「手动导入」を選びます。番組表は XMLTV と gzip 圧縮に対応しています。
4. **壁紙を選ぶ**　初期画面で「外观」を選ぶか、チャンネル画面でメニューキーを押します。風景を選んで決定キーを押すと適用されます。「分别设置」では画面ごとに壁紙を指定できます。

| 横長ポスター | 雪山の壁紙 |
| --- | --- |
| [![チャンネルの画像と番組の進み具合](docs/screenshots/art-showcase.webp)](docs/screenshots/art-showcase.webp) | [![湖面に映る雪山](docs/screenshots/art-alpine.webp)](docs/screenshots/art-alpine.webp) |
| 7 日間の番組表 | オーロラのフォトフレーム |
| [![日付とチャンネル別に番組を確認](docs/screenshots/art-epg.webp)](docs/screenshots/art-epg.webp) | [![時計を重ねたオーロラの全画面表示](docs/screenshots/art-frame-motion.webp)](docs/screenshots/art-frame-motion.webp) |

## リモコンの使い方

| 画面 | 操作 |
| --- | --- |
| チャンネル画面 | 方向キーで移動し、決定キーで再生します。決定キーを長押しすると、お気に入りやカバー画像を変更できます。 |
| 再生中 | 上下キーで選局、左右キーで音量調整。数字キーでチャンネル番号を直接入力できます。 |
| サイドバー | 決定キーで開きます。左右キーでグループ、お気に入り、履歴を切り替え、上下キーで選局します。 |
| 再生オプション | 決定キーの長押しかメニューキーで開きます。音声、画面比率、予備の配信先、再生情報、停止タイマーを選べます。 |
| フォトフレーム | ホーム画面で「外观」を長押しします。左右キーで写真、上下キーで切り替え間隔、決定キーで時計の表示、メニューキーで時計のデザインを変更します。 |

## 再生とカスタマイズ

- HTTP(S) 経由の HLS、端末で再生可能なメディア形式、RTSP ユニキャストに対応しています。チャンネル検索、お気に入り、視聴履歴、予備の配信先を利用できます。
- 横長ポスター、自動グリッド、大きな文字の一覧から選べます。ライトモードとダークモードも切り替えられます。一部の旧型テレビでは、選局時の待ち時間を短縮するため HLS 再生にデコーダーを 1 つだけ使います。[実機テストの条件と測定結果](docs/verification.md)
- 壁紙には写真、GIF、アニメーション WebP、H.264 の MP4 を使えます。スマートフォンからの送信は 1 回につき 6 件、合計 24 MiB までです。動画は最長 30 秒で、取り込み時に音声を削除します。メモリの少ない機種では静止画で表示することがあります。[風景サンプル](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-samples.zip)
- ペアリングにはローカルネットワーク上の HTTP を使います。信頼できるネットワークで操作し、QR コード、配信 URL、個人の写真は公開しないでください。同時接続数に制限がある場合は、設定で「单路播放」を有効にします。

## ソースからビルドする

JDK 17、Android SDK Platform 34、Build Tools 34.0.0 を用意します。`ANDROID_HOME` を設定するか、Git の管理対象外の `local.properties` に `sdk.dir` を記述します。Windows では `./gradlew` の代わりに `gradlew.bat` を使います。

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:lintRelease :app:assembleRelease
```

署名を設定しない場合、リリース版の APK は未署名で生成されます。秘密鍵は同梱していません。[プライバシーと公開前の確認](PRIVACY.md) · [詳細マニュアル（中国語）](docs/manual.zh-CN.md) · [不具合を報告](https://github.com/cc-evan/TideTV/issues)

## ライセンス

TideTV は [GNU GPL v3](LICENSE) の下で配布しています。[著作権・変更履歴](NOTICE)、[ビジュアル素材の出典](docs/artwork.md)、[Apache 2.0](docs/licenses/Apache-2.0.md)、[JLayer の LGPL 2.1](docs/licenses/LGPL-2.1.md) もご覧ください。
