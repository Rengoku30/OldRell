# OldRell

A vintage film camera for Android. The live viewfinder shows the film look while you shoot, and each photo can come out as a physical print: an instant card, a 35mm strip, a deckle-edge print and more.

## Features

- **17 film looks** in a swipeable bar (GOLDEN 200, MONO 400, SEPIA 1950, REDSCALE, DIGICAM 03, VHS, 8MM FILM and others), plus your own `.cube` LUTs through IMPORT. Use **✎ ARRANGE** to hide looks and change their order.
- **18 print frames**: square, mini and wide instant cards; 35mm strip and negatives; 120 square; deckle 1950; lab print; slide mount; digicam screen; cabinet card; tintype; mounted, gallery-gold and scrapbook prints.
- **Film character**: grain, halation, vignette, light leaks, an AGE slider (yellowing, creases, dust) and date stamps.
- **Modes**: photo, double exposure, half-frame, photo booth strip and video.
- **Camera controls**: flash, timer, grid, level, 1x/2x and pinch zoom, tap to focus, front and back cameras.
- **Roll mode**: 24 or 36 shots, developed instantly, when the roll ends, or after an hour.
- **Gallery**: select all, share or delete several items at once, contact sheets, print backs and a "table" mockup.

Rendering runs on the GPU: the preview through OpenGL ES 2 shaders, and full-size photos through an offscreen pass rendered in strips to keep memory low.

## Install

Download `app-release.apk` from the [latest release](../../releases/latest) and open it on your phone. Android asks you to allow installs from that source. It needs Android 11 (API 30) or newer.

The APK is signed with a debug key, so it's for sideloading only, not the Play Store.

## Build

You need JDK 17 and the Android SDK (platform 36).

```sh
./gradlew testDebugUnitTest   # unit tests
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
adb install -r app/build/outputs/apk/release/app-release.apk
```

On Windows, use `gradlew.bat`. Create `local.properties` with `sdk.dir=<path to your Android SDK>` if Gradle can't find it.

## Project layout

| File | What it does |
|---|---|
| `MainActivity.kt` | Camera screen: CameraX setup, controls, looks bar, capture |
| `FilmRenderer.kt`, `Shader.kt` | Live preview and the film shader |
| `GlProcessor.kt` | Full-size photo processing on the GPU |
| `Looks.kt` | Look definitions and LUT loading |
| `Prints.kt` | Print frames, aging and contact sheets |
| `Darkroom.kt` | Saving to MediaStore and delayed developing |
| `GalleryActivity.kt` | Built-in gallery |
| `VideoRecorder.kt` | Filtered video with sound |
| `Settings.kt` | Saved preferences |

`docs/ROADMAP.md` lists planned and finished features; `docs/PERF.md` has performance measurements.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md).

## License

[MIT](LICENSE)
