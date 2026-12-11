// Shared clock for the CrossDrop vertical Reel (1080x1920, 33.5 s). Both the
// visuals (index.html) and the soundtrack (audio.html) read this file, so every
// cut, pop and ping lands on the same beat. 120 BPM -> 1 beat = 0.5 s, 1 bar = 2 s.
// The bar grid is shifted by one beat so the logo impact (2.5 s) is a downbeat.
'use strict';

const BPM = 120;
const BEAT = 60 / BPM;
const BAR = BEAT * 4;
const FPS = 60;
const DURATION = 33.5;
const W = 1080, H = 1920;

/** Time of bar n (1-based) plus a beat offset. */
const bar = (n, beat = 0) => 0.5 + (n - 1) * BAR + beat * BEAT;

/**
 * Global time of a spoken word in the voice-over (js/vo.js), so visuals can pop
 * exactly when a word is said. Falls back to `fb` when there is no VO.
 */
const HAS_VO = typeof VO !== 'undefined' && VO.clips.length > 0;

function voAt(id, word, nth = 0, fb = null, lead = 0.04) {
  if (typeof VO === 'undefined') return fb;
  const c = VO.clips.find(k => k.id === id);
  if (!c) return fb;
  const key = s => s.toLowerCase().replace(/[^a-z0-9]/g, '');
  const hits = c.words.filter(w => key(w.w) === key(word));
  return hits[nth] ? +(hits[nth].s - lead).toFixed(3) : fb;
}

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
  peers: [voAt('radar1', 'nearby', 0, 7.1), voAt('radar1', 'devices', 0, 7.3), voAt('radar1', 'simply', 0, 7.8), voAt('radar1', 'appear', 0, 8.15)],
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
  words: [24.25, 25.0, 25.75],          // dotted-quarter hits, landing on the 26.5 downbeat
  justDrop: 26.5,
  // outro
  finale: 28.5,
  outroNames: [voAt('outro2', 'Android', 0, 30.0), voAt('outro2', 'iPhone', 0, 30.3), voAt('outro2', 'Mac', 0, 30.6), voAt('outro2', 'Windows', 0, 30.9)],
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

if (typeof module !== 'undefined') module.exports = { BPM, BEAT, BAR, FPS, DURATION, W, H, bar, EV, CUES };
