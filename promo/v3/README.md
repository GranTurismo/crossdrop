# CrossDrop promo v3

76-second 1080p60 promo in the app's "Sonar" design (ink, one mint accent, glass), rendered
frame by frame from HTML (no screen recording) with an original soundtrack synthesized in Web
Audio and a Chatterbox voice-over. Output: `../crossdrop-promo-v3.mp4` plus `.srt` captions.
Without `js/vo.js` the page renders a music-only cut with on-screen copy instead.

## Layout

- `js/timeline.js` — single source of truth for timing: 120 BPM grid, scene windows (`SCN`),
  named moments (`EV`) and the sound-effect cue sheet (`CUES`). Visuals and audio both read it,
  so moving an event moves its sound too.
- `js/core.js` — easing, springs, keyframes (`kf`), DOM helpers, scene/layer registry, `seek(t)`.
  Every frame is a pure function of `t`, so workers can render chunks in any order.
- `js/draw.js` — canvas renderers: the radar (same geometry as `RadarCanvas.kt`), the transfer
  ring, the brand mark, the ink-and-mint stage, film grain, particles, shockwaves, QR. `IP` holds
  the app's stroke-icon path data (from `ui/CdIcons.kt`) for both canvas and DOM.
- `js/ui.js` — device mockups (Android, iPhone, MacBook, Windows laptop) and the CrossDrop
  screens: radar tab with the floating pill nav, send sheet, transfer, incoming offer, "Send to
  anyone", Wireless Drive, and the `share.html` web client.
- `js/screens.js` — what each device's screen shows at time `t`.
- `js/scenes1-3.js` — the eleven scenes (hook, logo, platforms, radar, send, crypto, delta,
  anyone, drive, pillars, outro) plus finishing layers (vignette, grain, flash, fade).
- `js/music.js` — arrangement (I–V–vi–IV in E, 120 BPM), instruments, SFX, tape-stop, voice bus
  (per-voice EQ + compression), ducking under speech, limiter.
- `vo/` — voice-over: `script.json` (lines + target times), `generate_chatterbox.py` (several
  Chatterbox takes per line, Whisper check + word timings, picks the take that fits its slot),
  `place.py` (aligns each line's first/anchor word to its target time and writes `js/vo.js` +
  `captions.srt`). `js/vo.js` also drives word-synced visuals (platform labels, "No pairing…"
  chips, outro names).

## Voice-over

Needs a Python 3.11 venv with `chatterbox-tts mlx-whisper soundfile numpy "setuptools<81"` and
`ffmpeg` on the PATH. Chatterbox has no speed control, so each line is synthesized several times
with different seeds/styles and the best-fitting clean take wins (stretched at most 12 %).

```sh
python vo/generate_chatterbox.py synth  --out /tmp/vo --n 6     # takes -> /tmp/vo/cand/<line>/
python vo/generate_chatterbox.py select --out /tmp/vo           # -> /tmp/vo/chatterbox/ + report.json
python vo/place.py /tmp/vo/chatterbox                           # -> js/vo.js, vo/chatterbox/
```

`select` prints `NO VALID TAKE` for a line when every take was misread or too long; add takes
with `synth --only <id> --seed0 200`.

## Render

```sh
npm install                                   # playwright-core + qrcode-generator
node render.mjs preview 12.5 27.4             # PNG stills -> out/preview/
node render.mjs audio                         # -> out/mix.wav (prints voice-over-vs-bed level per line)
node render.mjs video --workers 6 --crf 16    # -> out/video.mp4
ffmpeg -i out/video.mp4 -i out/mix.wav -map 0:v -map 1:a -c:v copy -c:a aac -b:a 256k \
  -movflags +faststart -shortest ../crossdrop-promo-v3.mp4
```
