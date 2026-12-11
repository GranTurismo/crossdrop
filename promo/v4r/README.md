# CrossDrop promo v4 — vertical Reel, re-cut to open on the payoff

22 s, 1080x1920 (9:16), 60 fps. A re-cut of the v3 Reel (`../v3r`, 33.5 s) made after its first numbers
(2026-11-27, ~1.5 days after posting): TikTok 89 views, **average watch 3.2 s, most viewers gone at 0:02**,
0.7 % watched to the end; Facebook 1 view; YouTube Short 62. The v3 Reel spent its first 2.5 s on a
near-black screen, an abstract line ("Your devices live in different worlds") and a logo; the first real
transfer came at 12 s.

What changed, and why:

- **Frame 0 is the payoff**: photos already flying phone -> laptop, the speed counter running, and the
  headline on screen with no fade-in: "Still emailing files to yourself?" -> "CrossDrop sends them in
  seconds." The product name is said at 2 s.
- **No logo intro, no encryption scene, no fade to black** at either end (it loops).
- **22 s instead of 33.5 s**, cuts on the beat: hook 0-4, radar + tap + accept 4-9.5, the last photos
  landing ("Done.") 9.5-10.5, share to anyone by QR 10.5-13.5, no accounts / ads / tracking 13.5-17,
  outro 17-22.
- **Linux is named** (voice and outro text: Android, iPhone, Mac, Windows, Linux). The v3 Reel and film
  only said four platforms; the outro still shows four devices (there is no Linux laptop mock-up).
- The beat plays from the first frame (the v3 Reel built up to it).

Output: `../crossdrop-reel-v4.mp4` + `../crossdrop-reel-v4.srt`.

## How it is built

The scenes, device mock-ups and screens are the v3 Reel's code, untouched in their own time ("film
time"). `js/timeline.js` `CUT` lists which stretches of film time are shown, when, and how fast;
`seek()` in `js/core.js` maps the new timeline ("cut time") to film time. To re-order or trim, edit `CUT`
(keep cut points on beats, 0.5 s) and the bar lines `BARS`. Only three things are written in cut time:

- the opening headline (`hookText` layer in `js/scenes.js`; the devices sit at 0.86 scale under it,
  `hookFit`),
- the soundtrack (`js/music.js`: new 11-bar arrangement; sound effects are the film's, moved by
  `CUES` in `timeline.js`),
- the voice-over (`js/vo.js`, written by `vo/place_cut.mjs`).

Voice: the lines in `vo/script.json` (the hook, "Tap a device, pick your photos.", "And done.", the
platforms line) are new Chatterbox takes; the other seven lines are the v3 Reel's takes, moved with their moment (`vo/vo-v3r.js` is that reel's `js/vo.js`).

```sh
# voice (only when the hook lines change): Python 3.11 venv with
#   pip install chatterbox-tts mlx-whisper soundfile numpy "setuptools<81"
(cd vo && python generate_chatterbox.py synth --out takes --n 8 && python generate_chatterbox.py select --out takes)
node vo/place_cut.mjs                          # -> js/vo.js, vo/chatterbox/, captions.srt

node render.mjs preview 0 2.6 10.1 21.98       # single frames -> out/preview/
node render.mjs audio                          # -> out/mix.wav
node render.mjs video --workers 6 --crf 16     # -> out/video.mp4
ffmpeg -i out/video.mp4 -i out/mix.wav -map 0:v -map 1:a -c:v libx264 -preset slow -crf 18 -pix_fmt yuv420p \
  -c:a aac -b:a 256k -movflags +faststart -shortest ../crossdrop-reel-v4.mp4
cp vo/chatterbox/captions.srt ../crossdrop-reel-v4.srt
```

Keep text inside y 270–1450 (the apps' own UI covers the top ~14 % and bottom ~35 %).
