# Calm background bed for the how-to video: pads, soft arpeggio, sub bass, light kick/shaker.
# python3 music.py <seconds> <out.wav>
import sys, wave
import numpy as np
from scipy.signal import butter, sosfilt, fftconvolve

SR = 48000
DUR = float(sys.argv[1]); OUT = sys.argv[2]
N = int((DUR + 0.5) * SR)
BPM = 84.0; BEAT = 60 / BPM; BAR = 4 * BEAT
rng = np.random.default_rng(7)
mtof = lambda m: 440.0 * 2 ** ((m - 69) / 12)

# A major-ish, warm: Amaj9 - F#m7 - Dmaj7 - E6sus (one chord per bar, 2 bars each)
CHORDS = [[57, 61, 64, 68, 71], [54, 57, 61, 64, 69], [50, 54, 57, 61, 64], [52, 57, 59, 61, 64]]
ROOTS = [45, 42, 38, 40]

pad = np.zeros((2, N)); arp = np.zeros((2, N)); bass = np.zeros(N); drums = np.zeros(N)

def env(n, a, r, sus=1.0):
    e = np.ones(n) * sus
    na, nr = int(a * SR), int(r * SR)
    if na: e[:na] = np.linspace(0, sus, na)
    if nr: e[-nr:] *= np.linspace(1, 0, nr)
    return e

def add(buf, i0, x):
    i1 = min(buf.shape[-1], i0 + x.shape[-1])
    if i1 > i0: buf[..., i0:i1] += x[..., : i1 - i0]

nbars = int(np.ceil(DUR / BAR)) + 1
for b in range(nbars):
    ci = (b // 2) % 4
    t0 = b * BAR
    if b % 2 == 0:  # pad: two bars long, overlapping release
        dur = 2 * BAR + 1.5
        n = int(dur * SR); t = np.arange(n) / SR
        e = env(n, 1.2, 1.8)
        for m in CHORDS[ci]:
            for k, det in enumerate((-0.11, 0.0, 0.12)):
                f = mtof(m + det)
                ph = rng.random()
                saw = 2 * ((t * f + ph) % 1.0) - 1
                pan = (-0.6, 0.0, 0.6)[k]
                gl, gr = np.sqrt((1 - pan) / 2), np.sqrt((1 + pan) / 2)
                add(pad, int(t0 * SR), np.stack([saw * e * gl, saw * e * gr]) * 0.018)
    # sub bass: root on beat 1 and the "and" of 3
    for off, ln in ((0, 2.5 * BEAT), (2.5 * BEAT, 1.4 * BEAT)):
        if t0 < 7.5: break
        n = int(ln * SR); t = np.arange(n) / SR
        add(bass, int((t0 + off) * SR), np.sin(2 * np.pi * mtof(ROOTS[ci]) * t) * env(n, 0.02, 0.25) * 0.20)
    # arpeggio: eighth notes over the chord, up an octave, from bar 2
    if t0 >= BAR:
        notes = CHORDS[ci][1:] + [CHORDS[ci][2] + 12]
        pattern = [0, 2, 1, 3, 2, 4, 1, 3]
        for i, pi in enumerate(pattern):
            m = notes[pi % len(notes)] + 12
            ts = t0 + i * BEAT / 2
            n = int(0.9 * SR); t = np.arange(n) / SR
            f = mtof(m)
            tone = (np.sin(2 * np.pi * f * t) + 0.25 * np.sin(2 * np.pi * 2 * f * t) + 0.08 * np.sin(2 * np.pi * 3 * f * t))
            e = np.exp(-t / 0.22) * np.minimum(1, t / 0.004)
            g = 0.055 * (1.0 if i % 2 == 0 else 0.75)
            pan = 0.35 * np.sin(i * 1.3 + b)
            add(arp, int(ts * SR), np.stack([tone * e * g * np.sqrt((1 - pan) / 2), tone * e * g * np.sqrt((1 + pan) / 2)]))
    # soft kick on 1 and 3, shaker on off-beats, from ~8 s until the outro
    if 7.5 <= t0 < DUR - 2 * BAR:
        for beat in (0, 2):
            n = int(0.35 * SR); t = np.arange(n) / SR
            f = 50 + 70 * np.exp(-t / 0.03)
            kick = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t / 0.12) * 0.30
            add(drums, int((t0 + beat * BEAT) * SR), kick)
        for i in range(8):
            if i % 2 == 0: continue
            n = int(0.07 * SR)
            sh = rng.standard_normal(n) * np.exp(-np.arange(n) / SR / 0.018) * 0.018
            add(drums, int((t0 + i * BEAT / 2) * SR), sh)

lp = butter(4, 1500, 'low', fs=SR, output='sos')
pad = sosfilt(lp, pad, axis=-1)
hp = butter(2, 6000, 'high', fs=SR, output='sos')
# split the drums: kick low, shaker high (shaker was mixed into the same buffer; filter a copy for the top)
kick_part = sosfilt(butter(2, 300, 'low', fs=SR, output='sos'), drums)
shaker_part = sosfilt(hp, drums)
arp = sosfilt(butter(2, 4500, 'low', fs=SR, output='sos'), arp, axis=-1)

# dotted-eighth echo on the arpeggio
d = int(0.75 * BEAT * SR)
echo = np.zeros_like(arp)
for k, g in enumerate((0.35, 0.18, 0.09), start=1):
    echo[:, k * d:] += arp[:, : -k * d] * g
echo = echo[::-1]  # ping-pong: swap channels
arp = arp + echo

dry = pad + arp + np.stack([bass, bass]) + np.stack([kick_part, kick_part]) + np.stack([shaker_part * 0.9, shaker_part * 1.1])
# reverb: decaying stereo noise
irn = int(2.6 * SR); ti = np.arange(irn) / SR
ir = rng.standard_normal((2, irn)) * np.exp(-ti / 0.55)
ir = sosfilt(butter(2, 5000, 'low', fs=SR, output='sos'), ir, axis=-1)
ir /= np.sqrt((ir ** 2).sum(axis=-1, keepdims=True))
wet_src = pad * 0.8 + arp
wet = np.stack([fftconvolve(wet_src[c], ir[c])[:N] for c in range(2)])
mix = dry + wet * 0.35

L = int(DUR * SR); mix = mix[:, :L]
# fades
fi = int(1.0 * SR); mix[:, :fi] *= np.linspace(0, 1, fi)
fo = int(3.5 * SR); mix[:, -fo:] *= np.linspace(1, 0, fo) ** 1.5
# level: RMS -20 dBFS, soft-clip peaks under -1 dBFS
rms = np.sqrt((mix ** 2).mean())
mix *= 10 ** (-20 / 20) / rms
ceil = 10 ** (-1 / 20)
mix = np.tanh(mix / ceil) * ceil
print(f"music: {DUR:.2f}s, peak {20*np.log10(np.abs(mix).max()):.1f} dBFS")
pcm = (np.clip(mix.T, -1, 1) * 32767).astype('<i2')
with wave.open(OUT, 'wb') as w:
    w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR); w.writeframes(pcm.tobytes())
