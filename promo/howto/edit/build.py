# Builds the YouTube how-to: python3 build.py [gfx|segs|final|all]
import os, sys, subprocess, json, shutil
from concurrent.futures import ThreadPoolExecutor
from PIL import Image, ImageDraw
D = '/private/tmp/claude-501/s/358394726243/scratchpad/demo'; E = D + '/edit'
P1, P2, M1 = D + '/phone-t1.mp4', D + '/phone-t2.mp4', D + '/mac-t1.mov'
FPS, XF = 30, 0.3
PH_BIG = (500, 60, 430, 960)
SIDE_MAC, SIDE_PH = (196, 230, 1108, 780), (1374, 230, 350, 780)
T_MAC, T_PH = (980, 200, 860, 606), (830, 380, 286, 640)
OFF = 0.55  # mac time = phone-t1 time + OFF
ACC = (196 + 1292 * 1108 / 2160 - 2, 230 + 1414 * 780 / 1520 - 2)

def V(src, s, e): return ('v', src, s, e)
def STILL(src, t, d): return ('s', src, t, d)
SEGS = [
  dict(n='A_hook', ph=(T_PH, [V(P1, 27.2, 33.7)]), mac=(T_MAC, [V(M1, 27.2 + OFF, 33.7 + OFF)]), seq='title'),
  dict(n='B_install', full='install', d=7.0),
  dict(n='C_wifi', mac=(SIDE_MAC, [V(M1, 1.0, 7.0)]), ph=(SIDE_PH, [V(P2, 0.2, 6.2)]), cap='wifi'),
  dict(n='D1_tap', ph=(PH_BIG, [V(P1, 2.2, 6.4)]), cap='tap'),
  dict(n='D2_pick', ph=(PH_BIG, [V(P1, 8.3, 11.6)]), cap='pick'),
  dict(n='D3_select', ph=(PH_BIG, [V(P1, 16.3, 20.8), V(P1, 23.2, 24.4)]), cap='select'),
  dict(n='E_accept', ph=(SIDE_PH, [V(P1, 24.4, 27.05), STILL(P1, 27.05, 2.6), V(P1, 27.05, 30.95)]),
       mac=(SIDE_MAC, [V(M1, 24.4 + OFF, 27.6), STILL(M1, 27.6, 2.6), V(M1, 27.6, 31.5)]), cap='accept',
       cursor=f"1150,640,{ACC[0]:.0f},{ACC[1]:.0f},2.9,4.6,5.05,6.7"),
  dict(n='F_saved', full='saved', d=6.0),
  dict(n='G1_noapp', ph=(PH_BIG, [V(P2, 5.4, 8.9), V(P2, 15.7, 17.2), V(P2, 22.8, 26.1), V(P2, 28.4, 29.7)]), cap='noapp'),
  dict(n='G2_addr', ph=(PH_BIG, [V(P2, 29.7, 37.0)]), cap='addr'),
  dict(n='H_browser', full='browser', d=8.0),
  dict(n='I_outro', full='outro', d=6.0),
]
def pdur(p): return p[3] - p[2] if p[0] == 'v' else p[3]
for s in SEGS:
    if 'full' not in s:
        s['d'] = round(sum(pdur(p) for p in (s.get('ph') or s.get('mac'))[1]), 3)

def run(cmd, **kw): subprocess.run(cmd, check=True, **kw)
def bar(i, n, what): print(f"[{'#' * round(i / n * 20):-<20}] {round(i / n * 100):3d}% ({i}/{n}) {what}", flush=True)

def mask(w, h, r, path):
    k = 4; im = Image.new('L', (w * k, h * k), 0)
    ImageDraw.Draw(im).rounded_rectangle([0, 0, w * k - 1, h * k - 1], r * k, fill=255)
    im.resize((w, h), Image.LANCZOS).save(path)

def gfx():
    os.makedirs(E + '/png', exist_ok=True)
    jobs = [('bg', '', 0, E + '/png/bg.png', False)]
    for s in SEGS:
        if 'full' in s: jobs.append((s['full'], '', s['d'], f"{E}/seq/{s['full']}", False))
        if 'seq' in s: jobs.append((s['seq'], '', s['d'], f"{E}/seq/{s['seq']}", True))
        if 'cursor' in s: jobs.append(('cursor', s['cursor'], s['d'], f"{E}/seq/cursor", True))
        if 'cap' in s: jobs.append(('cap', s['cap'], 0, f"{E}/png/cap-{s['cap']}.png", True))
    for lay, kind in [(PH_BIG, 'phone'), (SIDE_PH, 'phone'), (T_PH, 'phone'), (SIDE_MAC, 'mac'), (T_MAC, 'mac')]:
        x, y, w, h = lay
        jobs.append((kind + 'frame', f"{x},{y},{w},{h}", 0, f"{E}/png/frame-{x}-{y}.png", True))
        mask(w, h, round(w * 0.105) if kind == 'phone' else round(w * 0.0126), f"{E}/png/mask-{w}x{h}.png")
    shutil.rmtree(E + '/seq', ignore_errors=True)
    def one(j):
        scene, arg, secs, out, alpha = j
        cmd = ['node', E + '/gfx.mjs', scene, arg, str(secs), out] + (['--alpha'] if alpha else [])
        r = subprocess.run(cmd, capture_output=True, text=True)
        if r.returncode or 'pageerror' in r.stdout: raise SystemExit(f"{scene}: {r.stdout[-400:]} {r.stderr[-400:]}")
        return scene
    done = 0
    with ThreadPoolExecutor(4) as ex:
        for sc in ex.map(one, jobs):
            done += 1; bar(done, len(jobs), 'graphics: ' + sc)

def seg(s):
    out = f"{E}/segs/{s['n']}.mp4"; d = s['d']
    if 'full' in s:
        run(['ffmpeg', '-v', 'error', '-stats', '-y', '-framerate', str(FPS), '-i', f"{E}/seq/{s['full']}/%04d.png", '-t', str(d),
             '-c:v', 'libx264', '-crf', '14', '-preset', 'veryfast', '-pix_fmt', 'yuv420p', '-r', str(FPS), out]); return
    ins, fl = [], []
    def inp(*a): ins.extend(a); return len([x for x in ins if x == '-i']) - 1
    b = inp('-loop', '1', '-framerate', str(FPS), '-t', str(d), '-i', E + '/png/bg.png'); cur = f'[{b}:v]'
    for key in ('mac', 'ph'):
        if key not in s: continue
        (x, y, w, h), parts = s[key]
        labels = []
        for k, p in enumerate(parts):
            if p[0] == 'v': i = inp('-ss', f'{p[2]:.3f}', '-t', f'{p[3] - p[2]:.3f}', '-i', p[1])
            else:
                png = f"{E}/png/still-{os.path.basename(p[1])}-{p[2]}.png"
                run(['ffmpeg', '-v', 'error', '-y', '-ss', str(p[2]), '-i', p[1], '-frames:v', '1', png])
                i = inp('-loop', '1', '-framerate', str(FPS), '-t', f'{p[3]:.3f}', '-i', png)
            lab = f'{key}{k}'; fl.append(f'[{i}:v]fps={FPS},scale={w}:{h}:flags=lanczos,setsar=1,format=yuv420p[{lab}]'); labels.append(f'[{lab}]')
        fl.append(f"{''.join(labels)}concat=n={len(labels)}:v=1:a=0,format=rgba[{key}c]")
        m = inp('-loop', '1', '-framerate', str(FPS), '-t', str(d), '-i', f"{E}/png/mask-{w}x{h}.png")
        fl.append(f'[{m}:v]format=gray[{key}m]'); fl.append(f'[{key}c][{key}m]alphamerge[{key}a]')
        fl.append(f'{cur}[{key}a]overlay={x}:{y}[{key}o]'); cur = f'[{key}o]'
        f = inp('-loop', '1', '-framerate', str(FPS), '-t', str(d), '-i', f"{E}/png/frame-{x}-{y}.png")
        fl.append(f'{cur}[{f}:v]overlay=0:0[{key}f]'); cur = f'[{key}f]'
    if 'cap' in s:
        c = inp('-loop', '1', '-framerate', str(FPS), '-t', str(d), '-i', f"{E}/png/cap-{s['cap']}.png")
        fl.append(f'[{c}:v]format=rgba,fade=in:st=0.2:d=0.45:alpha=1[cap]'); fl.append(f'{cur}[cap]overlay=0:0[co]'); cur = '[co]'
    for q in ('seq', 'cursor'):
        if q in s:
            name = s['seq'] if q == 'seq' else 'cursor'
            i = inp('-framerate', str(FPS), '-i', f"{E}/seq/{name}/%04d.png")
            fl.append(f'{cur}[{i}:v]overlay=0:0[{q}o]'); cur = f'[{q}o]'
    fl.append(f'{cur}format=yuv420p[out]')
    run(['ffmpeg', '-v', 'error', '-stats', '-y', *ins, '-filter_complex', ';'.join(fl), '-map', '[out]', '-t', str(d), '-r', str(FPS),
         '-c:v', 'libx264', '-crf', '14', '-preset', 'veryfast', out])

def segs():
    os.makedirs(E + '/segs', exist_ok=True)
    for k, s in enumerate(SEGS):
        bar(k, len(SEGS), 'segment ' + s['n']); seg(s)
    bar(len(SEGS), len(SEGS), 'segments done')

def final():
    total = sum(s['d'] for s in SEGS) - XF * (len(SEGS) - 1)
    run(['python3', E + '/music.py', f'{total:.3f}', E + '/music.wav'])
    ins, fl, acc, cur = [], [], 0, '[0:v]'
    for k, s in enumerate(SEGS): ins += ['-i', f"{E}/segs/{s['n']}.mp4"]
    for k in range(len(SEGS)): fl.append(f'[{k}:v]fps={FPS},settb=1/{FPS},format=yuv420p[s{k}]')
    cur = '[s0]'; acc = SEGS[0]['d']
    for k in range(1, len(SEGS)):
        fl.append(f'{cur}[s{k}]xfade=transition=fade:duration={XF}:offset={acc - XF:.3f}[x{k}]'); cur = f'[x{k}]'; acc += SEGS[k]['d'] - XF
    out = D + '/crossdrop-howto-android-to-pc.mp4'
    run(['ffmpeg', '-v', 'error', '-stats', '-y', *ins, '-i', E + '/music.wav', '-filter_complex', ';'.join(fl), '-map', cur, '-map', f'{len(SEGS)}:a',
         '-c:v', 'libx264', '-crf', '18', '-preset', 'slow', '-pix_fmt', 'yuv420p', '-profile:v', 'high', '-c:a', 'aac', '-b:a', '192k',
         '-t', f'{total:.3f}', '-movflags', '+faststart', out])
    print(f'final: {out} ({total:.1f}s)')
    marks, t = [], 0
    for s in SEGS: marks.append((round(t, 2), s['n'])); t += s['d'] - XF
    json.dump(marks, open(E + '/marks.json', 'w'))

mode = sys.argv[1] if len(sys.argv) > 1 else 'all'
if mode in ('gfx', 'all'): gfx()
if mode in ('segs', 'all'): segs()
if mode in ('final', 'all'): final()
