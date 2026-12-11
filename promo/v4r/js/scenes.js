// v4 Reel (1080x1920, 22 s): the v3 Reel's layers, actors and scenes (radar, send, share-to-anyone,
// pillars, outro), shown in the order and at the pace js/timeline.js `CUT` gives, plus the new opening
// headline. Scene code is in FILM time; only layers registered with `raw: true` are in cut time.
// Keep text inside y 270..1450 (the Reels UI covers the top ~14 % and bottom ~35 %).
'use strict';

// ------------------------------------------------------------ globals
const IMPACTS = [[EV.xferDone, 6], [EV.justDrop, 10], [EV.finale, 7]];
const GROOVE = [[0, 13.5], [17, 19]];      // cut time: where the kick plays (js/music.js)
const G = { pulse: 0 };
const kickPulse = N => (GROOVE.some(([a, b]) => N >= a && N < b) ? Math.exp(-(N % BEAT) * 7) : 0);

layer('clock', () => ({}), T => {
  let sx = 0, sy = 0;
  for (const [t0, a] of IMPACTS) {
    const dt = T - t0;
    if (dt >= 0 && dt < 0.7) {
      const d = (1 - dt / 0.7) ** 2.2;
      sx += (noise1(T * 34, 3) - 0.5) * 2 * a * d;
      sy += (noise1(T * 34, 9) - 0.5) * 2 * a * d;
    }
  }
  SHAKE.x = sx; SHAKE.y = sy;
  G.pulse = kickPulse(STAGE.NT);
}, -10, { noShake: true });

layer('sky', root => { initSky(); return { c: makeCanvas(root, W, H, 1) }; }, (T, s) => {
  const level = kf(T, [[0, 0], [0.6, 0.38], [1.85, 0.5], [2.45, 0.15], [2.5, 1.3], [3.8, 0.95], [6.5, 0.85], [16, 0.85], [16.5, 1.0], [19, 0.85], [26, 0.85], [26.5, 1.15], [27.5, 0.95], [33.5, 0.9]]);
  const curtain = kf(T, [[0, 0.15], [2.4, 0.35], [2.5, 1.0], [6.5, 0.55], [24, 0.6], [26.5, 1.0], [28.5, 0.75]]);
  drawSky(s.c.ctx, W, H, T, { level, pulse: G.pulse * 0.45, drift: -T * 9, curtain, stars: kf(T, [[0, 0], [1.0, 1]]) });
}, 0, { noShake: true });

// ------------------------------------------------------------ actors
const ACT = {};
const OUT = {           // outro lineup: laptops on top, phones below
  mac: { x: 290, y: 985, s: 0.42 }, win: { x: 790, y: 985, s: 0.42 },
  android: { x: 360, y: 1325, s: 0.5 }, iphone: { x: 720, y: 1325, s: 0.5 },
};
const oc = E.outCubic, ic = E.inCubic, ob = E.outBackSoft, ioq = E.inOutQuart;
const SEND = { mac: { x: 540, y: 690, s: 0.84 }, phone: { x: 540, y: 1262, s: 0.82 } };

// kf eases: the ease on a frame shapes the segment that starts at that frame.
const TRACKS = {
  android: {
    x: [[5.9, 540], [18.7, 540, oc], [19.4, 262], [23.3, 262], [28.4, OUT.android.x], [33.5, OUT.android.x]],
    y: [[5.9, 1800, ob], [6.8, 1020], [9.0, 1020, ioq], [9.7, SEND.phone.y], [18.7, SEND.phone.y, oc], [19.4, 1095], [23.3, 1095], [28.4, OUT.android.y + 320, ob], [29.3, OUT.android.y], [33.5, OUT.android.y]],
    s: [[5.9, 1.5], [9.0, 1.5, ioq], [9.7, SEND.phone.s], [18.7, SEND.phone.s, oc], [19.4, 1.15], [23.3, 1.15], [28.4, OUT.android.s], [33.5, OUT.android.s]],
    ry: [[5.9, -24, oc], [6.8, -8], [9.0, -8, ioq], [9.7, 7], [15.6, 4], [18.7, 4, oc], [19.4, 10], [23.3, 8], [28.4, -18, oc], [29.3, 0], [33.5, 0]],
    rx: [[5.9, 4], [6.8, 2], [9.0, 2, ioq], [9.7, 0]],
    o: [[5.85, 0], [6.2, 1], [15.6, 1], [16.05, 0], [19.0, 0], [19.4, 1], [23.3, 1], [23.75, 0], [28.45, 0], [28.85, 1]],
    blur: [[5.9, 16], [6.8, 0], [15.6, 0], [16.1, 14], [19.0, 14], [19.6, 0], [23.3, 0], [23.8, 12], [28.4, 12], [29.2, 0]],
  },
  mac: {
    x: [[8.9, 1500, oc], [9.8, SEND.mac.x], [16.1, SEND.mac.x], [28.3, OUT.mac.x], [33.5, OUT.mac.x]],
    y: [[8.9, SEND.mac.y], [15.6, SEND.mac.y], [28.3, OUT.mac.y + 320, ob], [29.1, OUT.mac.y], [33.5, OUT.mac.y]],
    s: [[8.9, SEND.mac.s], [15.6, SEND.mac.s], [28.3, OUT.mac.s], [33.5, OUT.mac.s]],
    ry: [[8.9, -30, oc], [9.8, -5], [15.6, -4, ic], [16.1, -18], [28.3, -18, oc], [29.1, 0], [33.5, 0]],
    o: [[8.85, 0], [9.2, 1], [15.6, 1], [16.05, 0], [28.3, 0], [28.7, 1]],
    blur: [[8.9, 18], [9.7, 0], [15.6, 0], [16.1, 16], [28.3, 16], [29.0, 0]],
  },
  iphone: {
    x: [[28.3, OUT.iphone.x], [33.5, OUT.iphone.x]],
    y: [[28.4, OUT.iphone.y + 320, ob], [29.3, OUT.iphone.y], [33.5, OUT.iphone.y]],
    s: [[28.3, OUT.iphone.s], [33.5, OUT.iphone.s]],
    ry: [[28.4, -18, oc], [29.3, 0], [33.5, 0]],
    o: [[28.35, 0], [28.75, 1]],
    blur: [[28.4, 12], [29.2, 0]],
  },
  win: {
    x: [[28.3, OUT.win.x], [33.5, OUT.win.x]],
    y: [[28.5, OUT.win.y + 320, ob], [29.4, OUT.win.y], [33.5, OUT.win.y]],
    s: [[28.3, OUT.win.s], [33.5, OUT.win.s]],
    ry: [[28.5, 18, oc], [29.4, 0], [33.5, 0]],
    o: [[28.45, 0], [28.85, 1]],
    blur: [[28.5, 12], [29.3, 0]],
  },
  friend: {
    x: [[18.9, 1500, oc], [19.7, 818], [23.2, 818, ic], [23.7, 1500]],
    y: [[18.9, 1095]],
    s: [[18.9, 1.15]],
    ry: [[18.9, -34, oc], [19.7, -9], [23.2, -6], [23.7, -30]],
    o: [[18.9, 0], [19.3, 1], [23.2, 1], [23.7, 0]],
    blur: [[18.9, 14], [19.7, 0], [23.2, 0], [23.7, 14]],
  },
};
const SWEEPS = { android: [6.6, 19.5, 29.3], iphone: [29.4], mac: [9.9, 28.8], win: [29.6], friend: [19.8] };

function poseOf(name, T) {
  const tr = TRACKS[name];
  const g = (k, d) => (tr[k] ? kf(T, tr[k]) : d);
  return { x: g('x', 540), y: g('y', 960), s: g('s', 1), ry: g('ry', 0), rx: g('rx', 0), o: g('o', 1), blur: g('blur', 0) };
}

layer('actors', root => {
  ACT.mac = buildMac(root);
  ACT.win = buildWin(root);
  ACT.android = buildAndroid(root);
  ACT.iphone = buildIPhone(root);
  ACT.friend = buildFriendPhone(root);
  Object.entries(ACT).forEach(([k, a], i) => { a.name = k; a.ph = i * 1.7; });
  if (typeof buildScreens === 'function') buildScreens();
  return {};
}, T => {
  for (const [name, a] of Object.entries(ACT)) {
    const p = poseOf(name, T);
    a.cur = p;
    if (p.o <= 0.002) {
      if (a.vis !== false) { a.el.style.visibility = 'hidden'; a.vis = false; }
      continue;
    }
    a.vis = true;
    const fy = Math.sin(T * 0.9 + a.ph) * 7, fr = Math.sin(T * 0.55 + a.ph) * 1.6;
    tf(a.el, { x: p.x - a.w / 2, y: p.y - a.h / 2 + fy, p: 2400, ry: p.ry + fr, rx: p.rx, s: p.s, o: p.o, blur: p.blur });
    // specular sweep across the glass on landings
    let sw = -1;
    for (const t0 of SWEEPS[name] || []) if (T >= t0 && T < t0 + 1.1) sw = (T - t0) / 1.1;
    if (sw >= 0) { a.sweep.style.visibility = ''; a.sweep.style.transform = `translateX(${lerp(-70, 70, E.inOutSine(sw))}%)`; }
    else a.sweep.style.visibility = 'hidden';
    if (a.render) a.render(T);
  }
}, 20, { hookFit: true });

/** Centered full-width text block. */
const centered = (el, top, extra = {}) => css(el, { left: '0', width: W + 'px', top: top + 'px', textAlign: 'center', ...extra });
const kickerAt = (root, top, html) => { const k = h('div', 'kicker abs', root, html); css(k, { left: '0', width: W + 'px', justifyContent: 'center', top: top + 'px' }); return k; };

// ===================================================== 3. radar (6.1–9.3)
const RADAR_PEERS = [
  { name: "Maya's iPhone", ang: -52, dist: 0.68, m: 3, at: EV.peers[0], seed: 1 },
  { name: 'MacBook Pro', ang: 203, dist: 0.54, m: 1, at: EV.peers[1], seed: 2 },
  { name: 'Studio PC', ang: 126, dist: 0.76, at: EV.peers[2], seed: 3 },
  { name: 'Galaxy Tab', ang: 22, dist: 0.84, m: 6, at: EV.peers[3], seed: 4 },
];

scene('radar', [6.1, 9.3], root => {
  const s = {};
  s.kick = kickerAt(root, 285, '01 <b>/</b> Discover');
  s.head = h('div', 'h1 center abs mask', root, 'Nearby devices<br><span class="g">just appear.</span>');
  centered(s.head, 335, { fontSize: '92px' });
  s.hw = splitWords(s.head);
  return s;
}, (T, s) => {
  const ko = E.inCubic(ramp(T, 8.9, 9.25));
  tf(s.kick, { o: E.outCubic(ramp(T, 6.35, 6.75)) * (1 - ko), y: -ko * 30 });
  wordsIn(s.hw, T, 6.5, { stagger: 0.08, dur: 0.7 });
  wordsOut(s.hw, T, 8.95, { stagger: 0.02, dur: 0.35, dy: -0.3 });
});

// ======================================================= 4. send (8.9–16.1)
scene('send', [8.9, 16.15], async root => {
  const s = { fx: makeCanvas(root, W, H, 1) };
  s.kick = kickerAt(root, 262, '02 <b>/</b> Send');
  s.head = h('div', 'h2 center abs', root, '<span class="wm"><span class="w">Tap.</span></span> <span class="wm"><span class="w">Drop.</span></span> <span class="wm"><span class="w g">Done.</span></span>');
  centered(s.head, 300, { fontSize: '92px' });
  s.words = [...s.head.querySelectorAll('.w')];
  s.speed = h('div', 'speed', root, `<div class="num"><span class="v">108</span></div><div class="num" style="font-size:36px;color:#5CF2C0;margin-top:2px">MB/s</div><div class="lab" style="font-size:14px">local Wi-Fi</div>`);
  css(s.speed, { left: '20px', width: '260px', top: (SEND.phone.y - 90) + 'px' });
  s.sv = s.speed.querySelector('.v');
  s.imgs = await Promise.all([0, 1, 2, 3, 4, 5].map(async i => {
    const img = new Image();
    img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(photoThumb(96, 96, 300 + i, 14).replace('<svg ', '<svg xmlns="http://www.w3.org/2000/svg" '));
    await img.decode();
    return img;
  }));
  s.burstA = makeBurst({ seed: 21, n: 70, t0: EV.xferDone, x: 0, y: 0, speed: [200, 700], life: [0.6, 1.3], size: [1, 3.4], colors: [C.teal, C.phos, C.cyan] });
  s.burstB = makeBurst({ seed: 22, n: 90, t0: EV.xferDone + 0.05, x: 0, y: 0, speed: [220, 820], life: [0.6, 1.4], size: [1, 3.6], colors: [C.teal, C.phos, C.cyan, '#FFFFFF'] });
  return s;
}, (T, s) => {
  const x = s.fx.ctx;
  x.clearRect(0, 0, W, H);
  const out = E.inCubic(ramp(T, 15.6, 16.05));
  const own = STAGE.NT < HOOK_END ? 0 : 1;      // as the hook, the headline is the 'hookText' layer's
  tf(s.kick, { o: E.outCubic(ramp(T, 9.1, 9.5)) * (1 - out) * own });
  const times = [EV.tapPeer, EV.accept, EV.xferDone];
  s.words.forEach((w, i) => {
    const p = E.outQuart(ramp(T, times[i] - 0.05, times[i] + 0.5));
    const pop = 1 + 0.12 * Math.exp(-(T - times[i]) * 6) * (T >= times[i] ? 1 : 0);
    tf(w, { y: (1 - p) * 70 - out * 40, s: pop, o: p * (1 - out) * own, blur: (1 - p) * 10 + out * 8 });
  });
  const sp = env(T, EV.xferStart + 0.15, EV.xferDone + 0.7, 0.4, 0.4);
  tf(s.speed, { o: sp, s: 0.9 + 0.1 * sp, y: (1 - sp) * 20 });
  if (sp > 0) { const v = String(Math.round(xferSpeed(T))); if (s.sv.textContent !== v) s.sv.textContent = v; }
  // photos flying phone -> Mac, rising through the gap between the two devices
  const A = ACT.android.cur, M = ACT.mac.cur;
  if (A && M && T > EV.xferStart && T < EV.xferDone + 0.8) {
    const sx = A.x, sy = A.y - 0.5 * 636 * A.s + 36, ex = M.x, ey = M.y + 30;
    for (let i = 0; i < 40; i++) {
      const t0 = EV.xferStart + 0.05 + i * 0.085;
      if (t0 > EV.xferDone - 0.35) break;
      const q = (T - t0) / 0.75;
      if (q < 0 || q > 1) continue;
      const r = rng(i * 13 + 1);
      const e = E.inOutSine(q);
      const side = (r() < 0.5 ? -1 : 1) * (70 + r() * 150);
      const px = lerp(sx, ex, e) + Math.sin(Math.PI * e) * side, py = lerp(sy, ey, e);
      const size = lerp(60, 34, e) * (0.85 + r() * 0.3);
      const a = Math.min(1, q * 6, (1 - q) * 5);
      for (let k = 3; k >= 1; k--) {
        const e2 = E.inOutSine(Math.max(0, q - k * 0.03));
        x.globalAlpha = a * 0.12 * (4 - k);
        x.fillStyle = C.cyan;
        x.beginPath(); x.arc(lerp(sx, ex, e2) + Math.sin(Math.PI * e2) * side, lerp(sy, ey, e2), size * 0.32, 0, TAU); x.fill();
      }
      x.save();
      x.globalAlpha = a;
      x.translate(px, py); x.rotate((r() - 0.5) * 0.6 + (q - 0.5) * 0.4);
      x.shadowColor = 'rgba(92,242,192,0.6)'; x.shadowBlur = 18;
      roundRect(x, -size / 2 - 3, -size / 2 - 3, size + 6, size + 6, 10); x.fillStyle = '#fff'; x.fill();
      x.shadowBlur = 0;
      x.save(); roundRect(x, -size / 2, -size / 2, size, size, 8); x.clip();
      x.drawImage(s.imgs[i % s.imgs.length], -size / 2, -size / 2, size, size); x.restore();
      x.restore();
    }
    x.globalAlpha = 1;
  }
  if (A && M) {
    s.burstA(x, T, A.x, A.y - 120);
    s.burstB(x, T, M.x, M.y);
    shock(x, M.x, M.y, T, EV.xferDone + 0.05, { dur: 1.0, r0: 60, r1: 520, w: 4, col: C.phos, a: 0.7 });
  }
}, { hookFit: true });

// ================================================ 6. anyone (18.8–23.7)
scene('anyone', [18.8, 23.75], root => {
  const s = { fx: makeCanvas(root, W, H, 1) };
  s.kick = kickerAt(root, 262, '03 <b>/</b> Share to anyone');
  s.head = h('div', 'h1 center abs mask', root, 'No app?<br><span class="g">No problem.</span>');
  centered(s.head, 305, { fontSize: '100px' });
  s.hw = splitWords(s.head);
  s.chips = ['any camera', 'any browser', 'no sign-up'].map(t => h('div', 'xchip abs', root, `<span class="x ok">✓</span>${t}`));
  s.chips.forEach(c => css(c, { left: '0', top: '560px', fontSize: '23px', padding: '14px 22px 14px 15px', gap: '12px' }));
  s.afterLayout = () => {
    const tot = s.chips.reduce((a, c) => a + c.offsetWidth, 0) + 12 * (s.chips.length - 1);
    let x = (W - tot) / 2;
    s.chips.forEach(c => { c.style.left = x + 'px'; x += c.offsetWidth + 12; });
  };
  return s;
}, (T, s) => {
  const out = E.inCubic(ramp(T, 23.25, 23.65));
  tf(s.kick, { o: E.outCubic(ramp(T, 18.95, 19.3)) * (1 - out) });
  wordsIn(s.hw, T, EV.anyHead, { stagger: 0.12, dur: 0.7 });
  wordsOut(s.hw, T, 23.25, { stagger: 0.02, dur: 0.35 });
  s.chips.forEach((c, i) => {
    const t0 = EV.scanLock + 0.55 + i * 0.2, p = spring(T - t0, 2.3, 0.5), a = clamp((T - t0) / 0.2);
    tf(c, { y: (1 - p) * 26, s: 0.85 + 0.15 * p, o: a * (1 - out), blur: out * 6 });
  });
  // light bridge between the phones: scan lock, then the downloads flowing over Wi-Fi
  const x = s.fx.ctx;
  x.clearRect(0, 0, W, H);
  const A = ACT.android.cur, F = ACT.friend.cur;
  if (!A || !F || A.o < 0.5 || F.o < 0.5) return;
  const ax = A.x + 120, ay = A.y - 70, fx = F.x - 120, fy = F.y - 40;
  const scan = env(T, EV.scanLock - 0.1, EV.scanLock + 0.6, 0.08, 0.45);
  if (scan > 0) {
    const g = x.createLinearGradient(ax, 0, fx, 0);
    g.addColorStop(0, rgba(C.teal, 0.0)); g.addColorStop(0.5, rgba('#FFD60A', 0.55 * scan)); g.addColorStop(1, rgba('#FFD60A', 0.0));
    x.strokeStyle = g; x.lineWidth = 3; x.beginPath(); x.moveTo(ax, ay); x.lineTo(fx, fy); x.stroke();
  }
  const flow = env(T, DL.t0 - 0.1, DL.ends[0] + 0.1, 0.2, 0.3);
  if (flow > 0) {
    for (let i = 0; i < 22; i++) {
      const u = ((T - DL.t0) * 1.6 + i / 22) % 1;
      const r = rng(i + 400);
      const px = lerp(ax, fx, u), py = lerp(ay, fy, u) - Math.sin(Math.PI * u) * (30 + r() * 50) + (r() - 0.5) * 26;
      const a = flow * Math.sin(Math.PI * u);
      const gg = x.createRadialGradient(px, py, 0, px, py, 10);
      gg.addColorStop(0, rgba('#ffffff', a)); gg.addColorStop(0.35, rgba(AURORA[i % 4], 0.6 * a)); gg.addColorStop(1, rgba(AURORA[i % 4], 0));
      x.fillStyle = gg; x.beginPath(); x.arc(px, py, 10, 0, TAU); x.fill();
    }
  }
  shock(x, F.x, F.y - 100, T, EV.delivered, { dur: 0.9, r0: 40, r1: 420, w: 4, col: C.teal, a: 0.7 });
});

// ============================================== 7. pillars (23.4–27.7)
scene('pillars', [23.4, 27.7], root => {
  const s = { fx: makeCanvas(root, W, H, 1) };
  s.lines = ['No accounts.', 'No ads.', 'No tracking.'].map(t => {
    const e = h('div', 'h1 center abs', root, t);
    css(e, { left: '0', width: W + 'px', top: '850px', fontSize: '112px' });
    return e;
  });
  s.final = h('div', 'abs center', root, '<span class="g" style="padding:0 .05em">Just drop it.</span>');
  css(s.final, { left: '0', width: W + 'px', top: '830px', font: "600 150px/1.05 Sora", letterSpacing: '-0.055em' });
  s.burst = makeBurst({ seed: 66, n: 120, t0: EV.justDrop, x: 540, y: 930, speed: [300, 1100], life: [0.6, 1.5], size: [1, 4], drag: 2.4 });
  return s;
}, (T, s) => {
  const x = s.fx.ctx;
  x.clearRect(0, 0, W, H);
  const col = E.inQuart(ramp(T, EV.justDrop - 0.12, EV.justDrop + 0.12));
  s.lines.forEach((e, i) => {
    const t0 = EV.words[i];
    if (T < t0 - 0.02) { op(e, 0); return; }
    const p = E.outQuart(ramp(T, t0, t0 + 0.32));
    let slot = 0;
    for (let j = i + 1; j < 3; j++) slot += E.outQuart(ramp(T, EV.words[j], EV.words[j] + 0.32));
    const newest = 1 - clamp(slot);
    const y = (1 - p) * 90 - slot * 130 - col * 300;
    tf(e, { y, s: (0.88 + 0.12 * newest) * lerp(1.25, 1, p), o: p * lerp(0.28, 1, newest) * (1 - col), blur: (1 - p) * 14 + col * 14 });
  });
  const f = E.outExpo(ramp(T, EV.justDrop, EV.justDrop + 0.4));
  const fo = E.inCubic(ramp(T, 27.2, 27.65));
  tf(s.final, { s: lerp(1.7, 1, f) * (1 - 0.12 * fo), o: clamp((T - EV.justDrop) / 0.08) * (1 - fo), blur: (1 - f) * 24 + fo * 10 });
  s.final.style.filter = (s.final.style.filter === 'none' ? '' : s.final.style.filter) + ` drop-shadow(0 0 ${30 + 30 * Math.exp(-(T - EV.justDrop) * 2)}px rgba(92,242,192,0.40))`;
  s.burst(x, T);
  shock(x, 540, 930, T, EV.justDrop, { dur: 1.0, r0: 80, r1: 1100, w: 8, col: C.teal });
  shock(x, 540, 930, T, EV.justDrop + 0.08, { dur: 1.3, r0: 60, r1: 1300, w: 5, col: C.phos, a: 0.5 });
  EV.words.forEach((t0, i) => shock(x, 540, 930, T, t0, { dur: 0.7, r0: 160, r1: 760, w: 3, col: AURORA[i], a: 0.45 }));
});

// ============================================== 8. outro (28.1–33.5)
scene('outro', [28.1, 33.51], root => {
  const s = { fx: makeCanvas(root, W, H, 1) };
  s.icon = h('div', 'appicon abs', root, APP_ICON_SVG);
  css(s.icon, { width: '140px', height: '140px', left: '470px', top: '285px' });
  s.word = h('div', 'wordmark abs mask', root);
  css(s.word, { fontSize: '112px', top: '450px' });
  'CrossDrop'.split('').forEach(ch => { const m = h('span', 'wm', s.word); h('span', 'w', m, ch); });
  s.chars = [...s.word.querySelectorAll('.w')];
  s.tag = h('div', 'sub center abs mask', root, 'Share anything with<br>any device nearby.');
  centered(s.tag, 590, { fontSize: '40px', color: '#C8D0D8' });
  s.tw = splitWords(s.tag);
  s.plat = h('div', 'abs center', root, 'Free on&nbsp;&nbsp;<b>Android</b>&nbsp;&nbsp;·&nbsp;&nbsp;<b>iPhone</b><br><b>Mac</b>&nbsp;&nbsp;·&nbsp;&nbsp;<b>Windows</b>&nbsp;&nbsp;·&nbsp;&nbsp;<b>Linux</b>');
  centered(s.plat, 715, { font: "500 32px/1.5 Inter", color: '#9AA6B2', letterSpacing: '.01em' });
  s.names = [...s.plat.querySelectorAll('b')];
  s.names.forEach(b => css(b, { color: '#F4F7F9', fontWeight: '600' }));
  s.afterLayout = () => { css(s.word, { left: ((W - s.word.offsetWidth) / 2) + 'px' }); };
  s.iconC = { x: 540, y: 355 };
  return s;
}, (T, s) => {
  const x = s.fx.ctx;
  x.clearRect(0, 0, W, H);
  const t0 = EV.finale + 0.1;
  const ip = spring(T - t0, 1.8, 0.5), ia = clamp((T - t0) / 0.2);
  tf(s.icon, { s: 0.5 + 0.5 * ip, o: ia, r: (1 - ip) * -12 });
  s.chars.forEach((c, i) => {
    const p = E.outQuart(ramp(T, EV.finale + 0.25 + i * 0.04, EV.finale + 0.9 + i * 0.04));
    tf(c, { y: (1 - p) * 120, o: p, blur: (1 - p) * 6 });
  });
  s.word.style.filter = `drop-shadow(0 0 ${(22 + 14 * G.pulse).toFixed(1)}px rgba(92,242,192,0.22))`;
  wordsIn(s.tw, T, EV.finale + 0.85, { stagger: 0.07, dur: 0.65 });
  const pl = E.outCubic(ramp(T, EV.outroNames[0] - 0.5, EV.outroNames[0] - 0.05));
  tf(s.plat, { o: pl, y: (1 - pl) * 18 });
  s.names.forEach((b, i) => {
    const tn = EV.outroNames[i];
    const k = T >= tn ? Math.exp(-(T - tn) * 2.5) : 0;
    b.style.textShadow = k > 0.01 ? `0 0 ${(24 * k).toFixed(1)}px rgba(92,242,192,${(0.9 * k).toFixed(3)})` : 'none';
    b.style.color = k > 0.01 ? `rgb(${Math.round(lerp(244, 92, k))},${Math.round(lerp(247, 242, k))},${Math.round(lerp(249, 192, k))})` : '#F4F7F9';
  });
  for (const [ts, col, a] of [[EV.finale + 0.1, C.teal, 0.6], [EV.lastPing, C.teal, 0.9], [EV.lastPing + 0.1, C.phos, 0.5], [EV.lastPing + 0.22, C.teal, 0.35]])
    shock(x, s.iconC.x, s.iconC.y, T, ts, { dur: 2.2, r0: 80, r1: 1500, w: 5, col, a });
  const g = env(T, EV.lastPing, 33.2, 0.1, 1.2);
  if (g > 0) {
    const rg = x.createRadialGradient(s.iconC.x, s.iconC.y, 0, s.iconC.x, s.iconC.y, 300);
    rg.addColorStop(0, rgba(C.teal, 0.25 * g)); rg.addColorStop(1, rgba(C.teal, 0));
    x.fillStyle = rg; x.fillRect(s.iconC.x - 300, s.iconC.y - 300, 600, 600);
  }
});

// ============================== the opening headline (cut time, 0–4.0)
// The first frame is the payoff (photos flying phone -> laptop) with the question already on screen:
// no fade-in, no logo. TikTok's viewers left the v3 Reel at 0:02, during its dark intro.
layer('hookText', root => {
  const s = {};
  const mk = (html, size) => { const e = h('div', 'h1 center abs mask nowrap', root, html); centered(e, 278, { fontSize: size + 'px', lineHeight: '1.06' }); return e; };
  s.a = mk('Still emailing files<br><span class="g">to yourself?</span>', 100);
  s.b = mk('CrossDrop sends them<br><span class="g">in seconds.</span>', 88);
  s.bw = splitWords(s.b);
  return s;
}, (N, s) => {
  if (N >= HOOK_END) { op(s.a, 0); op(s.b, 0); return; }
  // A: fully there at frame 0, settling from a slight push-in; leaves as the second line is spoken
  const set = E.outExpo(ramp(N, 0, 0.5));
  const aOut = E.inCubic(ramp(N, HK.swap - 0.18, HK.swap + 0.02));
  tf(s.a, { s: lerp(1.08, 1, set), y: -aOut * 50, o: 1 - aOut, blur: aOut * 10 });
  // B: words rise in, pulse when the last photo lands, leave with the devices
  op(s.b, 1);
  if (N < HK.out) wordsIn(s.bw, N, HK.swap, { stagger: 0.05, dur: 0.42, blur: 8 });
  else wordsOut(s.bw, N, HK.out, { stagger: 0.015, dur: 0.3 });
  const pulse = N >= HK.land ? Math.exp(-(N - HK.land) * 7) : 0;
  s.b.style.transform = `scale(${(1 + 0.05 * pulse).toFixed(4)})`;
}, 40, { raw: true });

// ============================================== finishing layers
layer('vignette', root => { h('div', 'vignette', root); return {}; }, () => {}, 80, { noShake: true });
layer('grain', root => { initGrain(); return { c: makeCanvas(root, W, H, 1) }; }, (T, s) => drawGrain(s.c.ctx, W, H, STAGE.frame, 0.032), 90, { noShake: true });
const FLASHES = [[EV.justDrop, 0.35, 0.4], [EV.finale, 0.25, 0.5]];
layer('flash', root => ({ el: h('div', 'flash', root) }), (T, s) => {
  let a = 0;
  for (const [t0, k, d] of FLASHES) if (T >= t0 && T < t0 + d) a = Math.max(a, k * (1 - (T - t0) / d) ** 2);
  // a short, soft flash on each hard cut (cut time)
  const N = STAGE.NT;
  for (const c of CUT) if (c.n0 > 0 && c.name !== 'outro' && N >= c.n0 && N < c.n0 + 0.22) a = Math.max(a, 0.16 * (1 - (N - c.n0) / 0.22) ** 2);
  op(s.el, a);
}, 95, { noShake: true });
