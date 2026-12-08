# AGENTS.md

## 代码同步与版本发布

- `gitee` 指向 `https://gitee.com/jwzx1117/TVBoxOS.git`，`github` 指向 `https://github.com/jwzx/TVBoxOS.git`。`origin` 指向上游仓库。
- 获得推送确认后，先推送 `gitee`，成功后再推送 `github`。发布版本时，两边推送同一提交和版本标签，先在 Gitee 发布 Release 并核对 APK 附件，再在 GitHub 发布同一版本并上传相同的 APK。

- 正式发布的 APK 必须内置百度移动统计 AppKey。构建时从仓库外通过环境变量 `TVBOX_BAIDU_ANALYTICS_APP_KEY` 或私有 Gradle 属性 `baiduAnalyticsAppKey` 注入。发布前用正式签名 APK 核对「设置 → 关于 → 使用统计」入口，并在明确同意的测试设备上验证事件上报。用户端统计默认关闭。

## 界面主题

新增或修改任何界面样式时，必须沿用应用当前的主题色。优先复用项目已有的主题属性、颜色资源和控件样式，覆盖背景、文字、边框以及选中、焦点、按压和禁用状态。下拉框、弹窗和开关也遵循同一要求。验收时检查手机和电视布局，并核对遥控器焦点是否清晰可见。
