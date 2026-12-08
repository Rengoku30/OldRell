# Contributing to OldRell

Thanks for helping. Bug reports, new looks, new print frames and fixes are all welcome.

## Before you start

- For anything bigger than a small fix, open an issue first so we can agree on the approach.
- Check `docs/ROADMAP.md`: the feature may already be planned, with notes on how.

## Workflow

1. Fork the repo and create a branch from `main`, for example `fix/gallery-thumbnail` or `feat/new-look`.
2. Make your change. Keep the diff focused: no unrelated renames or reformatting.
3. Run the checks:
   ```sh
   ./gradlew testDebugUnitTest assembleRelease
   ```
4. Try it on a real phone if you can (`adb install -r app/build/outputs/apk/release/app-release.apk`), and say in the PR which phone and Android version you used.
5. Open a pull request and fill in the template. CI must pass before merging.

## Code style

- Kotlin, official style (`kotlin.code.style=official`).
- No new dependency if the Android SDK, AndroidX or an existing library already does the job.
- Heavy work (decoding, processing, saving) stays off the main thread.
- Free large bitmaps and GL resources when you're done with them: memory is tight on camera apps.
- Add or update a unit test in `app/src/test` when you change logic that can be tested without a device.

## Looks, frames and artwork

- **Original names only.** No film brands, camera brands or trademarks (write "SQUARE INSTANT", not a brand name).
- **No copied code or assets.** Other camera apps can inspire ideas, but don't copy their code, LUTs, textures or artwork. GPL code can't be merged into this MIT project.
- Frames and textures are drawn in code (`Prints.kt`). If you add an image asset, you must have made it yourself or it must be public domain / CC0; say which in the PR.

## Reporting bugs

Use the bug report template. Include the phone model, Android version, steps to reproduce, and a screenshot or `adb logcat` output if the app crashed.

## License

By contributing, you agree that your contributions are licensed under the MIT License.
