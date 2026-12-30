# Blaze

Blaze is an Android media downloader and player for YouTube, TikTok, Instagram,
and SnapTube libraries. It uses a bundled, automatically updated `yt-dlp` engine
and Media3 for playback.

## Features

- Share links to Blaze from other apps, or paste a link inside the app.
- Download YouTube/TikTok videos and audio, with Arabic/English captions by default.
- Download Instagram photos, including every image in carousel posts.
- Read SnapTube downloads directly from `/storage/emulated/0/snaptube/download`
  without creating duplicate copies.
- Full Arabic interface with RTL layout, plus an English toggle in the
  top-right menu. The menu also shows the installed app version.
- Toggle the SnapTube library from the top-right menu.
- Background download queue with progress notifications, cancel, and retry.
- Up to five downloads in parallel, with a fast 720p + captions default.
- Clear progress states: Connecting, Downloading %, and Finishing.
- Recover interrupted downloads automatically after the app restarts.
- Native NewPipe Extractor fast path for YouTube metadata and stream discovery.
- Multi-connection downloads with aria2c when available.
- Automatic `yt-dlp` updates from the stable release channel.
- Built-in player with background playback, picture-in-picture, captions,
  lyrics, playlists, and volume boost.
- TV-style ambient bias lighting: samples the video's most common or average colour
  off the playback surface and spreads it as one soft colour glow with a slow transition (no
  picture details or moving shapes), and disables itself on low-end devices or
  when battery saver is enabled. See [docs/ambience-mode.md](docs/ambience-mode.md).
- Software AV1/FFmpeg decoder fallback (NextLib/dav1d) so videos that a phone's
  hardware cannot decode still play picture and sound instead of a black screen,
  and library thumbnails are sampled in software when the system retriever
  cannot decode them.
- Automatic HEVC/H.265 video compression after downloads. Short and long
  videos are split into parallel hardware-encoded segments, colour metadata is
  preserved, and the result is muxed with compact Opus audio in MP4, cutting
  files by at least half for typical downloads and finishing faster; audio uses
  Opus so some compressed clips may only play in Blaze. Selecting compressed
  videos enables the Decompress icon action, which stream-copies the HEVC
  picture with the broadly compatible hvc1 tag and converts the audio to AAC
  so the file plays in other galleries and players. Several selected videos
  decompress in parallel, and the queue uses the faster AAC profile without
  rewriting the whole file for fast-start. Videos that are already efficient
  are skipped instantly, the progress banner advances past skipped clips, and
  compression can be canceled from the banner or the notification. A matching
  item in the three-dot menu compresses existing videos in the background.
- Library filter tabs for All, Uncompleted and Unwatched videos alongside
  SnapTube and custom collections. Playback inside the last 90 seconds counts
  as finished, and watched positions saved by other Android players (standard
  MediaStore bookmarks, exported VLC databases and Kodi) are imported.
- Videos without an original thumbnail use their last watched frame as the
  library thumbnail once more than 30 seconds have been watched.
- Rounded watched-progress pills on library cards and unclipped fade or
  width-only motion for screens, tabs, cards and the selection pill, which
  expands symmetrically from both sides and uses clear icon-only actions.
- Player gestures match YouTube: double-tap either side to skip 10 seconds with
  a ripple and accumulating count, or press and hold to play at 2x with a badge
  until release.
- Captions have a single CC toggle. Drag the caption box with one finger to
  move it or pinch it with two fingers to resize it; the choice is remembered.
- Pinch the video itself with two fingers to zoom in and out.
- Tajawal font for Arabic and English interface text, with balanced vertical
  metrics so labels and buttons sit centered.
- Material 3 music player with TopAppBar, Music/Lyrics tabs, M3 artwork
  surface, Slider, IconToggleButtons, FilledIconButton transport controls and
  a ModalBottomSheet volume panel in the yellow Blaze theme.
- Nearby media transfer from the three-dot menu: send or receive photos,
  videos and music directly between devices on the same local Wi-Fi, with no
  internet or server. Multi-select works across collections and opens a
  grouped review sheet before sending.
- The QR scanner uses CameraX with a glowing yellow scan bar and a square
  target that can be dragged and resized. Receive screens show a scannable
  yellow Blaze QR with the flame logo, and received files are saved to the
  Transferred files collection with duplicates kept under new names.
- Every transferred video, audio track or photo album keeps its sidecar files
  together in one folder: subtitles, thumbnail artwork, metadata, and all
  extra images in a photo album travel with the media and are restored on the
  receiving device.
- In-app update checker for GitHub Releases: a What's new screen appears up to
  three times per release (then from the three-dot menu), downloads the APK
  through Android's download manager without extra storage or notification
  permissions, verifies its signing certificate matches the installed app, and
  opens Android's system installer without requiring Google Play.
- Display cutout and edge-to-edge safe insets on the main screens, video
  player and music player.
- Collections for Videos, Photos, Music, SnapTube, Transferred files,
  unfinished playback, and user-created groups.
- Multi-select media with an X clear action and bulk delete.
- Rotation keeps the current screen state instead of reloading the library.
- Thumbnails show the full image without cropping, with a fixed card height;
  music artwork uses a square rounded thumbnail.
- Thumbnails are cached in app-private storage and are not added to Gallery.
- Downloaded images are registered with MediaStore and open in the system image
  viewer.

## Performance notes

- YouTube metadata and stream discovery use NewPipe Extractor first.
- Downloads use a cached probe and `--load-info-json` to avoid a second extraction.
- aria2c is used for multi-connection transfers when the bundled binary is available.
- Captions are fetched from the same probe/stream information to avoid the extra
  request that causes HTTP 429 rate limits.
- The app allows five downloads to run at once.
- Network/CDN startup is shown as `Connecting…`; transfer percentage follows the
  actual byte count, and merge/post-processing is shown as `Finishing…`.

## Requirements

- Android 7.0 or newer (`minSdk 24`)
- ARM device (`arm64-v8a` or `armeabi-v7a`)
- Storage access (Android 11+: "All files access"; Android 7–10: storage
  permission) to write into the Blaze folder and read
  the SnapTube library
- Notification permission on Android 13+

Blaze is intentionally not built for x86/x86_64 emulators.

## Download

The latest universal ARM release is available from GitHub Releases:

<https://github.com/HMZsuper18/blaze/releases>

Release APKs are signed for production and are not debuggable. Starting with
v1.5.3, Blaze uses a new release signing key. Installing v1.5.3 or newer over
v1.5.2 or an older release, or over a debug build, requires uninstalling the
old app first because the signing keys differ. After v1.5.3 is installed,
in-app updates work normally.

Because Blaze is installed outside Google Play, Android may show a Play
Protect scan or warning before installing an update. This is normal for apps
from outside the store. The in-app updater already checks that the file is
signed with the same key as the installed app. If asked, tap **Scan app**; if
the install option is hidden, open **More details** and choose **Install
anyway**. There is no need to turn off Play Protect. If Android says the app is
harmful, do not continue the installation.

## Build

Use JDK 21. The project uses Android Gradle Plugin 9.x, Kotlin 2.4, and
`compileSdk 37.1`.

```bash
export JAVA_HOME=/path/to/jdk-21
./gradlew :app:assembleDebug
```

The debug APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

To build a signed release APK, create a gitignored `keystore.properties` in the
project root:

```properties
storeFile=/absolute/path/to/release.jks
storePassword=YOUR_PASSWORD
keyAlias=blaze
keyPassword=YOUR_PASSWORD
```

Then build:

```bash
./gradlew :app:assembleRelease
```

The signing config enables v1, v2, and v3 signatures so the APK installs on
Android 7.0 and newer. The signed APK is written to:

```text
app/build/outputs/apk/release/app-release.apk
```

Do not commit signing keys or passwords. The repository `.gitignore` excludes
APK/AAB files, keystores, `keystore.properties`, build outputs, and
`local.properties`.

## Tests and lint

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

## Storage layout

```text
/storage/emulated/0/blaze/
├── youtube/
├── tiktok/
├── instagram/
└── snaptube/       (legacy imports only; hidden with .nomedia)
```

SnapTube media itself is read directly from:

```text
/storage/emulated/0/snaptube/download/SnapTube Video/
/storage/emulated/0/snaptube/download/SnapTube Audio/
/storage/emulated/0/snaptube/download/SnapTube Video/subtitle and CC/
```

Deleting a directly-read SnapTube item from Blaze deletes the original SnapTube
file and its captions. The delete confirmation warns about this.

## Project structure

- `app/src/main/java/com/hamzah/blaze/engine` — NewPipe/yt-dlp probes, aria2c, Instagram media
- `app/src/main/java/com/hamzah/blaze/download` — WorkManager queue and notifications
- `app/src/main/java/com/hamzah/blaze/playback` — Media3 playback service
- `app/src/main/java/com/hamzah/blaze/ui` — Compose UI and player
- `app/src/main/java/com/hamzah/blaze/data` — downloads database, collections, SnapTube reader
- `app/src/main/java/com/hamzah/blaze/util` — storage, thumbnails, permissions, helpers

## License

Blaze is licensed under the GNU General Public License v3. See [LICENSE](LICENSE).

## Disclaimer

Only download media you have the right to download. Respect the terms of service
of YouTube, TikTok, Instagram, SnapTube, and any other source.
