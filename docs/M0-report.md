# 仕途人生 · M0 首批开发验证记录

**结论：原生调试包已构建、安装并通过离线通知闭环测试。不是完整 M0 验收或正式游戏。**

## 基线和交付

- 版本 0.1.0（1）；包名 `cn.shitu.game.dev`，最低 API 26，target/compile API 36。仅 API 36 模拟器实测。
- 工程从空仓开始；两册未改，条款和文件摘要见 `BASELINE.md`。19 条追踪行回填本批证据，其余为未验收。
- 开发夹具 `m0-notice`，schema/rule 1，seed `0000000000000000`，时间为第 1 年 12 月。开发数据仅在 debug 源集。
- Room 版本 1：worlds、notices、receipts、outbox、audit 五表。首次建库，无旧档迁移。
- APK 11,898,158 字节，SHA-256 `501afb87353a2f6dda4c47df86881ae2d1eb5df007b3a00f8e43ba3813f3ee24`。Android Build Tools 36.0.0 `apksigner verify --verbose` 结果 Verifies，v2 签名；不申请 INTERNET 权限。

## 实际结果

| 范围 | 命令 / 输入 | 预期与实际 |
|---|---|---|
| 领域与模拟 | `gradle -PkernelOnly check --offline --rerun-tasks` | BUILD SUCCESSFUL；CalendarTest 2、CommandTest 5、RandomTest 3、ScheduleTest 3，13 通过，0 失败、0 跳过。 |
| 抽样 | SplitMix64-v1，seed 0 | 前三次 `e220a8397b1dcdaf`、`6e789e6aa1b965f4`、`06c45d188009454f`；加入叙述抽样仍得到同一 60 月内核序列摘要。 |
| 配置 | `packCheck` 与 `:app:preReleaseBuild` | 1,217 行、4 个引用、开发包摘要通过；反向验证按预期拒绝正式构建，CONFIG_REQUIRED 共 19 类。 |
| 原生构建 | `gradle -I .local/local-cache.gradle :app:assembleDebug` | BUILD SUCCESSFUL，60 个任务（40 执行、20 已是最新）；开发包安装 Success。 |
| 表约束 | `python quality/schema_test.py -v` | 2/2 通过。Room 导出 DDL 在独立 SQLite 创建；跨世界同键不冲突，同世界版本序号唯一；重复回执时整批回滚。 |
| 端到端 | `python quality/device_probe.py` | 退出码 0。飞行模式、冷启动、五入口、档案返回、连续点击、关闭进程、重启及数据库核账通过。 |

### 设备实测详情

Android 16 / API 36，独立 x86_64 模拟器 M0_Verify，1080×2340、440 dpi、字体缩放 1.0，飞行模式 1。先进入事项、人物、职业、生活，再回案头、档案和返回。停进程查看调试包数据库及 WAL 的副本：世界与通知各 1 行，回执、事件、审计各 0 行。

重开并连续点两次知悉，界面显示已保存。版本和月内序号均从 0 变为 1，仍是第 1 年 12 月。五表各 1 行；回执、事件和审计指向同一命令 `ack:notice-1:0` 与事件 `0ba060d9a6b66e79c625afc9880ef628`；事件为 PUBLISHED。再次启动显示已知悉，不再有知悉按钮，五表全部字段与关停前相等。截图为此轮设备输出，未做人工视觉验收。

探针首轮把审计表 ruleVersion 列误读为来源命令，核对实际行后改为按列名读取，增加四入口空态断言，使用空白测试数据重跑全部步骤通过。未更改业务行为或放松比对。

60 月测试独立预期哈希 `48d88535f679c0bce29f8497162ed40137751e9955a2eb79574bc2316d088753`；只比较月历和随机输出，不代表标准世界或完整生涯重放。

## 构建环境与限制

Windows x64、JBR 25.0.4、Gradle 9.9.0、AGP 9.5.1、Kotlin 2.3.21、KSP 2.3.9、Room 2.8.4。Gradle 提示非 ASCII 路径兼容选项为实验性，并有 Gradle 10 弃用提示。构建工具均在本机，未安装全局软件。

本机首次解析 Maven Central 大文件停滞；SQLite JDBC 3.41.2.2、Guava 33.2.1-jre、KSP symbol-processing-aa-embeddable 2.3.9 使用镜像缓存，逐个对照 Maven Central 的 POM 与 JAR SHA-1 通过。仅本机构建使用忽略目录 `.local/m2` 和 `-I .local/local-cache.gradle`，未更改仓库默认源。常规环境按 README 构建。远程 CI 未运行，无远程仓库或 MR。

## 仍未验收

- 当前业务只闭合通知知悉。没有正式新局、任职、人物与家庭模拟或可操作的完整事项。四个空态入口不是已交付业务。
- 下一步：让七阶段调度接入 Room 暂存版本，完成月末原子发布、游标恢复、重复投递和故障注入。当前 active 原子写入不等于跨月事务已完成。
- 尚无完整任务失败隔离、暂停决定日志、标准世界重放、历史档案迁移、真机性能、多字号/深色/TalkBack 或独立评审结论。
