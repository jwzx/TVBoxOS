# Android 4.4 首页启动排查

## 现象和原因

在 Android 4.4.2 ARM 模拟器上，设备初始横屏，应用自动选择手机竖屏。1.0.16 的 BaseActivity 在创建时请求旋转，系统随后报告配置变化 0x480（方向和屏幕尺寸）。原来只有 application 节点声明了配置处理方式，HomeActivity 仍被重建。同一次冷启动、同一进程中，两次“加载首页线路与插件”相隔 420 毫秒。实例字段 homeDataStarted 无法阻止另一个实例再次加载。

首页现在自行处理方向和屏幕尺寸变化，更新缩放与顶栏。用户在设置中主动切换界面模式时仍会重建首页，以便加载对应布局。不能用进程级开关禁止所有后续加载，否则新页面可能拿不到数据。

内置直播节目表此前在应用启动时同步读取。现在首次查询频道时才构建索引，后续查询复用索引。首次进入直播可能承担这部分耗时。

## 回归方法

在独立测试环境使用 API 19、armeabi-v7a、800×480、160 dpi、关闭 GPU 加速。首次安装后启动，关闭引导，确认首页可操作。再强停测试应用并启动，观察横屏转竖屏。随后在设置中切到 TV 版，重复冷启动，用遥控器向下、向右检查焦点。

```sh
adb shell am force-stop com.github.tvbox.osc.jun
adb shell am start -W -n com.github.tvbox.osc.jun/com.github.tvbox.osc.ui.activity.HomeActivity
adb logcat -v time -d TVBoxStartup:I ActivityManager:I AndroidRuntime:E "*:S"
```

按启动时间和进程号分组。一次冷启动应各有一条“启动本地 HTTP 服务”和“加载首页线路与插件”。首次使用时后者需要等引导关闭。主动切换模式产生的新首页单独计数。若 am start 等待超时，继续查看系统 Displayed、进程状态和异常日志。

## 第一轮验证（首页和节目表）

对照包为 1.0.16 正式签名包，修改后使用本地调试签名的 Java 双架构 Release 包。分别使用全新模拟器数据目录，统计保持关闭。

| 场景 | 修改前 | 修改后 |
| --- | --- | --- |
| 首次显示首页（含引导） | 17.525 秒 | 15.318 秒 |
| 手机模式再次冷启动 | 5.690 秒 | 4.330 秒 |
| 手机模式再次冷启动的线路加载次数 | 2 | 1 |
| TV 模式冷启动 | 未测 | 5.013 秒 |

每项为单次观测。首次启动两次均出现命令等待超时，最终显示首页。修改后从进程启动到 MultiDex 安装完成仍耗时约 10.7 秒。显示首页不代表线路已加载成功。模拟器结果无法证明线上重复访问的原因，也无法代表真机播放性能。

## 第二轮验证（缩小次 DEX）

原有 R8 规则会完整保留 AndroidX。现在仅允许移除 Core、AppCompat、ConstraintLayout 中未使用的代码，保留存活成员的名称。ViewPager 等其他 AndroidX 包仍完整保留。合并去重后方法引用从 88,086 降到 82,072，仍超过单个 DEX 的容量，因此保留 MultiDexApplication 和原有安装流程。

在同一台已启动的 API 19 模拟器上，先后用相同测试签名覆盖安装第一轮包和第二轮包，保留用户数据。两次均确认出现 Extraction succeeded，按同一进程的 Installing application 到 install done 计算 MultiDex 耗时。用下面的命令查看分段日志。

```sh
adb logcat -v time -d MultiDex:I dalvikvm:D TVBoxStartup:I ActivityManager:I AndroidRuntime:E "*:S"
```

| 指标 | 第一轮包 | 第二轮包 |
| --- | ---: | ---: |
| classes2.dex 原始字节数 | 3,391,512 | 2,511,212 |
| 进程启动至进入 MultiDex | 5.23 秒 | 5.23 秒 |
| 进入 MultiDex 至提取完成 | 2.50 秒 | 1.85 秒 |
| MultiDex 总耗时（含提取） | 5.20 秒 | 3.85 秒 |
| 覆盖安装后首次显示首页 | 13.668 秒 | 12.464 秒 |

这组对照每包测量一次，命令均等待超时，系统随后记录首页已显示。另一次全新安装第二轮包仅用 9.521 秒显示引导，进程启动至进入 MultiDex 仅 0.20 秒，不能把这段波动计入裁剪收益。切换到 TV 模式后强停再启动，日志显示复用次 DEX 缓存，MultiDex 耗时 0.03 秒。

已检查手机首页、设置弹窗、切换 TV 模式和方向键焦点。规则由各 Release 变体共用，仅实测 Java 双架构包。若外部插件通过反射调用被裁剪的 AndroidX API，需根据异常补充精准保留规则。发布前仍需在真实盒子上回归插件、播放和升级。
