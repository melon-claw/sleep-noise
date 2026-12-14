# 助眠噪音

[English](README.md) · **中文**

极简的助眠棕噪音应用：按下播放，柔和的棕噪音无缝循环，到了定时时间慢慢变小声后停止。

- **网页版（PWA）**：https://melon-claw.github.io/sleep-noise/ （可添加到主屏幕，离线可用）
- **安卓版**：原生 Kotlin 应用，代码在 [`android/`](android/)，已为上架 Google Play 做好准备

## 功能

- 只有棕噪音，5 分钟无缝循环
- 定时关闭：不定时 / 30 分钟 / 10 小时 / 自定义，最后 40 秒渐弱
- 使用系统音量，没有应用内音量条
- 中文、英文
- 离线可用；无需账号、无广告、不追踪（[隐私政策](https://melon-claw.github.io/sleep-noise/privacy.html)）

## 仓库结构

| 路径 | 内容 |
|---|---|
| `index.html`、`app.js`、`sw.js`、`manifest.webmanifest` | 网页版（纯静态，由 GitHub Pages 从 `main` 分支发布） |
| `audio/` | 棕噪音循环音频，以及预先做好渐弱的结尾段（iOS 上网页脚本改不了音量，用它实现渐弱） |
| `scripts/gen.py` | 用 FFT 频谱整形程序化生成音频，天然无缝循环，没有版权问题 |
| `img/` | 月夜瀑布背景图 |
| `privacy.html` | 隐私政策（中英文），Play 商店也用这个链接 |
| `android/` | 安卓原生应用。见[开发说明](android/DEVELOPMENT.md)（[English](android/DEVELOPMENT.en.md)）和 [Play 上架步骤](android/PUBLISHING.md) |
| `.github/workflows/android.yml` | 构建安卓 APK/AAB，并在 Android 8 和 15 模拟器上跑冒烟测试 |

## 开发

- **网页版**：用任意静态文件服务器，比如 `python3 -m http.server`，然后打开 http://localhost:8000。改了静态资源要同时改 `sw.js` 里的 `CACHE` 和 `app.js` 里的 `VERSION`。
- **安卓版**：用 Android Studio 打开 `android/` 文件夹，或者直接 push，让 GitHub Actions 构建和测试。详见 [android/DEVELOPMENT.md](android/DEVELOPMENT.md)。

## 许可证

[MIT](LICENSE) © 2026 Melon Lab
