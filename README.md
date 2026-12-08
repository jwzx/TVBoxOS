# TVBoxOS 投影仪版

基于 TVBoxOS 的 Android 播放器，面向电视、盒子和投影仪，支持遥控器操作、点播和直播。本分支新增全应用童锁和 Gitee 版本检查。

首次安装、配置片源、使用遥控器或排查播放问题，请查看 [TVBoxOS 使用手册](docs/user-guide.md)。

电视版和手机版的安装、配置及播放图解见 [跳跳 TVBox APK 操作手册（飞书）](https://my.feishu.cn/wiki/DKk1wLF0giOKLtkZkrvctj0gnGb)。

## 下载与安装

各品牌电视、投影仪和盒子的安装入口，以及升级和故障排查，请查看 [跳跳 TVBox 安装指南](docs/install-guide.md)。

- v1.0.13 正式签名 APK：[Gitee 下载](https://gitee.com/jwzx1117/TVBoxOS/releases/download/v1.0.13/TVBox-1.0.13-release-signed.apk) · [GitHub 备用下载](https://github.com/jwzx/TVBoxOS/releases/download/v1.0.13/TVBox-1.0.13-release-signed.apk)
- [发行版列表与更新说明](https://gitee.com/jwzx1117/TVBoxOS/releases)

正式 APK 最低要求 **Android 4.4（API 19）**，包含 `armeabi-v7a` 和 `arm64-v8a`。下载后可拷贝到 U 盘，再在投影仪的文件管理器里打开 APK 安装。

已安装本仓库同签名的正式版，可覆盖升级并保留配置。已安装同包名调试版的设备无法直接覆盖安装正式版，卸载重装会清除本机配置和童锁设置。

## 检查更新

从 `v1.0.2` 起，TVBoxOS 启动时检查 Gitee 发行版，每 24 小时最多自动检查一次。也可在 **设置 → 检查更新** 立即检查。

支持应用内更新的版本发现新版后，选择 **下载并安装** 即可在 TVBoxOS 内下载。应用会核对升级包的包名、版本和签名，校验通过后打开 Android 安装界面，由用户确认。Android 8.0 及以上首次安装时，系统可能要求允许 TVBoxOS 安装应用。

旧版看到 **前往下载** 时，可通过浏览器或 U 盘完成这一次升级。装上支持应用内更新的版本后，后续即可在 TVBoxOS 内下载升级包。

## 界面模式

在 **设置 → 界面模式** 可以选择 **自动识别**（默认）、**手机版** 或 **TV 版**。手机版的首页和二级页采用竖屏布局，点播全屏时切换到横屏。TV 版采用横屏布局，适合遥控器操作。投影仪识别不准时可手动选择 TV 版。

选择后应用返回首页并立即应用布局，下次打开时继续使用该模式。

## 点播与直播

首次打开 **设置 → 配置地址** 时会预填点播与直播地址，点 **确认** 后启用。已有配置优先使用。

| 类型 | 预填地址 |
| --- | --- |
| 点播 | `http://fty.888484.xyz/tv` |
| 直播 | `https://live.zbds.top/tv/iptv4.txt` |

在首页短按遥控器菜单键，或打开 **设置 → 首页站源**，可切换点播站点。播放详情页里的 **切源** 可为当前影片查找其他站点。

点播配置可加载第三方插件，请使用可信来源。局域网推送和文件服务应仅在可信网络使用。

## 童锁

打开 **设置 → 童锁**，设置每日观看分钟数和 6 位家长 PIN。点播小窗、全屏、直播和应用内后台音频共用额度，暂停和缓冲不计时。

额度用完后停止播放并显示卡通锁定页。每次显示锁定页时，语音提醒连续播放 3 遍。家长可以用遥控器方向键和确认键操作屏幕数字键盘，输入 PIN 后重新计时。修改时长、关闭或重新启用童锁需要验证 PIN。童锁开启期间使用内置播放器，投屏不可用。

## 本地构建

使用 JDK 17、Android SDK Platform 33 和项目自带的 Gradle Wrapper 7.5。在仓库根目录配置 `local.properties` 的 `sdk.dir` 后，Windows 可执行：

```powershell
.\gradlew.bat :app:assembleJavaDebug
.\gradlew.bat :app:assembleJavaRelease
```

Java 双 ABI 变体的默认产物位于 `app/build/outputs/apk/java/debug/` 和 `app/build/outputs/apk/java/release/`。Release APK 需通过环境变量 `TVBOX_BAIDU_ANALYTICS_APP_KEY` 或私有 Gradle 属性 `baiduAnalyticsAppKey` 注入百度移动统计 AppKey。缺少配置时 Gradle 会阻止打包。使用仓库外保管的正式密钥签名后，验证 API 19 的 v1 签名和已授权测试设备的统计上报。发布新版本时递增 `versionCode`，保持包名与签名证书一致。

## JSON 接口配置示例

| 字段 | 说明 |
| --- | --- |
| `searchable` | 搜索开关，`0` 关闭，`1` 启用 |
| `filterable` | 首页筛选，`0` 关闭，`1` 启用 |
| `playerType` | 播放器类型，`0` 系统，`1` IJK，`2` ExoPlayer |
| 采集接口 `type` | `0` XML，`1` JSON，`3` JAR，`4` 远程 |
| 播放解析 `type` | `0` 为嗅探，`1` 为返回直链 |
| 直播参数 | `ua` 为请求 User-Agent，`epg` 为节目单地址，`logo` 为台标地址 |

```json
{
  "spider": "./your.jar",
  "wallpaper": "./api/img",
  "sites": [],
  "parses": [],
  "hosts": [
    "cache.ott.ystenlive.itv.cmvideo.cn=base-v4-free-mghy.e.cdn.chinamobile.com",
    "cache.ott.bestlive.itv.cmvideo.cn=ip"
  ],
  "lives": [],
  "rules": [],
  "doh": [
    { "name": "腾讯", "url": "https://doh.pub/dns-query" },
    { "name": "阿里", "url": "https://dns.alidns.com/dns-query" },
    { "name": "360", "url": "https://doh.360.cn/dns-query" }
  ]
}
```

## 上游与许可

上游项目为 [q215613905/TVBoxOS](https://github.com/q215613905/TVBoxOS)。本仓库按 [AGPL-3.0](LICENSE) 分发。
