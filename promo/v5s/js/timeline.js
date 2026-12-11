// Clock for the v5 "real app" Reel: a screen recording of the real apps (Android emulator -> Mac desktop app),
// cut down to 12.5 s. Cut time `t` (the video) maps to recording time `P` through CUT; the phone and Mac
// recordings share one clock (their "Delivered" frames land within 0.04 s of each other).
// 120 BPM -> 1 beat = 0.5 s, 1 bar = 2 s.
'use strict';

const BPM = 120;
const BEAT = 60 / BPM;
const BAR = BEAT * 4;
const FPS = 60;
const DURATION = 12.5;
const W = 1080, H = 1920;

// [n0, n1) of the video shows recording time p0 -> p1 (a different length = faster).
const CUT = [
  { name: 'tap',     n0: 0.0, n1: 2.3,  p0: 2.9,   p1: 5.2 },    // radar -> tap the Mac (3.5) -> sheet -> "Photos" (5.15)
  { name: 'pick',    n0: 2.3, n1: 4.5,  p0: 11.5,  p1: 15.02 },  // picker (its 4 s load is cut), four photos, 1.6x
  { name: 'done',    n0: 4.5, n1: 5.0,  p0: 18.7,  p1: 19.2 },   // "Done" (19.1)
  { name: 'connect', n0: 5.0, n1: 6.5,  p0: 19.2,  p1: 21.45 },  // connecting + securing the channel, 1.5x
  { name: 'send',    n0: 6.5, n1: 12.5, p0: 21.45, p1: 27.45 },  // sending -> Delivered (22.44) in real time
];
function recTime(t) {
  for (const s of CUT) if (t < s.n1) return s.p0 + (Math.max(t, s.n0) - s.n0) * (s.p1 - s.p0) / (s.n1 - s.n0);
  return CUT[CUT.length - 1].p1;
}
const cutOf = (name, p) => { const s = CUT.find(c => c.name === name); return +(s.n0 + (p - s.p0) * (s.n1 - s.n0) / (s.p1 - s.p0)).toFixed(4); };

// Frame sequences extracted at 60 fps (media/README in ../README.md).
const PHONE0 = 2.5, PHONE_N = 1384;   // media/phone/k.jpg = recording time 2.5 + k/60
const MAC0 = 18.5, MAC_N = 421;       // media/mac/k.jpg   = recording time 18.5 + k/60

// Moments, in video time.
const EV = {
  tapMac: cutOf('tap', 3.5),
  tapPhotos: cutOf('tap', 5.15),
  picks: [11.73, 12.91, 13.73, 14.79].map(p => cutOf('pick', p)),
  tapDone: cutOf('done', 19.1),
  split: 5.0,                        // after "Done": the phone moves aside, the Mac comes in
  sending: cutOf('send', 21.45),
  delivered: cutOf('send', 22.44),   // 7.49
  fan: 8.5,                          // the received photos come out of the Mac
  end: 10.0,                         // brand card (bar 6)
  words: [],                         // (music.js compatibility)
};
// Where each tap landed, in device pixels (1280x2856, the emulator's `input tap`), for the on-screen tap marks.
const TAPS = {
  mac: [271, 1104], photos: [349, 1128], picks: [[213, 1311], [638, 1739], [1066, 1311], [1066, 2167]], done: [1071, 2623],
};
const HK = { land: EV.delivered };   // music.js: chord stab where the photos land

const BARS = [[0, 4], [2, 4], [4, 4], [6, 4], [8, 4], [10, 5]];
const bar = (n, beat = 0) => BARS[n - 1][0] + beat * BEAT;
const cutTime = () => 0;             // (music.js compatibility)

const CUES = [
  { t: 0.0, fx: 'ping', gain: 0.5, note: 83, short: true },
  { t: EV.tapMac, fx: 'tap' },
  { t: EV.tapMac + 0.08, fx: 'swish', gain: 0.25, dur: 0.35 },
  { t: EV.tapPhotos, fx: 'tap' },
  { t: 2.3, fx: 'swish', gain: 0.3, dur: 0.3 },
  ...EV.picks.map((t, i) => ({ t, fx: 'tick', gain: 0.8 + i * 0.05 })),
  { t: EV.tapDone, fx: 'click' },
  { t: EV.split, fx: 'whoosh', dur: 0.5, gain: 0.5 },
  { t: EV.sending, fx: 'data', dur: EV.delivered - EV.sending - 0.03, gain: 0.25 },
  { t: EV.delivered, fx: 'chime', gain: 0.65 },
  ...[0, 1, 2, 3].map(i => ({ t: EV.fan + 0.05 + i * 0.11, fx: 'pop', note: [79, 81, 83, 86][i] })),
  { t: EV.end - 0.8, fx: 'riser', dur: 0.8, gain: 0.5 },
  { t: EV.end, fx: 'impact', gain: 0.55 },
  { t: EV.end + 0.1, fx: 'ping', gain: 0.8, note: 83 },
];

if (typeof module !== 'undefined') module.exports = { BPM, BEAT, FPS, DURATION, W, H, CUT, EV, CUES, recTime };
