# Atube user guide

For Atube 0.28.0. [Back to the README](../README.md)

- [First start](#first-start)
- [Watching](#watching)
- [Gestures](#gestures)
- [Downloads](#downloads)
- [Library, feeds and search](#library-feeds-and-search)
- [Your Google account](#your-google-account)
- [AI](#ai)
- [Android TV, big screens and sync](#android-tv-big-screens-and-sync)
- [In the car](#in-the-car)
- [Settings map](#settings-map)
- [Troubleshooting](#troubleshooting)

## First start

1. Install the APK ([which file?](../README.md#install)).
2. The app starts in **Russian**. To change it, open **Settings › Appearance › Language** and choose English or Armenian.
3. Import your subscriptions if you have them (**Settings › Backup & import**: NewPipe, LibreTube, FreeTube or Google Takeout), or just start searching. No account is needed.

The tabs are **Home**, **Subscriptions**, **Downloads** and **Library**. Search, the notification bell and your account are at the top. Every video, channel and playlist has a **⋮** menu, which also opens with a long-press.

## Watching

- **Watch page:** title (tap for the description), channel, actions (Share, Save, Download, Ask AI, Transcript), comments and Up next.
- **Player settings** (the sliders icon on the video): quality, speed, captions, audio track, repeat, loop a part, sleep timer, sound and zoom.
- **Queue:** ⋮ › Play next. Drag to reorder, or save the queue as a playlist. It comes back after a restart.
- **Loop a part:** Player settings › Repeat › Loop a part, then mark the start and end.
- **Sleep timer:** at a time, at the end of the video or at the end of the chapter. The volume fades out, and shaking the phone adds 10 minutes.
- **Comments:** Top or Newest, with a search through what's loaded. Timestamps jump inside the video.
- **Live streams:** the pill shows how far behind you are (tap to catch up), and the chat opens under the video.
- **Lyrics:** music videos get a Lyrics button, and synced lines can be drawn on the video.
- **Remembered per channel:** speed, caption language, sound only and skip silence.
- **SponsorBlock:** in **Settings › Feeds & content**, choose Skip, Mute, Show or Off for each category.

Mobile data is capped at 480p by default. Change this in **Settings › Player & sound**.

## Gestures

| Where | Gesture | Does |
|---|---|---|
| Video | Double-tap a side | Seek |
| Video | Double-tap the middle | Play or pause |
| Video | Long-press | 2× speed |
| Video | Swipe sideways | Scrub |
| Seek bar | Slide your finger up while scrubbing | Slower, finer scrubbing (½× and ¼×) |
| Video | Two fingers down / up | Minimize / fullscreen |
| Video | Two fingers left or right | Next or previous video |
| Video | Two-finger tap | Play or pause |
| Video | Two-finger double-tap on a side | Jump a chapter |
| Fullscreen | Swipe the sides up or down | Brightness and volume |
| Fullscreen | Swipe the middle up | Up next |
| Mini player | Swipe down | Close |
| Video card | Swipe right / left | Add to the queue / hide |
| Feed | Pinch | Bigger or smaller cards |

Change what each gesture does in **Settings › Gestures & controls**.

## Downloads

Tap **Download** on the watch page, or **⋮ › Download** on any video, then choose a quality or audio format. Files go to `Download/Atube`. To use Movies and Music or an SD card instead, tap **Save to** on the Downloads tab.

### Cut a part before downloading

1. Open the Download sheet and turn on **Cut a part**. Whatever is playing pauses, and comes back when you finish.
2. A small window plays the real video, looping the chosen part. Tap it to pause or play.
3. Set the part in any of these ways:
   - Pause at a moment and tap **Set start** or **Set end**.
   - Drag the slider's two handles.
   - Use the −10, −1, +1 and +10 buttons for an exact time.
4. Tap a quality. Only that part is downloaded, and it appears under **Clips** on the Downloads tab.

Good to know:

- A part can start up to about 2 seconds early, because cuts land on the video's keyframes. Exact cuts would mean re-encoding on the phone.
- Video parts contain no captions or chapters, and sponsor segments aren't removed from them.
- Opus isn't offered for parts, because it can't be cut exactly. Use M4A or MP3.
- The job shows **Cutting…** with no percentage, and a paused part starts again from the beginning.
- The window plays up to 480p and uses your data. Cutting isn't available for live streams or when downloading several videos at once.

If you've set a loop on the open video, the part starts on that loop, and **Save the looped part** saves it in one tap.

### More download options

- **Whole playlists** and a channel's newest 10–100 videos, as one job.
- **Pause, resume and retry.** Interrupted jobs continue where they stopped.
- **Auto-downloads** from the channels you choose (**Settings › Downloads**).
- **Offline mix:** each night on Wi-Fi, a few videos you'd likely watch (up to 2 GB), removed once watched.
- **Wi-Fi only**, **captions inside the files** and **cut sponsor segments** are switches in **Settings › Downloads**.

A downloaded video plays from the phone first, with your place kept, even in airplane mode. To stream it instead, use **Playing your downloaded copy** in the player settings.

## Library, feeds and search

- **For you:** with no account, Home is built on the phone from what you watch, starting after about 3 videos.
- **Search:** what's already on your phone comes first, then YouTube's results, with filters for type, date, length and popularity. Voice search works too.
- **Feed rules** (**Settings › Feeds & content**): hide live streams, premieres, watched videos or Shorts; mute channels and words; group channels.
- **Playlists on your phone**, with no account. A playlist can drop each video once it's watched.
- **Pick several videos** with Select to queue, save, download or hide them together.
- **Bells and reminders:** a bell per channel, and reminders for premieres.
- **History and incognito** (**Settings › History & privacy**), plus an optional **app lock** with your fingerprint.
- **Watch time:** this week against last, with an optional daily limit, break and bedtime reminders.
- **Backup:** everything in one file (**Settings › Backup & import**). It never includes your sign-in or Gemini key.

## Your Google account

Signing in is optional. Tap the account icon, then **Sign in**, and use Google's own page. Atube never sees your password and doesn't need Play services.

Signed in, you also get your Home, Subscriptions, History, Watch later, Liked videos and playlists, YouTube's notifications, Like and Dislike, and writing, editing and deleting comments.

Videos still play anonymously: your sign-in isn't sent with the video streams.

## AI

All AI features are optional.

### On the phone: Gemini Nano

On supported phones, in **Settings › AI**: summaries, questions about a video, AI chapters, a comment digest and feed rules in plain words. The model is a large download and only starts when you tap Download.

### With your own free Gemini key

1. Get a key from [Google AI Studio](https://aistudio.google.com/apikey).
2. Paste it in **Settings › AI › Gemini API key**.

This adds translations where Gemini listens to the video, and **Ask Gemini**, a chat that finds videos.

### Ask Gemini

Open it from the account menu, or from the row under the search field. Describe what you want to watch. Gemini turns that into searches, Atube runs them, and Gemini picks the videos that fit.

**Choose a model:** the button above the message box shows the current model.

- **Auto** (the default) uses the newest Flash models your key can use.
- Or pick any model on your key's list. Your choice is remembered and gets up to 30 seconds to answer.
- If your model is busy, too slow or not on your plan, another one answers and the reply says so. Pro models may have much lower free limits than Flash, or none.

If no model answers in time, you still get YouTube's top 5 results. A wrong key shows an error instead.

The model button applies only to Ask Gemini. Translation always uses Auto.

## Android TV, big screens and sync

- **Android TV and Google TV:** on the TV's home row, with D-pad focus and media keys.
- **Big screens:** a side rail and the video beside a side pane. **Display size** (85–150 %, **Settings › Appearance**) makes everything larger, which helps on car monitors.

**Pair two devices:** on both, open **Settings › Devices & sync › Pair a new device**, then tap the other device on one of them. Confirm that both show the same 6-digit code. On a phone's hotspot, use **Through the network's gateway**.

Once paired, with no account or server:

- History, resume points, subscriptions, playlists, feed rules, bells and watch time stay in sync.
- **Play on** the other device's name sends a video to that screen (in a video's ⋮ menu or the player settings).
- **Remote for** that device makes your phone its remote and keyboard (**Settings › Devices & sync**).
- **Install Atube** on that device sends it an update when yours is newer (it asks you to confirm).
- **Send sign-in to** that device signs it in without typing a password (it asks on both devices).

## In the car

- **Android Auto:** turn on **Unknown sources** first (Android Auto's settings › tap **Version** ten times › ⋮ › **Developer settings**). You can then browse lists, use voice search and steering-wheel buttons.
- **Sound plays while you drive. Video shows only while parked**, and this can't be turned off. On Android Auto, parked video is experimental and needs Android 15 or newer.
- **Android Automotive:** the app itself, with the same rule.

## Settings map

| Page | What's there |
|---|---|
| Account | Sign in and out |
| Appearance | Language, theme builder, app icon, text and display size, tab bar |
| Player & sound | Quality, mobile data limit, autoplay, caption style, sound tools |
| Gestures & controls | What each gesture does, and which buttons show |
| Feeds & content | Feed rules, alerts, SponsorBlock, DeArrow, dislikes |
| History & privacy | History, incognito, app lock, watch-time limits |
| Downloads | Where files go, Wi-Fi only, captions, sponsor cut, auto-downloads, offline mix |
| AI | Gemini Nano, ordering For you with it, Gemini API key |
| Backup & import | Backup file, restore, import from other apps |
| Devices & sync | Pairing and paired devices |
| Advanced | Stats, fine speed, backup player, updating the download engine |

The search at the top of Settings finds any option.

## Troubleshooting

| Problem | Try |
|---|---|
| A video won't play | The backup player tries by itself. If it still fails, update Atube. |
| Downloads fail | **Settings › Advanced › Update now** refreshes the download engine, then tap **Retry** on the job. |
| No notifications | Allow them when asked, then use **Settings › Feeds & content › Allow** to lift the battery limit. Xiaomi phones also need Autostart turned on. |
| Downloads wait forever | Check **Wi-Fi only**. A phone's hotspot counts as mobile data. |
| "Gemini didn't choose in time" | Gemini was slow or busy. Try again, or choose another model. |
| "The Gemini API key isn't valid" | Paste the key again in **Settings › AI**. |
| Captions translation fails | YouTube sometimes limits a network for a while. Try later. |
| TV and phone can't find each other | Keep Atube open on both, with sync on and on the same network. On a hotspot, use **Through the network's gateway**. |

Something else? [Open an issue](https://github.com/armmanvardanyan/Atube/issues).
