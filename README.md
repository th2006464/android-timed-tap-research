# 秒杀助手

Android 7.0 及以上的屏幕点位工具。支持保存手动或定时任务、拖动悬浮点、从悬浮侧栏控制任务，以及在测试网格查看实际点击时间。

从 v0.16.0 起，创建任务时填写名称或使用手机本地创建时间自动命名。添加点位后，可直接从悬浮侧栏保存并启动当前任务。 [正式版下载](https://github.com/th2006464/android-timed-tap-research/releases)

从 v0.18.0 起，「设置」集中显示版本号和无障碍入口。设备已开启本机 TCP ADB 时，可在这里用 `127.0.0.1:5555` 启用秒杀助手的无障碍服务。 [使用说明](app/README.md#开启无障碍服务)

## 发布基线

**v0.15.0** 是本项目的发布基线（2026-11-28）。以 `main` 上的附注标签 `v0.15.0` 固定源代码，GitHub Release 提供同一提交构建的正式签名 APK 及 SHA-256 文件。 [下载和发布说明](https://github.com/th2006464/android-timed-tap-research/releases/tag/v0.15.0)

- **编辑任务**。创建或加载后显示点位面板。底部固定显示保存入口与未保存状态。
- **查找任务**。已保存任务显示类型、点位数和定时首击，并标明侧栏会启动的任务。
- **执行任务**。从侧栏启动、暂停和停止。浮钟显示首击、等待倒计时及运行或暂停状态。
- **验证点击**。测试网格记录累计次数与实际收到的点击时间，可用于比较计划首击和到达时间。

安装、无障碍设置、使用、构建及签名发布流程见 [应用说明](app/README.md)。

### Git 版本记录

`main` 保留从研究文档到应用发布的完整提交历史。所有历史发布保留原有 `v0.x.0` 标签，以 `v0.15.0` 复现本基线。后续变更从 `main` 开分支，验收后更新应用版本、保留新提交和标签，并发布到 Releases。已发布标签用于定位对应代码和 APK。 [提交历史](https://github.com/th2006464/android-timed-tap-research/commits/main/) · [历史版本](https://github.com/th2006464/android-timed-tap-research/releases)

```sh
git fetch origin --tags
git switch --detach v0.15.0
git show v0.15.0
git log --oneline --decorate v0.15.0
scripts/test.sh
scripts/build-apk.sh
```

正式版发布脚本会校验固定的证书指纹。仓库保存公开指纹，正式签名文件由发布者单独保管。 [证书指纹](app/release-cert.sha256)

## APK 工程研究

2026-11-28。以下记录用户提供的两个 APK 的工程分析。结论来自 REA 的 JADX 0.7.1 静态观测及注明的补充工具。证据编号对应 [REA 证据索引](evidence/rea-index.json)。

| 样本 | 包名 | 版本 | min / target SDK |
|---|---|---|---|
| zk助手.apk | `com.zkxf.zsysswdx` | 1.1（1）| 24 / 30 |
| 自动点击器2.0.12.19.apk | `com.zidongdianji` | 2.0.12.19（44）| 24 / 31 |

APK 身份由 SHA-256 固定，见 Z1、C1。APK 签名和真实设备表现尚未验证。

## ZK 助手的时间辅助

1. **时基与显示刷新。** 首页 `OneMainFragment.initView` 启动 `MultiTimerManager`。其主线程回调第一次执行时读 `System.currentTimeMillis()`，把逻辑时间设为下一整秒。同一轮就使用该逻辑值。回调末尾给逻辑时间固定加 100 ms，再用 `Handler.postDelayed(..., 100)` 安排下一轮。每轮虽然读取系统时间，但在初始化后，读到的系统时间只在该初始化分支中使用。由此可推断，该循环可能受主线程排队和回调执行耗时影响，偏差可能累积。代码没有提供设备上的实际偏差数据。Z2–Z4、Z18。
2. **显示精度。** 默认模式为 `HH:mm:ss.SSS`，但 `formatTimeSingleMs` 在格式含 `SSS` 且结果含小数点时，只保留小数点后第一位。因此这条路径的展示分辨率为 100 ms。首页 `tvNowTime` 和悬浮窗 `timeView` 都消费同一个计时器发出的文本。Z2、Z5–Z7。
3. **「校准」与延迟。** 初始时间源列表包括系统时间、标作「北京时间」的 `ntp.aliyun.com`，以及若干网站。在已追踪到的时间源探测中，后台任务用 `Socket.connect` 连接目标 TCP 80 端口，超时设为 1000 ms，并把连接时间写入 `latencyMs`。该方法没有交换授时报文或读取服务器时间戳，即使目标主机名含 `ntp`。Z8–Z11。
4. **选择时间源与手调偏移。** 时间源选择回调把实体交给 `setTimer` 保存。非系统源的校准提示依据实体偏移的正负，展示硬编码的「快了／慢了 0.152 秒」。已追踪的显示计算使用的是独立字段 `logicalTimeMillis + sourceOffsetMillis`。首页手动输入整数毫秒后写入这个字段。静态来路中，`setSourceOffsetMillis` 只定位到首页手调流程，实体的 `setOffsetMillis` 仅定位到 DAO 读回。当前范围内没有发现所选站点提供绝对时间或把探测延迟应用到显示时基的路径。Z2、Z12–Z17。
5. **提醒。** 计时循环有按固定时刻或间隔触发声音的分支，阈值是小于 100 ms。悬浮窗监听器播放音效。它的分支和文本共享 100 ms 循环。Z2、Z6。

## 自动点击器的入口与实现边界

- Manifest 声明悬浮窗权限和 `com.autoclicker.clicker.FloatingService`，并将 `com.autoclicker.clicker.accesibility.MyAccessibility` 声明为无障碍服务。服务受 `BIND_ACCESSIBILITY_SERVICE` 保护，配置引用 `@xml/qianghongbao_service_config`。C1、C2。
- Manifest 的应用入口指向 `com.stub.StubApp`。REA 对静态 DEX 的完整类名搜索只有五项，分别是 `Configuration`、`DtcLoader`、`com.qihoo.util.a`、`StubApp` 和资源类 `R`。包内有多 ABI 的 `assets/libjiagu*.so`。入口方法加载加固库并调用 `DtcLoader.init()` 和原生入口。Manifest 中的无障碍服务类没有出现在 JADX 的可读 DEX，直接查询该类也返回不存在。C2–C4。
- **资源确认手势能力与参数。** Androguard 4.1.3 将 `@xml/qianghongbao_service_config`（资源 ID `0x7f140009`）解析为 `res/a0.xml`。其中 `canPerformGestures=true`、`canRetrieveWindowContent=true`、`notificationTimeout=50`。该 50 ms 是无障碍事件通知配置。字符串 `text_delay_info`、`text_interval_info`、`text_touch_duration_info` 和 `text_swipe_duration_info` 分别描述本次点击前延迟、点击周期、按下到抬起的持续时间及滑动时长。参数的实际传递和执行仍在加固代码边界内。
- 点击注入 API、实际按下和抬起时长、任务调度器、重复序列和到点触发逻辑仍未确认。Android 提供 `AccessibilityService.dispatchGesture` 作为可能的坐标手势接口，服务声明和能力配置只能支持该候选，实际调用仍需运行证据或可审计的业务 DEX。当前 REA 找不到 adb，未执行 APK。 [Android AccessibilityService](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService)

## 毫秒级需求如何验证

当前证据下，ZK 助手的时间辅助显示链路采用 100 ms 的逻辑步进和小数位。未来验收应分别测三个量：绝对目标时刻的校时误差、计划截止时刻到发出点击的延迟，以及发出点击到测试界面收到事件的延迟。对持续点击再单独统计点击间隔和结束边界。先确定目标时刻、可接受误差、点击次数及时间窗口边界，再在授权的 Android 设备上用接收事件的测试界面记录多次样本，报告误差的中位数、95 分位、最大值及漏触发。测量运行间隔可用单调时钟。 [Android SystemClock](https://developer.android.com/reference/android/os/SystemClock)
