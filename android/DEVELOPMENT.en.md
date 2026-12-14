# Sleep Noise for Android: Development Guide

[中文](DEVELOPMENT.md) · **English**

This guide explains how the Android app was built, for readers who have never done Android development. It covers how the code is organized, what each part does, why building and emulator testing run on GitHub Actions, and how signing and releasing work. The step-by-step Play Store submission is in [PUBLISHING.md](PUBLISHING.md) (Chinese).

---

## 1. Summary

- **Language:** Kotlin, which Google recommends for Android. It compiles to the same bytecode as Java.
- **Size:** 4 Kotlin files, about 640 lines in total. There are no third-party libraries, only Android's built-in APIs.
- **What it does:** One screen with a play button and a timer button. Pressing play starts a background service that loops the bundled brown noise and keeps playing with the screen off. 40 seconds before the timer ends, the volume starts to fade, and playback stops on time.
- **Download size:** About 7 MB, almost all of it the 5-minute uncompressed audio clip (kept lossless so the loop stays seamless).

## 2. Why native instead of wrapping the web app

There is a ready-made way to turn a web app into an Android app: a TWA (Trusted Web Activity), generated with Bubblewrap or PWABuilder. It is essentially Chrome showing the web page without an address bar.

We didn't use it for one reason: **long background playback is unreliable.**

- In a web page, Chrome plays the sound. Once the screen is off, the system and Chrome's power-saving rules decide whether that page keeps running. The web version hit this during development: with Web Audio, playback stopped about 20 seconds after the screen locked.
- A sleep app's core requirement is exactly "keep playing for hours with the screen off."

A native app can use a **foreground service**. This is Android's official mechanism for music players, navigation and similar apps. The app shows a persistent notification telling the user "I'm working in the background," and in return the system won't kill it to save power. Other benefits:

- Fully offline, with no network permission.
- Proper playback controls on the lock screen and in the notification shade.
- Phone calls pause playback, which resumes after the call. Unplugging headphones stops playback.

The trade-off is that the code can't be shared with the web app, so the UI is rewritten the Android way. The UI is tiny, so that cost is small.

## 3. Directory layout

```
android/
├── settings.gradle.kts         # Gradle project: which modules exist, where dependencies come from
├── build.gradle.kts            # Root: versions of the Android Gradle Plugin and Kotlin
├── gradle.properties           # Build settings (memory, etc.)
├── gradlew, gradle/wrapper/    # Gradle Wrapper: downloads a pinned Gradle version so every build is the same
├── app/
│   ├── build.gradle.kts        # App module: package name, version, SDK levels, signing, shrinking
│   └── src/main/
│       ├── AndroidManifest.xml # The app's "ID card": permissions, entry screen, service declaration
│       ├── java/io/github/melonclaw/sleepnoise/
│       │   ├── MainActivity.kt # The screen
│       │   ├── NoiseService.kt # Background playback (foreground service + media session + notification)
│       │   ├── NoiseEngine.kt  # Audio engine: feeds PCM data to the sound system chunk by chunk
│       │   └── Prefs.kt        # Saved settings + playback state
│       └── res/                # Resources: text, icons, images, audio
│           ├── values/strings.xml      # English text (default)
│           ├── values-zh/strings.xml   # Chinese text
│           ├── raw/noise_brown.wav     # Brown noise audio (same file as the web app)
│           ├── drawable*/              # Icons, background images
│           └── mipmap*/                # Launcher icons
├── ci/smoke.sh                 # Automated emulator test script
├── store/                      # Play Store icon and feature graphics
├── PUBLISHING.md               # Store submission steps
└── DEVELOPMENT.md / .en.md     # This guide
.github/workflows/android.yml   # GitHub Actions: automatic build + emulator test
```

## 4. Basic Android concepts

If you know web development, here is a rough mapping:

| Android concept | Roughly like, on the web | In this project |
|---|---|---|
| **Activity** | A page | `MainActivity`, the only screen |
| **Service** | A background process (like a Service Worker, but able to run continuously) | `NoiseService`, does the playback |
| **Foreground service** | No equivalent. A Service that shows a notification to tell the system "I'm working for the user, don't kill me" | `NoiseService` while playing |
| **Manifest** | `manifest.webmanifest` plus permissions | `AndroidManifest.xml` |
| **Resources (res/)** | Static files | Text, images, audio |
| **Gradle** | npm + webpack | Fetches dependencies, compiles, packages |
| **APK / AAB** | A bundled website | Install packages. An APK installs directly on a phone. An AAB is the format you upload to Play, which then generates APKs for each device |
| **minSdk / targetSdk** | Supported browsers | minSdk 26 means Android 8.0 and up. targetSdk 36 means the app follows Android 16's rules, which Play currently requires |

## 5. The code, file by file

### 5.1 `AndroidManifest.xml`: declaring capabilities

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />
...
<service android:name=".NoiseService" android:foregroundServiceType="mediaPlayback" />
```

- Since Android 14, a foreground service must declare its **type**. Here it is `mediaPlayback`, and the Play Console asks you to fill in a declaration for it.
- **No notification permission prompt**: since Android 13 ordinary notifications need the user's permission, but playback notifications tied to a MediaSession are exempt, so the lock-screen and shade controls work without it.
- Language: the 中文 / EN button at the top right. On Android 13+ it sets the system per-app language (`LocaleManager`), which also shows in system Settings; older versions store it in SharedPreferences and apply it in `attachBaseContext`.
- There is **no** `INTERNET` permission, so the app physically can't go online. That makes the privacy policy's "we collect no data" directly verifiable.

### 5.2 `MainActivity.kt`: the screen

The layout is built in code (`buildUi()`) rather than in an XML layout file:

```
FrameLayout (full screen)
├── ImageView        Moonlit waterfall background (separate portrait and landscape images; the system picks one)
├── View             Top/bottom darkening gradient so text stays readable (same gradient as the web app)
└── ScrollView       Lets the content scroll in landscape if it doesn't fit
    └── LinearLayout (vertical, centered, 300dp wide)
        ├── Title "Sleep Noise"
        ├── Round play button
        ├── Status text "Brown noise · stops in 9:59:54"
        ├── Timer button "Sleep timer · 10 h"
        └── Small print "Fades out over the last 40 s"
```

Some details:

- **dp units:** Android uses density-independent pixels. `dp(160)` looks the same physical size on screens of any sharpness.
- **Edge-to-edge:** Since Android 15, apps draw underneath the status bar and navigation bar by default. `setOnApplyWindowInsetsListener` reads the system bar sizes and pads the content accordingly, while the background image still fills the whole screen.
- **Refreshing:** Twice a second the screen reads the playback state (`PlayerState`) and updates only the text that actually changed (`setIfChanged`). That saves power and also makes automated testing easier.
- **Timer picker:** Tapping the timer opens a system dialog with "Off / 30 min / 10 h / Custom…". Custom opens a second dialog with hour and minute wheels (`NumberPicker`).
- **Volume:** There is no volume slider. `volumeControlStream = STREAM_MUSIC` makes the hardware volume keys control media volume while the app is open.

### 5.3 `NoiseService.kt`: the background playback service

This is the most important part of the app. When you press play, the Activity calls `startForegroundService(...)`, and the service then:

1. **Calls `startForeground()` within 5 seconds** to show its notification. The system requires this; if it's late, the app is force-closed.
2. **Requests audio focus.** On Android, only one app should play at a time, and audio focus is how apps take turns. Other apps notify us when they need to play:
   - Permanent loss (for example, you open a music app): stop.
   - Temporary loss (for example, an incoming call): pause, then resume when focus returns.
3. **Listens for the "headphones unplugged" broadcast** (`ACTION_AUDIO_BECOMING_NOISY`) and stops, so sound doesn't suddenly come out of the speaker.
4. **Creates a MediaSession.** This tells the system "this app is playing something," so the lock screen, the notification shade and Bluetooth headset buttons show or respond to playback controls. The notification uses `MediaStyle`, the music-player style with buttons.
5. **Starts the audio engine** (`NoiseEngine`).

**The timer and fade** live in `currentGain()`. Each time the audio thread sends out a small chunk of sound (about 0.2 seconds), it calls this function to ask "how loud should I be right now?":

```kotlin
val left = seconds remaining
if (left <= 0)  → stop playback
if (left <= 40) → volume = (left / 40)²   // a squared curve sounds like a more even fade
otherwise       → volume = 1
```

Why let the audio thread do this instead of a timer? With the screen off, the phone goes into power-saving mode and ordinary timers can be delayed. But as long as sound is coming out, the audio thread is definitely running, so it is the most reliable place to check the time.

**The countdown in the notification** uses the system's built-in countdown display (`setChronometerCountDown`). The system ticks it, so the app doesn't have to update the notification every second.

**Languages:** Notification text goes through `str()`. If the user picked a language for this app in system settings (Android 13+), that language is used.

### 5.4 `NoiseEngine.kt`: the audio engine

Android has several layers of audio APIs. This app uses the lowest one, **AudioTrack**: the app writes raw samples (16-bit integers) straight to the system mixer.

How it works:

1. **Load the audio:** Read all of `res/raw/noise_brown.wav`, skip the WAV header, and convert the data into a `ShortArray`, one element per sample. The sample rate comes from the header. It is currently 11,025 Hz, so 5 minutes is about 3.3 million samples.
2. **Create the AudioTrack:** mono, 16-bit, streaming mode, with a 1-second buffer.
3. **The playback thread loops:**
   - Take 2,048 samples from the array. At the end of the array, wrap around to the start, so **the loop point has no gap at all.** This was a pain point on the web: the browser's `<audio loop>` leaves a tiny silence at the loop point, whereas here the samples join seamlessly.
   - Multiply by the volume from `currentGain()`. Within each chunk the volume ramps linearly from the previous value to the new one, so sudden changes don't cause clicks. On start, the volume rises gradually from zero instead of startling you.
   - Write the chunk with `track.write(...)`. When the buffer is full, this call waits, so the loop never spins and wastes power.

Why not a higher-level player such as MediaPlayer or ExoPlayer? Their looping can leave a small gap at the loop point, and the fade would need extra code anyway. At the AudioTrack level the whole engine is under 120 lines and fully under our control.

### 5.5 `Prefs.kt`: settings and state

- `Prefs` stores the timer length with Android's `SharedPreferences` (similar to the web's `localStorage`). The default is 600 minutes (10 hours).
- `PlayerState` is shared in-memory state: whether it's playing, when it ends, and whether it's fading. The service writes it and the screen reads it.

### 5.6 Resources and localization

Android picks resources automatically by folder name:

- `values/strings.xml`: English, the **default**.
- `values-zh/strings.xml`: Chinese, used automatically when the phone's language is Chinese (Simplified or Traditional).
- `drawable-nodpi/bg_brown.webp` (portrait) and `drawable-land-nodpi/bg_brown.webp` (landscape): the system picks one based on screen orientation.
- `mipmap-*/`: launcher icons. `mipmap-anydpi-v26/ic_launcher.xml` is an **adaptive icon** with a moon in front of a dark background. The system can crop it into a circle, a square or a squircle, and on Android 13 it can also be shown as a single-color themed icon.

`generateLocaleConfig = true` in `build.gradle.kts` generates the list of languages, so on Android 13+ users can pick Chinese or English for this app alone under Settings → Apps → Language.

### 5.7 `app/build.gradle.kts`: build configuration

```kotlin
applicationId = "io.github.melonclaw.sleepnoise"  // package name; can never change after upload
minSdk = 26        // Android 8.0+
targetSdk = 36     // Android 16, required by Play
versionCode = ...  // must increase with every upload; CI uses the run number
isMinifyEnabled = true; isShrinkResources = true  // release builds drop unused code and resources
```

Signing settings are read from environment variables. See section 7.

## 6. Why building and emulator tests run on GitHub Actions

### 6.1 Why

I (Claude) run in a cloud container whose network uses an allowlist. **Google's Android SDK download site (dl.google.com) and Google's Maven repository are blocked**, so I can't install the Android SDK there. That means I can't compile an Android app in the container, let alone run an emulator.

GitHub Actions' Ubuntu machines come with the Android SDK preinstalled, have open internet access, and support hardware virtualization (KVM), which the Android emulator needs. The repository is public, so Actions is free. The development loop therefore became:

```
write code in the container → git push → GitHub Actions builds and tests → read logs and screenshots through the API → fix what's wrong and push again
```

There's a bonus: **every future change gets built and tested automatically**, without depending on any one computer's setup.

### 6.2 What the workflow does (`.github/workflows/android.yml`)

It runs whenever a push changes the `android/` folder, or when you click Run on the Actions page. It has two jobs.

**Job 1: build (about 3 minutes)**

1. Check out the code, install Java 17, and make sure Android SDK 36 and the build tools are present.
2. If the repository's Secrets hold an upload key, decode it into a file for signing.
3. Run Gradle:
   - `assembleDebug`: debug APK, used by the emulator test
   - `assembleRelease`: release APK, installable directly on a phone
   - `bundleRelease`: release AAB, uploaded to Play
   - `lintRelease`: Google's static checks for common mistakes
4. Package these files as an artifact, downloadable at the bottom of the run's page on GitHub.

**Job 2: emulator-test (two emulators in parallel, about 5 minutes each)**

It runs `android/ci/smoke.sh` on **Android 8.0 (API 26, the oldest supported version)** and **Android 15 (API 35)**:

| Step | What it checks |
|---|---|
| Install the debug APK and open it | Starts without crashing; screenshot `01-idle` |
| Tap play | Screenshot `02-playing` |
| `dumpsys activity services` | The service really is a **foreground service** (`isForeground=true`) |
| `dumpsys media_session` | The media session is **active=true** and in state **PLAYING** |
| `dumpsys audio` | The system audio layer reports this app's player as **started**, meaning sound is really playing |
| Screen off for 20 seconds, then on | The service is still in the foreground and still playing |
| Open the timer, pick Custom, tap OK | Dialogs work; screenshots `03`, `04`, `05` |
| Pull down the notification shade | The media notification looks right; screenshot `06` |
| Tap pause | The service leaves the foreground |
| (Android 13+) Switch to the other language and repeat | Screenshots `07`, `08` |

How does a script "tap a button"? `uiautomator dump` exports every on-screen view with its position and text. The script finds the view whose text or accessibility label is "播放" or "Play", computes its center, and taps it with `adb shell input tap x y`.

If any step fails, the script prints the app's system log (logcat), which makes crashes easy to find.

**How did I see the screenshots?** They're saved as an artifact you can download on the web. My container can't reach the artifact storage server, so the script also prints each screenshot into the log as base64 text. I read the log and decode the images to check the UI.

### 6.3 Bugs this test actually caught

The automated test isn't decoration. During development it caught three real bugs:

1. **Pressing play gave no sound.** To feel responsive, the screen set the state to "playing" immediately. When the service started, it saw that state, assumed playback was already running, and skipped starting the audio. The notification and countdown worked, but there was no sound. The test exposed it when the media session check found `active=false`.
2. **The app crashed on play after switching to 11,025 Hz audio.** An AudioTrack buffer must hold a whole number of frames (2 bytes per frame for 16-bit mono), and 11,025 bytes is odd, so creating the track failed. The test script printed the crash log. After the fix, a failure to start audio no longer crashes the whole app.
3. **Truncated timer text** ("定时关闭 · 10 小" instead of "10 小时"). When the text got longer, the view didn't grow with it. This was visible in the screenshots.

### 6.4 Developing on your own computer

If you'd rather not depend on CI, you can develop locally:

1. Install [Android Studio](https://developer.android.com/studio), which includes the SDK and the emulator.
2. File → Open, select the repository's `android/` folder, and wait for it to sync.
3. Pick an emulator or a connected phone at the top (on the phone, enable Developer options → USB debugging), then click the green Run triangle.
4. From the command line: `cd android && ./gradlew assembleDebug`. The output goes to `app/build/outputs/apk/debug/`.

## 7. Signing and release

### 7.1 What signing is

Android requires every install package to be signed with the developer's private key. The signature proves "this update comes from the same developer as the app already installed." If the signature doesn't match, the system refuses to install over the existing app.

Play involves two keys:

- **Upload key:** kept by you. You sign the AAB with it before uploading, and Play uses it to confirm the upload came from you.
- **App signing key:** kept by Google (Play App Signing). After receiving your AAB, Play re-signs it with this key and delivers it to users.

The benefit: if you lose your upload key, you can ask Play Console to reset it and the app keeps working. The app signing key stays with Google and can't be lost.

### 7.2 Signing in this project

1. Generate `upload.jks` on your own computer with `keytool` (steps in PUBLISHING.md).
2. Convert it to base64 and store it, along with the password, in the GitHub repository's Secrets. Secrets are stored encrypted and never shown in logs.
3. During a CI run, the Secret is restored to a temporary file and Gradle uses it to sign the release APK and AAB.
4. Without the Secrets, CI still builds, but the release packages are unsigned and can't be uploaded. The run shows a warning.

### 7.3 Version numbers

- `versionCode`: an integer that must increase with every Play upload. CI uses the run number, which increases on its own.
- `versionName`: the human-readable version, such as `1.0.37`.

### 7.4 Releasing

Upload the AAB to Play Console, then use internal testing (for your own use), or closed testing followed by production. See [PUBLISHING.md](PUBLISHING.md) for the steps.

## 8. Making changes later

| What you want | Where to change it |
|---|---|
| A different sound | Replace `res/raw/noise_brown.wav` (16-bit mono WAV, any sample rate) |
| Different timer options | `presets` in `MainActivity.kt`; the default is in `Prefs.kt` |
| A different fade length | `FADE_SECONDS` in `Prefs.kt`, plus the hint text in both `strings.xml` files |
| Different text or translations | `res/values/strings.xml` (English), `res/values-zh/strings.xml` (Chinese) |
| Another language | Add a folder such as `res/values-ja/strings.xml` |
| Colors and layout | `buildUi()` and `render()` in `MainActivity.kt` |
| A new release | Push your changes; CI produces a new AAB to upload to Play |
