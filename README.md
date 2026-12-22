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
- 「更新」标签直达 GitHub Release 最新版页，APK 在 App 内下载，下完自动弹安装；
  每次启动自动检查新版，有新版时「更新」标签亮红点并弹窗一键更新
- 下拉刷新、大距离横滑或在底栏上左右滑切标签（避开系统边缘手势、防误触）、双击标签回顶部、点标签刷新、长按标签回首页
- 悬浮胶囊底栏（图标+文字、选中药丸高亮）、状态栏与系统导航栏沉浸式透明、启动闪屏、动态取色（Android 12+
  跟随壁纸强调色）、震动反馈
- 博客新文章后台检查（每 6 小时查 RSS）并弹通知；桌面小组件显示最新文章
- 右下角悬浮按钮：分享本页 / 收藏本页 / 我的收藏 / 回顶部；长按链接可分享、
  复制、收藏
- 每次启动清网页缓存、刷新强制向服务器校验，服务器改了页面立刻看到新版；
  离线时优先读缓存，断网也能看上次加载的页面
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

开发记录见 [CHANGELOG.md](CHANGELOG.md)。
