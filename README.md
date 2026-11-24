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
- Toggle the SnapTube library from the top-right menu.
- Background download queue with progress notifications, cancel, and retry.
- Up to two downloads in parallel, with a fast 720p + captions default.
- Clear progress states: Connecting, Downloading %, and Finishing.
- Recover interrupted downloads automatically after the app restarts.
- Native NewPipe Extractor fast path for YouTube metadata and stream discovery.
- Multi-connection downloads with aria2c when available.
- Automatic `yt-dlp` updates from the stable release channel.
- Built-in player with background playback, picture-in-picture, captions,
  lyrics, playlists, and volume boost.
- Device-aware ambient mode that disables heavy visual effects on low-end
  devices or when battery saver is enabled.
- Collections for Videos, Photos, Music, SnapTube, unfinished playback, and
  user-created groups.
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
- The app allows two downloads to run at once.
- Network/CDN startup is shown as `Connecting…`; transfer percentage follows the
  actual byte count, and merge/post-processing is shown as `Finishing…`.

## Requirements

- Android 10 or newer (`minSdk 29`)
- ARM device (`arm64-v8a` or `armeabi-v7a`)
- Storage access ("All files access") to write into the Blaze folder and read
  the SnapTube library
- Notification permission on Android 13+

Blaze is intentionally not built for x86/x86_64 emulators.

## Download

The latest universal ARM release is available from GitHub Releases:

<https://github.com/HMZsuper18/blaze/releases>

Release APKs are signed for production and are not debuggable. Installing a
release build over an existing debug build requires uninstalling the debug build
first, because the signing keys differ.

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

To build an unsigned release APK:

```bash
./gradlew :app:assembleRelease
```

Then align and sign it with a private release key:

```bash
BT="$ANDROID_HOME/build-tools/37.0.0"

"$BT/zipalign" -p -f 4 \
  app/build/outputs/apk/release/app-release-unsigned.apk \
  Blaze-release-aligned.apk

"$BT/apksigner" sign \
  --ks /path/to/release.jks \
  --ks-key-alias blaze \
  --ks-pass pass:YOUR_PASSWORD \
  --key-pass pass:YOUR_PASSWORD \
  --out Blaze-1.2-universal-release.apk \
  Blaze-release-aligned.apk
```

Do not commit signing keys or passwords. The repository `.gitignore` excludes
APK/AAB files, keystores, build outputs, and `local.properties`.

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
