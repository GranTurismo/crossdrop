// Clock for the v4 Reel: a 22 s re-cut of the v3 Reel (../v3r) that opens on the payoff.
//
// The scenes, actors and phone/laptop screens are the v3 Reel's, still written in the v3 Reel's own
// time ("film time", 0–33.5 s). CUT lists which stretches of film time are shown and when: `seek()`
// (js/core.js) turns the time on the new timeline ("cut time") into film time through `filmTime()`.
// Only layers marked `raw` (the hook headline, cut flashes) and the soundtrack work in cut time.
//
// 120 BPM -> 1 beat = 0.5 s. Cut points sit on beats; see BARS for the music's bar lines.
'use strict';

const BPM = 120;
const BEAT = 60 / BPM;
const BAR = BEAT * 4;
const FPS = 60;
const DURATION = 22.0;
const W = 1080, H = 1920;

// [n0, n1) on the cut timeline shows film time o0 -> o1 (a different length = faster or slower).
const CUT = [
  { name: 'hook',    n0: 0.0,  n1: 4.0,  o0: 12.3, o1: 15.957 },  // photos already flying phone -> laptop; lands at 3.5
  { name: 'main',    n0: 4.0,  n1: 9.5,  o0: 6.5,  o1: 12.0 },    // radar, tap, pick, accept
  { name: 'done',    n0: 9.5,  n1: 10.5, o0: 15.0, o1: 16.0 },    // jump to the last photos landing: "Done." at 10.0
  { name: 'anyone',  n0: 10.5, n1: 13.5, o0: 19.3, o1: 23.08 },   // QR share, a little faster; delivered at 13.0
  { name: 'pillars', n0: 13.5, n1: 17.0, o0: 24.0, o1: 27.5 },    // No accounts / ads / tracking; "Just drop it" at 16.0
  { name: 'outro',   n0: 17.0, n1: 22.0, o0: 28.5, o1: 33.5 },
];
const SEG = Object.fromEntries(CUT.map(s => [s.name, s]));

/** Cut time -> film time. */
function filmTime(t) {
  for (const s of CUT) if (t < s.n1) return s.o0 + (Math.max(t, s.n0) - s.n0) * (s.o1 - s.o0) / (s.n1 - s.n0);
  const s = CUT[CUT.length - 1];
  return s.o1;
}
/** Film time -> cut time, inside one named stretch (film times can appear in two stretches). */
const cutTime = (seg, t) => { const s = SEG[seg]; return +(s.n0 + (t - s.o0) * (s.n1 - s.n0) / (s.o1 - s.o0)).toFixed(4); };
const HOOK_END = SEG.hook.n1;

/** Time of a spoken word in the voice-over (js/vo.js, cut time). Falls back to `fb` without one. */
function voAt(id, word, nth = 0, fb = null, lead = 0.04) {
  if (typeof VO === 'undefined') return fb;
  const c = VO.clips.find(k => k.id === id);
  if (!c) return fb;
  const key = s => s.toLowerCase().replace(/[^a-z0-9]/g, '');
  const hits = c.words.filter(w => key(w.w) === key(word));
  return hits[nth] ? +(hits[nth].s - lead).toFixed(3) : fb;
}

// Named moments in FILM time (the v3 Reel's values, frozen: its voice-synced ones are now literals).
const EV = {
  // radar
  peers: [7.09, 7.29, 7.77, 8.13],
  // send
  tapPeer: 9.65,
  tapPhotos: 10.75,
  offer: 11.0,
  notify: 11.2,
  accept: 11.75,
  xferStart: 11.95,
  xferDone: 15.5,
  // anyone
  anyHead: 19.31,
  scanLock: 20.0,
  tapOpen: 20.45,
  pageLoad: 20.6,
  tapAll: 21.35,
  delivered: 22.45,
  // pillars
  words: [24.25, 25.0, 25.75],
  justDrop: 26.5,
  // outro
  finale: 28.5,
  // each platform name lights up as it is said (the line is voiced for this cut, so these follow js/vo.js)
  outroNames: ['Android', 'iPhone', 'Mac', 'Windows', 'Linux'].map((w, i) => filmTime(voAt('outro2', w, 0, [18.44, 18.98, 19.48, 19.92, 20.45][i]))),
  lastPing: 32.6,
};

// The hook's own moments, in CUT time.
const HK = {
  swap: voAt('hookB', 'CrossDrop', 0, 2.1) - 0.06,   // headline changes as the second line starts
  land: cutTime('hook', EV.xferDone),                // 3.5: the last photo lands
  out: 3.62,
};

// Music bar lines in CUT time: [start, beats]. Bar 9 is a two-beat bar ("Just drop it" -> finale); the last chord rings for six.
const BARS = [[0, 4], [2, 4], [4, 4], [6, 4], [8, 4], [10, 4], [12, 4], [14, 4], [16, 2], [17, 4], [19, 6]];
const bar = (n, beat = 0) => BARS[n - 1][0] + beat * BEAT;

// Sound effects of the film, by film time; each is placed wherever its stretch is shown.
const FILM_CUES = [
  ...EV.peers.map((t, i) => ({ t, fx: 'ping', gain: 0.5, note: [83, 88, 85, 90][i], short: true })),
  { t: 9.0, fx: 'whoosh', dur: 0.7, gain: 0.5 },
  { t: EV.tapPeer, fx: 'tap' },
  { t: EV.tapPhotos, fx: 'tap' },
  { t: EV.offer, fx: 'swish', gain: 0.3, dur: 0.4 },
  { t: EV.notify, fx: 'pop', note: 81 },
  { t: EV.accept, fx: 'click' },
  { t: EV.xferDone, fx: 'chime', gain: 0.6 },
  { t: EV.scanLock, fx: 'beep' },
  { t: EV.tapOpen, fx: 'tap' },
  { t: EV.pageLoad, fx: 'swish', gain: 0.25, dur: 0.4 },
  { t: EV.tapAll, fx: 'tap' },
  { t: EV.delivered, fx: 'chime', gain: 0.6 },
  ...EV.words.map(t => ({ t, fx: 'tick', gain: 0.9 })),
  { t: EV.justDrop, fx: 'impact', gain: 0.5 },
  { t: EV.finale, fx: 'impact', gain: 0.6 },
  { t: EV.lastPing, fx: 'ping', gain: 0.9, note: 83 },
];

// Sound-effect cue sheet in CUT time (rendered on its own bus).
const CUES = [
  ...CUT.flatMap(s => FILM_CUES.filter(c => c.t >= s.o0 && c.t < s.o1).map(c => {
    const k = (s.n1 - s.n0) / (s.o1 - s.o0);
    return { ...c, t: cutTime(s.name, c.t), ...(c.dur ? { dur: c.dur * k } : {}) };
  })),
  // hook: opens mid-transfer
  { t: 0.0, fx: 'ping', gain: 0.7, note: 83 },
  { t: 0.02, fx: 'data', dur: HK.land - 0.05, gain: 0.22 },
  { t: HK.swap, fx: 'swish', gain: 0.3, dur: 0.35 },
  { t: HK.land, fx: 'thunk' },
  // cuts
  { t: 3.62, fx: 'whoosh', dur: 0.55, gain: 0.5 },      // hook -> radar
  { t: 9.2, fx: 'whoosh', dur: 0.45, gain: 0.4 },       // accept -> the last photos landing
  { t: 9.5, fx: 'data', dur: 0.48, gain: 0.22 },
  { t: 10.25, fx: 'whoosh', dur: 0.5, gain: 0.5 },      // -> share to anyone
  { t: 13.3, fx: 'suck', dur: 0.4 },                    // -> pillars
  { t: 16.0, fx: 'riser', dur: 1.0, gain: 0.6 },        // "Just drop it" -> finale
];

if (typeof module !== 'undefined') module.exports = { BPM, BEAT, BAR, FPS, DURATION, W, H, bar, BARS, CUT, EV, CUES, filmTime, cutTime };
