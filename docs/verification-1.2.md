# 潮汐 TV 1.2.0 验证记录

验证日期为 2026-12-27。开发和验证环境为 Windows、JDK 17、Gradle 8.9、Android SDK 34。电视端使用独立的 Android TV 模拟器。测试视频来自项目内六段原创无声动画，通过本地回环服务提供合成 HLS 和节目数据。测试未连接用户的真实电视、付费订阅或第三方直播源。

## 构建和交付物

| 检查 | 结果 |
| --- | --- |
| 应用标识 | `tv.tide.live`，版本 1.2.0，versionCode 4。最低 API 23，目标 API 34。提供普通和电视启动入口 |
| 自动化测试 | Debug 和 Release 各 64 项，失败、错误、跳过均为 0。两种构建运行同一套测试 |
| 静态检查 | Release Lint 为 0 个错误、32 个警告。剩余项涉及依赖版本、中文文案格式、整表刷新、布局建议、电视横屏和矢量资源 |
| 发布签名 | APK 通过 v1、v2 签名校验和 zipalign 检查，签名证书与潮汐 TV 1.1.0 一致 |
| 源码 | 交付源包包含 Gradle Wrapper、GPLv3 许可、6 段短片、生成脚本、单元测试及复测工具。排除私钥、机器配置、实际订阅和构建目录 |
| 操作视频 | 全片解码通过，119.4 秒，1920×1080，25 fps，2,985 帧，H.264、AAC。含 6 个操作章节及片头片尾，32 条中文字幕。声音为遥控器提示音，无配乐和语音旁白 |
| 离线指南 | 桌面与 320–1366 像素间 12 种窗口宽度检查无水平溢出，6 个章节按钮均可跳转播放。加载和操作时无外部网络请求。打印版为 1 页 A4，已渲染检查中文字形与分页 |

### 源码重建

用交付源码另建无 Git 的干净目录，关闭 Gradle 构建缓存，运行签名构建、两套测试及 Lint。83 个任务完整执行，干净目录 Lint 为 0 个错误、25 个警告，与工作区相差 7 条依赖版本提示。两包各有 646 个 ZIP 条目。差异仅在 Git 修订信息 `META-INF/version-control-info.textproto` 和依赖这份信息的 JAR 签名清单、证书文件。应用清单、DEX、编译资源和离线媒体均逐字节一致。没有声称 APK 整体可以逐字节复现。

- 交付 APK 共 3,699,525 字节，SHA-256 为 `adc041771c2149e89f6928c2d01cedfb9510a06df572c7a35062cce02f17d3f0`。
- 主 DEX 的 SHA-256 为 `18d9353591e0e61c7653716a0d184d1f515803d050b5bcd7553e49dcbf3053bd`。
- 1.1.0 和 1.2.0 的签名证书 SHA-256 均为 `38e7c1d4997a9b670d33ae713c6591fbdb18383744c92b2411cdec0e009f96e8`。

## 电视操作

| 环境 | 验证过的行为 |
| --- | --- |
| Android TV 6.0，API 23，1280×720 | [离线短片](screenshots/trial.webp) 循环播放、换台。定时 15 分钟实际运行，到点后[返回第 5 台](screenshots/aftertimer.webp)。用 MediaMTX 1.23.0 仅开放回环 TCP，扫码添加 [RTSP 单频道](screenshots/rtsp.webp)，解出 960×540 H.264 画面 |
| Android TV 6.0，另设 1 GB 运行内存 | 系统未设置低内存标记，报告 256 MiB 应用堆。本版根据总内存停用额外解码。载入 10,000 个频道，首页 7.5 秒观察期内仅请求列表和节目单。输入 10000 后[正常播放](screenshots/liteInfo.webp)，没有另一个频道的媒体请求。返回后[在原卡片长按收藏](screenshots/lite.webp) |
| Android TV 9，API 28，1920×1080 | 在 [1.1.0](screenshots/firstV1.webp) 收藏第 2 台，断开订阅服务，覆盖安装 1.2.0。保留[6 个频道、节目单、浅色模式和焦点](screenshots/upgrade.webp)，[收藏页](screenshots/upgradeFav.webp) 仍有第 2 台。数字换台、[搜索 005](screenshots/search.webp)、[长按确认](screenshots/cardMenu.webp)、[帮助子窗口](screenshots/help.webp) 和设置改色均可操作 |
| Android TV 9，1280×720，320 dpi，系统字体 120% | 检查了[播放源管理](screenshots/compactSources.webp)、节目单、[大字列表](screenshots/bigList.webp)、[设置](screenshots/compactSettings.webp)、二维码和[播放信息条](screenshots/compactFinal.webp)。四个导入与刷新按钮均可见，二维码可读 |
| Android TV 16，API 36，1920×1080 | 安装、[离线换台并返回](screenshots/trialBack36.webp)、扫码导入、HLS 直播、播放信息和[预热接管](screenshots/info36.webp)。两轮连续操作结果见下表 |

- 在 Android TV 16 上保留扫码窗口，实际等待 10 分钟。取码约 12、300、560 和 590 秒时同一页面仍可用，605 秒时旧入口已关闭，电视回到首页。最终交付 APK 还复测了[长按收藏](screenshots/installed36.webp)、短按播放和返回。
- 手机导入使用 Chromium 的 390×844 移动视口，页面实际来自电视端临时服务。解码二维码后通过 ADB 端口转发访问测试页面，验证空值提示、订阅与单频道切换、文件读取、粘贴无效内容后修正、成功提交和单次令牌。真实手机的相机扫码、路由器隔离和不同厂商浏览器未实测。
- 用 6 台 HLS、4 台线路故障测试和 10,000 个合成频道组合成 10,010 台。在首页输入 10010 可直达，开启启动继续观看后重启可恢复，返回时焦点在相应卡片。另以 100 组频道验证[分类和频道翻页](screenshots/lastpage23.webp)。
- 在 1.2.0 迭代中复现了切换启动入口时新首页覆盖播放器。修复后从桌面回来保持[手动暂停](screenshots/pauseReturn.webp)，[按确认继续](screenshots/continuePlay.webp)。旧版 TV 弹窗显示后再切换窗口焦点，修复 Android 9 丢弃方向键的问题。
- 有意把播放列表响应延迟 5 秒，界面显示[正在读取](screenshots/busy23.webp)，成功后带焦点进入频道墙。请求不存在的列表得到 404，按确认可立即重试。重复请求未变化的测试列表时服务端返回 HTTP 304。
- 入口 404 的早期实现会重复请求 4 次才切换。本版对同一永久失败入口只请求 1 次便尝试[备用线路](screenshots/routes.webp)。两路都返回 404 时，观察到首次请求及两次自动恢复，随后[停止重连](screenshots/retry.png)。入口保持无响应 25 秒时，15 秒无进展检测触发切换。分片和可恢复传输请求仍有 Media3 自己的重试机制。
- [无后缀地址](screenshots/failed.webp) 原先无法识别。使用服务器正确声明的 HLS 和被标成 application/octet-stream 的 HLS 分别复测，均能[抓取预览并播放](screenshots/repaired.webp)。MP2 测试轨为 48 kHz 双声道静音数据，[播放信息](screenshots/mp2.webp) 显示 Mp2Decoder。切台后显示[系统 AAC 解码器](screenshots/warm.png)。这项测试确认了音轨格式和解码器启动，未评价真实音响的音质与音画同步。

## 连续换台与首帧样本

两轮测试在 Android TV 16、2.5 GB 模拟器、软件图形环境及 Windows 本机媒体服务上运行，分别处于本版开发过程中的两个候选构建。每隔约 3 秒切台，连续按同方向和来回切换交替进行。每 12 次检查 TV 播放信息、目标频道、进程 ID 和应用 PSS。各轮包括 1 个起始内存样本和 12 个检查点。

| 轮次 | 用时 | 按键 | 到达预期频道 | 预热首帧中位数 | 直接连接首帧中位数 | PSS 采样范围 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| [第 1 轮](soak.csv) | 485.6 秒 | 144 | 12 / 12 | 148.5 ms | 163 ms | 63,981–69,331 KiB |
| [第 2 轮](release-soak.csv) | 486.5 秒 | 144 | 12 / 12 | 177 ms | 176 ms | 58,395–62,907 KiB |

两轮都未发生应用进程切换。每轮的两种连接方式各取 6 个样本，第二轮没有观察到预热优势。统计点无法代表每次按键，也不能据此推断不存在内存泄漏。首帧从播放器开始调台计起，未计入冷切按键等待、预热前的连接时间或电视面板延迟。电脑同时进行其他构建工作，结果用于功能回归，不能作为真机性能承诺。

### 慢响应对照

在 Android TV 9 的 2 GB 模拟器上，使用 `/latency.m3u`。每轮先用数字 1 返回相同的起点频道，停留 4.4 秒。两个目标台 B 和 C 是相同内容、相同路径、不同查询参数的 HLS。服务器为两者的每次清单请求额外等待 350 毫秒，分片请求没有人为延迟。按数字序列 `233223322332` 分别选 B 和 C，数字键避免方向键的冷切合并等待。B 是起点的下一台，可以命中预热，C 为直连。通过播放信息读取 12 次首帧耗时并确认自动重试均为零。

| 方式 | 样本数 | 首帧中位数 | 范围 |
| --- | ---: | ---: | ---: |
| [B，预热接管](screenshots/latency2.webp) | 6 | 53.5 ms | 49–62 ms |
| [C，直接连接](screenshots/latency3.webp) | 6 | 404.5 ms | 392–415 ms |

[原始数据](latency.csv) 展示了预热把慢清单请求移到切台前的效果。它多占用一个直播连接，需要设备能同时解码，并且只有实际换到预热目标时才有这个收益。该合成对照无法推断实际直播源一定更快，本次未对 Bolt IPTV 进行同机测速。

## 复测步骤

在项目根目录运行测试，使用自己的测试模拟器编号替换下例。需要 JDK 17、Android SDK 34、Python 3.10 或以上及带 H.264 和 HLS 支持的 FFmpeg。Windows 使用 `gradlew.bat` 代替 `./gradlew`。

```sh
./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintRelease :app:assembleDebug
python scripts/live_lab.py
```

在另一个终端运行以下命令，在测试应用中输入 `http://127.0.0.1:19821/playlist.m3u`。

```sh
adb -s emulator-5596 reverse tcp:19821 tcp:19821
adb -s emulator-5596 install -r app/build/outputs/apk/debug/app-debug.apk
```

| 路径 | 用途 |
| --- | --- |
| `/playlist.m3u` | 6 个循环 HLS 频道、两个分类、相对地址的 gzip XMLTV 节目单、ETag 条件请求 |
| `/routes.txt` | 首路 404、全部失效、多条有效线路和超时后恢复 |
| `/stress.m3u` | 10,000 个频道、100 个分类 |
| `/audio.m3u` | H.264 图像及 MP2、AAC 静音轨 |
| `/opaque.m3u` | 无后缀 HLS，含未正确标注类型的响应 |
| `/slow.m3u` 和 `/empty.m3u` | 加载提示与空列表处理 |
| `/latency.m3u` | 两个相同内容的目标频道，清单请求均故意延迟 350 ms |

只使用 `/playlist.m3u` 这一份播放源。打开任意一台并按信息键，确认播放信息可见后运行 `python scripts/soak.py --device emulator-5596 --rounds 12`。该脚本限制为模拟器和本机测试频道，运行期间勿操作测试设备。结束后停止测试服务并执行 `adb -s emulator-5596 reverse --remove tcp:19821`。地址只在本机测试环境有意义。

## 适用范围

尚未用实体电视、厂商定制盒子、真实订阅、无线弱网、4K 硬解和真实多音轨节目验收。实际观看效果取决于服务端、网络、设备解码器和音频输出。测试中没有向外网提供播放服务或发布应用。
