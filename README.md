# 仕途人生 · Android

M0 0.3.0 是离线开发验证包，**不是正式游戏**。普通局仍然只有一份通知，可知悉，也可先推进 1、3、12 个月或到下一个关键事件。普通局没有阻断任务，最后一项会停在下个月末。知悉不推进时间。

## 体验关键决定

1. 在案头点「进入决定验证局」→「推进时间」→「到下一个关键事件」→「开始推进」。普通局和验证局分开保存，不向已有普通档添加决定。
2. 首项选「核对并记录」后，先点「暂时关闭」。点击「查看待决」重新选择并「确认回应」。关闭不提交、不跳过；确认前可放弃未结算进度。
3. 看到「本次回应已保存」和第二项模拟附件。第一项若用了唯一一份额度，第二项只剩「直接记录」。此时重开应用仍应停在第二项，不能放弃重抽。
4. 确认第二项后继续原计划。月末在「档案」查回应数和模拟消耗；回到案头点「返回普通局」。每个新计划只在首月触发这两项，模拟额度不代表正式行动资源。

每月独立保存。中断后重新进入案头，选择「继续推进」或放弃尚未结算的进度。已结算月份不会回退。「档案」可看通知和每个月末的知悉状态，每页 12 条。事项、人物、职业与生活仍是空态；不会凭空生成履历或岗位。

## 构建与验证

JDK 25、Gradle 9.9.0、Android SDK 36（Build Tools 36.0.0），版本在 `gradle/libs.versions.toml` 锁定。配置 `ANDROID_HOME` 或本机 `local.properties`，建议短英文路径。Windows 用 `gradlew.bat`，类 Unix 用 `./gradlew`。首次构建下载依赖需要网络；游戏运行不需要网络或密钥。

```sh
./gradlew -PkernelOnly check
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
python quality/schema_test.py -v
./gradlew :app:preReleaseBuild  # 负向测试：当前必须以 CONFIG_REQUIRED 拒绝
```

玩家试装用 `app/build/outputs/apk/debug/app-debug.apk`，不需要 androidTest 包。`gradle/pack-check.gradle.kts` 核对唯一开发夹具的哈希、日期、设计引用与 R/UX 编号；`config/ProductPackManifest.json` 的 19 个配置域仍未验证。`.github/workflows/check.yml` 只定义编译、内核和结构检查，不代表远程 CI 已通过。

## 独立设备回归

只对本轮创建的空白 API 36 模拟器 `M0_Verify` 使用。用独立的 `ANDROID_AVD_HOME`，确认端口空闲，确保 `adb` 在 PATH。Python 3.10+，不能加 `-O`。若之前试跑过，换一个全新目录，不要清用户数据。

```sh
avdmanager create avd -n M0_Verify -k "system-images;android-36;google_apis;x86_64" -d pixel_5
emulator -avd M0_Verify -port 5682 -no-snapshot
```

另开终端，确认 `emu avd name` 为 M0_Verify，`sys.boot_completed` 为 1，先将 `V1_APK` 指向同签名的 0.1.0 开发包（旧提交 bf05405）。在仓库根目录执行：

```sh
adb -s emulator-5682 emu avd name
adb -s emulator-5682 shell getprop sys.boot_completed
adb -s emulator-5682 shell cmd connectivity airplane-mode enable
adb -s emulator-5682 install "$V1_APK"
python quality/device_probe.py --out .local/final-old
python quality/month_probe.py --out .local/final-month
python quality/decision_probe.py --out .local/final-decision
```

第一条脚本在旧包建档；第二条升级到 0.3.0，安装测试包并复验普通局；第三条检查决定事务、八个进程中断点、双击与世界隔离。测试包会故意终止测试进程，勿安装到玩家设备。

另取一台新建空白 `M0_Verify`（不能复用上一台的数据），完成相同开机检查并启用飞行模式，安装同签名 0.2.0 开发包（127bde0）。先跑 `python quality/device_probe.py`，再跑 `python quality/upgrade_v2_probe.py`。后者会中断正在推进的 12 个月计划、升级、比对八表及旧库备份，并接着完成原计划。四个脚本均接受 `--serial emulator-端口号`。

## 模块与进度

- `core/domain`：强类型 ID、月历、命令与事件，不引用 Android。
- `core/simulation`：确定性随机、加权抽样、阶段队列和本局的单月状态机。
- `core/persistence-room`：版本 1 的五张表不变；支持 1 → 2 → 3 自动迁移，升级前留存已校验旧档。2 新增月运行、去重收件和月报；3 新增待决、决定日志及停止标志。没有破坏性重建。
- `app`：Compose 案头、推进与档案。只有 `src/debug` 有夹具，包名 `cn.shitu.game.dev`。故障注入仅在 `src/androidTest`。
- [当前进度与下次接续](docs/M0-decision-report.md) · [第二批报告](docs/M0-month-report.md) · [首批报告](docs/M0-report.md) · [两册基线](docs/BASELINE.md) · [追踪矩阵](docs/traceability.csv) · [工程决策](docs/DesignDecisionManifest.json)
