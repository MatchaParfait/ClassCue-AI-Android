# ClassCue-AI-Android 开发指引

本项目是 ClassCue AI 的安卓平板版本，名称为 `ClassCue-AI-Android`，拥有独立的源码、依赖、构建、测试和 Git 历史。

开始任何安卓端开发、构建、测试、审查或发布工作前，必须先阅读：

1. 本文件；
2. [docs/android-development.md](./docs/android-development.md)；
3. 本次改动直接涉及的协议或设计文档。

允许只读审查 Windows 项目，并将适合首版范围的组件、纯逻辑、样式、资源和测试，
经过审查后单向迁移为本仓库独立维护的文件。迁移要求见
`docs/android-development.md` 的“单向迁移规则”。
这不表示必须使用某个 UI 框架，也不表示现有组件无需适配即可使用。

不得修改 Windows 仓库，不得向 Windows 项目加入安卓代码或依赖。
不得跨仓库导入、链接源码，也不得在安卓构建、测试或运行时读取 Windows
项目的源码、数据库、配置、运行目录或构建输出。
两端运行时通过版本化的 `.studyshare` 学习包互通，不通过共享源码目录或数据库文件互通。

学习包工作须阅读本仓库的
[docs/study-share-v1.md](./docs/study-share-v1.md) 和
[tests/fixtures/README.md](./tests/fixtures/README.md)。
Windows 仓库仅在明确执行源码审查或单向迁移时作为只读来源。
迁移完成后的日常开发、构建、测试和运行不得要求 Windows 仓库存在；
来源路径不能成为工具链输入或自动同步目标。

如果用户明确改变产品范围，应先更新 `docs/android-development.md`，再开始实现。
如果改动涉及学习包协议，必须记录兼容策略，并使用合成数据验证 Windows 导出包仍可读取。

## 提交与公开发布

- 本仓库是独立安卓仓库；不得把安卓目录作为 Windows 仓库的子目录、子模块或同一公开仓库的提交。
- 默认只创建本地提交；只有用户明确授权并确认目标 remote、仓库可见性和发布内容后，才允许推送。
- 提交前检查 `git status --ignored` 和 `git diff --cached --stat`。真实课程视频、真实
  `.studyshare`、数据库、设备截图、`.runtime/`、构建输出、签名密钥、凭据、代理配置和
  本机绝对路径不得被跟踪。
- 公开提交必须使用合成夹具和可复现脚本；不要把 Android 设备序列号、私人课程名称或个人
  API 信息写入源码、测试、日志或文档。
- 提交消息使用范围前缀，例如 `android: ...`、`docs: ...`、`test: ...`；一个提交保持
  一个可说明、可回滚的主题。构建产物和临时 QA 证据不作为提交内容。
