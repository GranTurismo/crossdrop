// Clock for the v7 "cinematic" Reel: the real screen recordings (v5's take) play on a 3D phone and laptop
// rendered in Blender. The video is a LOOP that opens on the result: at t = 0 the photos are already in the air.
// Video time `t` maps to recording time `P` through CUT (same recording clock as promo/v5s).
// 125 BPM -> 1 bar = 1.92 s, 5 bars = 9.6 s.
'use strict';

const BPM = 125;
const BEAT = 60 / BPM;
const BAR = BEAT * 4;
const FPS = 60;
const DURATION = 9.6;
const W = 1080, H = 1920;

// [n0, n1) of the video shows recording time p0 -> p1 (a different length = faster).
const CUT = [
  { name: 'payoff',  n0: 0.0,  n1: 2.9,  p0: 21.70,  p1: 24.60 },  // photos land, "Delivered" (22.44), hold
  { name: 'tap',     n0: 2.9,  n1: 4.95, p0: 2.6375, p1: 5.2 },    // radar -> tap the Mac (3.5) -> sheet -> "Photos" (5.15), 1.25x
  { name: 'pick',    n0: 4.95, n1: 7.15, p0: 11.5,   p1: 15.02 },  // picker (its 4 s load is cut), four photos, 1.6x
  { name: 'done',    n0: 7.15, n1: 7.65, p0: 18.7,   p1: 19.2 },   // "Done" (19.1)
  { name: 'close',   n0: 7.65, n1: 8.2,  p0: 19.2,   p1: 20.3 },   // picker closes, 2x
  { name: 'connect', n0: 8.2,  n1: 9.35, p0: 20.3,   p1: 21.45 },  // connecting + securing the channel, real time
  { name: 'send',    n0: 9.35, n1: 9.6,  p0: 21.45,  p1: 21.70 },  // sending starts: the photos leave the phone -> loop
];
function recTime(t) {
  for (const s of CUT) if (t < s.n1) return s.p0 + (Math.max(t, s.n0) - s.n0) * (s.p1 - s.p0) / (s.n1 - s.n0);
  return CUT[CUT.length - 1].p1;
}
const segOf = t => (CUT.find(s => t < s.n1) || CUT[CUT.length - 1]).name;
const cutOf = (name, p) => { const s = CUT.find(c => c.name === name); return +(s.n0 + (p - s.p0) * (s.n1 - s.n0) / (s.p1 - s.p0)).toFixed(4); };

// Sources. media/phoneHD/k.jpg = recording time 2.5 + k/60 (1080x2410); media/mac/k.jpg = 18.5 + k/60 (1080x760);
// media/macIdle/k.jpg = the Mac's idle radar (raw take from 4.0 s), shown while the phone is being used.
const PHONE0 = 2.5, PHONE_N = 1612;
const MAC0 = 18.5, MAC_N = 421;
const MACIDLE_N = 350;

// Moments, in video time.
const EV = {
  delivered: cutOf('payoff', 22.44),   // 0.74
  whip: 2.7,                           // camera swings from the laptop down to the phone (0.4 s); screens switch at 2.9
  tapMac: cutOf('tap', 3.5),
  tapPhotos: cutOf('tap', 5.15),
  picks: [11.73, 12.91, 13.73, 14.79].map(p => cutOf('pick', p)),
  tapDone: cutOf('done', 19.1),
  pull: 7.65,                          // camera pulls back to the two-shot
  launch: cutOf('send', 21.45),        // 9.35: the photos leave the phone
  words: [],                           // (music.js compatibility)
};
// Where each tap landed, in device pixels (1280x2856, the emulator's `input tap`).
const TAPS = {
  mac: [271, 1104], photos: [349, 1128], picks: [[213, 1311], [638, 1739], [1066, 1311], [1066, 2167]], done: [1071, 2623],
};
const HK = { land: EV.delivered };     // music.js: chord stab where the photos land

const BARS = [[0, 4], [BAR, 4], [2 * BAR, 4], [3 * BAR, 4], [4 * BAR, 4]];
const bar = (n, beat = 0) => BARS[n - 1][0] + beat * BEAT;
const cutTime = () => 0;               // (music.js compatibility)

// The photos leave the phone at EV.launch and land 0.66 s later, 0.085 s apart (scene.py cards_at); times past the
// end wrap to the start (music.js folds the tail back).
const LAND = [0, 1, 2, 3].map(i => +(EV.launch + 0.085 * i + 0.66 - DURATION).toFixed(3));   // 0.41 .. 0.665
const CUES = [
  { t: EV.launch - 0.04, fx: 'whoosh', dur: 0.75, gain: 0.55 },
  ...LAND.map((t, i) => ({ t: DURATION + t, fx: 'pop', note: [79, 81, 83, 86][i] })),
  { t: EV.delivered, fx: 'chime', gain: 0.65 },
  { t: EV.whip, fx: 'swish', gain: 0.4, dur: 0.42 },
  { t: EV.tapMac, fx: 'tap' },
  { t: EV.tapMac + 0.08, fx: 'swish', gain: 0.25, dur: 0.35 },
  { t: EV.tapPhotos, fx: 'tap' },
  ...EV.picks.map((t, i) => ({ t, fx: 'tick', gain: 0.8 + i * 0.05 })),
  { t: EV.tapDone, fx: 'click' },
  { t: EV.pull, fx: 'swish', gain: 0.3, dur: 0.6 },
  { t: EV.launch - 0.8, fx: 'riser', dur: 0.78, gain: 0.45 },
];

if (typeof module !== 'undefined') module.exports = { BPM, BEAT, BAR, FPS, DURATION, W, H, CUT, EV, TAPS, CUES, recTime, segOf, PHONE0, PHONE_N, MAC0, MAC_N, MACIDLE_N };
