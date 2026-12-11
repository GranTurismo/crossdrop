# CrossDrop promo v6: v5 with a question as the hook

12.5 s, 1080x1920, 60 fps. Made 2026-11-30 after v5 (real-app screen recording) still lost most TikTok viewers at 0:01
(avg watch 2.05 s), although Facebook and YouTube showed it to more people than v3/v4.

**Only the opening changed**, so a better first second can be credited to it: v5's "Android → Mac / photos in seconds.
no cable." title becomes the question **"Still emailing photos to yourself?"** ("yourself?" in mint) with
"Android → Mac in seconds. No cable." under it; the step pill and the phone sit ~48 px lower to make room. Footage, cut,
music and everything after the split (5 s) are v5's (frames from 6 s on match v5 at ~50 dB PSNR, same -14.5 LUFS mix).

Output: `../crossdrop-reel-v6.mp4`.

`media`, `fonts`, `js` are symlinks to `../v5s` (recording, timeline, music); only `index.html` differs from v5's.
`out/mix.wav` is a copy of v5's mix (same timeline, so the same audio).

```sh
node render.mjs preview 0 0.65 4.93           # -> out/preview/
node render.mjs video --workers 6 --crf 16    # -> out/video.mp4 (~11 s)
ffmpeg -i out/video.mp4 -i out/mix.wav -map 0:v -map 1:a -c:v libx264 -preset slow -crf 18 -pix_fmt yuv420p \
  -c:a aac -b:a 256k -movflags +faststart -shortest ../crossdrop-reel-v6.mp4
```
