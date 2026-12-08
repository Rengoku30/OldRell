# Performance (roadmap F4)

Budget: under 150 MB of memory (PSS) and a 30 fps preview on the Redmi Note 12 Pro+.

## v1 on the Redmi Note 12 Pro+ (measured earlier)
- Memory: 69–119 MB PSS.
- Frames: 0.5% jank.
- Preview: about 25 fps in dim light. The camera lowers its own frame rate when it's dark. No gaps over 50 ms.

## v2 on the emulator, 2026-12-08
Medium_Phone_API_37 (Android 17), `-gpu host`. This checks for leaks and regressions only; it is not a phone measurement.

Measured after about 40 photos, 18 frames, 4 modes, a video, 2 imports and a LUT import, followed by swiping the look strip and tapping to focus:
- Memory: **69 MB PSS** in total (Java heap 9 MB, native heap 48 MB). That's well under budget and shows no leak.
- `gfxinfo`: 460 frames, **1.96% jank**. Frame times: 17 ms at the 50th percentile, 18 ms at the 90th, 25 ms at the 99th.

## v2 on the Redmi Note 12 Pro+, 2026-12-08
HyperOS, Android 14, the 60 Hz screen setting the user chose. Routine (36–45 s, scripted over adb by `p_perf.py`): 6 swipes through looks, switching between 3 frames, 3 photos with the volume key, then 4 more swipes. Idle memory was sampled 15–60 s afterwards.

The memory fixes went in one at a time, so each round below was measured on a different build.

| Build | Preview | Jank | 99th pct | Memory during routine | Idle after routine |
|---|---|---|---|---|---|
| First v2 build | 30.2 fps | 1.96–2.35% | 21–29 ms | 244–248 MB | 154–171 MB |
| + idle release of the processor and strip rendering | 30.2 fps | 0.78% | 22 ms | 210 MB | 166–168 MB |
| + layer-free shutter flash | 29.8 fps | 0.16% | 10 ms | 210 MB | **132–136 MB** |
| + pinch fixes (final measured build) | 29.8 fps | 2.07% | 32 ms | 201 MB | **156–160 MB** |
| + one viewfinder overlay at a time (installed, **not measured**) | — | — | — | — | — |

Other results on every build: a fresh start uses 79–93 MB. No preview gaps over 50 ms. No crashes, including 30 quick look changes and pinch gestures. CPU and GPU at 60 °C, the same as the phone at idle.

**Result:** preview speed and smoothness meet the budget. **Idle memory does not reliably meet the 150 MB budget.** Two runs of the same routine on similar builds gave 132–136 MB and 156–160 MB. The difference is in graphics memory: GL mtrack was 38 MB in the first case and 66–71 MB in the second, which is the driver's pool and the screen's own drawing caches. The last change (one overlay at a time) targets the screen's image textures, which were 28 MB in the 156–160 MB run, but it hasn't been measured yet.

### What I changed for memory
- **Processor idle release** (`GlProcessor.kt`): the photo processor's GPU context and its 32 MB readback buffer are created on first use and released 10 s after the last shot (log `GlProcessor: idle: released GL context`). Native heap at idle went from 85 MB to 41–48 MB.
- **Strip rendering** (`GlProcessor.kt`): the processed photo is drawn in 256-row strips through a small framebuffer, so no full-size output texture (about 32 MB) is allocated. The shader only uses image coordinates, so there are no seams. On a 3264×2448 phone photo, strip boundaries averaged 1.07× the median column step.
- **Layer-free shutter flash** (`UiKit.kt` `FlashView`): fading the flash view had made Android create a 9.56 MB full-screen offscreen layer. The view now says it has no overlapping content, so no layer is created. Memory after 3 shots went from 134 to 119 MB.
- **Overlay freeing** (`MainActivity.kt`): only the current viewfinder overlay (about 6 MB, plus its GPU copy) is kept. The previous one is freed two drawn frames after the swap. 25 quick look changes gave no crash and no recycled-bitmap errors.

### What remains
- The Mali graphics driver keeps its pool after the first full-size photo, even after the context is destroyed, and the app can't free it. The 32 MB input texture is still needed, because the glow, blur and colour-fringe effects sample neighbouring pixels.
- **Next step:** re-measure the installed build with `p_perf.py` (two runs). If it's still over budget, look at the screen's purgeable caches and the input texture.
- It isn't a leak: there was no growth from 3 shots to 9. The phone has 8 GB of RAM.
