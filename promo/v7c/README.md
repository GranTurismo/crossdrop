# CrossDrop promo v7: a "filmed" Reel (3D set in Blender, the real app on both screens)

9.6 s, 1080x1920, 60 fps, loops. Made 2026-11-30.

## Why this shape

Four reels, same result on TikTok: most viewers gone at 0:01 (avg watch v3 3.3 s, v4 2.9 s, v5 2.05 s). The edits and the
hook wording changed each time ("Still emailing files to yourself?" was already v4's hook, so a v6 with that question on
v5's footage would have re-run a failed test; it was rendered and dropped). What never changed was the look: a flat phone
mock-up on a dark background with a title, which reads as an ad before a word is read. v7 changes the look:

- **A scene, not a mock-up**: a desk, a laptop, a phone on a stand, daylight, a blurred room behind, a moving camera with
  depth of field. The user can't film ("not good with filming cinematic videos"), so the set is built and shot in Blender.
- **The result first**: frame 0 is four photos in the air between the phone and the laptop. They land, the Mac says
  "Delivered", then the camera swings down to the phone for the three taps.
- **A loop**: no logo card. The video ends as the photos leave the phone, which is where it starts. The name and the
  platforms are shown while the camera pulls back (7.8-9.3 s).
- **Almost no text to read** (works without English): "Android → Mac / No cable. No cloud. Just Wi-Fi.", three step labels.

Both screens show the real apps: v5's screen recordings (`../v5s/raw`), same cut-down as v5 (picker load cut, picks 1.6x).
The flying photo cards are the four files the Mac actually received. Nothing is AI-generated footage or voice; the set is
CGI (say so if a platform asks about realistic synthetic scenes).

## Pipeline

1. `js/timeline.js`: the clock (video time -> recording time, events, sound cues). 125 BPM, 5 bars = 9.6 s.
2. `node render.mjs screens` -> `out/screens/{phone,mac}/NNNN.jpg`: what each display shows on every frame
   (`screens.html`: time remap, tap marks, the laptop's wallpaper + app window). Phone frames come from `media/phoneHD`
   (1080x2410, re-extracted from the raw take), Mac from `media/mac` (v5's) and `media/macIdle` (idle radar).
3. `scene.py` (Blender 5.2, EEVEE): builds the whole set from code and renders `out/frames/NNNN.jpg`. No keyframes:
   `apply(t)` poses camera, cards and screen textures for time t. HDRI + wood are CC0 from Poly Haven (`assets/`).
4. `index.html`: the text layer over the 3D frames (+ a vertical smear during the camera swing, since EEVEE renders
   without motion blur here). `node render.mjs video` -> `out/video.mp4`.
5. `node render.mjs audio` -> `out/mix.wav` (v4/v5 music engine, 5-bar loop; the tail is folded back onto the start).

```sh
node -e "const fs=require('fs');const m={};new Function('module',fs.readFileSync('js/timeline.js','utf8'))(m);const T=m.exports;fs.writeFileSync('out/timeline.json',JSON.stringify({FPS:T.FPS,DURATION:T.DURATION,CUT:T.CUT,EV:T.EV}))"
node render.mjs screens --workers 5
B=/Applications/Blender.app/Contents/MacOS/Blender
$B -b --factory-startup -P scene.py -- --frames 0,60,330 --scale 50 --samples 16 --out out/test    # stills to look at
for k in 0 1 2; do $B -b --factory-startup -P scene.py -- --range $k 576 --step 3 --out out/frames & done; wait   # ~16 min on an M5
node render.mjs audio
node render.mjs video --workers 6 --crf 16
ffmpeg -i out/video.mp4 -i out/mix.wav -map 0:v -map 1:a -c:v libx264 -preset slow -crf 18 -pix_fmt yuv420p \
  -c:a aac -b:a 256k -movflags +faststart -shortest ../crossdrop-reel-v7.mp4
```

Things that mattered: the view transform is "Khronos PBR Neutral" (AgX greyed out the app's mint and the photos); the key
light sits behind-left so shadows fall toward the camera; the front fill has `specular_factor = 0` and the displays a low
specular level, or the room shows as a grey patch across the dark UI; the cards are mostly self-lit so the key can't wash
them out; `scene.py` options (`--hdri`, `--key`, `--hdri_strength`, `--view`) are for trying looks on stills.

TikTok's own buttons cover the bottom ~350 px and the right edge: the camera follows the taps down the phone so "Done"
stays above that, and all text sits in the top third.
