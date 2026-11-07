# Atube 0.28.0

## New

- **Cut a part before downloading.** Turn on **Cut a part** in the Download sheet. The real video plays in a small window, looping your part. Set the ends with **Set start** and **Set end**, the slider, or the ±1 and ±10 second buttons, then choose a quality. [How it works](USER_GUIDE.md#cut-a-part-before-downloading).
- **Choose the AI model in Ask Gemini.** The button above the message box offers **Auto** or any model on your key's list. If your model doesn't answer, another one does and the reply says so.

## Fixed

- **Ask Gemini no longer hangs.** It waits a limited time per model, and if Gemini fails or stalls you still get YouTube's top 5 results.
- **Save the looped part** no longer adds captions and chapters with the wrong times.

## Install

| File | For |
|---|---|
| `Atube-0.28.0-arm64.apk` | Almost every phone made in recent years |
| `Atube-0.28.0-armeabi-v7a.apk` | Older 32-bit phones, TV boxes and car monitors |
| `Atube-0.28.0-x86_64.apk` | Emulators and Chromebooks |

Needs Android 10 or newer. It installs over an earlier version and keeps your data, as long as that version came from these releases.

## Testing status

Unit tests and live YouTube checks pass for this version. Cut arguments were checked with the bundled yt-dlp on a computer.

**Not yet confirmed on a device in this version:**

- The cut preview window, and cutting with the phone's own ffmpeg.
- Real Gemini answers with the new time limits, and the model button with a real key.

**Earlier features with limited real-world testing:**

- Signed-in actions: comments, likes and account playlists.
- Parked video on Android Auto.
- Pairing and the sign-in handoff on real devices.

Please [report what you find](https://github.com/armmanvardanyan/Atube/issues).
