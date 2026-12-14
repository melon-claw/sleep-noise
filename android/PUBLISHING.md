# 助眠噪音 Android · 发布到 Google Play

## 技术路线（为什么是原生，不是把网页包一层）

原生 Kotlin 小应用（无第三方依赖，安装包约 7 MB）：

- **后台长时间播放可靠**：用前台媒体服务（`foregroundServiceType="mediaPlayback"`）+ 通知栏/锁屏控制，熄屏放 8 小时也不会被系统杀掉。网页包壳（TWA）依赖 Chrome 的后台策略，夜里被省电机制掐掉的风险更大。
- **完全离线**：棕噪音循环音频（5 分钟无缝循环）内置在 App 里，与网页版同一份（`scripts/gen.py` 生成，无缝循环）。不申请网络权限。
- **定时淡出由音频线程驱动**：最后 40 秒平方曲线渐弱，到点自动停止并移除通知。
- 处理了来电/其他 App 抢音频焦点（暂停后恢复）、拔耳机（停止）。
- 语言：**默认英文**（面向 Google Play 全球用户），手机系统语言是中文时显示中文；Android 13+ 可在系统「应用语言」里单独切换。
- 音量用系统媒体音量（音量键直接调）。

包名 `io.github.melonclaw.sleepnoise`（上架后**永远不能改**，想换请在第一次上传前说）。

## 构建

推到仓库后 GitHub Actions（`.github/workflows/android.yml`）自动：

1. 构建 debug APK、release APK、**release AAB**（上传 Play 用的就是 `.aab`）
2. 在 Android 8.0 和 Android 15 模拟器上自动测试：点播放、确认前台服务和锁屏媒体会话、熄屏 20 秒仍在播放、自定义定时、通知栏、停止、中英文截图

产物在 Actions 页面对应运行的 **Artifacts** 里下载（`sleep-noise-<编号>.zip`），截图在 `screenshots-api35`。
versionCode 自动用运行编号，每次构建都递增，Play 要求每次上传的 versionCode 更大。

## 只想自己用？不必走 12 人 × 14 天

Google Play 没有「自用 App 免封闭测试」的政策：新个人账号想进**正式版（Production）**，一律要先 12 人连续 14 天封闭测试（[Play 帮助：新个人账号的测试要求](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en)）。但同一页写明 **内部测试（Internal testing）没有任何要求**，所以自用有两条更省事的路：

1. **Play 内部测试（推荐）**：完成下面第 2–4 步（签名、建应用、应用内容）后，在「测试 → 内部测试」上传 AAB，测试者里填你自己的 Gmail（最多 100 人，家人也能加），打开加入链接后就能从 Play 商店安装，以后更新也走 Play 自动推送。不需要 12 人、不需要 14 天，也不用做商店截图那一套正式审核。
2. **直接装 APK（最快，不碰 Play）**：从 Actions 下载签名过的 `app-release.apk`，传到手机上点开安装（需允许「安装未知应用」），或用 `adb install app-release.apk`。
   - 注意 Google 的「开发者验证」新规：2026-09-30 起在印尼、新加坡、泰国生效，**2027 年扩展到全球**，届时未登记开发者的 APK 在认证安卓手机上将无法直接安装（[Android 开发者验证说明](https://support.google.com/android-developer-console/answer/16561738?hl=en)）。你已有 Play 开发者账号（已验证身份），把包名和签名密钥在 Play Console 里登记即可；用 **ADB 装到自己手机始终不受限制**。Google 也提供免费的「有限分发账号」（不用身份证件，最多 50 台设备），以及给高级用户的「高级安装流程」（[Android Developers Blog](https://android-developers.googleblog.com/2026/03/android-developer-verification.html)）。

想公开上架给所有人用，才需要走下面完整流程，包括 12 人 × 14 天。

## 需要你亲手做的步骤

### 1. 确认开发者账号
- Google Play 开发者注册费是**一次性 25 美元**，不是年费。每年扣二十几美元的大概率是别的服务（比如 Google One / Workspace / Apple 开发者是 99 美元/年），可以对一下账单。
- 打开 <https://play.google.com/console>，能进去并且身份验证已完成就可以用。
- 如果是 **2023 年 11 月 13 日之后注册的个人账号**：正式上架前必须先做**封闭测试：至少 12 位测试者连续 14 天保持加入**，然后才能申请正式版（Production）。组织（公司）账号没有这个要求。

### 2. 生成上传密钥（Upload key）并放进 GitHub Secrets（一次性，约 5 分钟）
在你自己电脑上（装了 Java 就有 keytool）：

```bash
keytool -genkeypair -v -keystore upload.jks -storetype PKCS12 -alias upload \
  -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Sleep Noise Upload"
# 按提示设置一个密码；然后：
base64 -i upload.jks | tr -d '\n' > upload.jks.b64     # macOS
# Linux: base64 -w0 upload.jks > upload.jks.b64
```

到 GitHub 仓库 → Settings → Secrets and variables → Actions → New repository secret，添加 4 个：

| 名字 | 值 |
|---|---|
| `UPLOAD_KEYSTORE_BASE64` | `upload.jks.b64` 文件内容 |
| `UPLOAD_STORE_PASSWORD` | 你设的密码 |
| `UPLOAD_KEY_PASSWORD` | 同一个密码 |
| `UPLOAD_KEY_ALIAS` | `upload` |

然后在 Actions 页面手动 Run workflow 一次，得到已签名的 AAB。**把 `upload.jks` 和密码备份好**（密码管理器）。
Play 会用 **Play App Signing**（Google 托管的应用签名密钥）重新签名分发；上传密钥丢了可以在 Console 申请重置，不会导致应用作废。

### 3. 在 Play Console 创建应用
「创建应用」：应用名称 `Sleep Noise`，默认语言 **English (United States) en-US**，类型「应用」，「免费」，勾选声明。之后在「商店详情 → 管理翻译」里加 **中文（简体）zh-CN**，名称 `助眠噪音`。

### 4. 应用内容（App content，左侧「政策和计划 → 应用内容」）
| 项目 | 填什么 |
|---|---|
| 隐私政策 | `https://melon-claw.github.io/sleep-noise/privacy.html`（合并 PR 后生效） |
| 应用访问权限 | 所有功能无需特殊访问权限 |
| 广告 | 不含广告 |
| 内容分级 | 填问卷，类别选「实用工具/效率…」类，所有暴力/色情/赌博等问题都选「否」→ 一般会得到「3+ / 所有人」 |
| 目标受众 | 建议选 **18 岁以上**（选儿童会进入「家庭」政策，审核更严） |
| 数据安全 | 「不收集也不分享任何用户数据」；数据加密/删除请求选「不适用」 |
| 前台服务权限 | 选 **媒体播放（Media playback）**，说明：「用户点击播放后持续播放白噪音助眠，熄屏时通过前台服务保持播放，并在通知栏/锁屏显示控制」。需要一个演示视频链接：手机录屏 20 秒（点播放 → 锁屏 → 通知栏控制），传 YouTube 设为「不公开」即可 |
| 健康应用 | 本应用不追踪睡眠、不读取健康数据，可选「无健康功能」；如果你想放在「健康与健身」类别也可以如实勾选「睡眠管理」 |
| 政府/金融/新闻等 | 都选否 |

### 5. 商店页面（主要商店详情）
素材都在 `android/store/`：

- 应用图标 512×512：`icon-512.png`
- 置顶大图 1024×500：英文 `feature-graphic-1024x500-en.png`（默认），中文 `feature-graphic-1024x500.png`
- 手机截图（至少 2 张）：CI 产物 `screenshots-api35` 里的 `01-idle-zh.png`、`02-playing-zh.png`、`03-timer-menu-zh.png`；英文 `07-idle-en.png`、`08-playing-en.png`
- 类别：**健康与健身**（或「生活时尚」）

文案（中文 zh-CN，作为翻译添加）：
- 简短说明（≤80 字）：`棕噪音助眠：一键播放，定时自动渐弱关闭，熄屏可用，完全离线、无广告。`
- 完整说明：
  ```
  助眠噪音是一个极简的睡眠白噪音应用，只做一件事：用柔和的棕噪音帮你入睡。

  · 一键播放，无缝循环，没有任何杂音和接缝
  · 定时关闭：不定时 / 30 分钟 / 10 小时，或自定义任意时长；最后 40 秒慢慢减弱，不会突然停止吵醒你
  · 熄屏、锁屏照常播放，通知栏和锁屏可直接停止
  · 来电时自动暂停，拔掉耳机自动停止
  · 完全离线，不联网、无广告、不收集任何数据
  · 音量用手机自带的音量键调节
  ```

英文（en-US，默认语言）：
- Short: `Brown noise for sleep. One tap to play, sleep timer with gentle fade. Offline, no ads.`
- Full:
  ```
  Sleep Noise is a minimal sleep app that does one thing: plays soft brown noise to help you fall asleep.

  · One tap to play, seamless loop
  · Sleep timer: off / 30 min / 10 h or any custom length, with a gentle 40-second fade-out
  · Keeps playing with the screen off; stop from the notification or lock screen
  · Pauses for calls, stops when headphones are unplugged
  · Fully offline. No internet, no ads, no data collected
  · Use your phone's volume buttons to adjust volume
  ```

### 6. 封闭测试（新个人账号必做）
1. 「测试 → 封闭测试」→ 创建轨道 → 测试者：建一个 Google Group 或直接填 ≥12 个 Gmail 地址（家人朋友都行，用 Android 手机）。
2. 「创建版本」→ 上传 CI 产出的 `app-release.aab` → 版本说明写「首个测试版」→ 发送审核（首次审核一般几小时到几天）。
3. 审核通过后把「加入测试」链接发给测试者，他们需要点链接接受，然后从 Play 安装，**保持加入至少 14 天**（不用天天打开，但别退出测试）。
4. 14 天后在「信息中心」点「申请正式版访问权限」，回答问卷（测试者怎么找来的、收到什么反馈、改了什么）。通过后即可发布正式版。

### 7. 正式发布
「正式版 → 创建版本」→ 选择已上传的 AAB（或新的）→ 国家/地区选全部或部分 → 发送审核。
注意：中国大陆没有 Google Play，国内用户需要其他应用商店（华为/小米等需要国内主体资质，另说）。

## 以后更新
改代码 → push → Actions 产出新 AAB（versionCode 自动递增）→ Play Console 新建版本上传。

### 自动上传到内部测试（可选，一次性设置约 10 分钟）
Google Play 发布 API（Publishing API）可以让 CI 自动上传 AAB。限制：**第一个 AAB 必须在 Play Console 网页里手动上传**，API 不能做第一次。之后 `.github/workflows/android.yml` 里的 `play-internal` 任务会在 main 上构建并通过模拟器测试后，自动把 AAB 传到内部测试轨道。

CI 用 Workload Identity Federation 免密钥登录 Google：GitHub Actions 每次运行时换取临时凭证，**没有服务账号 JSON 密钥，也不需要对应的 Secret**。Google Cloud 这边已经配置好：

- 项目 `sleep-noise-publish`，已启用 Google Play Android Developer API
- 服务账号 `play-uploader@sleep-noise-publish.iam.gserviceaccount.com`，没有任何项目角色
- 身份提供方 `github/sleep-noise`，只接受本仓库 `main` 分支的运行

还需要你亲手做：
1. 在 Play Console 手动上传第一个 AAB（见上面的限制）。
2. Play Console →「用户和权限」→ 邀请新用户 → 填上面的服务账号邮箱 →「应用权限」里加 Sleep Noise，勾选「发布到测试轨道」「管理测试轨道和修改测试人员列表」→ 邀请。
3. GitHub 仓库 → Settings → Secrets and variables → Actions → **Variables** → 新建 `PLAY_UPLOAD_ENABLED` = `true`。没有这个变量时，`play-internal` 任务会跳过。

发布状态：应用第一次推出之前，API 只能建「草稿」版本，所以默认 `draft`，CI 上传后你在 Play Console 点一下「发布」。第一次内部测试发布后，在 Settings → Secrets and variables → Actions → **Variables** 里加 `PLAY_RELEASE_STATUS` = `completed`，以后 push 到 main 就会自动推送给测试者，不用再点。

商店图片也可以用 API 上传，但只需要传一次，手动拖更简单。
