# ClassCue-AI-Android

这是 ClassCue AI 课堂视频重点复习工具的独立安卓平板项目。

## 首版范围

首版只做离线视频库与复习：

- 选择或导入本地视频；
- 导入 Windows 端导出的 `.studyshare` 学习包；
- 查看字幕和考点；
- 点击考点跳转视频；
- 保存本机复习进度和用户标记。

首版不包含本地 ASR、AI 请求、模型下载、Windows Python 后端或桌面更新器。

## 仓库边界

本项目允许从 Windows 版本单向迁移经过审查的组件和纯逻辑，不要求从零重写所有功能。
迁入的文件由安卓仓库独立维护，不跨仓库导入，不自动同步，也不反向改动 Windows。
完成迁移后的开发、构建、测试和运行无需 Windows 仓库存在；两端运行时只通过已记录的学习包协议交换资料。

当前仓库包含独立的 React/TypeScript 前端、Capacitor/Kotlin 安卓层、本地 Room/DataStore
数据接口、合成协议测试和构建脚本。真实课程视频、学习包、设备截图、签名材料和构建产物
均不进入仓库。

## 开发入口

开始工作前阅读：

1. [Agent.md](./Agent.md)
2. [docs/android-development.md](./docs/android-development.md)
3. [docs/study-share-v1.md](./docs/study-share-v1.md)
4. [tests/fixtures/README.md](./tests/fixtures/README.md)

实施记录见 [安卓迁移计划](./docs/android-migration-plan.md)；已批准的技术和数据边界以
[docs/android-development.md](./docs/android-development.md) 为准。

协议说明和样本在本仓库独立保存，不在构建或测试时从 Windows 仓库读取。
协议变更应协调两端分别提交兼容测试和文档，不建立跨仓库源码依赖。

## 提交与发布

安卓端使用独立 Git 仓库，不与 Windows 仓库共用提交历史或公开仓库路径。
提交前应检查 `git status --ignored`，确认真实 `.studyshare`、媒体文件、`.runtime/`、
构建输出、设备截图、签名文件、凭据和本机配置均未被跟踪。公开发布前只上传源码、
文档、合成测试夹具和可复现构建脚本；APK 是否发布另行决定。
