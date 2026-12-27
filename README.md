# 潮汐 TV · TideTV

**简体中文** · [English](README.en.md) · [日本語](README.ja.md)

一款用遥控器操作的 Android TV 播放器。打开电视，从暮色海岸进入自己的频道、节目表和风景相册。

[![灯塔与海岸。欢迎页提供扫码添加、手动导入、离线体验与外观设置](docs/screenshots/coast-welcome.png)](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-look.mp4)

**[下载 1.4.2 安装包](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2.apk)**　·　[30 秒演示](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-look.mp4)　·　[完整离线包](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-complete.zip)　·　[更新说明与校验值](https://github.com/cc-evan/TideTV/releases/tag/v1.4.2)

支持 Android 6.0 及以上的电视、盒子和投影仪。**应用不含直播源、账号或订阅。** 没有播放列表也能用内置的 6 段原创无声短片体验操作。

## 看看实际操作

[![实录动图，展示频道网格、选台侧栏、海岸、雪山与动态极光。点击获取 30 秒视频](docs/media/tide-preview.webp)](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-look.mp4)

点击上方动图获取原速演示。想照着遥控器一步步操作，可看 [1 分 57 秒上手教程](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-guide.mp4)，离线指南可在视频下方切换英文或日文字幕。也可以下载[中文字幕](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-guide.srt)或[按键速查卡](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-keys.pdf)。完整离线包中有可跳转章节的 HTML 指南和本地照片裁剪工具。

## 第一次打开

1. **安装**　用电视的文件管理器打开 APK。已装同签名的潮汐 TV 可直接覆盖升级，保留原有列表和设置。
2. **试播**　选「离线体验」，用方向键选择一段短片，按确认播放。播放时按上下键换台。
3. **导入**　在同一可信局域网内选择「扫码添加」，用手机发送自己有权使用的订阅地址、M3U 或 TXT 文件。也可以在电视上选择「手动导入」。节目表支持 XMLTV 和 gzip 压缩。
4. **选外观**　在欢迎页选「外观」，或在频道页按菜单键。选中风景后按确认应用，也可以分别设置欢迎页和频道页。

| 横向海报 | 雪山壁纸 |
| --- | --- |
| [![选中频道后，横向海报显示节目与进度](docs/screenshots/art-showcase.webp)](docs/screenshots/art-showcase.webp) | [![雪峰与湖面倒影](docs/screenshots/art-alpine.webp)](docs/screenshots/art-alpine.webp) |
| 七天节目表 | 极光相框 |
| [![按日期与频道查看节目表](docs/screenshots/art-epg.webp)](docs/screenshots/art-epg.webp) | [![带有时间的全屏动态极光](docs/screenshots/art-frame-motion.webp)](docs/screenshots/art-frame-motion.webp) |

## 遥控器

| 场景 | 操作 |
| --- | --- |
| 频道页 | 方向键移动，确认播放，长按确认收藏或更换封面。 |
| 播放中 | 上下换台，左右调音量。输入台号可直达频道。 |
| 选台侧栏 | 短按确认打开。左右切换分类、收藏或最近观看，上下选台。 |
| 播放选项 | 长按确认或按菜单键，切换音轨、画面比例或备用线路，查看播放信息，也可设定时停止。 |
| 全屏相框 | 长按首页「外观」。左右切图，上下调整轮播，确认显隐时钟，菜单键切换样式。 |

## 播放与个性化

- 支持 HTTP(S) 下的 HLS、设备能解码的常规媒体和 RTSP 单播。支持频道搜索、收藏、最近观看和同一频道的多条线路。
- 可选横向海报、自动网格或大字列表，支持深色与浅色。部分旧电视播放 HLS 时自动使用兼容直连。[换台验证与测量方法](docs/verification.md)
- 照片、GIF、动态 WebP 和无声 H.264 MP4 可用于壁纸。手机每批最多 6 项、合计 24 MiB。视频最长 30 秒，导入后移除声音。低内存设备可能使用静态封面。[风景样例](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-samples.zip) · [格式与容量限制](docs/manual.zh-CN.md)
- 配对使用局域网 HTTP。只在可信网络内操作，不要分享配对码、真实播放地址或相册。若订阅限制连接数，可开启「单路播放」。

## 从源码构建

准备 JDK 17、Android SDK Platform 34 和 Build Tools 34.0.0。配置 `ANDROID_HOME` 或未提交的 `local.properties`。在 Windows 上将 `./gradlew` 换成 `gradlew.bat`。

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:lintRelease :app:assembleRelease
```

未配置自己的签名时，Release 构建输出未签名 APK。仓库不包含发布密钥。[完整手册](docs/manual.zh-CN.md) · [隐私与发布检查](PRIVACY.md) · [提交问题](https://github.com/cc-evan/TideTV/issues)

## 开源许可

潮汐 TV 按 [GNU GPL v3](LICENSE) 发布。[版权与修改记录](NOTICE) · [视觉资源](docs/artwork.md) · [Apache 2.0](docs/licenses/Apache-2.0.md) · [JLayer 的 LGPL 2.1](docs/licenses/LGPL-2.1.md)
