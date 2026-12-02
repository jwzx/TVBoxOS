# 百度移动统计接入

构建时通过 `TVBOX_BAIDU_ANALYTICS_APP_KEY` 环境变量或 `baiduAnalyticsAppKey` Gradle 属性提供百度后台 Android 应用的 AppKey。默认构建没有 AppKey，不显示统计设置。真实 AppKey 不写入仓库。

配置后的应用在首次搜索或播放时询问是否开启统计。选择「仅继续使用」或按返回键会记为关闭，并继续原操作，后续不再自动提示。「设置 → 关于 → 使用统计」可以随时更改选择。只有用户明确同意后才初始化和启动 SDK。应用事件为 `app_start`、`search`、`playback_success` 和 `playback_failure`，标签只使用 `mobile` 或 `tv`。播放结果以播放器开始准备后首次进入播放或错误状态为准。应用不调用自动埋点或崩溃收集接口。

本地基础 SDK 来自提供的 4.0.11.1 压缩包。JAR 的 MD5 为 `a8d420ec440c8b64c7e8deaa44d7fc63`，与下载中心公开的 `91720097b1796b64518ad58d7ce0c6b3` 不一致。已从百度下载中心页面所列的官方直链重新下载基础包，确认 ZIP 与用户提供的 ZIP 逐字节一致，且包内 JAR 与项目引用逐字节一致。官网公示 MD5 对应的具体文件尚未注明。MuMu 独立测试包验证了拒绝授权后搜索继续进行且选择会保留。使用正式 AppKey 的测试包在明确授权后写入启动和搜索事件，SDK 日志显示发送成功，百度后台实时访客显示了与测试启动时间对应的数据。搜索事件只在设备 SDK 缓存核对，播放事件尚未完成端到端验证。SDK 自身处理的数据范围以其隐私政策及实际版本为准。

- [百度 SDK 下载中心](https://mtj.baidu.com/web/sdk/index)
- [百度统计隐私政策](https://tongji.baidu.com/web/help/article?id=330&type=0)
