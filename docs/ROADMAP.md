# OldRell feature roadmap

Status on 2026-12-08: v1 ships 9 film looks (live shader preview equals the saved photo), shutter, front/back flip, date stamp and last-shot thumbnail.

The goal of the next versions is to make a photo look like a **physical object**, not only a colour filter: the print, its border, the film it was shot on, and the wear it picked up over the years.

## Research

| Source | What it does well | Licence, and what we may take |
|---|---|---|
| [PhotonCam](https://github.com/cinethe-zs/photoncam) | 3D LUT film stocks (`.cube`), per-shot grain, a detailed date-imprint system (LED 7-segment font, glow, blur, position), level/grid overlays, roll counter (36 exp.), background "developing" via WorkManager | GPL-3.0. Ideas only: copying code would make OldRell GPL. |
| [RetroCam](https://github.com/Pilate24/RetroCam) | One shader for preview, capture and video. A separate **OverlayCompositor** for things that change the frame's *shape* (aspect crop, instant border, date stamp). A 4-shot photobooth strip with paper themes, header, frame numbers and barcode. Double exposure via screen blend `A+B-A*B`. Camera-body skins. | No licence (all rights reserved). Ideas only. |
| [DazzDroid](https://github.com/anthnyjhn/dazzdroid) | "Darkroom" print finishing: instant cards with real border ratios, a **35mm negative strip** (sprocket holes plus orange edge print: stock name, ▶ frame no., "12A"), a **120 rebate** (thick black border with a notch), half-frame diptych and 4-lens grid. The shader adds halation, bloom, chromatic aberration, split toning, dust, gate weave and VHS. Cameras are presets in JSON. | No licence (all rights reserved). Ideas only. It is also modelled on a commercial app, which is one more reason not to borrow from it. |
| Print history ([histclo snapshot edges](https://histclo.com/photo/snap/tc/tcb/stcb-edge.html), [deckle edge](https://en.wikipedia.org/wiki/Deckle_edge), [scalloped border patent](https://patents.google.com/patent/US152713), [dating old photos](https://everpresent.com/?p=15782)) | Borderless postcard-back snapshots came before white borders. White borders were common by the 1920s. Decorative borders appear in the 1930s and scalloped/deckle-edge B&W prints in the 1940s-50s; Kodak sold deckle trimmers. Dates are approximate. | Public facts. |
| Pinterest (8 searches through the user's signed-in Brave, 2026-12-08) | See "What Pinterest shows" below. | Inspiration only. Pins are other people's designs: copy no artwork, take only the general styles. |

### What Pinterest shows
Searches: vintage photo frame border, 35mm film strip sprocket, scalloped/deckle old photo, instant photo handwritten, vintage photo booth strip, worn photo texture, slide mount / contact sheet, Y2K digicam date stamp.

- **35mm strips are the most common style by far:** black negative or positive strips with sprocket holes on both edges, frame numbers ("01", "1A", "22A"), stock-name edge text, multi-frame contact sheets on a black background, strips held by masking tape, torn strip ends, curved or wavy strips.
- **Photobooth strips:** 3-4 B&W frames stacked vertically, film-edge sprockets on the strip sides, names and date printed at the bottom, ticket-stub variants.
- **Instant cards:** a thick bottom margin carrying a **handwritten caption** ("love yourself", dates), cards on coloured paper or tape, gift-card layouts.
- **Old prints:** scalloped white borders on sepia portraits, **crease and crack networks** across the image, blank yellowed/stained paper, small prints mounted on dark card or velvet.
- **Wear overlays:** dust, scratches and grain textures on black or white (used as a screen or multiply layer).
- **Digicam aesthetic:** orange 7-segment date in the corner ("24 11 28", "09-24-'04"), and the photo shown **on the camera's rear LCD** with its UI around it (battery, "101/109" shot counter, time, BACK/NEXT, DISPLAY).
- **Scrapbook / collage pages:** torn paper, washi tape, tickets, stamps, film-strip pieces, dried flowers and handwritten notes around a photo window. Ornate gilded museum frames, damask/wallpaper backdrops and crumpled paper also appear.

**Key technical lesson (RetroCam and DazzDroid agree):** a shader writes a fixed-size image, but a border makes the photo *bigger*. Physical effects therefore form a separate **print stage** after the shader:

`camera → film shader (colour, grain, halation, leaks) → print stage (crop → border/card → edge print → paper texture → wear) → save`

The live viewfinder shows the same border as an overlay around the preview, so what you see is still what you get.

**IP rule for OldRell:** physical *formats* (instant card proportions, sprocket holes, deckle edges) are generic and fine to reproduce. Brand names, logos and trademarked edge text (Polaroid, Instax, Kodak, Fuji and so on) and copies of other apps' camera lists are not. Use original names such as "SQUARE INSTANT" or "MINI INSTANT", and invent the edge-print text.

## Feature list

Priority: **P1** next, **P2** after that, **P3** nice to have. Effort: S (under a day), M (1-3 days), L (more than 3 days).

### A. Physical prints and frames (the main ask)
| # | Feature | Details | Pri | Effort |
|---|---|---|---|---|
| A1 | Print-stage engine | Canvas compositor after the shader: crop to frame aspect, place on card/strip, then texture and wear. Frame data lives in a data table like `LOOKS`. Viewfinder overlay shows the frame live. | P1 | M |
| A2 | Square instant card | Off-white card (about #F4F1EA). Real proportions: card 88×107 mm, picture 79×79 mm, thin top/sides, thick bottom strip. Faint paper grain and a slight shadow toward the bottom. | P1 | S |
| A3 | Mini instant card | Card 54×86 mm, picture 46×62 mm, rounded card corners. | P1 | S |
| A4 | Wide instant card | Card 108×86 mm, picture 99×62 mm (landscape). | P2 | S |
| A5 | Caption on instant cards | Your text in a marker-style handwriting font on the bottom strip, slight tilt, ink colours. | P1 | S |
| A6 | 35mm negative strip | 24×36 frame on 35 mm film with sprocket holes along both edges (8 per frame). Amber edge print with an invented stock name, ▶ frame number, "12A"-style marks and a fake barcode. Orange-base colour negative variant (inverted colours) and clear-base B&W variant. | P1 | M |
| A7 | Contact sheet | 3-6 recent shots as strips on photo paper, with frame numbers and grease-pencil circle/cross marks on a "pick". | P2 | M |
| A8 | 120 medium-format print | Square 6×6, thick black "filed carrier" border with a ragged inner edge, notch, edge print. | P2 | S |
| A9 | Deckle / scalloped 1950s print | White border with a scalloped (wavy) cut edge, B&W or sepia toning, slight curl shadow. | P1 | S |
| A10 | Classic lab print | Thin white border, glossy or matte texture option, date stamped on the back (shown as a "flip" in the viewer). | P2 | S |
| A11 | Slide mount | 35 mm slide in a 50×50 mm cardboard/plastic mount with a 24×36 window and a handwritten label strip. | P2 | S |
| A12 | Photobooth strip | Self-timer takes 4 shots in a vertical strip with an original header, paper themes (white, cream, black) and date. | P2 | M |
| A13 | Half-frame diptych | Two vertical half-frames side by side on one 35 mm frame. | P3 | S |
| A14 | Victorian cabinet card / tintype | Mounted on thick embossed card, or a dark metal plate with an oval brass mat. Sepia or collodion tone. | P3 | M |
| A15 | Wear and ageing layer | One "AGE" slider plus random per-shot seed. Yellowed paper, faded edges, corner wear, folds/creases, tape pieces, pin holes, stains, fingerprints, dust and scratches, silvering at the edges. Wear is drawn as procedural shapes, so no image assets are needed at first. | P1 | M |
| A16 | Film defects | Roll-start burn (orange/red edge flare on frame 1), random light-leak shape per shot, peel-apart chemical edges for instant cards, under/over-developed instant shots. | P2 | M |
| A18 | Digicam LCD frame | The photo shown on an (original-design) camera's rear screen with LCD UI: battery, shot counter "101/109", time, BACK/NEXT. The Y2K look Pinterest shows most. | P1 | S |
| A19 | Film-strip variants | Positive B&W strip, multi-strip contact sheet on black, masking-tape holder, torn end, wavy strip. Extends A6. | P2 | S |
| A20 | Crease and crack network | Fold lines and cracked-emulsion lines across the image (part of the AGE slider, A15). | P1 | S |
| A21 | Scrapbook page | Photo window on paper with torn edges, tape, ticket, stamp, film-strip piece and a handwritten note, all drawn procedurally. | P3 | M |
| A22 | Mounted / gallery frame | Small print on dark card or velvet; ornate gold museum frame. | P3 | M |
| A17 | "On the table" mockup | Share version that shows the print lying on wood or paper with a soft shadow and slight rotation. | P3 | S |

### B. Film look quality (shader)
| # | Feature | Pri | Effort |
|---|---|---|---|
| B1 | Halation: red-orange glow around bright lights, the cinema-film night look | P1 | S |
| B2 | Bloom and soft lens edges (blur and drop in sharpness toward the corners) | P2 | S |
| B3 | Chromatic aberration (colour fringes at the edges) | P2 | S |
| B4 | 3D LUT support (`.cube` loaded as a 3D/2D texture) for richer, more accurate film colour | P2 | M |
| B5 | Split toning (shadow and highlight tints), cross-process, infrared and redscale looks | P2 | S |
| B6 | Grain size control and luminance-shaped grain | P2 | S |
| B7 | Effect-intensity slider (0-100%) per look | P1 | S |
| B8 | 7-segment LED date font, position, colour and custom date | P2 | S |

### C. Camera controls
| # | Feature | Pri | Effort |
|---|---|---|---|
| C1 | Tap to focus and meter, plus exposure (EV) slider | P1 | S |
| C2 | Flash: rear torch/flash, and a warm full-screen flash for the front camera | P1 | S |
| C3 | Pinch zoom and lens switch (ultra-wide, main, 2×) | P1 | S |
| C4 | Self-timer (3 s / 10 s) and volume-button shutter | P1 | S |
| C5 | Aspect ratios 1:1, 3:2, 4:5, 16:9, set by the frame | P1 | S |
| C6 | Grid and level | P2 | S |
| C7 | Double exposure (screen blend with a ghost of shot 1 in the viewfinder) | P2 | M |
| C8 | Remember the last camera, look and frame between launches | P1 | S |

### D. Shooting experience
| # | Feature | Pri | Effort |
|---|---|---|---|
| D1 | Roll mode: 24/36 exposures, frame counter, optional "develop" wait before you can see the photos | P2 | M |
| D2 | Original camera-body skins (shutter, dials, sounds per camera) | P3 | L |
| D3 | Haptic film-advance after each shot | P3 | S |

### E. Gallery and import
| # | Feature | Pri | Effort |
|---|---|---|---|
| E1 | In-app gallery: grid, viewer, share, delete (to the system trash) | P2 | M |
| E2 | Import a photo and develop it with any look and frame | P2 | M |
| E3 | Save the clean original next to the styled photo (option) | P2 | S |

### F. Performance and robustness
| # | Feature | Pri | Effort |
|---|---|---|---|
| F1 | Second shared GL context for capture, so the preview never pauses during a shot | P1 | M |
| F2 | Save queue so you can shoot again before the last photo is written | P1 | S |
| F3 | Baseline profile for faster cold start | P2 | S |
| F4 | Benchmark each release on the Redmi Note 12 Pro+ (gfxinfo, memory, preview fps) and keep a budget: under 150 MB of memory, 30 fps preview | P1 | S |

### G. Video (later)
Filtered video recording, VHS/camcorder and 8 mm looks (tape wobble, scan lines, gate weave). P3, L.

## Suggested next release (v2: "Prints")
A1 print engine, A2 square instant, A3 mini instant, A5 caption, A6 35 mm strip, A9 deckle print, A15 ageing with A20 creases, A18 digicam LCD frame, B1 halation, B7 intensity, C1 to C5 and C8 camera basics, F1 and F2 for smooth capture.

## Build status (2026-12-08)

Every item A1 to A22, B1 to B8, C1 to C8, D1 to D3, E1 to E3, F1 to F4 and G is in the code. The release build succeeds (1.08 MB) and 7/7 unit tests pass. The phone disconnected during testing, so I tested on the Android 17 emulator (`Medium_Phone_API_37`) using its virtual camera, driving the app through adb and checking screenshots and the saved files.

| Item | Result |
|---|---|
| A1 print engine, viewfinder = saved print | ✅ all 18 frames: the viewfinder matched the saved print |
| A2–A4, A6, A8, A9, A11, A13, A14, A18, A19, A21, A22 frames | ✅ each saved and checked by eye (sheet of 18) |
| A5 caption | ✅ handwritten caption on the instant, cabinet, slide, mounted and scrapbook prints |
| A7 contact sheet | ✅ chosen in the gallery: 3 photos. The grease-pencil marks were later removed at the user's request (see the end of this file) |
| A10 print back | ✅ FLIP in the viewer |
| A12 photobooth | ✅ one press, 4 countdown shots, one strip with the date |
| A15/A20 ageing, creases, cracks | ✅ at AGE 60% |
| A16 film defects | ✅ roll-start burn, instant bleed and random leaks drawn. Fixed a bug where the instant bleed showed as grey ovals |
| A17 table mockup | ✅ saved as a `_TABLE` jpg |
| B1–B6 film looks | ✅ all 17 looks distinct in the preview. A LUT `.cube` imported and applied. Fixed a bug where the LUT name came from the file's internal ID |
| B7 intensity | ✅ 0% shows the clean image |
| B8 LED date stamp | ✅ on DIGICAM 03, DISPOSABLE and VHS |
| C1 tap to focus | ✅ ring drawn and the camera asked to focus. EV slider is in place but its effect wasn't measured |
| C2 flash | ✅ warm full-screen flash for the front camera (emulator). ✅ rear flash on the Redmi: CameraX ran the pre-flash and the flash driver logged `fgLampflashCond(1)` |
| C3 zoom and lenses | ✅ 1× and 2× on the Redmi (screenshots differ). ✅ pinch on the Redmi, using a two-finger gesture injected by a small test tool: zoom went 1.0 → 1.81 and the look stayed the same. Testing found and fixed two bugs: a pinch also counted as a look-changing swipe, and fast pinches barely zoomed because each step used the camera's lagging zoom value. ❌ ultra-wide is blocked by HyperOS: `vendor.camera.aux.packagelist` allows only 3 Xiaomi test apps to open camera 2. The app offers UW on phones that allow it |
| C4 timer and volume shutter | ✅ |
| C5 aspect ratio by frame | ✅ |
| C6 grid and level | ✅ |
| C7 double exposure | ✅ 2 shots made 1 file |
| C8 remembers settings | ✅ look, skin and roll kept after a force-stop |
| D1 roll and develop | ✅ 01/24 counter. "When roll ends" held the photo back (thumbnail showed DEVELOP 1). "Develop now" published it |
| D2 skins | ✅ TOY skin applied |
| D3 haptics | ✅ on the Redmi: `vibrator_manager` shows a 147 ms film-advance pattern from OldRell after each shot |
| E1 gallery | ✅ grid, viewer, share sheet, delete via the system confirmation |
| E2 import | ✅ picked a photo, developed it with the look and ageing |
| E3 save original | ✅ `_ORIG` saved in Pictures/OldRell/Originals |
| F1/F2 smooth capture, save queue | ✅ 3 shots in about 1 s, all 3 saved. The processor now renders in strips and releases its GPU context 10 s after the last shot |
| F3 baseline profile | ✅ `assets/dexopt/baseline.prof` is in the app |
| F4 benchmark | ✅ speed on the Redmi: 29.8–30.2 fps preview, 0.16–2.35% jank, no gaps over 50 ms. ⚠️ idle memory after the routine is 132–160 MB depending on the run, so the 150 MB budget isn't reliably met. Four memory fixes are in. The latest one (one overlay at a time) is installed but not measured. See `docs/PERF.md` |
| G video | ✅ H.264 1080×1440 and AAC, 6.9 s. Fixed a crash in audio recording |

Items not marked as tested on the Redmi were tested on the emulator. Frames, modes, gallery, import, LUT and settings haven't been re-checked on the phone. ⚠️ means only partly met. ❌ is blocked by the phone's software.

**Open:** measure idle memory on the installed build (F4).

## Added after the roadmap (2026-12-08, from the user)
| Change | Result on the Redmi |
|---|---|
| The camera's gallery thumbnail now shows the newest photo or video that still exists, re-checked every time you return to the camera. Before, a deleted photo kept showing. | ✅ after deleting every photo, the thumbnail is the empty tile |
| Gallery: SELECT shows a toolbar with **ALL/NONE**, **SHARE** (several items at once), **DELETE** (several items to the system trash) and **CONTACT SHEET** (2–12 photos; videos are skipped). Videos can now be selected too. | ✅ ALL → "2 SELECTED", NONE → 0, DELETE → system prompt "move 2 photos to bin?" → gallery shows 0 |
| Looks bar: **✎ ARRANGE** at the end opens "Arrange cameras". Tick which cameras show in the bar, move them with ▲▼, then SAVE, RESET or CANCEL. The arrangement is remembered, and new LUT looks go at the end. At least one camera must stay visible. | ✅ moved GOLDEN 200 to the top and hid CLEAN: the bar started with GOLDEN 200. RESET restored the default order |
| Contact sheet: the automatic red grease-pencil marks are removed, at the user's request. They always circled the first photo and crossed out the last, whatever was actually chosen. The sheet now shows the film strips, frame numbers and edge print only. | built, 7/7 tests pass, installed |
