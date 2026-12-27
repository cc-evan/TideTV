# 潮汐 TV 视觉资源

首次启动时的海岸灯塔由内置 ImageGen 根据下方说明生成，另存为 [coast_dusk.webp](../app/src/main/res/drawable-nodpi/coast_dusk.webp) 供应用离线使用。使用 Android 原生视图绘制分层遮罩和明暗过渡。导入后背景来自本地演示帧或已抓取的频道图。没有复用 Apple 的标识、壁纸、字体或产品截图。

## 生成提示词

~~~text
Use case: photorealistic editorial landscape. Asset type: original cinematic wallpaper photograph for a widescreen television, landscape 16:9 edge to edge. A high small-aircraft oblique view of a breathtaking rugged island cape on the North Atlantic at blue hour. A simple tall elegant ivory lighthouse with a dark charcoal lantern and a warm amber beacon sits on a stony basalt cliff on the RIGHT third, its lantern around x=77% and y=36%. A fine pale winding path trails behind it along the headland, with a single modest keeper cottage, rich intricate textures of dark rocks and soft grass, fine white ocean spray breaking below. Behind the cliffs on the far right, dramatic distant layered mountains recede into lavender evening mist under a restrained luminous peach and dusty rose strip of sunset. The ocean is deep midnight indigo, cool silvery swells, violet-gray sky, a few fine clouds. Quiet, premium, atmospheric, believable film-still lighting, lifelike fine detail and scale, subtle contrast. Composition is asymmetrical. LEFT 50% is a calm darker expanse of open ocean and moody twilight sky suitable for white type laid over later. The left half is real scenery, no artificial vignette or opaque blocks. Upper 15% is quiet sky. Keep the lighthouse and entire cape safely away from the edges and above the bottom quarter. Wide horizontal fine-art landscape shot, no UI, absolutely no text or letters, no brands, no logo, no framing, no humans, no watermark. Do not use turquoise, teal or green color grading, oversaturated neon light, extreme HDR, artificial glow or illustrations. The lighthouse is the only bright architectural focal point.
~~~

## 设计参考

[Apple TV 界面设计介绍](https://www.apple.com/newsroom/2025/06/apple-tv-brings-a-beautiful-redesign-and-enhanced-home-entertainment-experience/) 与 [Apple 人机界面指南中的焦点与选择](https://developer.apple.com/design/human-interface-guidelines/focus-and-selection) 提供电视遥控器交互参考。应用保留潮汐 TV 的品牌、Android 导航习惯和系统中文字体。

## 1.4.0 · [雪峰晨光](../app/src/main/res/drawable-nodpi/wall_alpine.webp)

由内置 ImageGen 生成，转为 WebP 收入安装包。

~~~text
Asset type: cinematic nature photograph as an original wallpaper for a widescreen television. Compose a full-bleed 16:9 scene, a still alpine lake deep in the Canadian Rockies in pre-dawn blue light, photographed from just above the lake. A sharp pyramidal mountain with crisp snow-gullies and the first subtle pink-gold alpenglow on its ridge is on the RIGHT third of the frame, surrounded by receding blue peaks and a thin wisp of mist near the water. Fine black silhouetted spruce forest on the far shore, dark sapphire and slate mirror lake extends across the lower half. Quiet, expansive, striking and elegant natural light with nuanced film contrast. Upper 18% calm sky. The left 48% must be visually quiet: simple misty distant ranges falling away, dark open lake for text to be added later. Beautiful photoreal detail, cool tones, no bright cyan or teal grading, no dramatic HDR, no foreground trees, people, boats, buildings, graphics, letters, text, borders or logos.
~~~

## 1.4.0 · [流金沙丘](../app/src/main/res/drawable-nodpi/wall_dunes.webp)

由内置 ImageGen 生成，转为 WebP 收入安装包。

~~~text
Use case: premium original photographic wallpaper for a landscape 16:9 television screen. Full-bleed high aerial photograph of sweeping sculptural desert sand dunes at golden hour. The elegant curved ridge of one high ochre-copper dune, smooth as a fine ribbon, rises from the lower centre toward the RIGHT third where the sunlight catches its crest. Fine realistic wind-carved ripples, very subtle dust. Behind are overlapping apricot dune ridges fading into atmospheric haze. The entire left third is a darker, calm umber-to-aubergine slope in shadow with little contrast, leaving space to set text over later. Top edge calm negative space. A refined fine-art geometric composition with delicate sunset light, tactile, restrained, no saturation boost or heavy HDR. No sky required, no humans, no animals, no structures, no lettering, text, graphics, logos, or vignettes.
~~~

## 1.4.2 · [雪山湖畔示例](samples/alpine-lake.webp)

手机上传示例和照片裁剪工具使用内置的雪山风景，不涉及用户相册。项目首页的灯塔图来自空播放列表的欢迎页，没有频道地址或配对信息。

## [极光之夜](../app/src/main/assets/gallery/north.gif)

原创循环动画，由 [Aurora.java](../scripts/Aurora.java) 在本地生成。山脊、星星、月亮、光带和水面反光都用程序计算，在 JDK 17 和 FFmpeg 环境中运行 `java scripts/Aurora.java` 可重新生成。

## 横向海报与相框

[Scenes.java](../scripts/Scenes.java) 将 6 个原创场景直接渲染为两套封面。普通网格沿用轻量缩略图，横向海报在焦点停稳后加载 [1920 × 1080 插画](../app/src/main/assets/gallery/posters/orbit.webp)。`java -Djava.awt.headless=true -DheroesOnly=true scripts/Scenes.java` 可只重建这组图片。

交付包中的样例取自本项目。照片是雪山湖畔，动图为极光之夜，视频为[山间列车](../app/src/main/assets/trial/rail.mp4)。新版操作视频使用 Android TV 模拟器的离线体验和本地测试频道录屏。剪辑时排除了配对和个人相册页面。按键声来自用 Sound 生成的独立按键音效，没有配乐或旁白。
