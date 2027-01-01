# YutaDL

**English** · [Português](README.pt-BR.md)

Android app to download videos, audio and photos from **Instagram, TikTok, YouTube, Facebook** and many other sites. No login, no sign-up, free.

<p align="center">
  <img src="docs/screenshots/home.png" width="240" alt="Home">
  <img src="docs/screenshots/download.png" width="240" alt="Finished download">
  <img src="docs/screenshots/format.png" width="240" alt="Format selection">
  <br>
  <img src="docs/screenshots/history.png" width="240" alt="History">
  <img src="docs/screenshots/menu.png" width="240" alt="History item actions">
  <img src="docs/screenshots/settings.png" width="240" alt="Settings">
</p>

<sub>Screenshots show the English and Portuguese interfaces. The app also comes in Spanish and follows your phone language.</sub>

> **Notice:** YutaDL is meant for downloading content you have the right to download. Use is the sole responsibility of the user. Respect copyright and each platform's terms of service.

## Install (no building needed)

1. Open the [**Releases**](../../releases/latest) page and download the latest `YutaDL-vX.Y.apk` (works on any supported phone). Smaller builds are also there: `_arm64` for 64-bit phones and `_armv7` for 32-bit ones.
2. Open the file on your phone. If Android asks, allow installing apps from your browser or file manager.
3. Done. Android 10 or newer is required. From then on, new versions can be installed from inside the app.

## How to use

1. Copy the link and open YutaDL: Instagram, TikTok, YouTube and Facebook links fill in by themselves. You can also tap **Share** in the other app, or paste any other link by hand.
2. The video preview appears by itself.
3. Tap **Download** (**Baixar** in Portuguese).

Files are saved to your phone's **Download** folder.

## Features

- Download by sharing a link or pasting it, with automatic paste for Instagram, TikTok, YouTube and Facebook
- Progress and time left, also in a notification with a **Cancel** button
- Format for a single video, or saved as the default
- History with search, size, date and duration, and actions to share, open the folder, download again or delete
- Videos and audio open in the phone's player
- Material You dynamic color on Android 12+, with a soft blue fallback on older versions
- Formats: **MP4 (best quality)**, **MP4 up to 720p** (smaller file) and **audio only (MP3)**
- Download history with multi-select and delete, in a glass-style interface
- **In-app updates:** the app checks GitHub Releases and updates itself (**Settings > Check for app update**)
- The download engine (yt-dlp) updates itself every 24 hours. If a site stops working, you can update it by hand in **Settings**
- Quick tutorial on first launch
- Glass-style interface; English, Portuguese and Spanish

## Requirements

- Android 10 or newer (minSdk 29)
- Architectures: arm64-v8a and armeabi-v7a

## Built with

- Kotlin and Android Views
- [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) (yt-dlp + FFmpeg)
- [tikwm](https://www.tikwm.com) for TikTok links

## Build from source

Android Studio (JDK 17), or from a terminal:

```bash
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`. Every push also builds a debug APK on GitHub Actions (**Actions > Artifacts**).

### Signed release build

1. Copy `keystore.properties.example` to `keystore.properties` and fill in your key details.
2. Run `./gradlew assembleRelease`.

Without `keystore.properties` the project still builds; the release APK is just unsigned. Maintainers: see [docs/RELEASING.md](docs/RELEASING.md) (in Portuguese) for how releases are published.

## License

[GNU General Public License v3.0](LICENSE). You are free to use, study, modify and share this app, as long as derivative works are distributed under the same license.

## Contact

- Telegram: [@RX580xsk](https://t.me/RX580xsk)
- GitHub: [RX580xsk](https://github.com/RX580xsk)
