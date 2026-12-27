# TideTV · 潮汐 TV

[简体中文](README.md) · **English** · [日本語](README.ja.md)

A remote-first Android TV player. Start on a coastal landscape at dusk, browse your channels and programme guide, or turn the screen into a photo frame.

[![The lighthouse welcome screen with options to scan a code, import a playlist, try the offline demo or change the appearance](docs/screenshots/coast-welcome.png)](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-look.mp4)

**[Download the 1.4.2 APK](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2.apk)**　·　[30-second demo](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-look.mp4)　·　[Offline bundle](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-complete.zip)　·　[Release notes and checksums](https://github.com/cc-evan/TideTV/releases/tag/v1.4.2)

TideTV runs on TVs, set-top boxes and projectors with Android 6.0 or later. **It includes no live channels, credentials or subscriptions.** The offline demo contains six original silent clips. The app interface is in Simplified Chinese. The instructions below include the on-screen labels.

## See it in use

[![Animated preview of channel browsing, playback and landscape wallpapers. Select it to open the full 30-second video](docs/media/tide-preview.webp)](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-look.mp4)

Select the preview for the real-time demo. The [1 min 57 sec remote walkthrough](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-guide.mp4) has on-screen button prompts and Chinese captions. [English subtitles](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-guide.en.vtt) can be selected below the video in the offline guide. You can also download the [Chinese SRT](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-guide.srt) or the [one-page remote guide](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-keys.pdf). The offline bundle includes a chapter menu and a local wallpaper cropping tool.

## Get started

1. **Install.** Open the APK with the TV’s file manager. Installing over an earlier TideTV build signed with the same key keeps your lists and settings.
2. **Try the player.** Select **离线体验** for the offline demo. Choose a clip with the D-pad and press OK. Press Up or Down to change channels.
3. **Add your own playlist.** Connect your phone and TV to the same trusted network. Select **扫码添加** and scan the TV’s QR code to submit an authorised subscription URL, M3U or TXT file. Use **手动导入** for manual entry. Programme guides support XMLTV and gzip.
4. **Choose a background.** Select **外观** on the welcome screen or press Menu on the channel screen. Press OK to apply a landscape. **分别设置** lets you give each screen a different background.

| Poster view | Alpine wallpaper |
| --- | --- |
| [![Channel artwork and programme progress](docs/screenshots/art-showcase.webp)](docs/screenshots/art-showcase.webp) | [![Snowy peaks reflected in a lake](docs/screenshots/art-alpine.webp)](docs/screenshots/art-alpine.webp) |
| Seven-day guide | Aurora photo frame |
| [![Programme schedule by channel and day](docs/screenshots/art-epg.webp)](docs/screenshots/art-epg.webp) | [![Full-screen aurora with a clock](docs/screenshots/art-frame-motion.webp)](docs/screenshots/art-frame-motion.webp) |

## Remote controls

| Where | What to press |
| --- | --- |
| Channel screen | Navigate with the D-pad. Press OK to play or hold it to manage favourites and artwork. |
| Playing a channel | Up and Down change channels. Left and Right adjust volume. Enter a channel number to jump directly. |
| Channel sidebar | Press OK to open it. Left and Right switch groups, favourites and recent channels. Up and Down select a channel. |
| Playback options | Hold OK or press Menu to choose audio, aspect ratio, alternate streams, playback information or a sleep timer. |
| Photo frame | Hold **外观** on the home screen. Left and Right change pictures, Up and Down adjust the slideshow, OK toggles the clock and Menu changes its style. |

## Playback and personalisation

- The player supports HLS over HTTP(S), media containers and codecs supported by the device, and RTSP unicast. You can search channels, keep favourites, revisit recent channels and set up alternative streams.
- Choose horizontal posters, a responsive grid or a large-text list. Light and dark themes are available. On some older TVs the player uses a single video decoder for HLS to reduce delays when switching channels. [Test method and measurements](docs/verification.md)
- Import photos, GIFs, animated WebP or H.264 MP4 for backgrounds. A phone transfer accepts up to six items and 24 MiB combined. Videos can run for up to 30 seconds. Audio is removed on import. Devices with limited memory may show a still image. [Landscape samples](https://github.com/cc-evan/TideTV/releases/download/v1.4.2/TideTV-1.4.2-samples.zip)
- Pairing uses HTTP on the local network. Use a trusted network and keep QR codes, stream URLs and personal photos private. If your provider limits concurrent streams, enable **单路播放** in Settings.

## Build from source

Use JDK 17, Android SDK Platform 34 and Build Tools 34.0.0. Set `ANDROID_HOME` or specify `sdk.dir` in an untracked `local.properties`. On Windows, substitute `gradlew.bat` for `./gradlew`.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:lintRelease :app:assembleRelease
```

Without your own signing configuration, the release APK is unsigned. No private signing keys are included. [Privacy and release checks](PRIVACY.md) · [Detailed manual in Chinese](docs/manual.zh-CN.md) · [Report an issue](https://github.com/cc-evan/TideTV/issues)

## Licence

TideTV is distributed under the [GNU GPL v3](LICENSE). See the [copyright and modification notices](NOTICE), [artwork credits](docs/artwork.md), [Apache 2.0 licence](docs/licenses/Apache-2.0.md) and [LGPL 2.1 for JLayer](docs/licenses/LGPL-2.1.md).
