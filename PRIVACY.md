# 隐私与公开发布 · Privacy · プライバシー

[简体中文](README.md) · [English](README.en.md) · [日本語](README.ja.md)

## 使用与反馈

- 使用「离线体验」演示即可。频道、订阅地址、请求头、节目表、观看记录和个人相册均属于私人数据。播放或刷新在线内容时，电视会向您指定的服务发出网络请求。
- 手机导入使用局域网 HTTP。仅在可信网络内打开配对窗口，用完立即关闭。请勿转发二维码或拍摄配对界面。
- 频道与线路信息只显示连接协议，不显示服务器地址。扫码、手动连接和地址编辑窗口会请求 Android 限制截屏。不同设备的支持程度不同，投屏时这些窗口可能不显示。
- 只有主动选择「复制地址」时才会把播放链接写入剪贴板。系统支持时会标记为敏感内容，但仍请谨慎粘贴。调试版和正式版均不自动导出 MP2 音频样本。
- 在公开问题中写明应用版本、Android 大版本、复现步骤、预期与实际结果。只用虚构数据复现。不要上传完整日志、设置备份、设备标识、带个人信息的截图或录屏。

## Using TideTV and reporting problems

- Use the offline demo for public examples. Playlists, request headers, schedules, viewing history and personal media are private. Opening or refreshing online content contacts the services you select.
- Phone import uses HTTP on your local network. Pair only on a trusted network, then close the pairing screen. Keep pairing codes and QR images private.
- Channel and route details show the protocol and omit server addresses. Pairing and address entry windows request screenshot protection from Android. Device support varies, and these windows may be hidden when casting.
- Choosing Copy places the link on your clipboard and marks it as sensitive on supported systems. Paste carefully. Both debug and release builds keep the MP2 decoder from automatically writing audio samples to disk.
- Include the app version, Android major version, steps, expected result and actual result in a public issue. Use fictional examples. Omit full logs, backups, device identifiers and images or recordings containing personal information.

## 利用時と不具合報告時の注意

- 公開デモにはオフライン体験をお使いください。プレイリスト、リクエストヘッダー、番組表、視聴履歴、個人の写真や動画は非公開の情報です。オンライン再生や更新時には、指定したサービスと通信します。
- スマートフォンからの取り込みにはローカルネットワークの HTTP を使います。信頼できるネットワークでのみペアリングし、完了後は画面を閉じてください。コードや QR 画像は共有しないでください。
- チャンネルや接続先の詳細にはプロトコルのみを表示し、サーバーのアドレスを隠します。ペアリングやアドレス入力画面では Android にスクリーンショットの制限を要求します。端末によって動作が異なり、画面共有時に表示されないことがあります。
- アドレスをコピーすると、対応端末ではクリップボードの内容に機密情報の印を付けます。貼り付け先にご注意ください。デバッグ版、リリース版ともに MP2 音声サンプルの自動保存は行いません。
- 公開の報告にはアプリのバージョン、Android のメジャーバージョン、再現手順、期待した結果と実際の結果を記載してください。架空のデータを使い、ログ全文、バックアップ、端末識別子、個人情報を含む画像や動画の掲載は避けてください。

## 发布前检查 · Release checklist · 公開前の確認

在完整的 Git 本地仓库中使用 Python 3.10 或更高版本。先明确选择需要提交的文件，再检查暂存区、可达历史和本地发布包。可重复传入 `--asset`。

Use Python 3.10 or later in a full checkout. Stage only the intended files. Review the index, reachable history and each distribution file. Repeat `--asset` for additional files.

完全な Git リポジトリで Python 3.10 以降を使います。必要なファイルだけをステージし、インデックス、到達可能な履歴、配布ファイルを確認します。`--asset` は複数指定できます。

```sh
python -B scripts/audit_public.py --history
python -B scripts/audit_public.py --history --asset dist/TideTV-1.4.2-complete.zip
```

| 检查项 | English | 日本語 |
| --- | --- | --- |
| 检查作者与提交者，使用 GitHub 隐私邮箱。禁止提交本机路径、内网信息、令牌、私钥与真实播放地址。 | Verify author and committer privacy addresses. Exclude local paths, network details, tokens, private keys and real stream URLs. | 作成者とコミッターの非公開用メールを確認し、ローカルパス、内部ネットワーク情報、トークン、秘密鍵、実際の配信 URL を除外します。 |
| 离线扫描只能发现部分风险。逐项复核网页、图像、视频、音频、字幕、文档、元数据及嵌套压缩包。 | The offline scan is a partial check. Inspect rendered pages, images, video, sound, captions, documents, metadata and nested archives manually. | オフライン検査だけでは不十分です。表示されたページ、画像、映像、音声、字幕、文書、メタデータ、入れ子のアーカイブも確認します。 |
| 发现风险先停止发布。发布后匿名复查网页和下载文件。发现泄露请私下告知维护者，避免公开重复敏感值。 | Pause publication on suspected exposure. Recheck pages and downloads anonymously after publishing. Notify the maintainer privately without reposting the data. | 漏えいの疑いがあれば公開を止めます。公開後は未ログインでページと配布物を再確認します。機密情報を転載せず、非公開で管理者に知らせてください。 |

从最新版删除文件并不会抹去历史。Removing a file from the latest version leaves earlier revisions intact. 最新版からの削除だけでは過去の履歴は消えません。
