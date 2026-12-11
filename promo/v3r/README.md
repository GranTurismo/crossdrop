# CrossDrop promo v3 — vertical Reel

33.5 s, 1080x1920 (9:16), 60 fps cut of the Sonar-design film in `../v3`. Same engine (HTML rendered
frame by frame, Web Audio score, Chatterbox voice), re-laid out for Reels/Shorts/TikTok: text and key
UI stay inside y 270–1450 (the top ~14 % and bottom ~35 % are covered by the app UI).

Output: `../crossdrop-reel-v3.mp4` + `../crossdrop-reel-v3.srt`.

- `js/timeline.js` — 33.5 s timeline; bar grid shifted one beat so the logo impact (2.5 s) is a downbeat.
- `js/scenes.js` — the eight scenes (hook, logo, radar, send, crypto, anyone, pillars, outro) and actor tracks.
- `vo/script.json` — 14 lines placed on this timeline. The audio clips are the same Chatterbox takes as the
  film (`generate_chatterbox.py select` in `../v3/vo`); `python vo/place.py <takes>/chatterbox` writes
  `js/vo.js` + `vo/chatterbox/` + captions.
- Everything else (`ui.js`, `screens.js`, `draw.js`, `music.js`, `render.mjs`) is the film's code with the
  stage size and timings changed.

```sh
node render.mjs audio                          # -> out/mix.wav
node render.mjs video --workers 6 --crf 16     # -> out/video.mp4
ffmpeg -i out/video.mp4 -i out/mix.wav -map 0:v -map 1:a -c:v libx264 -preset slow -crf 18 -pix_fmt yuv420p \
  -c:a aac -b:a 256k -movflags +faststart -shortest ../crossdrop-reel-v3.mp4
```
