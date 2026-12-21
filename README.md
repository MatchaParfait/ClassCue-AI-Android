# ClassCue-AI-Android

> **安卓版仍在开发，暂不建议普通用户安装。** 电脑和平板之间的 USB 传课、考点和题目修改同步还不能稳定配合使用。日常复习请使用 [Windows 版](https://github.com/MatchaParfait/ClassCue-AI)。

这是面向 Android 14 及以上平板的开发项目，现有原型可以离线播放视频、导入已有的 `.studyshare v1` 学习包并回看考点。如果你想帮忙验证机型，欢迎在 [Issues](https://github.com/MatchaParfait/ClassCue-AI-Android/issues) 反馈平板型号、系统版本和复现步骤，也欢迎提交 PR 一起完善跨端连接。

[更新记录](CHANGELOG.md) · [学习包协议](docs/study-share-v1.md) · [MIT License](LICENSE)

<p align="center">
  <img src="public/brand/app-icon.png" width="128" alt="ClassCue-AI-Android 应用图标">
</p>

<p align="center">
  <strong>选择视频 · 导入学习包 · 点击考点回看</strong><br>
  首版以离线视频库和复习为核心，不要求启动电脑端服务。
</p>

## 界面一览

截图使用仓库内的合成数据，不包含真实课程视频、字幕或设备信息。

### 视频库

按分组整理视频，查看字幕和考点数量，保存上次播放位置。平板横屏时保留较大的视频卡片和清晰的触摸操作区。

<p align="center">
  <img src="docs/screenshots/library.png" width="900" alt="安卓视频库：视频卡片、分组和添加视频入口">
</p>

### 导入学习包

直接读取 Windows 导出的 `.studyshare v1`，先预览视频身份、字幕、考点和方案，再确认写入本地资料库。时长尾差只作为提示，超过协议容差才会阻止导入。

<p align="center">
  <img src="docs/screenshots/import.png" width="900" alt="安卓学习包导入预览：字幕、考点、方案和时长提示">
</p>

### 考点复习

视频和考点同屏显示。点击考点跳到对应讲解，重要程度、定位修正和播放进度会保存在本机；字幕以视频内浮层呈现，避免挤占主要播放区域。

<p align="center">
  <img src="docs/screenshots/review.png" width="900" alt="安卓考点复习：视频、浮动字幕和考点列表同屏">
</p>

<a name="能做什么"></a>

## 原型中已有的离线功能

- **离线视频库**：通过系统文件选择器登记视频，支持分组、排序、搜索和重新关联；长按视频封面可拖入分组，拖到上方路径可移回上级或根目录。
- **兼容 Windows 学习包**：无需为安卓重新导出，直接导入现有 `.studyshare v1` 文件。
- **点击考点回看**：考点携带时间定位，支持连续复习和系统返回键导航。
- **保留个人复习状态**：播放位置、已看状态、重要程度和定位调整保存在安卓本地。
- **适配平板窗口**：优先支持横屏双栏，也覆盖竖屏、分屏、旋转和字体放大。
- **触摸友好**：关键控件保持至少 48dp 触摸区域，颜色标记缩小后仍保留可操作的点击范围。
- **本地编辑**：可在安卓端新增、编辑、移除或恢复考点和考题；这些操作不需要连接电脑。

## 当前范围

首版专注于本地资料复习：

- 支持视频、字幕、考点和方案导入；
- 支持真实视频播放、随机跳转和进度恢复；
- 支持断网使用，不启动 Python、FastAPI 或 Node 服务；
- 不包含安卓本地 ASR、AI 请求、模型下载、云同步、画中画和后台音频。

## 连接电脑

USB 传课、平板回传和两端学习修改同步仍在开发，请勿依赖它们传送日常课程。既有验证只覆盖特定设备与版本，不能据此判断你的平板能否与当前 Windows 版配合。

参与联调可查阅[有线传输协议](docs/device-transfer-v1.md)、[传输测试记录](docs/device-transfer-testing.md)和[学习修改同步协议](docs/study-sync-v1.md)，用测试课程复现问题。

## 数据流

```mermaid
flowchart LR
  A[Windows ClassCue-AI] -->|导出 .studyshare v1| B[安卓导入预览]
  V[平板视频文件] --> B
  B --> C[本地资料库]
  C --> D[视频播放]
  C --> E[字幕与考点]
  E -->|点击时间定位| D
  D --> F[本机进度与标记]
```

学习包不包含视频本体。安卓端会核对视频大小、完整 SHA-256 和时长，再以事务方式写入字幕、考点和导入凭据；失败或取消不会留下半份资料。原视频默认只引用，不会自动移动、改名或删除。

## 安装与开发

<a name="使用现成-apk"></a>

### 开发测试：获取已有 APK

如果你参与兼容性测试，可以从 [GitHub Releases](https://github.com/MatchaParfait/ClassCue-AI-Android/releases/latest) 获取已有 APK。保留安装包是为了复现问题，并不表示跨端功能已经稳定。以下说明供测试者安装或更新，不提供应用商店流程或自动更新。

- 首次安装选 `ClassCue-AI-Android-0.2.0.apk`，使用固定正式签名。
- 已安装名称带“调试”的旧版时，选 `ClassCue-AI-Android-0.2.0-debug-upgrade.apk`。
  调试版与正式版属于两个独立应用，安装正式版不会自动迁入调试版资料。
- 更新时保持同一包名和签名，直接覆盖安装，不要先卸载；数据库迁移保留已有资料。
  调试升级包仅兼容相同调试签名，签名不一致时停止更新，不通过卸载绕过。
- 发布页提供 `SHA256SUMS.txt`，用于核对下载是否完整。

本版新增功能及双端使用限制见[更新记录](CHANGELOG.md)；
发布维护和签名约定见[发布说明](docs/releases.md)。

### 本地构建

环境要求：Node 24、JDK 21、Android SDK 36。项目使用 React 18、Vite、Capacitor 和 Kotlin；安卓源码位于 `android/`，前端源码位于 `src/`。

```powershell
npm ci
npm test
npm run build
npm run android:sync
cd android
./gradlew assembleDebug
```

Windows PowerShell 可使用：

```powershell
.\\gradlew.bat assembleDebug
```

开发前请完整阅读 [Agent.md](Agent.md) 和 [docs/android-development.md](docs/android-development.md)。学习包相关改动还需要阅读 [docs/study-share-v1.md](docs/study-share-v1.md) 与 [tests/fixtures/README.md](tests/fixtures/README.md)。

## 与 Windows 主项目的关系

这是独立的安卓仓库，拥有自己的源码、依赖、构建和 Git 历史。Windows 项目只作为产品行为和公开学习包协议的参考来源；安卓构建、测试和运行不需要 Windows 仓库存在，也不会读取 Windows 的数据库、配置或运行目录。

手动导入使用版本化的 `.studyshare` 文件，不复制运行中的数据库；有线传输仍在两端联调。
安卓端的实现会独立适配存储、播放器、生命周期和触摸布局，后续两端分别演进。

两个仓库使用各自的版本号和发布包。Windows 负责视频处理，安卓原型提供离线学习及本地编辑。

| 使用方式 | 当前范围 |
| --- | --- |
| 离线播放、查看字幕与考点 | 安卓原型已有；不需要运行电脑。 |
| 手动导入 `.studyshare v1` | 使用电脑导出的 v1 学习包和与之匹配的原视频，无需连接电脑；此格式不包含电脑提取的考题。 |
| USB 传课、考点与考题修改同步 | 跨端功能仍在开发，不作日常使用推荐。 |

## 隐私与公开仓库边界

- 真实课程视频、真实学习包、数据库、设备截图、签名密钥和 API Key 不进入仓库。
- 仓库内的学习包仅为合成测试夹具，用于验证协议解析和导入回滚。
- 应用首版不发送视频、字幕或考点到网络服务。
- 请只处理自己有权使用的课程内容，并在公开反馈中移除私人字幕、视频和凭据。

<a name="项目状态"></a>

## 设备验证范围

既有[真机测试记录](docs/device-transfer-testing.md)覆盖 OPPO Pad 3，不能代表其他厂商、系统版本或当前双端组合均可用。

## 许可证

本项目采用 [MIT License](LICENSE)。应用图标、字体和其他第三方资源保留各自的版权与许可证说明。
