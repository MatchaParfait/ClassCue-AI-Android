# 课堂重点复习：安卓平板版

这是课堂视频重点复习的独立安卓项目。

## 首版范围

首版只做离线视频库与复习：

- 选择或导入本地视频；
- 导入 Windows 端导出的 `.studyshare` 学习包；
- 查看字幕和考点；
- 点击考点跳转视频；
- 保存本机复习进度和用户标记。

首版不包含本地 ASR、AI 请求、模型下载、Windows Python 后端或桌面更新器。

## 仓库边界

本项目不依赖 Windows 项目源码。Windows 版本位于同级的 `agent` 目录，两端只通过已记录的学习包协议交换资料。

当前只有独立仓库、开发规范、协议说明和合成数据样本，尚无应用源码、构建工具链或可安装 APK。
尚未锁定 UI 框架、应用容器、语言、数据库或播放器；这次准备不构成任何技术选型。

## 开发入口

开始工作前阅读：

1. [Agent.md](./Agent.md)
2. [docs/android-development.md](./docs/android-development.md)
3. [docs/study-share-v1.md](./docs/study-share-v1.md)
4. [tests/fixtures/README.md](./tests/fixtures/README.md)

协议说明和样本在本仓库独立保存，不在构建或测试时从 Windows 仓库读取。
协议变更应协调两端分别提交兼容测试和文档，不建立跨仓库源码依赖。
