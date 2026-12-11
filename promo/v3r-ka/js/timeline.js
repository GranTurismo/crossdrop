// Georgian cut: the English film's timeline stretched by SCALE, because Georgian speech runs
// ~35 % longer than the English lines at a natural pace. Scenes and cues stay in "design time"
// (the English 33.5 s grid, so every number in scenes.js still means what it did); seek() divides
// real time by SCALE, the music engine multiplies design times by SCALE (tempo 120 -> 120/SCALE)
// and the voice-over is placed in real seconds. voAt() converts a spoken word back to design time.
// Shared clock for the CrossDrop vertical Reel (1080x1920, 33.5 s design). Both the
// visuals (index.html) and the soundtrack (audio.html) read this file, so every
// cut, pop and ping lands on the same beat. 120 BPM -> 1 beat = 0.5 s, 1 bar = 2 s.
// The bar grid is shifted by one beat so the logo impact (2.5 s) is a downbeat.
'use strict';

const SCALE = 1.5;                     // real seconds per design second
const BPM = 120 / SCALE;
const BEAT = 60 / BPM;                 // real seconds
const BAR = BEAT * 4;
const FPS = 60;
const DURATION_D = 33.5;               // design seconds
const DURATION = DURATION_D * SCALE;   // real seconds
const W = 1080, H = 1920;

/** Time (real seconds) of bar n (1-based) plus a beat offset. */
const bar = (n, beat = 0) => 0.5 * SCALE + (n - 1) * BAR + beat * BEAT;

/**
 * Global time of a spoken word in the voice-over (js/vo.js), so visuals can pop
 * exactly when a word is said. Falls back to `fb` when there is no VO.
 */
const HAS_VO = typeof VO !== 'undefined' && VO.clips.length > 0;

/** Design-time start of the `i`-th spoken word of clip `id` (index, not text: Georgian words inflect). */
function voWord(id, i, fb = null, lead = 0.04) {
  if (typeof VO === 'undefined') return fb;
  const c = VO.clips.find(k => k.id === id);
  if (!c || !c.words[i]) return fb;
  return +((c.words[i].s - lead) / SCALE).toFixed(3);
}
const voAt = (id, i, nth, fb, lead) => voWord(id, i, fb, lead);

// Named moments. Scenes animate to these; the SFX track fires on them.
const EV = {
  // hook
  bubbles: [0.15, 0.35, 0.55, 0.75],
  bounce: [[0, 1, 0.9, 1.25], [3, 2, 1.35, 1.7]],      // [from, to, launch, hit]
  implode: 1.85,
  // logo
  impact: 2.5,
  wordmark: 3.1,
  tagline: 3.95,
  // radar
  peers: [voWord('radar1', 2, 7.1), voWord('radar1', 3, 7.3), voWord('radar1', 4, 7.8), voWord('radar1', 5, 8.15)],
  // send
  tapPeer: 9.65,
  tapPhotos: 10.75,
  offer: 11.0,
  notify: 11.2,
  accept: 11.75,
  xferStart: 11.95,
  xferDone: 15.5,
  // crypto
  lock: 16.5,
  sas: 18.05,
  // anyone
  scanLock: 20.0,
  tapOpen: 20.45,
  pageLoad: 20.6,
  tapAll: 21.35,
  delivered: 22.45,
  // pillars
  words: [23.5, 24.5, 25.5],            // half-note hits (Georgian lines are longer), landing on the 26.5 downbeat
  justDrop: 26.5,
  // outro
  finale: 28.5,
  outroNames: [voWord('outro2', 1, 30.0), voWord('outro2', 2, 30.3), voWord('outro2', 3, 30.6), voWord('outro2', 5, 30.9)],
  lastPing: 32.1,
};

// Sound-effect cue sheet (rendered on its own bus).
const CUES = [
  { t: 0.0, fx: 'ping', gain: 0.55, note: 83 },
  ...EV.bubbles.map((t, i) => ({ t, fx: 'bloop', note: [64, 68, 71, 76][i] })),
  ...EV.bounce.map(b => ({ t: b[2], fx: 'swish', gain: 0.35, dur: 0.35 })),
  ...EV.bounce.map(b => ({ t: b[3], fx: 'thunk' })),
  { t: 0.55, fx: 'riser', dur: 1.9, gain: 0.9 },
  { t: EV.implode - 0.05, fx: 'suck', dur: 0.6 },
  { t: EV.impact, fx: 'impact', gain: 1.0 },
  { t: EV.wordmark, fx: 'shimmer', dur: 1.4, gain: 0.5 },
  { t: 6.0, fx: 'whoosh', dur: 0.6, gain: 0.55 },
  ...EV.peers.map((t, i) => ({ t, fx: 'ping', gain: 0.5, note: [83, 88, 85, 90][i], short: true })),
  { t: 9.0, fx: 'whoosh', dur: 0.7, gain: 0.5 },
  { t: EV.tapPeer, fx: 'tap' },
  { t: EV.tapPhotos, fx: 'tap' },
  { t: EV.offer, fx: 'swish', gain: 0.3, dur: 0.4 },
  { t: EV.notify, fx: 'pop', note: 81 },
  { t: EV.accept, fx: 'click' },
  { t: EV.xferStart, fx: 'whoosh', dur: 0.9, gain: 0.45 },
  { t: EV.xferStart + 0.1, fx: 'data', dur: EV.xferDone - EV.xferStart - 0.1, gain: 0.22 },
  { t: EV.xferDone, fx: 'chime', gain: 0.6 },
  { t: 15.8, fx: 'whoosh', dur: 0.7, gain: 0.6 },
  { t: EV.lock, fx: 'lock' },
  { t: EV.sas, fx: 'pop', note: 85 },
  { t: 18.8, fx: 'whoosh', dur: 0.6, gain: 0.5 },
  { t: EV.scanLock, fx: 'beep' },
  { t: EV.tapOpen, fx: 'tap' },
  { t: EV.pageLoad, fx: 'swish', gain: 0.25, dur: 0.4 },
  { t: EV.tapAll, fx: 'tap' },
  { t: EV.delivered, fx: 'chime', gain: 0.6 },
  { t: 23.3, fx: 'suck', dur: 0.5 },
  ...EV.words.map(t => ({ t, fx: 'tick', gain: 0.9 })),
  { t: EV.justDrop, fx: 'impact', gain: 0.5 },
  { t: 27.0, fx: 'riser', dur: 1.45, gain: 0.6 },
  { t: EV.finale, fx: 'impact', gain: 0.6 },
  { t: EV.lastPing, fx: 'ping', gain: 0.9, note: 83 },
];

if (typeof module !== 'undefined') module.exports = { SCALE, BPM, BEAT, BAR, FPS, DURATION, W, H, bar, EV, CUES };
