# 双端有线传输 v1

2026-10-26 经用户批准。Windows 与 Android 各自实现本协议；不共享数据库、源码或构建输入。
正式传输仅使用 MTP 与 SAF；ADB 仅用于安装和诊断。平板应用无法启动时停止实机测试。

## 文件通道

用户首次授权内部存储 `Documents/ClassCue-Link`，应用持久保存读写目录权限。
Android 发布 `identity.json`，含 `format: classcue-link-device`、`version: 1`、
`peer_id`、`name`、`public_key`、`foreground`、`updated_at`。
peer_id 为 SPKI DER 公钥的 SHA-256；公钥为 Base64，私钥不离开设备。

签名控制文件的外层统一为：

```json
{"format":"classcue-link","version":1,"payload":"Base64","public_key":"SPKI-DER-Base64","signature":"DER-Base64"}
```

payload 是原始 UTF-8 JSON 字节，使用 P-256 ECDSA/SHA-256 签名，校验原始字节，不重新序列化。
内容为 `type,id,sender,recipient,sequence,created_at,data`。
配对之后必须同时核对已保存公钥、发送方、接收方及任务编号；拒绝未经配对的任务。

配对使用 `pairing/<UUID>.request.json` 和 `.response.json`。
请求 data 为 `name,nonce`，响应为 `request_id,accepted,name,nonce`。
六位配对码为：两端 public_key 字符串按字典序排序，以换行连接，再加换行和请求 nonce；
对其 UTF-8 取 SHA-256，前四字节大端无符号数模 1000000，补足六位。
双方用户确认后保存配对。解除配对不删除课程。

## 任务

每个任务目录 `tasks/<UUID>`，包含签名的 `offer.json`、`decision.json`、
`status.json`、`receipt.json` 和可选 `cancel.json`。

- offer data：`title,course_id,folders,items,total_bytes`。
- folders：`id,name,parent_id`，根的 parent_id 为 null。
- 文件夹任务的 course_id 为 `folder-<来源分组标识>`；folders 仅含所选分组的后代，
  直属视频的 folder_id 为 null。接收方为文件夹任务建立一次 title 根分组；
  `video-<标识>` 单视频任务不另建分组。用户指定目标分组时使用所选位置。
  folder id 仅允许字母、数字、下划线和连字符，最长 200 字符。
  既有视频复用或覆盖时沿用本机原分组；仅有新视频时建立接收的课程树，避免重复空组。
- items：`id,name,size,duration_ms,mime,folder_id,blocks,study`。id 为视频完整 SHA-256。
- blocks：`index,size,sha256`，从零开始，每块 32 MiB，尾块为实际大小。
- study 可为 null，否则包含 `size,sha256,semantic_digest,subtitle_count,marker_count,runs`；
  runs 为 `mode,name,count`。学习包仍是原始 `.studyshare v1`。
- 数据块为 `chunks/<itemid>.<六位index>.bin`，学习包为 `studies/<itemid>.studyshare`。
- 每块写入关闭后发布同名 `.ready.json`，签名 type 为 block，
  data 为 `id,index,size,sha256`；接收方必须先验证此标记，再读取数据。
  没有 ready 的中断块由发送方重写，ACK 后删除块及 ready。
- 学习包写入关闭后发布 `studies/<itemid>.ready.json`，type 为 study，
  data 为 `id,size,sha256`；接收方同样先验证标记再解析学习包。
- decision data：`accepted,items,target_folder_id`，每项为 `id,action,need_video`；
  action 为 receive、overwrite、skip，冲突默认 skip。
- status data：`state,acks,completed,errors,updated_at`，acks 为 `id,index`，errors 为 `id,message`。
- receipt data：`state,items,completed_at`；每项为
  `id,state,video_id,subtitle_count,marker_count,message`，state 为 imported、reused、skipped、failed。
- cancel 的 data 为空对象。

status 由接收方写入。只有数据块写入接收方私有文件、同步落盘且恢复记录持久化后才 ACK。
发送方最多保留两个未 ACK 块，收到 ACK 后可删除本任务对应块。
续传依赖本地日志和已验证 ACK，不能仅因文件存在而确认成功。
整文件大小、完整 SHA-256、学习包和时间范围验证通过后，单视频事务入库。
收到最终回执才显示完成；部分失败显示 partial，并允许重试。

## 语义比较

使用校验并补齐默认值后的学习包构造投影：

- subtitles：id、start_ms、end_ms、text、words，按 start_ms/id 排序；
  words 按原顺序保留 word/start/end/probability，缺失 probability 为 null。
- runs：mode、name、markers。自定义 mode 统一为 custom，内置 mode 保持原值。
  markers 保留学习包考点字段但去掉 analysis_mode，补默认 importance/user_start_ms。
- 每个 run 的 markers 按其规范表示的 SHA-256 字符串排序，runs 同样排序。
- 不含 exported_at、视频名称、视频时长、转写模型、方案 revision 或本地重映射 ID。

规范表示：对象 ASCII 字段名排序；数组顺序保留；字符串使用 UTF-8 JSON，不转义非 ASCII、
不做 HTML 转义，U+2028/U+2029 固定为 `\u2028`/`\u2029`。
数字以十进制展开，去尾随零和无意义小数点，不使用指数，负零为零。最终取 UTF-8 SHA-256。

## 本机状态与交付

Android 任务、配对、接收决定、ACK 和覆盖快照持久化，不依赖 React 页面。
Android 转写模型字段升级保留已有视频。覆盖前保存资料与个人标记快照，事务替换；
保留播放进度和媒体文件，七天内可恢复。原 `.studyshare` 导入不增加覆盖行为。
前台接收页保持亮屏，切后台暂停，恢复后继续；不申请后台服务或广泛存储权限。
合成测试覆盖双向、冲突、恢复和中断。真实课程、设备身份、密钥和真机证据不提交。
