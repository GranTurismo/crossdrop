#!/usr/bin/env python3
"""Voice the Georgian reel script (vo/script.json) and write what place.py expects:

    python generate_ka.py edge --voice ka-GE-EkaNeural [--rate +0%] [--out takes/eka]
    python generate_ka.py gemini --voice Kore --key-file ~/path/to/key.txt [--style "Say warmly, like a friendly ad:"]
    python generate_ka.py elevenlabs --voice <voice_id>  (not wired yet)

Output dir gets <id>.wav (24 kHz mono) and report.json {id: {on, off, words:[{w,s,e}]}}.
`on`/`off` are the audible onset/offset (energy gate); words come from the engine's own word
boundaries when it has them (edge), otherwise from an even split by letter count.
"""
import argparse, asyncio, json, pathlib, subprocess, sys, tempfile
import numpy as np, soundfile as sf

HERE = pathlib.Path(__file__).parent
SR = 24000
SCALE = 1.5          # keep in sync with js/timeline.js


def to_wav(src, dst):
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', str(src), '-ac', '1', '-ar', str(SR), str(dst)], check=True)


def gate(a, thr_db=-42, pad=0.03):
    """First/last time the signal rises above thr_db relative to its peak."""
    env = np.abs(a)
    k = int(SR * 0.01)
    env = np.convolve(env, np.ones(k) / k, mode='same')
    peak = env.max() or 1.0
    idx = np.where(env > peak * 10 ** (thr_db / 20))[0]
    if len(idx) == 0:
        return 0.0, len(a) / SR
    return max(0.0, idx[0] / SR - pad), min(len(a) / SR, idx[-1] / SR + pad)


def clean_wav(path, floor_db=-50, merge=0.25, max_noise=0.2):
    """Remove the artifacts Gemini's newer TTS models add: a click at the very start and a ~90 ms burst of
    broadband noise at the very end (both sit in their own island, separated from the speech by silence).
    An edge island is dropped when it is shorter than `max_noise` s and noise-like (spectral flatness > 0.4)."""
    x, sr = sf.read(path, dtype='float32')
    k = int(sr * 0.01)
    env = np.convolve(np.abs(x), np.ones(k) / k, mode='same')
    act = 20 * np.log10(np.maximum(env, 1e-6)) > floor_db
    segs, i, n = [], 0, len(act)
    while i < n:
        if act[i]:
            j = i
            while j < n and act[j]:
                j += 1
            segs.append([i, j]); i = j
        else:
            i += 1
    merged = []
    for s in segs:
        if merged and (s[0] - merged[-1][1]) / sr < merge:
            merged[-1][1] = s[1]
        else:
            merged.append(s)

    def noisy(s):
        b = x[s[0]:s[1]]
        if len(b) < 64 or (s[1] - s[0]) / sr >= max_noise:
            return False
        sp = np.abs(np.fft.rfft(b * np.hanning(len(b)))) + 1e-9
        return float(np.exp(np.mean(np.log(sp))) / np.mean(sp)) > 0.4
    dropped = []
    while len(merged) > 1 and noisy(merged[-1]):
        dropped.append(('end', merged.pop()))
    while len(merged) > 1 and noisy(merged[0]):
        dropped.append(('start', merged.pop(0)))
    if not merged:
        return []
    a0 = max(0, merged[0][0] - int(0.05 * sr))
    a1 = min(n, merged[-1][1] + int(0.12 * sr))
    y = x[a0:a1].copy()
    f = int(0.008 * sr)
    y[:f] *= np.linspace(0, 1, f); y[-f:] *= np.linspace(1, 0, f)
    sf.write(path, y, sr)
    return [(w, round(s[0] / sr, 2), round((s[1] - s[0]) / sr, 2)) for w, s in dropped]


def split_group(x, weights, sr=SR, floor_db=-45, min_gap=0.10):
    """Split one long take into len(weights) pieces. Boundaries are the silences nearest to where each line should
    end if speech time were proportional to text length. Returns [(start_s, end_s)] of the speech of each piece."""
    k = int(sr * 0.01)
    db = 20 * np.log10(np.maximum(np.convolve(np.abs(x), np.ones(k) / k, mode='same'), 1e-6))
    act = np.where(db > floor_db)[0]
    s0, s1 = act[0], act[-1]
    gaps, i = [], s0
    while i < s1:
        if db[i] <= floor_db:
            j = i
            while j < s1 and db[j] <= floor_db:
                j += 1
            if (j - i) / sr >= min_gap:
                gaps.append((i, j))
            i = j
        else:
            i += 1
    # Choose all the line breaks together: the set of pauses that are long (a break between lines is a longer pause
    # than a comma inside one) and close to where each line should end if speech time were proportional to text length.
    import itertools
    tot = float(sum(weights))
    exp, acc = [], 0.0
    for w in weights[:-1]:
        acc += w
        exp.append(s0 + (s1 - s0) * acc / tot)
    best = None
    for combo in itertools.combinations(range(len(gaps)), len(exp)):
        score = sum((gaps[n][1] - gaps[n][0]) / sr - 0.25 * abs((gaps[n][0] + gaps[n][1]) / 2 - e) / sr for n, e in zip(combo, exp))
        if best is None or score > best[0]:
            best = (score, combo)
    if best is None:
        raise SystemExit('could not find enough pauses to split the take at')
    cuts = [gaps[n] for n in best[1]]
    out, start = [], s0
    for a, b in cuts:
        out.append((start / sr, a / sr)); start = b
    out.append((start / sr, s1 / sr))
    return out


async def edge_line(text, voice, rate, pitch, out_mp3):
    import edge_tts
    com = edge_tts.Communicate(text, voice, rate=rate, pitch=pitch, boundary='WordBoundary')
    words = []
    with open(out_mp3, 'wb') as f:
        async for ch in com.stream():
            if ch['type'] == 'audio':
                f.write(ch['data'])
            elif ch['type'] == 'WordBoundary':
                s = ch['offset'] / 1e7
                words.append({'w': ch['text'], 's': s, 'e': s + ch['duration'] / 1e7})
    return words


def even_words(text, on, off, x=None):
    """Word times when the engine gives none: split by letter count, then snap every boundary to the
    quietest point within +-0.12 s (the little gap between words), so word-synced visuals land close."""
    ws = text.split()
    n = sum(len(w) for w in ws) or 1
    bounds, acc = [on], 0
    for w in ws[:-1]:
        acc += len(w)
        b = on + (off - on) * acc / n
        if x is not None:
            k = int(SR * 0.02)
            env = np.convolve(np.abs(x), np.ones(k) / k, mode='same')
            i0, i1 = int((b - 0.12) * SR), int((b + 0.12) * SR)
            i0, i1 = max(0, i0), min(len(env), i1)
            if i1 > i0:
                b = (i0 + int(np.argmin(env[i0:i1]))) / SR
        bounds.append(b)
    bounds.append(off)
    return [{'w': w, 's': bounds[i], 'e': bounds[i + 1]} for i, w in enumerate(ws)]


def gemini_line(text, voice, key, style, model, out_wav, system=False):
    """Gemini TTS -> 24 kHz mono PCM. No word timings come back (see even_words)."""
    import base64, urllib.request, urllib.error
    body = {'contents': [{'parts': [{'text': (style + ' ' if style and not system else '') + text}]}],
            'generationConfig': {'responseModalities': ['AUDIO'],
                                 'speechConfig': {'voiceConfig': {'prebuiltVoiceConfig': {'voiceName': voice}}}}}
    req = urllib.request.Request(
        f'https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent',
        data=json.dumps(body).encode(), headers={'Content-Type': 'application/json', 'x-goog-api-key': key})
    if system and style:
        body['systemInstruction'] = {'parts': [{'text': style}]}
    import time
    for attempt in range(6):
        try:
            res = json.load(urllib.request.urlopen(req, timeout=120))
            break
        except urllib.error.HTTPError as e:
            msg = e.read().decode()
            if e.code in (429, 403) and 'PerDay' not in msg and attempt < 5:      # 429: free tier is 3 requests/minute; 403: Google sometimes flaps on new projects
                print('  (rate limit, waiting 25 s)', flush=True)
                time.sleep(25)
                continue
            raise SystemExit(f'Gemini said {e.code}: {msg[:300]}')
    time.sleep(21)       # stay under 3 requests/minute
    part = res['candidates'][0]['content']['parts'][0]['inlineData']
    pcm = np.frombuffer(base64.b64decode(part['data']), dtype='<i2').astype('float32') / 32768
    sf.write(out_wav, pcm, SR)       # Gemini TTS is 24 kHz 16-bit mono


def gemini_model(key):
    import urllib.request
    req = urllib.request.Request('https://generativelanguage.googleapis.com/v1beta/models?pageSize=200', headers={'x-goog-api-key': key})
    names = [m['name'].split('/')[-1] for m in json.load(urllib.request.urlopen(req, timeout=60)).get('models', [])]
    tts = sorted(n for n in names if 'tts' in n)
    if not tts:
        raise SystemExit('this key lists no TTS model')
    return next((n for n in tts if 'flash' in n), tts[0])


def grouped(a, out, report, rep_path):
    script = json.loads(pathlib.Path(a.script).read_text())
    by = {l['id']: l for l in script['lines']}
    key = pathlib.Path(a.key_file).expanduser().read_text().strip()
    model = a.model or gemini_model(key)
    print('model:', model)
    for ids in script['groups']:
        texts = [by[i].get('say', by[i]['text']) for i in ids]
        tmp = out / ('_group_' + '_'.join(ids) + '.wav')
        if not tmp.exists():          # a finished take is kept (free API quota is tiny): delete it to re-voice
            gemini_line('\n\n'.join(texts), a.voice, key, a.style, model, tmp, a.style_system)
            cut = clean_wav(tmp)
            if cut:
                print('  removed noise at', cut)
        x, _ = sf.read(tmp, dtype='float32')
        spans = split_group(x, [len(t_.replace(' ', '')) for t_ in texts])
        for lid, text, (s, e) in zip(ids, texts, spans):
            i0, i1 = max(0, int((s - 0.05) * SR)), min(len(x), int((e + 0.12) * SR))
            y = x[i0:i1].copy()
            f = int(0.008 * SR)
            y[:f] *= np.linspace(0, 1, f); y[-f:] *= np.linspace(1, 0, f)
            sf.write(out / f'{lid}.wav', y, SR)
            on, off = gate(y)
            report[lid] = {'on': round(on, 3), 'off': round(off, 3), 'dur': round(len(y) / SR, 3),
                           'words': [{'w': q['w'], 's': round(q['s'], 3), 'e': round(q['e'], 3)} for q in even_words(text, on, off, y)]}
            win = (by[lid]['end'] - by[lid]['at']) * SCALE
            print(f"{lid:7s} speech {off - on:5.2f}s  ({(off - on) / max(1, len(text.replace(' ', ''))) * 100:4.1f} s per 100 letters)  window {win:4.2f}s")
        rep_path.write_text(json.dumps(report, ensure_ascii=False, indent=1))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('engine', choices=['edge', 'gemini', 'elevenlabs'])
    ap.add_argument('--voice', required=True)
    ap.add_argument('--rate', default='+0%')
    ap.add_argument('--pitch', default='+0Hz')
    ap.add_argument('--out')
    ap.add_argument('--key-file')
    ap.add_argument('--style', default='')
    ap.add_argument('--model')
    ap.add_argument('--grouped', action='store_true', help='voice script.json "groups" in one request each (gemini only)')
    ap.add_argument('--clean-only', metavar='DIR', help='just clean the wavs in DIR (no synthesis) and exit')
    ap.add_argument('--style-system', action='store_true', help='send --style as a system instruction instead of a text prefix')
    ap.add_argument('--only', help='comma separated line ids')
    ap.add_argument('--script', default=str(HERE / 'script.json'))
    a = ap.parse_args()
    if a.clean_only:
        d = pathlib.Path(a.clean_only)
        lines = {l['id']: l for l in json.loads(pathlib.Path(a.script).read_text())['lines']}
        rp = d / 'report.json'
        rep_ = json.loads(rp.read_text()) if rp.exists() else {}
        for w in sorted(d.glob('*.wav')):
            print(w.name, clean_wav(w))
            if w.stem in lines:
                x, _ = sf.read(w, dtype='float32')
                on, off = gate(x)
                text = lines[w.stem].get('say', lines[w.stem]['text'])
                rep_[w.stem] = {'on': round(on, 3), 'off': round(off, 3), 'dur': round(len(x) / SR, 3),
                                'words': [{'w': q['w'], 's': round(q['s'], 3), 'e': round(q['e'], 3)} for q in even_words(text, on, off, x)]}
        rp.write_text(json.dumps(rep_, ensure_ascii=False, indent=1))
        return
    lines = json.loads(pathlib.Path(a.script).read_text())['lines']
    if a.only:
        keep = set(a.only.split(','))
        lines = [l for l in lines if l['id'] in keep]
    out = pathlib.Path(a.out or HERE / 'takes' / a.voice)
    out.mkdir(parents=True, exist_ok=True)
    rep_path = out / 'report.json'
    report = json.loads(rep_path.read_text()) if rep_path.exists() else {}
    tmp = pathlib.Path(tempfile.mkdtemp())
    key = model = None
    if a.grouped:
        return grouped(a, out, report, rep_path)
    if a.engine == 'gemini':
        key = pathlib.Path(a.key_file).expanduser().read_text().strip()
        model = a.model or gemini_model(key)
        print('model:', model)
    for l in lines:
        text = l.get('say', l['text'])
        mp3 = tmp / f"{l['id']}.mp3"
        wav = out / f"{l['id']}.wav"
        words = []
        if a.engine == 'edge':
            words = asyncio.run(edge_line(text, a.voice, l.get('rate', a.rate), a.pitch, mp3))
            to_wav(mp3, wav)
        elif a.engine == 'gemini':
            gemini_line(text, a.voice, key, a.style, model, wav, a.style_system)
            cut = clean_wav(wav)
            if cut:
                print(f"  {l['id']}: removed noise at", cut)
        else:
            raise SystemExit('elevenlabs engine is not wired yet')
        x, _ = sf.read(wav, dtype='float32')
        on, off = gate(x)
        if not words:
            words = even_words(text, on, off, x)
        report[l['id']] = {'on': round(on, 3), 'off': round(off, 3), 'dur': round(len(x) / SR, 3),
                           'words': [{'w': w['w'], 's': round(w['s'], 3), 'e': round(w['e'], 3)} for w in words]}
        win = (l['end'] - l['at']) * SCALE
        rep_path.write_text(json.dumps(report, ensure_ascii=False, indent=1))
        print(f"{l['id']:7s} speech {off - on:5.2f}s  window {win:4.2f}s  {'OVER by %.2f' % (off - on - win) if off - on > win else 'ok'}")
    rep_path.write_text(json.dumps(report, ensure_ascii=False, indent=1))


if __name__ == '__main__':
    main()
