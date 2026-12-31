# 仕途人生 · Android

M0 首个工程切片，**不是正式游戏**。调试包内置一份明确标记的离线通知。案头显示当前月份与通知；可先看档案，再返回点击「知悉」。重启仍可查看已知悉状态，月份不变。其余四个主入口目前是空态，不生成虚构的履历或岗位。

## 构建与验证

使用 JDK 25、Gradle 9.9.0、Android SDK 36（Build Tools 36.0.0）；版本在 `gradle/libs.versions.toml` 锁定。Android 工程需配置 `ANDROID_HOME` 或本机 `local.properties`。建议检出到短英文路径。Windows 用 `gradlew.bat`，类 Unix 用 `./gradlew`。首次下载构建依赖需要网络，运行开发包不需要网络或密钥。

```sh
./gradlew -PkernelOnly check             # 不解析 Android/KSP 插件；纯 JVM + 清单校验
./gradlew :app:assembleDebug             # app/build/outputs/apk/debug/app-debug.apk
python quality/schema_test.py -v         # 在内存 SQLite 上检查 Room 导出表约束和回滚
./gradlew :app:preReleaseBuild           # 负向测试：当前必须以 CONFIG_REQUIRED 拒绝
```

`gradle/pack-check.gradle.kts` 比对夹具哈希、日期、引用、开发范围、配置域和 R/UX 编号。`config/ProductPackManifest.json` 所列 19 个配置域仍未验证，严禁将调试夹具改名用于正式开局。首次 CI 定义在 `.github/workflows/check.yml`，本地执行不代表远程 CI 通过。

## 独立设备回归

只对全新的、无个人数据的 API 36 模拟器 `M0_Verify` 使用，默认序列号 `emulator-5682`。确保 `adb` 在 PATH。用独立的 `ANDROID_AVD_HOME` 创建测试实例，若曾运行则换空白实例；脚本不会清除旧数据。

```sh
avdmanager create avd -n M0_Verify -k "system-images;android-36;google_apis;x86_64" -d pixel_5
emulator -avd M0_Verify -port 5682 -no-snapshot
adb -s emulator-5682 install app/build/outputs/apk/debug/app-debug.apk
python quality/device_probe.py
```

脚本仅检查调试包，使用 Android UI Automator、截图和停进程后的 SQLite 副本；需要 Python 3.10+，无第三方依赖。截图写入 `.local/probe/`。

## 模块与边界

- `core/domain`：强类型 ID、月历、命令与领域事件；不引用 Android。
- `core/simulation`：确定性随机、加权抽样和单阶段有界调度；不是完整月度事务引擎。
- `core/persistence-room`：独立世界事务、按接收者过滤的查询。当前仅实现 active 知悉命令；没有 staging、Inbox 和正式存档导入。
- `app`：Compose 主题、五入口和档案、状态与错误反馈。仅 `src/debug` 有夹具，调试包 ID 为 `cn.shitu.game.dev`。
- `docs/BASELINE.md`、`docs/traceability.csv` 与 `docs/DesignDecisionManifest.json`：规格定位、证据状态与工程约定。

## 数据库版本

Room 版本 1 为首次建库，不存在上一版迁移，不读取旧游戏存档。主键含 worldId；写入世界版本和同月序号、通知知悉标志、回执、已发布事件及审计在同一事务中完成。失败不得回退到清库重建。后续修改需保留历史 schema 并添加显式迁移测试。
