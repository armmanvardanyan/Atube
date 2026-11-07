<div align="center">

<img src="docs/icon.svg" width="112" alt="Atube icon">

# Atube

**An ad-free YouTube client for Android, Android TV and your car, built with Kotlin and Jetpack Compose.**

No ads · No tracking · No Google Play services · No account needed

[![Version](https://img.shields.io/badge/version-0.28.0-2F6BFF)](https://github.com/armmanvardanyan/Atube/releases/latest)
![Android 10+](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white)
![Android TV](https://img.shields.io/badge/Android%20TV-supported-3DDC84?logo=androidstudio&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue)](LICENSE)

[**Download**](https://github.com/armmanvardanyan/Atube/releases/latest) ·
[User guide](docs/USER_GUIDE.md) ·
[Privacy](docs/PRIVACY.md) ·
[Architecture](docs/ARCHITECTURE.md) ·
[Development](docs/DEVELOPMENT.md) ·
[Release notes](docs/RELEASE_NOTES.md)

</div>

---

## Screenshots

<p align="center">
  <img src="docs/screenshots/home.jpg" width="24%" alt="Home: For you, made on the phone">
  <img src="docs/screenshots/player.jpg" width="24%" alt="The watch page">
  <img src="docs/screenshots/shorts.jpg" width="24%" alt="Shorts, full screen">
  <img src="docs/screenshots/search.jpg" width="24%" alt="Search: what's on the phone first">
</p>
<p align="center">
  <img src="docs/screenshots/player-settings.jpg" width="24%" alt="Player settings">
  <img src="docs/screenshots/library.jpg" width="24%" alt="Library">
  <img src="docs/screenshots/downloads.jpg" width="24%" alt="Downloads">
  <img src="docs/screenshots/home-black.jpg" width="24%" alt="Pure black theme">
</p>
<p align="center">
  <img src="docs/screenshots/tv.jpg" width="98%" alt="Atube on Android TV">
</p>

## Why Atube

|  | YouTube app | Atube |
|---|:---:|:---:|
| Video ads, banner ads, promoted results | Yes | **None** |
| Background play and picture-in-picture | Premium | **Free** |
| Downloads you keep as real files | Premium, in-app only | **MP4, M4A, MP3 in your storage** |
| Cut a part of a video before downloading | No | **Yes** |
| Subscriptions and a personal Home without an account | No | **Yes**, made on your phone |
| Sponsor segments skipped | No | **Yes** ([SponsorBlock](https://sponsor.ajay.app)) |
| Google Play services required | Yes | **No** |
| Analytics and tracking | Yes | **None** |
| Phone, TV and monitor sync without a cloud | No | **Yes**, directly over your own network |

YouTube's player never runs. [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) finds a video's streams and [Media3](https://developer.android.com/media/media3) plays them directly, so ads are never requested.

## Features

- **Ad-free, with SponsorBlock:** Skip, Mute, Show or Off per category, plus clearer titles from [DeArrow](https://dearrow.ajay.app).
- **A familiar player:** YouTube's layout, plus a queue that survives restarts, transcripts, live chat, synced lyrics, A-B loop, sleep timer and sound tools.
- **Shorts, full screen:** swipe for the next one; Back keeps it playing in the mini player.
- **For you without an account:** Home is built on your phone from what you watch.
- **Search everything:** what's already on your phone comes before YouTube's results.
- **Downloads that work offline:** video or audio, whole playlists, auto-downloads, a nightly offline mix, pause and resume.
- **Cut before downloading:** the real video plays in a small window while you set the start and end.
- **Android TV, car monitors and sync:** pair devices with no account or server. Your phone becomes the TV's remote, keyboard and installer.
- **Android Auto and Automotive:** sound while driving, video **only while parked**.
- **Optional AI:** Gemini Nano on the phone, or your own free Gemini key for translations and **Ask Gemini**, a chat that finds videos, with your choice of model.
- **Optional Google sign-in:** on Google's own page, for your lists, likes and comments.
- **Yours to shape:** a theme builder, app icon colors, gesture and button choices, feed rules, English, Russian and Armenian.
- **Accessible:** TalkBack labels, Remove animations respected, adjustable text and display size.

Every feature is explained in the [user guide](docs/USER_GUIDE.md).

## Install

Atube isn't on Google Play, because third-party YouTube clients aren't allowed there. Download the APK for your device from the [latest release](https://github.com/armmanvardanyan/Atube/releases/latest):

| File | For |
|---|---|
| `Atube-0.28.0-arm64.apk` | Almost every phone made in recent years (64-bit ARM) |
| `Atube-0.28.0-armeabi-v7a.apk` | Older 32-bit phones, TV boxes and car monitors |
| `Atube-0.28.0-x86_64.apk` | Emulators and Chromebooks |

Open it and allow installs from your browser or file manager. Atube needs **Android 10 or newer**.

> [!NOTE]
> The app starts in Russian. To change it, open **Settings › Appearance › Language**.

> [!TIP]
> **Android TV:** install once with a USB stick or `adb install`. After pairing with your phone, updates go over from the phone in one tap.
>
> **Android Auto:** turn on **Unknown sources** first. In Android Auto's settings, tap **Version** ten times, then ⋮ › **Developer settings**.

## Privacy

No analytics, no crash reporting and no server of its own. Your history, subscriptions and playlists stay on your devices, videos play anonymously even when you're signed in, and you sign in on Google's own page. Optional services are used only when you use them.

[See exactly what leaves your phone](docs/PRIVACY.md).

## Build from source

You need **JDK 17** and the **Android SDK** (platform and build-tools 37).

```bash
git clone https://github.com/armmanvardanyan/Atube.git
cd Atube
./gradlew :app:assembleDebug        # APKs in app/build/outputs/apk/debug
./gradlew :app:testDebugUnitTest    # unit tests
```

Tests, releases, translations and contributing are covered in [Development](docs/DEVELOPMENT.md). `ios/` holds a Swift core library for a future iOS app. The app itself doesn't exist yet.

## FAQ

**Do I need a Google account?**
No. Subscriptions, playlists, history and For you all work on the phone.

**A video won't play. What can I do?**
YouTube changes things often. The backup player tries automatically; if that fails too, update Atube.

**Why can't I watch video in Android Auto while driving?**
For safety. Sound always plays, and video shows only while parked. This is deliberate and can't be turned off.

**Will my data survive an update?**
Yes, as long as the new APK is signed with the same key, as all releases here are. You can also back everything up to one file in **Settings › Backup & import**.

More answers are under [Troubleshooting](docs/USER_GUIDE.md#troubleshooting).

## Thanks

Atube stands on the work of [NewPipe](https://newpipe.net), [yt-dlp](https://github.com/yt-dlp/yt-dlp), [youtubedl-android](https://github.com/JunkFood02/youtubedl-android), [SponsorBlock and DeArrow](https://ajay.app), [Return YouTube Dislike](https://returnyoutubedislike.com), [LRCLIB](https://lrclib.net), [Haze](https://github.com/chrisbanes/haze), [MaterialKolor](https://github.com/jordond/MaterialKolor) and the AndroidX teams.

## License

Atube is free software under the [GNU General Public License v3.0](LICENSE).

Atube isn't affiliated with, endorsed by or sponsored by YouTube or Google. YouTube is a trademark of Google LLC. Third-party clients may break YouTube's Terms of Service, so use Atube at your own risk.
