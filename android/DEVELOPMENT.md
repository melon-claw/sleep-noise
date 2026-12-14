# 助眠噪音 Android 版：开发说明

**中文** · [English](DEVELOPMENT.en.md)

这份文档讲这个安卓应用是怎么做出来的，写给没做过安卓开发的人看：代码怎么组织，每一块是干什么的，为什么在 GitHub Actions 里构建和跑模拟器，以及签名和发布是怎么回事。上架 Play 的具体操作步骤在 [PUBLISHING.md](PUBLISHING.md)。

---

## 1. 先说结论：这个 App 是什么

- **语言**：Kotlin。Google 现在推荐用它写安卓，它能编译成和 Java 一样的字节码。
- **规模**：4 个 Kotlin 文件，加起来大约 640 行。没有任何第三方库，只用安卓系统自带的 API。
- **做什么**：一个界面，一个播放按钮，一个定时按钮。按下播放后，后台服务循环播放内置的棕噪音，熄屏也不停。到定时前 40 秒开始慢慢变小声，到点自动停止。
- **体积**：安装包约 7 MB，几乎全是那段 5 分钟的无损音频（为保证无缝循环不做压缩）。

## 2. 为什么写原生，而不是把网页包一层

把网页包成安卓 App 有现成方案：TWA（Trusted Web Activity），用 Bubblewrap 或 PWABuilder 生成。它本质上是在 Chrome 里打开网页，只是没有地址栏。

不用它的原因只有一个：**后台长时间播放不可靠**。

- 网页里的声音由 Chrome 负责播放。手机熄屏后，系统和 Chrome 的省电策略会决定要不要继续让这个页面跑。网页版开发时就踩到过：用 Web Audio 时，锁屏约 20 秒声音就停了。
- 助眠 App 的核心需求恰好是「熄屏后连续放几个小时」。

原生 App 可以申请 **前台服务（Foreground Service）**。这是安卓给音乐播放器、导航这类应用的正式机制：应用在通知栏挂一个常驻通知，告诉用户「我在后台工作」，系统就不会因为省电把它杀掉。其他好处：

- 完全离线，不需要网络权限。
- 锁屏界面和通知栏有正式的播放控制。
- 能处理来电（自动暂停，挂断后恢复）和拔耳机（自动停止）。

代价是代码不能和网页共用，界面要用安卓的方式重写一遍。好在界面很简单，这个代价不大。

## 3. 目录结构

```
android/
├── settings.gradle.kts         # Gradle 项目声明：有哪些模块、从哪下载依赖
├── build.gradle.kts            # 根项目：声明用哪个版本的 Android 构建插件和 Kotlin
├── gradle.properties           # 构建参数（内存等）
├── gradlew, gradle/wrapper/    # Gradle Wrapper：自动下载指定版本的 Gradle，保证谁来构建都一样
├── app/
│   ├── build.gradle.kts        # App 模块配置：包名、版本号、SDK 版本、签名、混淆
│   └── src/main/
│       ├── AndroidManifest.xml # App 的「身份证」：权限、界面入口、服务声明
│       ├── java/io/github/melonclaw/sleepnoise/
│       │   ├── MainActivity.kt # 界面
│       │   ├── NoiseService.kt # 后台播放服务（前台服务 + 媒体会话 + 通知）
│       │   ├── NoiseEngine.kt  # 音频引擎：把 PCM 数据一块块喂给声卡
│       │   └── Prefs.kt        # 保存设置 + 播放状态
│       └── res/                # 资源：文字、图标、图片、音频
│           ├── values/strings.xml      # 英文文字（默认）
│           ├── values-zh/strings.xml   # 中文文字
│           ├── raw/noise_brown.wav     # 棕噪音音频（与网页版同一个文件）
│           ├── drawable*/              # 图标、背景图
│           └── mipmap*/                # App 启动图标
├── ci/smoke.sh                 # 模拟器自动测试脚本
├── store/                      # Play 商店用的图标、宣传图
├── PUBLISHING.md               # 上架步骤
└── DEVELOPMENT.md              # 本文档
.github/workflows/android.yml   # GitHub Actions：自动构建 + 模拟器测试
```

## 4. 几个安卓基本概念

如果你只写过网页，可以这样对照理解：

| 安卓概念 | 大致相当于网页里的 | 在本项目里 |
|---|---|---|
| **Activity** | 一个页面 | `MainActivity`，唯一的界面 |
| **Service** | 后台常驻进程（类似 Service Worker，但能一直跑） | `NoiseService`，负责播放 |
| **前台服务** | 无对应。Service 挂一个通知，向系统声明「我在为用户工作，别杀我」 | 播放时 `NoiseService` 就是前台服务 |
| **Manifest** | `manifest.webmanifest` 加上权限声明 | `AndroidManifest.xml` |
| **资源 res/** | 静态文件 | 文字、图片、音频 |
| **Gradle** | npm + webpack | 下载依赖、编译、打包 |
| **APK / AAB** | 打包好的网站 | 安装包。APK 可以直接装到手机，AAB 是上传 Play 用的格式，Play 再按手机型号切成 APK |
| **minSdk / targetSdk** | 浏览器兼容范围 | minSdk 26 表示支持 Android 8.0 及以上；targetSdk 36 表示按 Android 16 的规则运行，这是 Play 目前的硬性要求 |

## 5. 代码逐个讲解

### 5.1 `AndroidManifest.xml`：声明能力

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />
...
<service android:name=".NoiseService" android:foregroundServiceType="mediaPlayback" />
```

- 前台服务从 Android 14 起必须写明 **类型**。这里是 `mediaPlayback`（媒体播放），Play 上架时也要为它填一份声明。
- **不申请通知权限**：Android 13 起普通通知需要用户授权，但和媒体会话（MediaSession）绑定的播放通知是豁免的，所以锁屏和通知栏的播放控制不需要这个权限，也不会弹窗打扰。
- 语言：右上角 中文 / EN 按钮。Android 13+ 用系统的「应用语言」（`LocaleManager`），系统设置里也能改；更老的版本存在 SharedPreferences 里，在 `attachBaseContext` 里套用。
- **没有** `INTERNET` 权限，所以这个 App 物理上就联不了网。隐私政策里「不收集数据」可以直接验证。

### 5.2 `MainActivity.kt`：界面

界面没有用 XML 布局文件，而是直接在代码里搭（`buildUi()`）：

```
FrameLayout（全屏）
├── ImageView        瀑布夜景背景图（竖屏、横屏各一张，系统自动选）
├── View             上下渐暗的遮罩，保证文字看得清（和网页版同一个渐变）
└── ScrollView       横屏时内容放不下可以滚动
    └── LinearLayout（竖排、居中、宽 300dp）
        ├── 标题「Sleep Noise / 助眠噪音」
        ├── 圆形播放按钮
        ├── 状态文字「棕噪音 · 9:59:54 后关闭」
        ├── 定时按钮「定时关闭 · 10 小时」
        └── 小字「最后 40 秒渐弱」
```

几个细节：

- **单位 dp**：安卓用「密度无关像素」。`dp(160)` 在不同清晰度的屏幕上看起来一样大。
- **全面屏（edge-to-edge）**：从 Android 15 起，App 默认画到状态栏和导航条下面。`setOnApplyWindowInsetsListener` 读出系统栏的高度，给内容加上对应的内边距，背景图则铺满全屏。
- **刷新**：界面每 0.5 秒读一次播放状态（`PlayerState`），只更新真正变了的文字（`setIfChanged`），这样省电，也方便自动化测试。
- **定时选择**：点击后弹出系统对话框，有「不定时 / 30 分钟 / 10 小时 / 自定义…」。选自定义会再弹出小时和分钟两个滚轮（`NumberPicker`）。
- **音量**：没有音量条。`volumeControlStream = STREAM_MUSIC` 让音量键在 App 里调的是媒体音量。

### 5.3 `NoiseService.kt`：后台播放服务

这是整个 App 最关键的部分。按下播放时，Activity 调用 `startForegroundService(...)` 启动它，然后：

1. **5 秒内必须调用 `startForeground()`**，挂出通知。这是系统规定，超时 App 会被强制关闭。
2. **申请音频焦点（Audio Focus）**。安卓上同一时间只能有一个 App「拿着麦克风」，这是播放这一侧的规矩。其他 App 要放声音时会通知我们：
   - 永久失去焦点（比如打开了音乐 App）就停止；
   - 暂时失去焦点（比如来电）就暂停，焦点回来后继续。
3. **监听「耳机拔出」广播**（`ACTION_AUDIO_BECOMING_NOISY`）。拔出耳机就停止，免得突然外放。
4. **创建 MediaSession（媒体会话）**。系统靠它知道「这个 App 正在放东西」，然后在锁屏、通知栏和蓝牙耳机按键上显示或响应播放控制。通知用 `MediaStyle` 样式，就是音乐 App 那种带按钮的通知。
5. **启动音频引擎** `NoiseEngine`。

**定时和渐弱**在 `currentGain()` 里实现。音频线程每送出一小块声音（约 0.2 秒）就调用它一次，问「现在该多大声」：

```kotlin
val left = 剩余秒数
if (left <= 0)  → 停止播放
if (left <= 40) → 音量 = (left / 40)²   // 平方曲线，听感上更均匀地变小
否则           → 音量 = 1
```

为什么让音频线程自己算，而不用计时器？熄屏后手机进入省电状态，普通计时器可能被推迟。但只要还在出声音，音频线程就一定在跑，所以由它判断时间最可靠。

**通知上的倒计时**用的是系统自带的倒计时显示（`setChronometerCountDown`），由系统负责走秒，App 不用每秒更新通知。

**多语言**：通知文字通过 `str()` 取。如果用户在系统设置里单独给本 App 选了语言（Android 13+），就按那个语言显示。

### 5.4 `NoiseEngine.kt`：音频引擎

安卓播放声音有好几层 API。这里用最底层的 **AudioTrack**：自己把一个个采样点（16 位整数）写给系统混音器。

流程：

1. **读音频**：从 `res/raw/noise_brown.wav` 读出全部数据，跳过 WAV 文件头，转成一个 `ShortArray`（每个元素是一个采样点）。采样率从文件头读取，目前是 11025 Hz，5 分钟大约 330 万个采样点。
2. **建 AudioTrack**：单声道、16 位、流模式，缓冲区 1 秒。
3. **播放线程**循环执行：
   - 从数组里取 2048 个采样点。到末尾就回到开头，**循环处没有任何停顿**。这正是网页版的痛点：浏览器的 `<audio loop>` 在循环点会有极短的空白，原生这里是逐个采样点无缝衔接的。
   - 乘上 `currentGain()` 给的音量。一块之内从上一个音量线性过渡到新音量，避免音量突变产生「咔哒」声。开始播放时音量从 0 慢慢升上来，不会吓人一跳。
   - `track.write(...)` 写给系统。缓冲区满了它会等待，所以这个循环不会空转费电。

为什么不用更高层的 MediaPlayer 或 ExoPlayer？它们的循环播放在循环点可能有细微间隙，渐弱也要另外实现。AudioTrack 这一层代码不到 120 行，而且完全可控。

### 5.5 `Prefs.kt`：设置和状态

- `Prefs` 用安卓的 `SharedPreferences`（类似网页的 `localStorage`）保存定时时长，默认 600 分钟（10 小时）。
- `PlayerState` 是内存里的共享状态，包括是否在播放、什么时候结束、是否在渐弱。服务负责写，界面负责读。

### 5.6 资源和多语言

安卓按文件夹名自动选资源：

- `values/strings.xml`：英文，**默认**。
- `values-zh/strings.xml`：中文。手机语言是中文（简体或繁体）时自动使用。
- `drawable-nodpi/bg_brown.webp`（竖屏）和 `drawable-land-nodpi/bg_brown.webp`（横屏）：系统按屏幕方向自动选。
- `mipmap-*/`：启动图标。`mipmap-anydpi-v26/ic_launcher.xml` 是 **自适应图标**，前景是月亮，背景是深色。系统会把它裁成圆形、方形或水滴形，配合 Android 13 的主题图标还能变成单色。

`build.gradle.kts` 里的 `generateLocaleConfig = true` 会生成语言列表，这样 Android 13+ 的「设置 → 应用 → 语言」里就能单独给本 App 选中文或英文。

### 5.7 `app/build.gradle.kts`：构建配置

```kotlin
applicationId = "io.github.melonclaw.sleepnoise"  // 包名，上架后永远不能改
minSdk = 26        // Android 8.0+
targetSdk = 36     // Android 16，Play 的硬性要求
versionCode = ...  // 每次上传必须比上次大，CI 自动用运行编号
isMinifyEnabled = true; isShrinkResources = true  // release 版去掉没用到的代码和资源
```

签名配置从环境变量读取，见第 7 节。

## 6. 为什么在 GitHub Actions 里构建和跑模拟器

### 6.1 原因

我（Claude）运行在一个云端容器里。它的网络有白名单：**Google 的 Android SDK 下载站（dl.google.com）和 Google Maven 仓库被挡住了**，所以在容器里装不了 Android SDK，也就编译不了安卓 App，更跑不了模拟器。

GitHub Actions 的 Ubuntu 机器预装了 Android SDK，也能自由联网，还支持硬件虚拟化（KVM），可以跑安卓模拟器。仓库是公开的，Actions 免费。于是开发流程变成：

```
我在容器里写代码 → git push → GitHub Actions 自动构建并测试 → 我通过 API 读取日志和截图 → 发现问题就修，再 push
```

这样还有一个额外的好处：**以后任何人改代码，都会自动构建并测试一遍**，不依赖某台电脑上装好的环境。

### 6.2 工作流做了什么（`.github/workflows/android.yml`）

每次推送改动了 `android/` 目录，或者在 Actions 页面手动点 Run，都会触发两个任务：

**任务 1：build（约 3 分钟）**

1. 拉代码，安装 Java 17，确认 Android SDK 36 和构建工具都在。
2. 如果仓库 Secrets 里有上传密钥，就解码成文件，用来签名。
3. 运行 Gradle：
   - `assembleDebug`：调试版 APK，给模拟器测试用
   - `assembleRelease`：正式版 APK，可以直接装到手机
   - `bundleRelease`：正式版 AAB，上传 Play 用
   - `lintRelease`：Google 的静态检查，查常见错误
4. 把这些文件打包成 Artifact（产物），在 Actions 运行页面底部可以下载。

**任务 2：emulator-test（两个模拟器并行，各约 5 分钟）**

在 **Android 8.0（API 26，支持的最低版本）** 和 **Android 15（API 35）** 两个模拟器上分别运行 `android/ci/smoke.sh`：

| 步骤 | 检查什么 |
|---|---|
| 安装 debug APK 并打开 | 能启动、不闪退，截图 `01-idle` |
| 点播放按钮 | 截图 `02-playing` |
| `dumpsys activity services` | 服务确实是 **前台服务**（`isForeground=true`） |
| `dumpsys media_session` | 媒体会话 **active=true**，状态 **PLAYING** |
| `dumpsys audio` | 系统音频层确认本 App 的播放器状态是 **started**，也就是真的在出声 |
| 熄屏 20 秒再亮屏 | 服务还在前台，声音还在播放 |
| 点定时，选自定义，点确定 | 对话框正常，截图 `03`、`04`、`05` |
| 下拉通知栏 | 媒体通知正常，截图 `06` |
| 点暂停 | 服务退出前台 |
| （Android 13+）切到英文再测一遍 | 截图 `07`、`08` |

脚本怎么「点按钮」？用 `uiautomator dump` 导出当前屏幕上所有控件的位置和文字，找到文字或无障碍描述是「播放/Play」的控件，算出中心坐标，再用 `adb shell input tap x y` 去点。

任一步失败，脚本会把 App 的系统日志（logcat）打印出来，方便定位崩溃原因。

**截图怎么拿到？** 截图存成 Artifact，你可以在网页上下载。我的容器访问不了 Artifact 的存储服务器，所以脚本还会把截图转成 base64 文本打印到日志里，我读日志再还原成图片来检查界面。

### 6.3 这套测试实际抓到的问题

自动测试不是摆设。开发过程中它抓到了三个真实的 bug：

1. **点播放没声音**：界面为了反应快，先把状态设成「正在播放」，服务启动时看到这个状态，以为已经在放了，就跳过了启动音频。通知、倒计时都正常，唯独没有声音。测试检查媒体会话时发现 `active=false`，才暴露出来。
2. **换成 11025 Hz 音频后一播放就崩溃**：AudioTrack 的缓冲区大小必须是整数个采样帧（16 位单声道每帧 2 字节），11025 字节是奇数，于是报错。崩溃日志由测试脚本打印出来。修复后，启动失败也不会再让整个 App 崩溃。
3. **定时按钮文字被截断**（「定时关闭 · 10 小」）：文字变长后控件没有跟着变宽，从截图上看出来的。

### 6.4 你自己怎么在电脑上开发

不想依赖 CI 的话，可以本地开发：

1. 安装 [Android Studio](https://developer.android.com/studio)（自带 SDK 和模拟器）。
2. File → Open，选仓库里的 `android/` 文件夹，等它自动同步。
3. 顶部选一个模拟器或连接的手机（手机要开启「开发者选项 → USB 调试」），点绿色三角运行。
4. 命令行也可以：`cd android && ./gradlew assembleDebug`，产物在 `app/build/outputs/apk/debug/`。

## 7. 签名和发布

### 7.1 签名是什么

安卓要求每个安装包都用开发者的私钥签名，用来证明「这个更新和之前那个 App 出自同一个人」。签名不对，系统就拒绝覆盖安装。

上 Play 时有两把钥匙：

- **上传密钥（Upload key）**：你自己保管。用它签 AAB 后上传给 Play，Play 由此确认是你本人上传的。
- **应用签名密钥（App signing key）**：Google 托管（Play App Signing）。Play 收到 AAB 后，用这把钥匙重新签名，再分发给用户。

好处是：上传密钥丢了，可以在 Play Console 申请重置，App 不会作废。应用签名密钥由 Google 保管，不会丢。

### 7.2 本项目的签名流程

1. 你在自己电脑上用 `keytool` 生成 `upload.jks`（步骤见 PUBLISHING.md）。
2. 把它转成 base64，连同密码放进 GitHub 仓库的 Secrets。Secrets 是加密保存的，日志里不会显示。
3. CI 运行时把 Secret 还原成临时文件，Gradle 用它签名 release APK 和 AAB。
4. 没有配置 Secrets 时，CI 照样构建，只是 release 包没有签名，不能上传，会有一条警告。

### 7.3 版本号

- `versionCode`：整数，Play 要求每次上传都比上次大。CI 自动使用运行编号（第几次运行），自然递增。
- `versionName`：给人看的版本，形如 `1.0.37`。

### 7.4 发布

上传 AAB 到 Play Console，走内部测试（自用）或封闭测试再转正式版。具体步骤见 [PUBLISHING.md](PUBLISHING.md)。

## 8. 以后想改东西

| 想做的事 | 改哪里 |
|---|---|
| 换声音 | 替换 `res/raw/noise_brown.wav`（16 位单声道 WAV，任意采样率） |
| 改定时选项 | `MainActivity.kt` 里的 `presets`；默认值在 `Prefs.kt` |
| 改渐弱时长 | `Prefs.kt` 里的 `FADE_SECONDS` 和两份 `strings.xml` 里的提示文字 |
| 改文字或翻译 | `res/values/strings.xml`（英文）、`res/values-zh/strings.xml`（中文） |
| 加一种语言 | 新建 `res/values-ja/strings.xml` 这样的文件夹 |
| 改颜色和布局 | `MainActivity.kt` 的 `buildUi()` 和 `render()` |
| 发新版本 | 改完 push，CI 产出新的 AAB，上传到 Play |
