# CrossDrop promo v5: vertical Reel of the REAL apps (no animation, no voice)

12.5 s, 1080x1920, 60 fps. Made 2026-11-29 after the v4 Reel (animated mock-up + AI voice) did no better than v3 on
TikTok: average watch 2.9 s, most viewers gone at 0:01. Both animated reels lost people in the first second whatever
the edit, so this one changes the format: a screen recording of the real Android app sending four photos to the real
Mac app, both screens on one frame, plain bold text, music + clicks only.

Output: `../crossdrop-reel-v5.mp4` (no captions file: nothing is spoken).

Shape: "Android → Mac / photos in seconds. no cable." on the first frame over the phone's radar; steps 1-2-3 in a pill
(tap your Mac, pick photos, Done) with tap marks; after Done the phone steps aside and the Mac window comes in; the
transfer runs in real time on both ("Delivered" on both within 0.04 s); the four received files fan out of the Mac;
brand card (Free on Android · iPhone · Mac · Windows · Linux).

## How it was recorded (no personal data on screen)

- Phone: a throwaway AVD (`CD_Demo_Phone`, android-36.1 google_apis arm64, no Google account), debug APK, device name
  "Pixel 9 Pro", System UI demo mode (9:41, full battery, no SIM), `show_touches`, dark mode (switch it BEFORE opening the
  picker: it recreates the activity and the pick is lost). Gallery = 12 photos from picsum.photos (Unsplash licence).
- Mac: `./gradlew :desktop:run` with `JAVA_TOOL_OPTIONS="-Dcrossdrop.home=<dir> -Dcrossdrop.inbox=<dir>"`, a fresh profile
  named "MacBook Pro" (`settings.properties`: `device_name`, `welcome_seen=true`).
- Both hold the same made-up pairing (`pairings.json`, `accept: true`), so the Mac takes the photos without a prompt.
- The emulator sees the Mac's mDNS by itself. The Mac can't reach the emulator, so `adb forward tcp:<phone port>` plus
  `crossdrop-cli announce --to 127.0.0.1:<mac port> --port <phone port> --name "Pixel 9 Pro"` every 15 s put the phone on its radar.
- Mac window: `tools/winrec.swift` (ScreenCaptureKit, one window by id, records it even when other windows cover it;
  `screencapture -v -l` hangs and `-R` films whatever is on top). `tools/winid.swift` lists window ids.
- Phone: `adb shell screenrecord --size 1080x2410`. The emulator's photo picker needs ~4 s to open: wait, then cut.
- Raw takes: `raw/` (phone-take2.mp4, mac-take2.mov, events). Frames: `media/phone` (2.5 s + k/60), `media/mac` (18.5 s + k/60),
  `media/photos` = the four files exactly as the Mac received them.

## Edit and render

`js/timeline.js` `CUT` maps video time to recording time (the picker's load and the idle waits are cut, the photo picks
run 1.6x, connecting 1.5x, the transfer itself real time). `index.html` lays out and animates; `js/music.js` is the v4
soundtrack engine with a 6-bar arrangement; cues in `CUES`.

```sh
node render.mjs preview 0 4.92 7.9 9.2 11      # -> out/preview/
node render.mjs audio                          # -> out/mix.wav
node render.mjs video --workers 6 --crf 16     # -> out/video.mp4
ffmpeg -i out/video.mp4 -i out/mix.wav -map 0:v -map 1:a -c:v libx264 -preset slow -crf 18 -pix_fmt yuv420p \
  -c:a aac -b:a 256k -movflags +faststart -shortest ../crossdrop-reel-v5.mp4
```
