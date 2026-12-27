# 潮汐 TV 1.4.0 验证记录

测试日期为 2026-12-27。应用 ID 为 `tv.tide.live`，版本号 6。使用 Android TV 模拟器、电脑上的移动尺寸 Chromium 和项目内的本地直播测试服务。未使用真实订阅、私人媒体、实体手机或电视。上版验收项目保留在 [1.3.0](verification-1.3.md) 和 [1.2.0](verification-1.2.md)。

## 从默认界面开始

新装仍显示海岸与自动网格，升级保留原有深浅色偏好。以下功能均使用遥控器实测。

| 操作 | 检查结果 |
| --- | --- |
| 深浅色与横向海报 | 在[壁纸库](screenshots/art-batch.webp)按菜单，在[显示设置](screenshots/art-layout.webp)选择横向海报。可切换[深色](screenshots/art-cinema.webp)和[浅色](screenshots/art-light.webp)。从第一台移到[最后一台](screenshots/art-showcase.webp)，标题、大图、台号和节目进度一起更新，进入播放再返回仍在同一台。没有 EPG 时不显示虚构进度 |
| 网格与列表 | 复核[三列](screenshots/art-grid.webp)、[四列](screenshots/art-four.webp)、[五列](screenshots/art-five.webp)与[大字列表](screenshots/art-list.webp)。隐藏首页时钟和网格台号后仍可浏览。恢复显示默认后[保留了个人封面及浅色主题](screenshots/art-restore.webp) |
| 独立背景与封面 | 在「分别设置」中仅更新[欢迎页](screenshots/art-landing.webp)，[频道页仍显示雪山](screenshots/art-separate.webp)。长按频道打开[菜单](screenshots/art-custom.webp)，将一张照片[设为封面](screenshots/art-apply.webp)。在「管理相册」重命名和删除同一张同时用作封面与壁纸的照片，检查两处引用清空，电视副本移除，样例原文件保留 |
| 动态展示 | [GIF 壁纸](screenshots/art-north.webp)、动态 WebP、[MP4](screenshots/art-running.webp)连续采样可见画面变化。开启[减少动态](screenshots/art-reduced.webp)后，连续三次截屏的文件散列相同。进入直播播放时系统背景播放器已释放，返回首页后恢复 |
| 轮播与时钟 | 开启 30 秒首页轮播后，在同一页先后捕获[雪山](screenshots/art-alpine.webp)和[沙丘](screenshots/art-dunes.webp)。相框单独开启 15 秒轮播，确认切换、循环和退出。检查[简约](screenshots/art-frame.webp)、[玻璃](screenshots/art-glass.webp)及[大字](screenshots/art-clock.webp)。长按外观按钮直接进入相框，返回后恢复原焦点 |
| 帮助 | [双栏帮助](screenshots/art-help.webp)能用方向键浏览十题。上、下滚动到边界，右侧可进入相应设置。模拟小屏和系统字体放大 120% 后仍可见[完整操作区](screenshots/art-helpmini.webp) |

## 文件与设备兼容性

| 测试环境 | 结果 |
| --- | --- |
| Android 6，API 23，1280 × 720，213 dpi，1 GB | 手机网页一次提交 JPG、GIF 和 MP4 成功。[低内存频道页](screenshots/art-lite.webp)收起大图。640 × 360 GIF 连续四次取样得到不同画面。MP4 自动显示[静态封面](screenshots/art-low.webp)。离线短片能继续播放 |
| Android 9，API 28，1920 × 1080，320 dpi | 主录屏环境。JPG、PNG、GIF、动态 WebP、[HEIC](screenshots/art-heic.webp)和 H.264 MP4 均导入成功。没有系统文件选择器的模拟器用测试提供程序签发临时读取授权，导入 900 × 1600 竖版校准图。检查铺满和完整显示。AVIF 在本机被拒绝，提示转换为 JPG |
| Android 16，API 36，1920 × 1080，320 dpi | JPG、HEIC、[AVIF](screenshots/art-avif.webp)、动态 WebP 和 MP4 混合批次成功。GIF、动态 WebP 和视频做多次画面取样。缩至 1280 × 720 及系统字体 120% 后，检查壁纸预览和滚动设置面板 |
| 手机网页 | 在 320、390、430 和 768 像素视口检查深浅色页面、[多选预览](screenshots/art-upload.webp)、移除、成功和无效选择。测试使用本机 ADB 端口转发与电视内置服务通信，未向其他域发出请求。手机端连接真实家庭路由器和浏览器授权仍需实机验证 |

用原有动画画面和无声 AAC 测试轨制作 8 秒 H.264 样例，含双向预测帧。早期实现使用系统封装器时，Android 6 会在导入时停住。最终使用 Media3 1.4.1 封装视频，并仅处理自身输出的单轨时间表。取回测试版保存文件，用 FFprobe 查得 960 × 540、192 帧、约 8 秒、仅一条 H.264 视频轨，随后整体解码。系统封装器的版本差异见 [MediaMuxer 文档](https://developer.android.com/reference/android/media/MediaMuxer)。HEIC、AVIF 等仍取决于设备的[媒体格式支持](https://developer.android.com/media/platform/supported-formats)。

在同一批次中发送第一张有效照片和第二个无效文件，收到第 2 项失败的提示，检查到相册未增加、临时目录未残留。测试还覆盖不完整请求、重复长度、超出上限、过期令牌、错误端点、并发提交和关窗取消。修正测试等待条件后，7 个本地传输测试重复 40 轮，280 次全通过。

导出测试 JPG 后通过上传页将其与 HEIC、AVIF、GIF 和带旋转信息的短片一起交给签名版。再次导入测试用竖屏视频，选择完整显示后验证[方向、画幅和两侧底色](screenshots/art-portrait.webp)，四次截屏均不同。在第 12 项导入后，[容量提示](screenshots/art-limit.webp)阻止写入第 13 项。

## 观看与升级

- 在 1.3.0 通过手机页面导入本地 HLS 与 XMLTV，播放并收藏第 2 台。使用同签名的 1.4.0 覆盖安装，确认[列表、节目单和选中项](screenshots/art-upgrade.webp)、[收藏](screenshots/art-favorites.webp)、[最近观看](screenshots/art-recent.webp)保留。
- 本地源复核数字直达、[播放条](screenshots/art-player.webp)、[侧栏](screenshots/art-side.webp)、[长按菜单](screenshots/art-menu.webp)、[定时停止选项](screenshots/art-timer.webp)、[今天](screenshots/art-epg.webp)与[明天](screenshots/art-tomorrow.webp)节目、[单路播放](screenshots/art-settings.webp)和帮助入口。
- Android 9 以约 3 秒间隔在 6 个本地 HLS 测试频道间连续换台 144 次，历时 482.3 秒。每 12 次核对台号、播放状态与进程，12 个检查点全部匹配，应用进程没有重启。含初始基准的内存 PSS 采样为 62,924 至 66,868 KiB。[检查点数据](soak-1.4.csv)中，播放器报告的 12 个首帧样本为 41 至 94 ms，中位数 58 ms。这只是本地测试流的连接到解码首帧时间，不含遥控器按键和屏幕显示开销，不能推算公网速度。
- 早期换台测试在第 96 次时，系统 UI 自动化工具返回空树。现场查看播放器状态正常。脚本改为仅对缺失的系统 UI 树最多读取 3 次，并再次确认进程一致。完整重跑中有 3 次读取为空，重读均成功，未重新发送按键。错台、播放失败或进程更换仍然直接判定失败。
- 在 Android 16 的正式安装包中执行 `scripts/focus_check.py`。模拟器完成 30 次有间隔按键和 90 次快速按键，焦点和顶部标题回到第 2 台，进程未更换。再用 `scripts/appearance_check.py` 检查极光连续四次取样、打开横向海报，在第 2 与第 6 台之间往返 3 次、共移动 24 次。每次检查选中卡片和标题均匹配。播放后返回和切回自动网格仍保持第 2 台。

## 构建及交付

- 调试版和签名发布版各 105 项 JVM 测试，失败、错误、跳过均为 0。工作区 Android Lint 无错误，20 条警告，集中在依赖更新提示、横屏方向和界面结构建议。无构建缓存的离线复建为 12 条警告，少了依赖更新提示。
- 发布包大小为 8,498,609 字节。已验证 APK v1、v2 签名及 zipalign。与 1.3.0 同一签名证书，SHA-256 指纹为 `38e7c1d4997a9b670d33ae713c6591fbdb18383744c92b2411cdec0e009f96e8`。
- 交付 APK 的 SHA-256 为 `b2ff1465783a1569a1f260b00994cd55d526aed1df59f43c44b8a66628513bc9`。从源码压缩包解压到独立目录，用同一工具链和签名执行无缓存构建，83 个构建任务全部重新执行。两个 APK 各 681 项，DEX、资源和媒体逐项一致。四处差异为 `META-INF/version-control-info.textproto` 及由此变化的签名清单、证书与签名文件。源码包不含签名密钥、本机路径配置或真实播放列表。
- 30 秒预览共 900 帧。操作教程为 1920 × 1080、25 帧/秒、219.8 秒，含片头片尾、11 个可跳转操作章节、59 段中文字幕和轻按键音。对手机上传和添加播放列表两个章节的 1,010 帧逐帧检查，未读出可用二维码。
- 离线 HTML 覆盖 12 种窗口宽度，复核 8 个界面预览、键盘和滑动切换、放大、视频定位、暂停和下载链接。裁图工具[实际验证了拖移、旋转、复位和缩放](screenshots/art-crop.webp)，并检查无效选择和关窗清空。核对输出为 1920 × 1080 JPG，参考图层不进入图片。遥控器卡片按 A4 打印为一页。

## 尚待实机验证

个人电视的遥控器厂商按键、硬件解码、HDR、长时间发热与功耗、U 盘选择器和真实家庭网络无法由模拟器完全覆盖。超出资源上限的内容会提示更换文件，低内存时会降级为静态封面。应用本身不含直播订阅，也不保证外部直播源可用。
