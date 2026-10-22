# 独立工具链与签名

本工程不读取 Windows 项目，也不需要 Python、电脑端服务或 Node 运行时。
Node 只用于构建，前端资源打包在 APK 内。

## 当前本地环境

- Node 24.22.1，JDK 21.0.12.1。
- Gradle 8.14.3，Android Gradle Plugin 8.13.0，Kotlin 2.2.20。
- SDK 36，最低 API 34；缓存、AVD 和工具安装在 `D:\AndroidDev`。
- npm 使用仓库锁文件；Gradle 使用依赖锁文件。
- `scripts/environment.ps1` 只调整调用进程的环境，不修改全局 Node 或其他项目。

```powershell
.\scripts\setup-tools.ps1
. .\scripts\environment.ps1
npm ci
.\scripts\build.ps1 -Tests
```

首次安装 Android SDK 后，应在官方工具中阅读并接受 SDK 许可证。
新版本命令行工具可使用 `android.exe sdk install` 安装 SDK。
代理环境下 Java 可能需要显式代理参数；不要把个人代理地址、凭据写进仓库。

## 正式签名

首次执行一次：

```powershell
.\scripts\signing.ps1 -Create
.\scripts\build.ps1 -Release
```

固定密钥位于工具目录的 `secrets/classcue-release.p12`，不在仓库内。
密码由安全随机数生成；`classcue-signing.xml` 使用当前 Windows 用户的
DPAPI 保护。后续本机构建复用此密钥，不重新生成。

必须将密钥文件和密码分别备份到安全位置。DPAPI XML 不能作为跨电脑或重装后的
密码备份：应通过 Windows 凭据对象在本机取回密码后，存入自己的密码管理器。
不要提交密钥、密码、XML 或带密码的日志。正式应用覆盖升级必须保持相同应用 ID
和签名，丢失密钥后无法用新密钥无损覆盖安装。

也支持由调用环境提供 `CLASSCUE_KEYSTORE`、`CLASSCUE_STORE_PASSWORD`、
`CLASSCUE_KEY_PASSWORD`，别名固定 `classcue`。没有签名配置时正式构建明确失败，
不退回调试密钥。

调试包 ID 为 `io.github.matchaparfait.classcue.android.debug`，与正式包数据隔离。
卸载应用会删除应用内资料和复制的视频，不会删除系统选择器引用的外部视频。
