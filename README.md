# Sleep Noise

**English** · [中文](README.zh-CN.md)

A minimal brown-noise app for falling asleep. Press play, and a soft, seamless brown-noise loop plays until the sleep timer fades it out.

- **Web app (PWA):** https://melon-claw.github.io/sleep-noise/ (add it to your home screen; works offline)
- **Android app:** native Kotlin app in [`android/`](android/), prepared for Google Play

## Features

- Brown noise only, in a seamless 5-minute loop
- Sleep timer: off / 30 min / 10 h / custom, with a gentle fade over the last 40 seconds
- Uses the system volume; no in-app volume slider
- English and Chinese
- Works offline; no account, no ads, no tracking ([privacy policy](https://melon-claw.github.io/sleep-noise/privacy.html))

## Repository layout

| Path | What it is |
|---|---|
| `index.html`, `app.js`, `sw.js`, `manifest.webmanifest` | The web app (static, served by GitHub Pages from `main`) |
| `audio/` | The brown-noise loop and its pre-faded tail (used on iOS, where page scripts can't change volume) |
| `scripts/gen.py` | Generates the audio procedurally (FFT spectral shaping), so the loop is seamless and there are no copyright issues |
| `img/` | Moonlit waterfall background |
| `privacy.html` | Privacy policy (English + Chinese), also used for the Play listing |
| `android/` | Native Android app. See the [development guide](android/DEVELOPMENT.en.md) ([中文](android/DEVELOPMENT.md)) and the [Play publishing steps](android/PUBLISHING.md) (Chinese) |
| `.github/workflows/android.yml` | Builds the Android APK/AAB and runs emulator smoke tests on Android 8 and 15 |

## Development

- **Web:** any static file server, e.g. `python3 -m http.server`, then open http://localhost:8000. When you change an asset, bump `CACHE` in `sw.js` and `VERSION` in `app.js`.
- **Android:** open `android/` in Android Studio, or push and let GitHub Actions build and test it. Details are in [android/DEVELOPMENT.en.md](android/DEVELOPMENT.en.md).

## License

[MIT](LICENSE) © 2026 Melon Lab
