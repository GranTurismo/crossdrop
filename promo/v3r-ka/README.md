# CrossDrop promo v3 — vertical Reel, Georgian (ქართული)

Georgian cut of the English Reel in `../v3r` (same Sonar visuals, same Web Audio score, Georgian
on-screen text and voice-over). 50.25 s, 1080x1920, 60 fps.

Output: `../crossdrop-reel-v3-ka.mp4` (+ `.srt`), 50.25 s, male Gemini voice. The first Microsoft-voice versions (robotic) are in `../ka-azure-robotic/`.

**Why it is 1.5x longer than the English reel.** Georgian speech runs ~35-60 % longer than the English lines at a
natural pace, and speeding a voice up is what makes it sound synthetic. So the whole timeline is stretched by
`SCALE = 1.5` (`js/timeline.js`): scenes and cues stay in the English 33.5 s "design time" (every number in
`scenes.js` is unchanged), `seek()` divides real time by SCALE, the music engine multiplies cue times by SCALE
(tempo 120 -> 80 BPM) and the voice-over is placed in real seconds. `render.mjs` and `vo/place.py` carry the same
constant — change all three together.

- `vo/script.json` — 14 lines in **design seconds** (`at`/`end`), `text` = caption, `say` = what the voice reads
  (brand names are written in Georgian letters so it pronounces them), optional `rate`, `anchor` word.
  Georgian is written directly, not translated word for word: "ერთმანეთს ვერ უგებენ" (can't understand each other)
  instead of "live in different worlds", "ანგარიშის გარეშე" (without an account) for "no accounts".
- `vo/generate_ka.py` — voices the script. Engine `edge` = Microsoft's `ka-GE-EkaNeural` / `ka-GE-GiorgiNeural`
  (`pip install edge-tts soundfile numpy`, no account; it uses the Edge read-aloud service, which is not an official
  API). Writes `<id>.wav` + `report.json` (audible on/off + word times). Another engine only has to write the same files.
- `vo/place.py <takes dir>` — places the clips (anchor word on its beat), writes `js/vo.js`, `vo/<voice>/` and
  `captions.srt`. Word-synced visuals (peers popping on the radar, platform names in the outro) read word **indexes**
  from `voWord()` in `timeline.js` because Georgian words inflect; if you reword `radar1` or `outro2`, update the
  indexes in `EV`.
- Georgian glyphs come from Noto Sans Georgian (OFL, `fonts/`), registered under the same family names as Sora /
  Inter / JetBrains Mono with a Georgian `unicode-range`, so no font stacks changed. Headings use looser tracking
  than the Latin tuning. The phone and desktop mock-ups stay English: that is the real app.

**Voice engines** (`vo/generate_ka.py`):
- `edge` — Microsoft `ka-GE-EkaNeural` / `GiorgiNeural` via `edge-tts`. Free, no key, robotic.
- `gemini` — Google Gemini TTS through an AI Studio key (`--key-file`). Georgian is a preview language. The delivery
  direction goes in as `--style-system` (as a text prefix the 3.x models read it aloud). The 3.x models add a click at
  the start and a ~90 ms white-noise burst at the end of every clip: `clean_wav()` removes both. Free tier: 3 requests/min
  and **10 requests/day per project per model**, so `--grouped` voices the `groups` in `script.json` (several lines per
  request) and `split_group()` cuts the take at the pauses between lines. A finished group take is kept
  (`_group_*.wav`) and re-split without calling the API; delete it to re-voice. Models change fast: list them with
  `GET /v1beta/models` and pass `--model`. Used: `gemini-3.1-flash-tts-preview`, voice `Achird` (the 3.8 model sounds
  better but its daily quota ran out). Gemini gives no word times, so `even_words()` estimates them from letter counts.

```sh
python vo/generate_ka.py gemini --grouped --model gemini-3.1-flash-tts-preview --voice Achird --style-system \
  --style "<delivery direction>" --key-file ~/.gemini_key.txt --out takes/achird
python vo/place.py takes/achird                                           # -> js/vo.js, vo/achird/, captions
node render.mjs audio                                                     # -> out/mix.wav
node render.mjs video --workers 6 --crf 16                                # -> out/video.mp4
ffmpeg -i out/video.mp4 -i out/mix.wav -map 0:v -map 1:a -c:v libx264 -preset slow -crf 18 -pix_fmt yuv420p \
  -c:a aac -b:a 256k -movflags +faststart -shortest ../crossdrop-reel-v3-ka.mp4
```
