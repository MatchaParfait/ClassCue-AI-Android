# Android Brand Specification

Approved direction: Redesign - Preserve of the Windows ClassCue yellow/green/white identity.

## Design Read

- Artifact: offline tablet library and review tool.
- Audience: individual study on an Android tablet, touch-first.
- Five dials: visual variance 2, motion 2, density 7, assets 3, fidelity 9.
- Narrative role: working library / player, never a marketing or introductory cover.
- Viewing distance: handheld tablet; 16px minimum body text, 48px touch targets.
- Temperature: quiet, friendly, structured.
- Capacity: persistent media and exam points in the same viewport; independently scrolling data.

## Preserved And Adapted

- Preserve recognizable yellow `#fde44c`, green `#85cb72`, strong green `#285c35`, dark text `#171a14`.
- White page surfaces replace cream-heavy backgrounds. Thin neutral dividers, no decorative gradients.
- Radius: 6px controls, 8px repeated items/dialogs, unframed page sections.
- Typography: bundled Noto Sans SC, weights 400 / 500 / 600 / 700, 16px body.
- Spacing: 4px base; 8 / 12 / 16 / 24px.
- Motion: 120ms state feedback only, disabled under reduced motion.
- No keyboard-only, hover-only or desktop-window controls.

## Assets

- `public/brand/app-icon.png`: existing product identity, one-way reviewed copy from Windows `assets/app-icon.png` at `4e1362cc60f84088822470fb169465bbacd0c89f`.
- Android `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}`: legacy square / round and 108dp adaptive foreground, resized only from this local product artwork. Adaptive artwork is centered within the safe inner 66dp, with the original yellow background.
- `public/fonts/NotoSansSC-Variable.ttf`: complete font; `OFL.txt` and source README retained.
- No private course imagery or transcripts. Real course thumbnails exist only in app-private storage.
- Browser preview is explicitly synthetic and includes no playable external media.

## Tablet Review Layout (2026-10-22)

- Preserve existing colors, assets, type, 48px controls and all local study data.
- Single 56px review header holds the filename and tool icons; narrow windows use a tool menu.
- Landscape prioritizes a flexible video canvas with a compact 256px marker sidebar.
  The sidebar can collapse completely; portrait and split-screen stack it below the player.
- Playback controls occupy a separate footer, never the lecture image. Floating captions
  remain inside the canvas. The full transcript is an optional sidebar view, not a
  permanent second list below the video.
- Marker titles and importance remain visible; selection reveals notes, source quotes
  and time editing. No new decorative surfaces or motion are introduced.

The app icon is inherited product artwork. Its repository MIT notice is preserved;
separate clearance of any depicted third-party character remains required before
a public artwork redistribution beyond the user's approved self-use scope.

## 视频库拖放扩展（2026-11-04）

- Extension：视觉变化 2、动效 2、密度 7、资源依赖 3、品牌一致性 10。
- 保留现有视频网格、路径、分组操作、菜单和 48px 触摸区域。
  拖放只补充现有移动操作，不修改导航或资料协议。
- 封面长按 450ms 提起，提前滑动保留页面滚动；鼠标拖动以位移触发。
- 跟手预览复用视频缩略图和名称，圆角 8px；原位置淡化。
  有效目标使用现有浅绿底和深绿边线，非目标不产生高亮。
- 分组路径在长列表拖动时保持可见；靠近视口边缘自动滚动。
  拖动状态、成功和失败有无障碍播报，减少动效时取消过渡。
- 最高风险是拖动与滚动、点击播放冲突；保留菜单移动作为替代路径，
  取消拖动不保存，成功后才更新列表。
