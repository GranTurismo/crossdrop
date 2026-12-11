#!/usr/bin/env python3
"""Voice-over with Chatterbox TTS (Resemble AI), QA'd line by line with Whisper.

    python generate_chatterbox.py synth  --out takes [--only id,id] [--n 6] [--seed0 100]
    python generate_chatterbox.py select --out takes --voice chatterbox

`synth` writes several candidate takes per line (different seeds / expressiveness);
`select` transcribes every take (mlx-whisper, word timestamps), rejects any whose
words differ from the script or that cannot fit the line's slot, picks the best,
trims it, time-stretches (<= MAX_STRETCH) when a little long, and writes
<out>/<voice>/<id>.wav + report.json in the format place.py reads.
"""
import argparse, json, pathlib, re, subprocess, sys
import numpy as np, soundfile as sf

SR = 24000
HERE = pathlib.Path(__file__).parent
MAX_STRETCH = 1.12
# (exaggeration, cfg_weight): lower cfg = more deliberate pacing, higher exaggeration = more energy
STYLES = [(0.50, 0.50), (0.60, 0.45), (0.65, 0.40), (0.55, 0.55), (0.70, 0.50), (0.45, 0.60)]


def lines(only=None):
    ls = json.loads((HERE / 'script.json').read_text())['lines']
    if only:
        keep = set(only.split(','))
        ls = [l for l in ls if l['id'] in keep]
    return ls


def speech_bounds(a, win=0.01):
    n = int(win * SR)
    fr = np.array([np.sqrt(np.mean(a[i:i + n] ** 2) + 1e-12) for i in range(0, max(1, len(a) - n), n)])
    db = 20 * np.log10(fr + 1e-12)
    on = np.where(db > max(-42.0, db.max() - 38))[0]
    if not len(on):
        return 0.0, len(a) / SR
    return float(on[0] * win), float((on[-1] + 1) * win)


def norm(t):
    t = t.lower().replace('wi-fi', 'wifi').replace('wi fi', 'wifi').replace('end-to-end', 'end to end')
    t = t.replace('cross drop', 'crossdrop').replace('cross-drop', 'crossdrop').replace('i phone', 'iphone')
    return re.sub(r"[^a-z0-9' ]+", ' ', t).split()


def synth(a):
    import torch
    from chatterbox.tts import ChatterboxTTS
    dev = 'mps' if torch.backends.mps.is_available() else 'cpu'
    model = ChatterboxTTS.from_pretrained(device=dev)
    out = pathlib.Path(a.out)
    for line in lines(a.only):
        d = out / 'cand' / line['id']
        d.mkdir(parents=True, exist_ok=True)
        for k in range(a.n):
            seed = a.seed0 + k
            ex, cfg = STYLES[k % len(STYLES)]
            f = d / f'{seed}.wav'
            if f.exists():
                continue
            torch.manual_seed(seed)
            wav = model.generate(line['text'], exaggeration=ex, cfg_weight=cfg)
            x = wav.squeeze(0).cpu().numpy().astype(np.float32)
            sf.write(f, x, SR, subtype='FLOAT')
            (d / f'{seed}.json').write_text(json.dumps({'seed': seed, 'exaggeration': ex, 'cfg_weight': cfg}))
            print(f"{line['id']:7s} seed={seed} ex={ex} cfg={cfg} dur={len(x) / SR:.2f}s", flush=True)


def stretch(x, ratio):
    """Pitch-preserving speed-up by `ratio` (> 1 = faster) via ffmpeg atempo."""
    p = subprocess.run(['ffmpeg', '-v', 'error', '-f', 'f32le', '-ar', str(SR), '-ac', '1', '-i', '-',
                        '-af', f'atempo={ratio:.5f}', '-f', 'f32le', '-ar', str(SR), '-ac', '1', '-'],
                       input=x.astype(np.float32).tobytes(), capture_output=True, check=True)
    return np.frombuffer(p.stdout, dtype=np.float32).copy()


def select(a):
    import mlx_whisper
    out = pathlib.Path(a.out)
    dst = out / a.voice
    dst.mkdir(parents=True, exist_ok=True)
    report, summary, prev_end = {}, [], -1.0
    for line in lines(a.only):
        ref = norm(line['text'])
        anchor = line.get('anchor')
        slot = line['end'] - line['at']
        cands = []
        for f in sorted((out / 'cand' / line['id']).glob('*.wav')):
            x, sr = sf.read(f, dtype='float32')
            assert sr == SR
            on, off = speech_bounds(x)
            res = mlx_whisper.transcribe(str(f), path_or_hf_repo='mlx-community/whisper-large-v3-turbo', language='en',
                                         word_timestamps=True, initial_prompt='CrossDrop. Wi-Fi. iPhone.',
                                         condition_on_previous_text=False)
            words = [{'w': w['word'].strip(), 's': float(w['start']), 'e': float(w['end'])}
                     for s in res['segments'] for w in s.get('words', []) if re.search(r'\w', w['word'])]
            # Whisper splits hyphenated words ("Wi", "-Fi"): glue them back so one spoken word is one entry
            glued = []
            for w in words:
                if glued and (w['w'].startswith('-') or glued[-1]['w'].endswith('-')):
                    glued[-1]['w'] += w['w']; glued[-1]['e'] = w['e']
                else:
                    glued.append(w)
            words = glued
            ok_text = norm(res['text']) == ref and sum(len(norm(w['w'])) for w in words) == len(ref)
            meta = json.loads(f.with_suffix('.json').read_text())
            c = {'file': f, 'x': x, 'on': on, 'off': off, 'asr': res['text'].strip(), 'ok_text': ok_text, 'words': words, **meta}
            if ok_text:
                # trust the energy envelope over Whisper for the outer edges
                words[0]['s'] = max(on, min(words[0]['s'], words[0]['e'] - 0.05))
                words[-1]['e'] = off
                a_on = words[0]['s']
                if anchor:
                    hit = [w for w in words if norm(w['w']) == norm(anchor)]
                    a_on = hit[0]['s'] if hit else a_on
                c['a_on'] = a_on
                c['need'] = off - a_on                      # speech after the anchor must fit the slot
                c['ratio'] = max(1.0, c['need'] / (slot + 0.03))
                gaps = [words[i + 1]['s'] - words[i]['e'] for i in range(len(words) - 1)]
                c['max_gap'] = max(gaps) if gaps else 0.0
                c['tail'] = len(x) / SR - off               # junk after speech shows as a long "tail"
            cands.append(c)
        good = [c for c in cands if c['ok_text'] and c['ratio'] <= MAX_STRETCH and c['max_gap'] < 0.65]
        if not good:
            summary.append(f"{line['id']:7s} NO VALID TAKE of {len(cands)}: " + '; '.join(
                f"{c['seed']}:{'text' if not c['ok_text'] else 'long x%.2f' % c['ratio'] if c['ratio'] > MAX_STRETCH else 'gap'}[{c['asr']}]" for c in cands))
            continue
        med = float(np.median([c['need'] for c in good]))
        # prefer takes that need no stretching, then the most typical pace, then tighter phrasing
        good.sort(key=lambda c: (round(max(0.0, c['ratio'] - 1.0), 2), abs(c['need'] - med) + 0.5 * c['max_gap']))
        c = good[0]
        x, words, on, off = c['x'], c['words'], c['on'], c['off']
        i0, i1 = max(0, int((on - 0.04) * SR)), min(len(x), int((off + 0.14) * SR))
        x = x[i0:i1].copy()
        sh = i0 / SR
        words = [{'w': w['w'], 's': w['s'] - sh, 'e': w['e'] - sh} for w in words]
        on, off = on - sh, off - sh
        if c['ratio'] > 1.0:
            x = stretch(x, c['ratio'])
            words = [{'w': w['w'], 's': w['s'] / c['ratio'], 'e': w['e'] / c['ratio']} for w in words]
            on, off = on / c['ratio'], off / c['ratio']
        f_in, f_out = int(0.012 * SR), int(0.06 * SR)
        x[:f_in] *= np.linspace(0, 1, f_in); x[-f_out:] *= np.linspace(1, 0, f_out)
        sf.write(dst / f"{line['id']}.wav", x, SR, subtype='FLOAT')
        r = {'seed': c['seed'], 'exaggeration': c['exaggeration'], 'cfg_weight': c['cfg_weight'], 'stretch': round(c['ratio'], 3),
             'dur': round(len(x) / SR, 3), 'on': round(on, 3), 'off': round(off, 3), 'speech': round(off - on, 3),
             'slot': round(slot, 3), 'asr': c['asr'], 'wer': 0.0, 'valid_takes': len(good), 'takes': len(cands),
             'words': [{'w': w['w'], 's': round(w['s'], 3), 'e': round(w['e'], 3)} for w in words]}
        report[line['id']] = r
        summary.append(f"{line['id']:7s} seed={c['seed']} ex={c['exaggeration']} cfg={c['cfg_weight']} speech={r['speech']:.2f}/{slot:.2f}"
                       f" stretch={r['stretch']:.2f} gap={c['max_gap']:.2f} valid={len(good)}/{len(cands)} | {c['asr']}")
    rep = dst / 'report.json'
    old = json.loads(rep.read_text()) if rep.exists() and a.only else {}
    old.update(report)
    rep.write_text(json.dumps(old, indent=1))
    print('\n'.join(summary))


if __name__ == '__main__':
    ap = argparse.ArgumentParser()
    ap.add_argument('mode', choices=['synth', 'select'])
    ap.add_argument('--out', default='takes')
    ap.add_argument('--voice', default='chatterbox')
    ap.add_argument('--only')
    ap.add_argument('--n', type=int, default=6)
    ap.add_argument('--seed0', type=int, default=100)
    a = ap.parse_args()
    synth(a) if a.mode == 'synth' else select(a)
