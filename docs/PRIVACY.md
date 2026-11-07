# Privacy and security

For Atube 0.28.0. [Back to the README](../README.md)

Atube has no analytics, no crash reporting, no Google Play services and no server of its own. Your data stays on your devices, apart from what's listed below.

## What leaves your phone

| Service | Sent | When |
|---|---|---|
| YouTube and Google's video servers | Your requests (searches, video IDs) and your IP address, as with any YouTube client | Always, to browse and play |
| YouTube, as your account | Your web session | Only signed in, for your lists and actions such as Like and comments; never with the video streams |
| [SponsorBlock](https://sponsor.ajay.app) | The first 4 characters of a hash of the video ID | On by default; the server answers for every video sharing those characters, so it can't tell which one you opened |
| [DeArrow](https://dearrow.ajay.app) titles | The same 4 characters | On by default |
| DeArrow thumbnails | The **video ID** | Off unless you turn them on |
| [Return YouTube Dislike](https://returnyoutubedislike.com) | The **video ID** | Off unless you turn it on |
| [LRCLIB](https://lrclib.net) | A song's artist, title and length | When you open lyrics |
| Google Translate | The caption text | When you translate captions |
| Gemini API | Your key, your Ask Gemini messages and the videos found for them, or the YouTube link of a video to translate | Only with your own key, when you use these features |
| GitHub | A version check and download of the download engine (yt-dlp), at most once a day | When you use downloads or the backup player |

Gemini Nano runs on the phone, and what you give it stays there.

## What stays on your devices

Watch progress and history, subscriptions, playlists, feed rules, For you, watch time and settings are stored in the app's private storage. Downloads are normal files in your shared storage, where other apps can see them.

- **Backups** are one file you create yourself. It includes the data above in plain JSON, so keep it somewhere safe. It never includes your sign-in or Gemini key.
- **Your sign-in** stays in the WebView's own cookie store. Atube signs you in on Google's page, so it never sees your password.
- **Your Gemini key** is stored apart from settings, and is sent in a request header, never in a URL.
- **Incognito** stops recording history, searches and other activity, and ends after 90 minutes away from the app. It doesn't hide your activity from YouTube or your network.

## How device sync is secured

There's no account or server. Paired devices talk directly over your own network.

- Each device has its own **EC P-256 key in the Android Keystore**. It can't be exported and is never backed up.
- Connections use **TLS 1.3 with mutual authentication**. Only the certificates of devices you paired are accepted.
- **Pairing** is open for 2 minutes and uses a commit-then-reveal exchange. Both screens show the same **6-digit code**, derived from both certificates and both nonces, and you confirm it on each. A man in the middle would produce a different code.
- Messages are size-limited and checked. An update must be newer, built for the device and signed with the same key, and Android still asks before installing it.
- A sign-in sent between devices is used only after you tap **Use it** on the receiving device, and isn't stored before that.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Play and download videos; know when you're offline or on mobile data |
| `ACCESS_LOCAL_NETWORK` | Sync with paired devices on the same network (Android 17 asks first) |
| `REQUEST_INSTALL_PACKAGES` | Install an update sent from your own paired device (the system asks you to confirm) |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK` | Background play, and downloads that keep going with the screen off |
| `POST_NOTIFICATIONS` | Playback controls, download progress, new-video alerts and premiere reminders |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Lets you allow the hourly alert check to run on time (Settings › Feeds & content) |
| `MODIFY_AUDIO_SETTINGS` | Equalizer, volume boost and stable volume |
| `USE_BIOMETRIC` | The optional app lock |
| `VIBRATE` | A short buzz when a shake adds time to the sleep timer |

## Reporting a security problem

Please report it privately through the repository's **Security** tab rather than in a public issue.
