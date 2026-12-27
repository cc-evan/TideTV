# 潮汐 TV · TideTV 1.4.1

[下载 Android TV 安装包](https://github.com/cc-evan/TideTV/releases/download/v1.4.1/TideTV-1.4.1.apk) · [完整离线包与操作视频](https://github.com/cc-evan/TideTV/releases/download/v1.4.1/TideTV-1.4.1-complete.zip) · [版本说明与校验值](https://github.com/cc-evan/TideTV/releases/tag/v1.4.1) · [GPLv3](LICENSE)

面向 Android TV、投影仪和电视盒子的中文横屏播放器，最低 Android 6.0。遥控器可以完成导入、换台、收藏、查看节目表和调整播放设置。没有订阅时可先用 6 段原创、无声的本地短片练习。直播频道、账号和真实节目单由用户自行提供。

TideTV is an Android TV live player with remote navigation, M3U and TXT playlists, XMLTV guides, custom artwork and an offline demo. Bring your own authorized streams. No live TV subscriptions or channel lists are bundled.

基于 [AaronHvang/Bolt-IPTV v1.0.1](https://github.com/AaronHvang/Bolt-IPTV/tree/v1.0.1) 修改，应用 ID 为 `tv.tide.live`。从潮汐 TV 1.1.0 至 1.4.0 可用同一签名的安装包直接升级，保留已有配置。Bolt IPTV 和潮汐 TV 可以同时安装，两者的数据分开存储。建议先保留自己的订阅地址或原文件。

[下载交互指南与裁图工具](https://github.com/cc-evan/TideTV/releases/download/v1.4.1/TideTV-1.4.1-guide.html) · [验证记录](docs/verification.md) · [播放菜单](docs/screenshots/art-menu.webp) · [节目表](docs/screenshots/art-epg.webp)

![横向海报，频道封面换成窗边小猫](docs/screenshots/art-cinema.webp)

## 1.4.1 换台修复

本次更新优化数字选台、方向键切换以及 HLS 首帧恢复。新旧版实测数据和测试条件见[电视换台验证](docs/verification.md)。1.4.0 的外观演示、样例和操作教程仍然适用。

## 先试试这三步

1. 在[欢迎页](docs/screenshots/art-start.webp)选择「外观」。已有频道时，按菜单键、点击图片图标，或进「设置 → 外观与壁纸」。内置海岸、[雪山](docs/screenshots/art-alpine.webp)、[沙丘](docs/screenshots/art-dunes.webp)、[动态极光](docs/screenshots/art-north.webp)和极简纯色。不导入直播源也能换壁纸。
2. 在壁纸库打开「显示设置 → 频道布局」。左右切到[横向海报](docs/screenshots/art-showcase.webp)，按两次返回。选择「离线体验」，左右选台，上键进入分类和搜索。想一次看更多频道，可以选[自动网格](docs/screenshots/art-grid.webp)、3、[4](docs/screenshots/art-four.webp) 或 [5 列](docs/screenshots/art-five.webp)，也可选[大字列表](docs/screenshots/art-list.webp)。窄屏、低内存和放大字体后空间不足的设备会收起横向海报或减少列数。
3. 长按频道卡片，选[自定义封面](docs/screenshots/art-apply.webp)，为这个台选择一张图。要让背景也跟着选台变化，壁纸选「跟随频道」。想恢复原有卡片，重新进入封面设置，选择「原始封面」。

## 自己的照片、动图和短视频

- 在电视选「手机上传」，同一可信局域网内的手机扫码。可多选、预览并移除项目。[手机上传页](docs/screenshots/art-upload.webp)会显示剩余空间。成功后电视[停在第一项](docs/screenshots/art-batch.webp)，左右预览，确认才会换壁纸。电视有系统文件选择器时也可从 U 盘逐个导入。
- 确认键同时应用到欢迎页和频道页。「分别设置」可以只改其中一页。进入[显示设置](docs/screenshots/art-layout.webp)选择铺满、完整显示、靠左或上、靠右或下，调整遮罩明暗和顶部主图或全屏样式。首页时钟、网格台号与卡片节目名可分别开关。「设置 → 深色模式」可以切换[浅色](docs/screenshots/art-light.webp)。首次使用仍为深色自动布局，升级保留原偏好。
- 长按首页的外观按钮，或在壁纸库选择「全屏欣赏」。左右切换，上下调整轮播，确认键显隐时钟，菜单键在[简约](docs/screenshots/art-frame.webp)、[玻璃](docs/screenshots/art-glass.webp)和[大字](docs/screenshots/art-clock.webp)间切换。相框时钟每两分钟换一个角落。相框轮播与首页壁纸轮播分别设置，默认关闭。选用个人壁纸并开启轮播会展示整个个人相册。内置风景单独轮播。
- 「管理相册」中能重命名、应用或删除。删除会还原用到该项的壁纸与封面，保留手机或 U 盘原文件。「恢复显示默认」保留相册、封面和深浅色偏好。清除应用数据或卸载会清空相册，重要文件请保留原件。
- 电脑或手机打开离线指南中的「预览并裁剪照片」，可本地拖动、缩放、旋转照片，参照深色或浅色欢迎页构图。导出 1920 × 1080 JPG，参考文字和遮罩不会进入文件。裁图工具不会主动上传图片。动态文件请直接用电视扫码发送。

| 文件 | 识别条件与显示策略 |
| --- | --- |
| JPG、PNG、静态 WebP | 每张最多 12 MiB、4000 万像素、最长边 16384。保留比例。透明区域在卡片中会被展平 |
| GIF、动态 WebP | GIF 从 Android 6 起支持，动态 WebP 需要 Android 9 及以上。上限为 360 帧，画布最长边 2048、面积不超过 1920 × 1080，画布面积乘帧数不能超过 2 亿。老设备建议使用 640 × 360 GIF。不支持 APNG |
| HEIC、静态 AVIF | HEIC 从 Android 9 起尝试解码，AVIF 从 Android 12 起尝试解码。具体取决于电视的解码能力，失败时可另存为 JPG |
| 本地 H.264 MP4 | 单个最大 24 MiB、30 秒、30 帧/秒、最长边 1920，画幅面积不超过 1920 × 1080。保存一条视频轨和静态封面。低内存机型或当前无法播放时显示封面，不播放声音 |
| 相册与传输 | 最多 12 项、媒体合计 72 MiB，另有缩略图和临时空间。每次手机上传最多 6 项、合计 24 MiB，整批检查后保存。壁纸二维码 5 分钟内有效，成功、关闭窗口或离开应用后失效 |

频道卡片始终显示静态封面。背景视频与直播分开，离开首页会暂停动态壁纸，进入播放器前会释放背景解码器。视频壁纸在用时暂停频道抓帧。开启「减少动态」会暂停动图、视频壁纸与轮播，并减少卡片缩放。外观参考 [Apple 的电视焦点与选择说明](https://developer.apple.com/design/human-interface-guidelines/focus-and-selection)，保留 TideTV 的原生 Android 操作习惯和[原创素材](docs/artwork.md)。

## 第一次使用

1. 用电视文件管理器打开 `TideTV-1.4.1.apk`，按系统提示安装。已授权的测试设备也可以用 `adb install -r TideTV-1.4.1.apk`。完整交付包请先解压，打开其中的 HTML 指南，可看 30 秒外观演示、对比不同界面，或按章节观看约 3 分 40 秒的操作教程。源码包不含发布密钥、安装包或操作视频。
2. 没有列表时选择「离线体验」。按确认播放，按上下换台。返回频道页，再按两次返回即可退出。练习用的节目单是示例，体验中的收藏和最近记录不写入个人观看历史。
3. 让手机和电视连入同一可信局域网。选「扫码添加」，用手机浏览器扫码，提交订阅地址、上传 M3U/TXT 或粘贴频道文本。只有一个媒体地址时勾选「这是单个频道的视频地址」。二维码含一次性访问令牌，最长 10 分钟有效，成功提交、关闭窗口或应用进入后台后失效。请勿分享二维码或带鉴权参数的链接。
4. 也可用「手动导入」从电视输入地址或选择本地文件。后续可在「管理播放源」中修改、停用、刷新或删除。部分盒子没有文件选择器，可以改用手机上传。导入本地文件时请用完整的媒体地址。
5. 导入后会自动读取频道。节目单默认跟随启用的订阅，可在「设置 → 节目单地址」更改为手动 XMLTV 地址或关闭。只处理设备有权访问的内容。

## 遥控器

| 位置或按键 | 操作 |
| --- | --- |
| 首页 | 方向键移动，按确认播放，长按确认管理收藏与封面，放大镜按名称、分类、台号或 tvg-id 搜索 |
| 外观 | 首页按菜单打开壁纸库，长按外观按钮直达相框。在壁纸库按菜单进入显示设置，按播放键全屏欣赏 |
| 数字键 | 首页和播放时都能输入台号，支持前导零与超过四位的台号，确认键立即选择 |
| 播放中 | 上下换台，左右调节设备音量，短按确认显示侧栏，长按确认或按菜单键打开播放选项 |
| 侧栏 | 左右切换全部、收藏、最近及分组。上下选台，确认播放。频道加减键或翻页键跨页移动 |
| 播放选项 | 收藏、上一台、画面比例、音轨、播放信息、重新连接、定时停止。多线路时额外显示切换线路 |
| 定时停止 | 15、30、60 或 90 分钟后停止播放并返回频道页，可以取消，电视仍保持开机 |
| 返回键 | 关闭已打开的侧栏或菜单，清除搜索，退出播放或回到顶部导航。主动显示的播放控件会先收起 |

## 播放与管理

- **快速换台**。数字键输入的台号不能再补成其他频道时立即选台。方向键单按等待 70 毫秒，按住时按 140 毫秒合并连续操作。相邻频道预热就绪后可直接接管。部分 Android 6–7 电视的 MStar 硬解对双路接管支持不稳定，遇到这类解码器时 HLS 自动使用「兼容直连」，保留用户的预热设置。
- **首帧恢复**。HLS 视频起播时，每 200 毫秒检查一次。起播满 1.4 秒，且连续至少 0.8 秒有不低于 1 秒的缓冲但还没有画面时，先立即重开当前线路。仅在已选中视频轨且画面可显示时启用。普通播放无进展的保护仍为 15 秒。自动恢复与切备用线路合计最多两次，连续正常播放 20 秒后恢复次数。
- **控制资源占用**。正常播放约 0.9 秒后按换台方向预热下一台，未接管的备机在 12 秒后释放。预览只处理停稳后可见的频道。系统报告低内存、应用堆小于 128 MiB 或设备可见总内存不超过 1,280 MiB 时自动停用额外解码。连接数受限的订阅可以手动开启「单路播放」。
- **记住进度与位置**。仅在播放得到确认后记录最近观看，最多 30 个频道。选择「最近 → 清空记录」或关闭「记住最近观看」可清除历史。默认不自动播放，愿意接着看的用户可以开启「启动时继续观看」。回到前台时保持手动暂停状态。
- **快速找台**。按频道 ID 和分类建立索引。大型列表刷新时避免昂贵的全量差异计算。播放侧栏仅创建附近最多 11 个分类按钮。关闭「频道网格视图」可以改用大字列表。支持深浅两种主题，窄屏自动调整布局。
- **订阅与节目单**。后台加载本地缓存，通常并行刷新两个源，低内存设备串行。支持 ETag 和 Last-Modified，添加来源时优先单独更新。空响应、异常或读取失败时保留上次成功列表。节目单支持 gzip、频道别名和时区，按可见区域绘制今天起七天的节目。
- **隐私与诊断**。移除原先会导出频道地址的查询接口。播放信息不显示完整地址和令牌，按播放器实际启用的音视频格式及解码器显示。扫码使用局域网 HTTP，播放源和最近观看保存在应用自己的数据目录。控制播放源的提供方仍会收到其媒体请求。

## 格式和边界

- 支持 HTTP(S) 下的 HLS、Media3 可以解码的常规媒体和 RTSP 单播。对无后缀 HTTP 地址会结合响应类型、重定向路径及内容开头识别 HLS。首次需要切换解析器时会重新读取清单。本版保留 JLayer 的 MP2 软解。原生 UDP/RTP 组播、RTMP、网页播放地址和需要单独授权客户端的受保护内容不在支持范围。
- M3U 支持订阅相对地址、`#EXTGRP`、`#EXTVLCOPT:http-user-agent`、`http-referrer`。TXT 支持 `分类,#genre#` 及 `频道名,地址`。多个地址可用 `#` 连接，分隔符后需跟完整 HTTP、HTTPS 或 RTSP 地址，最多保留主线路和 7 条备用线路。单独的 URL 片段不会拆成线路。
- 单个播放列表解压后最多 8 MiB、5 万个频道，支持 UTF-8 和常见中文编码。XMLTV 解压后最多 16 MiB、1.2 万个频道和 16 万条有效节目。设备内存、列表长度和数据质量均会影响实际可加载的规模。
- 「播放信息」中的首帧耗时从本次调台开始连接算起，包含首帧前的自动恢复时间，不含遥控器按键、按键合并等待和电视面板的显示延迟。请参照[测试条件与已知限制](docs/verification.md)。

## 从源码构建

JDK 17、Android SDK Platform 34、Build Tools 34.0.0。设置 ANDROID_HOME 或在 local.properties 中指定 sdk.dir。项目使用 Gradle Wrapper 8.9。在 Windows 上使用 gradlew.bat。

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:lintRelease :app:assembleRelease
```

发布包启用 R8 和资源压缩。未配置签名时输出未签名 APK。可通过环境变量 `TIDE_STORE_FILE`、`TIDE_STORE_PASSWORD`、`TIDE_KEY_ALIAS`、`TIDE_KEY_PASSWORD` 配置，或在不提交的 keystore.properties 中提供 storeFile、storePassword、keyAlias、keyPassword。本机可使用 scripts/release.ps1 读取当前 Windows 用户的本地签名。请妥善保存自己的密钥，后续覆盖安装需要同一签名。

重新生成离线短片和封面可在项目根目录使用 JDK 17 和带 libx264、libwebp 的 FFmpeg 执行 `java -Djava.awt.headless=true scripts/Scenes.java`。使用 `java scripts/Aurora.java` 可重建动态壁纸。源码包已包含 6 段 MP4、对应封面和相册资源，无需在编译前再生成。`python scripts/export_guide.py` 可将 HTML 指南的截图嵌入单文件。导出的指南与安装包、样例 ZIP、外观演示、教程、字幕、源码和 PDF 放在同一目录即可离线使用。要在源码中直接打开指南，请先把交付文件解压到项目根目录的 dist 文件夹。

## 如何重复界面测试

以下脚本用于隔离的 Android TV 模拟器，设备名以 `emulator-` 开头。运行前配置好 adb。以 1920 × 1080、320 dpi、默认字体和自动布局开始，在「离线体验」中选中第二张卡片。横向海报测试要求设备不处于低内存模式，当前使用「跟随频道」并允许动态效果。

```sh
python scripts/focus_check.py --device emulator-5554
python scripts/appearance_check.py --device emulator-5554
```

前者重复移动 120 次，后者检查动图、横向海报、播放返回和切回自动排列。脚本仅操作测试界面。测试用户媒体验收时可用[示例照片](docs/samples/window-cat.jpg)、[极光动图](app/src/main/assets/gallery/north.gif)和[山间列车](app/src/main/assets/trial/rail.mp4)。

本地 HLS 压测请在一个终端运行 `python scripts/live_lab.py`，另一个终端运行 `adb -s emulator-5554 reverse tcp:19821 tcp:19821`。在模拟器中仅导入 `http://127.0.0.1:19821/playlist.m3u`，播放一台并打开「播放信息」。在电脑运行 `python scripts/soak.py --device emulator-5554 --rounds 12`，每 12 次切换记录一次台号、首帧和进程内存。测试结束后可撤销端口转发。详见[验证记录](docs/verification.md)。

## 反馈与贡献

欢迎提交 [Issue](https://github.com/cc-evan/TideTV/issues) 或 Pull Request。报告播放问题时，请附上系统版本、应用版本、播放协议、出现问题的操作步骤和脱敏后的播放信息。请勿上传真实播放列表、登录信息、含鉴权参数的地址、配对二维码或个人相册。可以使用仓库中的本地测试服务复现问题。

提交修改前请运行 `./gradlew :app:testDebugUnitTest :app:lintRelease`。涉及遥控器行为的修改，请一并说明在电视或模拟器上验证的按键路径。

## 后续最值得做的改进

1. 在低内存电视盒子、主流 4K 电视和投影仪实测长时间动态壁纸、HDR 明暗与遥控器重复键。先按真实机型记录内存与丢帧，再决定设备阈值。
2. 个人相册当前共用一组。多人共用电视时，按房间或家人单独选取可轮播的照片会更灵活。现在可关闭轮播、只展示选中的照片。
3. 手机竖拍视频和实况照片的封装差异较大。本版提供本地照片裁图和 H.264 MP4 导入，其他编码可以先在拍摄设备上导出兼容短片。

## 来源和许可

Copyright (C) 2026 Aaron Huang. 基线提交 [da749fe](https://github.com/AaronHvang/Bolt-IPTV/commit/da749fe37c859bdc86108926d1de0046fbd84974)。2026-12-27 修改了播放器、订阅、节目单、遥控器导航、视觉资源和构建配置。独立名称与图标，未使用原版发布密钥。本修改版按 [GNU GPL v3.0](LICENSE) 提供。对外分发 APK 时，请一并提供对应版本的完整源码和许可。

主要依赖包括 AndroidX（含 ExifInterface）、Media3（含 MP4 封装组件）、Kotlin、kotlinx.coroutines、ZXing（[Apache 2.0](docs/licenses/Apache-2.0.md)）及 JavaZoom 的 [JLayer 1.0.1.4](https://repo.maven.apache.org/maven2/com/googlecode/soundlibs/jlayer/1.0.1.4/)（[LGPL 2.1](docs/licenses/LGPL-2.1.md)）。依赖版本与坐标见 [app/build.gradle.kts](app/build.gradle.kts)。
