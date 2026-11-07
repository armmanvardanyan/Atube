# Architecture

For Atube 0.28.0. [Back to the README](../README.md)

Atube is one Android module in Kotlin and Jetpack Compose, with no navigation library, no dependency injection and no database. JSON files and MediaStore are the record, and one OkHttp client serves everything.

```mermaid
flowchart LR
    subgraph UI["Jetpack Compose UI"]
        Screens["Home · Subscriptions · Downloads · Library<br/>Watch page · Shorts · Settings"]
    end
    subgraph Core["App core"]
        Playback["Playback<br/>(one ExoPlayer, queue, sleep, SponsorBlock)"]
        Local["Local data<br/>(history, playlists, rules, watch time)"]
        ForYou["For you<br/>(ranked on the phone)"]
        Sync["Sync<br/>(TLS 1.3, paired keys)"]
        Downloads["Downloads<br/>(WorkManager jobs)"]
    end
    subgraph Libs["Engines"]
        NP["NewPipeExtractor<br/>streams · search · comments"]
        Media3["Media3 ExoPlayer<br/>+ MediaSession"]
        YTDLP["yt-dlp<br/>(youtubedl-android)"]
        Session["YouTube web API<br/>(your session, after sign-in)"]
    end
    Screens --> Playback & Local & ForYou & Downloads & Sync
    Playback --> NP & Media3
    Playback -. backup player .-> YTDLP
    Downloads --> YTDLP
    ForYou --> NP
    Screens --> Session
    Media3 --> Auto["Android Auto · notification · lock screen"]
    Sync <--> Other["Your TV / monitor"]
```

## Built with

| Part | Library |
|---|---|
| Interface | Jetpack Compose, Material 3, [MaterialKolor](https://github.com/jordond/MaterialKolor) themes, [Haze](https://github.com/chrisbanes/haze) glass |
| Streams, search, channels, comments | [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) |
| Playback, background play, Android Auto | [AndroidX Media3](https://developer.android.com/media/media3) |
| Downloads and the backup player | [yt-dlp](https://github.com/yt-dlp/yt-dlp) via [youtubedl-android](https://github.com/JunkFood02/youtubedl-android), with ffmpeg |
| Images | [Coil 3](https://coil-kt.github.io/coil/) |
| Background work | WorkManager |
| On-device AI | Gemini Nano via ML Kit GenAI |
| Sync | Android Keystore, TLS 1.3, NSD (no extra library) |

## Code map

Everything is in `app/src/main/java/com/atube/`.

| File | Holds |
|---|---|
| `App.kt` | Startup: extractor, prefs, session, notification channel, player |
| `Main.kt` | The activity, per-tab back stacks, the draggable player sheet, bars, PiP, deep links |
| `Browse.kt` | Home, Subscriptions, Search, Channel pages, cards, menus, multi-select, the Download sheet and cut picker |
| `Watch.kt` | The watch page, Up next, transcript, live chat and lyrics views |
| `PlayerScreen.kt` | The video, controls, player settings, mini player, Shorts, the cut preview window |
| `Playback.kt` | The app-wide ExoPlayer: queue, resume, sleep timer, stream sources, saved copies |
| `PlayerService.kt` | Media3 session: notification, lock screen, background, Android Auto browsing |
| `CarScreen.kt`, `CarState.kt` | Parked video on Android Auto; driving state on Automotive |
| `Seek.kt`, `Gestures.kt`, `Sound.kt` | The seek bar and storyboards; gestures; equalizer and boost |
| `Yt.kt`, `Net.kt` | NewPipe wrappers and stream choice; the shared HTTP client |
| `Session.kt`, `SignIn.kt` | The signed-in web API, including comments; the WebView sign-in |
| `Subs.kt`, `Local.kt` | Subscriptions and the feed; history, playlists, rules, watch time, local search |
| `Library.kt` | The Library tab, account sheet, history and local playlist screens |
| `ForYou.kt` | Recommendations ranked on the phone |
| `Downloads.kt`, `DownloadsScreen.kt` | yt-dlp jobs, cut arguments, saved files, offline mix; the Downloads tab |
| `Backup.kt` | The backup player for videos that won't load |
| `SponsorBlock.kt`, `Lyrics.kt`, `Live.kt` | SponsorBlock, DeArrow and dislikes; LRCLIB; live chat |
| `Ai.kt`, `Chat.kt` | Gemini Nano, the Gemini API, translation; Ask Gemini and its model button |
| `Sync.kt` | Pairing, TLS sync, remote, updates over the network, sign-in handoff |
| `Prefs.kt`, `Settings.kt` | Settings as Compose state; the Settings screens |
| `Theme.kt`, `Design.kt`, `Ui.kt`, `I18n.kt` | Theme builder, glass and motion; shared components; translations |
| `Import.kt`, `Widget.kt` | Import from other apps; the home-screen widget |

## How the main parts work

### Playback without ads

YouTube's player never runs. NewPipeExtractor returns a video's streams, and Media3 plays them directly, so ads are never requested. Feed parsing keeps only whitelisted video, playlist and channel blocks, so ad slots and promos are dropped.

Each stream gets its own DASH manifest, so ExoPlayer fetches bounded byte ranges. Google's servers throttle open-ended ranges to far below what high-quality video needs.

If a video won't load, the backup player asks yt-dlp for its streams and plays those instead.

### Local-first data

- `Watched` keeps progress per video. `Local` keeps playlists, feed rules, channel settings and watch time. Both are JSON files.
- The Saved list is a MediaStore query, so downloads need no database.
- A saved YouTube video is matched by the `[id]` in its file name, and plays before any stream.

### Downloads

A job is a folder, `files/dl/<id>`, holding `job.json`. The folder is the record, and WorkManager runs the job with the job ID as its unique work name. At most two run at once.

- **Pause** writes a marker and cancels the work, keeping yt-dlp's partial files.
- **Cancel** writes a different marker. Only that marker may delete the folder, because WorkManager also stops jobs itself (lost network, quota) and those runs must be able to continue.
- Finished files are copied into shared storage as soon as yt-dlp reports them.

**A cut** is a normal job with `--download-sections`, saved with `clip` in its name:

- Sound comes from the M4A stream, because a section of WebM audio seeks only to its cues and can run long (`partArgs`).
- Captions and chapters are left out, because they keep the whole video's times (`wantsSubs`, `clipArgs`).
- The preview window is a separate ExoPlayer at 480p or less (`CutPreview`), so the main player keeps its place.

### Ask Gemini

Each message is two Gemini calls around Atube's own search: Gemini plans the searches, NewPipe runs them, then Gemini picks from the real results. Only IDs from those results can become cards.

`Gemini.quick` keeps someone waiting as little as possible:

- `thinkingLevel: LOW` on Gemini 3 and newer, retried without it if a model refuses.
- 12 seconds per model and 25 in all. A model the user chose goes first with 30 seconds (45 in all).
- A timeout counts as busy, so the next model is asked.

If planning stalls, the message itself becomes the search. If picking fails, the search's own top 5 are shown (`picksOrResults`).

### Sign-in

Google's page runs in a WebView with the default user agent and no JavaScript bridge. Sign-in is complete when the cookie store holds `SAPISID`. Account calls then post to YouTube's web API with those cookies and a `SAPISIDHASH` header. Playback stays anonymous.

### Sync

Devices find each other with NSD (`_atube._tcp`) and pair with a commit-then-reveal code. They then talk over TLS 1.3 with mutual authentication by pinned fingerprints. Data merges by last writer wins, with tombstones for deletions. See [Privacy and security](PRIVACY.md#how-device-sync-is-secured).

### The car

- Android Automotive plays video only while parked, and fails safe if the state is unknown.
- On Android Auto, sound plays while driving, and video appears only on a parked screen, which Android Auto closes when the car moves.
- There's deliberately no switch for this.

## Translations

`Text` in `I18n.kt` shadows Material's and looks each string up in `app/src/main/assets/i18n/<lang>.tsv`, so screens are written in English. See [Development](DEVELOPMENT.md#add-or-change-a-translation).

## iOS

`ios/AtubeCore` is a Swift package with the YouTube calls, parsers and pure logic, ported from Android. There's no iOS app yet.
