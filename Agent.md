# 安卓项目开发指引

本项目是课堂视频重点复习的安卓平板版本，拥有独立的源码、依赖、构建、测试和 Git 历史。

开始任何安卓端开发、构建、测试、审查或发布工作前，必须先阅读：

1. 本文件；
2. [docs/android-development.md](./docs/android-development.md)；
3. 本次改动直接涉及的协议或设计文档。

安卓项目不得导入、链接或在构建时读取 Windows 项目
`E:\codex\agent` 的源码、数据库、配置、运行目录或构建输出。
两端通过版本化的 `.studyshare` 学习包互通，不通过共享内部代码或数据库文件互通。

学习包工作须阅读本仓库的
[docs/study-share-v1.md](./docs/study-share-v1.md) 和
[tests/fixtures/README.md](./tests/fixtures/README.md)。
本仓库的日常开发、构建和测试不得要求 Windows 仓库存在；参考来源仅用于人工核对协议，不能作为工具链输入。

如果用户明确改变产品范围，应先更新 `docs/android-development.md`，再开始实现。
如果改动涉及学习包协议，必须记录兼容策略，并使用合成数据验证 Windows 导出包仍可读取。
