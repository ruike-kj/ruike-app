# 你睿来啦（安卓 App）

个人主页 / 博客 / 导航 / 更新四合一安卓壳 App，不依赖任何第三方浏览器，
用系统自带 WebView 加载服务器上的三个站：

- 主页 https://ruikekj.top/
- 博客 https://blog.ruikekj.top/
- 导航 https://links.ruikekj.top/
- 更新 https://github.com/ruike-kj/ruike-app/releases/latest

## 功能

- 底部四标签切换，各标签独立保留浏览状态和滚动位置
- 所有网页链接都在 App 内打开（含 target=_blank），不跳浏览器
- 返回键先退网页历史，再退回主页标签
- 点底部标签刷新当前页（切换标签也会刷新）；长按标签回到该站首页
- 长按桌面图标可直达博客 / 导航（App Shortcuts）
- 「更新」标签直达 GitHub Release 最新版页，APK 在 App 内下载（带登录 Cookie，
  私有仓库附件也能下），下完自动弹安装
- 支持博客后台上传图片（文件选择器）、Cookie 登录状态保留
- 深浅色跟随系统；断网/服务器无响应时显示重试页

## 构建

不用 Gradle，`build.sh` 直接用 aapt2 + javac + d8 + apksigner 打包，
产物 `dist/ruikekj-v<版本号>.apk`。

需要 JDK 17 和 Android SDK（platforms/android-34、build-tools/34.0.0）。
启动图标不存仓库里，构建时由 `tools/make-icons.py` 从博客头像生成
（需要 `pip install pillow`）。推到 GitHub 后 Actions 会自动编译一遍
未签名包校验源码（`.github/workflows/build.yml`）。

## 安装

把 APK 传到安卓手机上点开安装，第一次需要允许「未知来源」安装。
包名 `top.ruikekj.app`，最低支持 Android 7.0。
