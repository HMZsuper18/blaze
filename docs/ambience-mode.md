# Blaze Ambient Mode: research notes and implementation

This document records what is publicly known about YouTube's ambient mode,
how other players implement the same idea, and how Blaze re-implemented it.

## 1. What YouTube actually does (public sources)

YouTube's own design blog is the most precise public description:

- Ambient mode was introduced with the October 2022 redesign as a dark-theme
  feature that makes the background adapt to the video using **dynamic colour
  sampling**. The design goal was to reproduce the coloured light a TV casts
  into a dark room.
- In the follow-up post *Decoding YouTube's new design language* (Nov 2022),
  YouTube engineers explain that the colour source is **thumbnails and
  storyboards** (the preview frames shown while scrubbing), not a live
  full-resolution capture of every video frame. Assets are **"pulled,
  stretched, blurred and scrimmed"** to create the glow. This was chosen over
  heavier per-frame colour extraction so the effect scales to many surfaces.
- YouTube also describes a **low-end device** path: instead of storyboard
  colour extraction it maps a Kelvin colour-temperature scale to a compact
  palette, producing a neutral cool or warm glow that approximates the room
  lighting cast by the video.
- The YouTube Help page says ambient mode is automatic in dark theme and can
  be turned off for all videos from the player settings. It is a subtle
  effect, especially when the video itself is dark.

Third-party reverse engineering adds implementation details:

- Smashing Magazine (Jul 2023) recreated the effect on the web by drawing the
  video onto a **very small canvas** (the demo uses 10x6 pixels), applying a
  blur filter, positioning it behind the video with **reduced opacity** and an
  inset dark shadow, and syncing updates to `loadeddata`, `seeked`, `play`,
  `pause` and `ended`. It also recommends respecting reduced-motion settings.
- Baidu's playback team (published Dec 2025, Chinese) describes an in-player
  implementation for filling black bars around mismatched aspect ratios:
  sample a video frame roughly **every 2 seconds** (about every 50 frames at
  25fps), render it into a much smaller off-screen buffer (1080p to roughly
  108p), divide the frame into **six regions** (top-left/centre/right and
  bottom-left/centre/right), extract a dominant colour per region with
  **median-cut quantisation**, then render gradients outside the video with a
  ~1500 ms colour interpolation between updates and a dark gradient mask on
  top. Android and iOS both use a masked gradient layer system.
- Android Police (Oct 2023) notes that the fullscreen version of the glow
  pulls the dominating colours from the **edges** of the video with a slight
  delay and is visible only when the video aspect ratio does not match the
  screen (i.e. it fills the side or top/bottom bars).

In short, the effect is not a blur filter applied to a live SurfaceView. It
is a small, cheap colour source that is stretched, blurred, dimmed and
scrimmed behind the player, updated slowly enough to feel like ambient light.

## 2. How Blaze implements it

The first rebuild drew a stretched, blurred copy of sampled video frames behind
the player. In use that kept too much of the picture visible as moving shapes
behind the controls. The current implementation follows the TV bias-light idea
instead: it extracts the frame's most common colour (or its average when no
single colour covers at least 35% of the frame) and spreads that one colour
across the background with a gentle radial glow and a slow colour transition.
There is no frame image, no blurred picture detail and no moving palette blobs.

```text
video file ──► MediaMetadataRetriever.getScaledFrameAtTime(48x27, sync)
                    │  (IO thread, ~1800 ms while playing, ~1200 ms paused)
                    ▼
             saturation 1.45x + brightness 1.06x  (ColorMatrix)
                    │
                    ▼
             extractPalette → 16-level RGB histogram
                    │  common colour if its share >= 35%, else average of all pixels
                    │
                    ▼
             AmbientSnapshot(ImageBitmap, [colour])
                    │  the single colour is drawn
                    ▼
      AmbientBackdrop: animateColorAsState 1100 ms
                    │
                    ├── single colour spread over the whole background:
                    │   centre +8% white → base → edge 22% darker
                    └── subtle dark vertical scrim (14% → 5% → 26%)
```

### Files

- `app/src/main/java/com/hamzah/blaze/util/AmbientBackdrop.kt`
  - `AmbientSnapshot`: tiny sampled frame plus a one-colour palette; the UI
    only reads that single representative colour.
  - `AmbientFrameSampler`: owns one `MediaMetadataRetriever`, samples a
    low-resolution frame at the current playback position on an IO thread,
    releases the retriever when the player stops. Uses
    `getScaledFrameAtTime(OPTION_CLOSEST_SYNC)` on API 27+ with a
    `getFrameAtTime` + downscale fallback for API 24-26. When Android's
    retriever cannot decode the video (for example AV1 on the Huawei INE-LX1r),
    it falls back to NextLib's software FFmpeg/dav1d `MediaThumbnailRetriever`
    so the colour still follows the playing scene.
  - `AmbientImages.load`: loads a local thumbnail/cover as a 96 px snapshot for
    audio and as an instant colour source before the first video frame.
  - `AmbientBackdrop`: the composable that animates the common/average colour
    and spreads it as one soft radial glow with a subtle top/bottom scrim. It
    draws no bitmap, so the background contains no picture details or shapes.
- `app/src/main/java/com/hamzah/blaze/ui/PlayerScreen.kt`
  - Video player hosts a Media3 `PlayerView` with `surface_type="surface_view"`
    and feeds `AmbientBackdrop` with live samples from the local file.
  - Sampling happens on `Dispatchers.IO`; the loop stops when ambient mode is
    disabled, in picture-in-picture, or when the screen is destroyed.
- `app/src/main/java/com/hamzah/blaze/ui/AudioPlayerScreen.kt`
  - Audio uses the cover art's common/average colour for the same single-colour
    bias light behind the Material 3 player surfaces.
- `app/src/main/java/com/hamzah/blaze/util/AmbientMode.kt`
  - Device gate: not low-RAM, memory class >= 192 MB, total RAM >= 3 GB,
    >= 4 cores, OpenGL ES 3.0+, and battery saver off.

### Why SurfaceView and file sampling

The earlier implementation used `TextureView` and called
`TextureView.getBitmap(24, 24)` every 50 ms to capture the video. That tied
display playback to TextureView, which is known to show a black picture with
audio on some Huawei/HiSilicon decoders, and it read back pixels from the GPU
on the UI thread tens of times per second.

The current implementation decouples the two:

- `PlayerView` uses a `SurfaceView` (the robust default for video).
- Ambient colours come from a separate low-resolution decode of the local
  file roughly every 1.8 s while playing. It never touches the playback surface.
- ExoPlayer uses `NextRenderersFactory` (NextLib FFmpeg/dav1d) with extension
  renderers at normal priority plus hardware decoder fallback. Phones without
  an AV1 decoder, such as the Huawei INE-LX1r on Android 9, decode AV1 in
  software instead of playing audio over a black screen.

### Low-end and fallback behaviour

- If a device fails `AmbientMode.isEnabled` (low RAM, old GPU, battery saver)
  the background stays a flat dark colour and no sampling loop runs.
- If both the Android and NextLib frame retrievers fail, Blaze keeps the
  thumbnail/cover's common/average colour, then the supplied palette, then a
  dark neutral tone. Playback is never blocked.
- In picture-in-picture, sampling is paused and only playback continues.

### Tuning constants

| Constant | Value | Where |
| --- | --- | --- |
| Sample resolution | 48 x 27 | `AmbientFrameSampler` |
| Sample interval while playing | 1800 ms, polled every 250 ms | `PlayerScreen` |
| Sample interval paused / seeking | 1200 ms on position change | `PlayerScreen` |
| Colour transition | 1100 ms | `AmbientBackdrop` |
| Centre lift / edge darken | +8% white / 22% black | `AmbientBackdrop` |
| Scrim alpha (top / middle / bottom) | 0.14 / 0.05 / 0.26 | `AmbientBackdrop` |
| Saturation / brightness | 1.45x / 1.06x | `enhanceForAmbient` |
| Colour source | 16-level/channel RGB histogram; most common if share >= 35%, else average | `extractPalette` |
| Unsupported codec sampling | NextLib `MediaThumbnailRetriever` (FFmpeg/dav1d) fallback | `AmbientFrameSampler` |

### Known differences from YouTube

- Blaze spreads one common/average colour like a TV bias light, not YouTube's
  blurred/stretched picture-like glow.
- Sampling snaps to sync frames (`OPTION_CLOSEST_SYNC`) for speed; it does not
  decode every frame or use storyboard assets.
- Low-end devices disable ambient mode instead of using YouTube's Kelvin
  neutral palette.
- There is no per-user "Ambient mode" switch yet; the device capability gate
  and battery saver control it.
- Colour updates step every ~1.8 s rather than following every scene cut.

## 3. Sources

- YouTube Blog, *Ready for our close up: An updated look and feel for YouTube*
  (Oct 24, 2022): https://blog.youtube/news-and-events/an-updated-look-and-feel-for-youtube
- YouTube Blog, *Decoding YouTube's new design language* (Nov 28, 2022):
  https://blog.youtube/inside-youtube/youtube-ambient-color-mode-visual-language-redesign
- YouTube Help, *Watch YouTube in ambient mode*:
  https://support.google.com/youtube/answer/12827017
- Smashing Magazine, *Recreating YouTube's Ambient Mode Glow Effect*
  (Jul 24, 2023):
  https://www.smashingmagazine.com/2023/07/recreating-youtube-ambient-mode-glow-effect
- Baidu Geek / InfoQ, *播放器视频后处理实践（二）氛围模式* (Dec 16, 2025):
  https://xie.infoq.cn/article/7af6f8e7e0e1276075e09fbf1
- Android Police, *YouTube's controversial glow effect is spreading to
  fullscreen view* (Oct 12, 2023):
  https://www.androidpolice.com/youtubes-glow-effect-spreading-to-fullscreen-view
- Bishal Pahari, *Recreating Ambient Mode from YouTube Videos* (Mar 1, 2025):
  https://dev.to/bishalpahari/recreating-ambient-mode-from-youtube-videos-5f75
