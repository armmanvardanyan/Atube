# Development

For Atube 0.28.0. [Back to the README](../README.md)

## Build

You need **JDK 17** and the **Android SDK** with platform and build-tools 37. Point `local.properties` at your SDK (`sdk.dir=…`), or set `ANDROID_HOME`.

```bash
git clone https://github.com/armmanvardanyan/Atube.git
cd Atube
./gradlew :app:assembleDebug
```

APKs appear in `app/build/outputs/apk/debug/`, one per ABI. Versions are set inline in `app/build.gradle.kts`.

## Test

| Suite | Runs | Covers |
|---|---|---|
| `LogicTest` | Offline, on the JVM | Pure logic: stream choice, feed rules, ranking, sync, downloads and cuts, Gemini fallbacks, parsers |
| `YtSmokeTest` | Needs a network | Real YouTube, LRCLIB and SponsorBlock responses. It fails first when YouTube changes something |
| `scripts/e2e.sh` | A running emulator | The real app through adb |

```bash
./gradlew :app:testDebugUnitTest                    # both unit suites
./gradlew :app:testDebugUnitTest --tests '*LogicTest'   # offline only

scripts/e2e.sh                                      # every phone case
scripts/e2e.sh shorts mix                           # just some
TV=emulator-5556 scripts/e2e.sh tv sync install     # with a second, Android TV emulator
SERIAL=emulator-5556 scripts/e2e.sh car driving     # on an Android Automotive emulator
```

The case list is at the top of `scripts/e2e.sh`. Cases that need a real Google session, a Gemini key or AICore can't run on an emulator, so those paths are only unit-tested. The cut sheet and the model button have no e2e case yet.

## Release

1. Set the signing properties in `~/.gradle/gradle.properties`, never in the project:

   ```properties
   ATUBE_STORE_FILE=/path/to/your-release.jks
   ATUBE_STORE_PASSWORD=…
   ```

   The key alias must be `atube`. Without these, the release APKs come out unsigned.

2. Bump `versionCode` and `versionName` in `app/build.gradle.kts`, and update the version in the README and [release notes](RELEASE_NOTES.md).

3. Optionally bundle the newest yt-dlp, checksum-verified:

   ```bash
   scripts/update-ytdlp.sh
   ```

4. Run the tests, then build the release as a **separate command**:

   ```bash
   ./gradlew :app:testDebugUnitTest
   ./gradlew assembleRelease
   ```

   Run together in one command, packaging has failed with a short APK. Check the sizes each time: about 99, 92 and 102 MB for arm64, armeabi-v7a and x86_64.

5. Verify the signature, then upload the three APKs to a GitHub release, named `Atube-<version>-{arm64,armeabi-v7a,x86_64}.apk`:

   ```bash
   apksigner verify --print-certs app/build/outputs/apk/release/app-arm64-v8a-release.apk
   ```

Every release must use the same key. Android refuses an update signed by any other, and uninstalling first loses the user's data. Back the keystore up, and never commit it.

R8 stays off: its size gain is small next to the Python and ffmpeg libraries, and renaming would break the Java-serialized `feed.bin` and `foryou.bin`.

## Add or change a translation

Screens are written in English. Catalogs are in `app/src/main/assets/i18n/<lang>.tsv`, with one line per phrase and a tab between the two sides:

```text
Cut a part	Вырезать фрагмент
Length {}, may start a moment early. Choose a quality:	Длина {}, может начаться чуть раньше. Выберите качество:
```

`{}` stands for a value. Strings match exactly, so `✓ Auto` needs its own line. TalkBack descriptions aren't translated yet.

## Code style

- A single module, with versions inline in `app/build.gradle.kts`.
- No navigation library, dependency injection or Room.
- Pure logic goes in top-level functions, so `LogicTest` can run it without a device.
- Sheets are `GlassSheet`s drawn at the root (`RootSheets`).
- Icons are Material Symbols Rounded vector drawables.
- A `ponytail:` comment marks a deliberate shortcut, and names its limit and the way to improve it.

## Worth knowing

- **Video surface:** the player uses a TextureView, because Haze can't capture a SurfaceView. An ExoPlayer shows in only one view at a time.
- **Stream User-Agent:** Google's video servers refuse a stream unless the User-Agent matches the client its URL was issued to. An interceptor in `Net.kt` handles this, so use the shared `http` client.
- **No thumbnails inside video files:** ffmpeg adds the picture as a track of its own, and ExoPlayer then buffers forever. Audio covers are tags and are fine.
- **yt-dlp sections:** captions and chapters keep the whole video's times, and WebM audio can over-run. See `clipArgs` and `partArgs`.
- **yt-dlp is quiet under `--print`:** the worker logs where a job paused and resumed, and e2e reads those lines.
- **Removing saved files on an emulator:** go through MediaStore, not `rm`, or the Saved list points at nothing.
- **YouTube's RSS has outages:** the feed falls back to each channel's Videos tab.
- **Sign-in:** if Google refuses sign-in in the WebView, report it. Don't spoof the user agent.
- **The car rule isn't negotiable:** never add a way to show video while driving.

## Contributing

Issues and pull requests are welcome.

1. Keep changes small and in the style of the surrounding code.
2. Add a test for new logic: `LogicTest` for pure functions, an `e2e.sh` case for a flow.
3. Add `ru` and `hy` lines for new strings.
4. Run `./gradlew :app:testDebugUnitTest` before sending.

By contributing, you agree that your work is licensed under the [GPL-3.0](../LICENSE).
