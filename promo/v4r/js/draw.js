// Canvas renderers for the "Sonar" look: the radar (same geometry as the app's
// RadarCanvas.kt), the transfer progress ring, the ink-and-mint stage, plus
// promo-only ambience (grain, particles, shockwaves, QR).
'use strict';

const C = {
  ink: '#06080C', sheet: '#13171D', nav: '#161A20',
  mint: '#5CF2C0', mintText: '#7CF5CD', onMint: '#04130D',
  text: '#F4F7F9', text2: '#C8D0D8', dim: '#9AA6B2', faint: '#8B97A3',
  amber: '#FFC163', violet: '#A48BFF', sky: '#4CC9FF', coral: '#FF9A76', danger: '#FF6B6B', dangerText: '#FF9B9B',
  // names the scenes were written with
  deep: '#06080C', soft: '#13171D', raised: '#161A20', high: '#1F252D',
  teal: '#5CF2C0', tealDim: '#3CC89B', cyan: '#7CF5CD', phos: '#C4FAE8',
};
const rgba = (hex, a) => {
  const n = parseInt(hex.slice(1), 16);
  return `rgba(${(n >> 16) & 255},${(n >> 8) & 255},${n & 255},${clamp(a).toFixed(4)})`;
};
/** Mint -> near-white ramp: particles, chunk rows and sparks stay in one hue. */
const AURORA = [C.mint, '#7CF5CD', '#A9F7DC', '#E3FDF4'];

/** Backing-store helper: canvas with CSS size (w,h) and pixel ratio k. */
function makeCanvas(parent, w, h, k = 2, cls = '') {
  const c = h_canvas(parent, cls);
  c.width = Math.round(w * k); c.height = Math.round(h * k);
  c.style.width = w + 'px'; c.style.height = h + 'px';
  c.style.position = 'absolute'; c.style.left = '0'; c.style.top = '0';
  c.k = k; c.cw = w; c.ch = h;
  c.ctx = c.getContext('2d');
  return c;
}
function h_canvas(parent, cls) { const c = document.createElement('canvas'); if (cls) c.className = cls; if (parent) parent.appendChild(c); return c; }

function roundRect(ctx, x, y, w, h, r) {
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.arcTo(x + w, y, x + w, y + h, r);
  ctx.arcTo(x + w, y + h, x, y + h, r);
  ctx.arcTo(x, y + h, x, y, r);
  ctx.arcTo(x, y, x + w, y, r);
  ctx.closePath();
}

// ------------------------------------------------------------------ icons
// The app's stroke icons (ui/CdIcons.kt): 24-unit viewBox, round caps and joins.
const _rect = (x, y, w, h, r) => `M${x + r} ${y}h${w - 2 * r}a${r} ${r} 0 0 1 ${r} ${r}v${h - 2 * r}a${r} ${r} 0 0 1 ${-r} ${r}h${-(w - 2 * r)}a${r} ${r} 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a${r} ${r} 0 0 1 ${r} ${-r}z`;
const _circ = (cx, cy, r) => `M${cx - r} ${cy}a${r} ${r} 0 1 0 ${2 * r} 0a${r} ${r} 0 1 0 ${-2 * r} 0z`;
const _FOLDER = 'M4 7a2 2 0 0 1 2-2h4l2 2h6a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z';
const IP = {
  radar: [_circ(12, 12, 9), _circ(12, 12, 4.5)],
  transfers: ['M7 4v16M4 7l3-3 3 3M17 20V4M14 17l3 3 3-3'],
  inbox: ['M3 13l3-8h12l3 8v6H3z', 'M3 13h5l1 2h6l1-2h5'],
  sliders: ['M4 7h10M18 7h2M4 17h4M12 17h8', _circ(16, 7, 2), _circ(10, 17, 2)],
  phone: [_rect(7, 2.5, 10, 19, 2.5), 'M11 18.5h2'],
  laptop: [_rect(4, 5, 16, 11, 1.5), 'M2 19h20'],
  tablet: [_rect(4.5, 2.5, 15, 19, 2.5), 'M11 18.5h2'],
  monitor: [_rect(3, 4, 18, 12, 1.5), 'M9 20h6M12 16v4'],
  drive: [_rect(3, 13, 18, 7, 2), 'M5 13l2.5-8h9L19 13M7 16.5h.01M10 16.5h.01'],
  wifi: ['M2 9a15 15 0 0 1 20 0M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0M12 19.5h.01'],
  photo: [_rect(3, 4, 18, 16, 3), _circ(9, 10, 1.8), 'M21 16l-5-5-9 9'],
  doc: ['M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z', 'M14 3v5h5M9 13h6M9 17h4'],
  video: [_rect(3, 6, 13, 12, 2), 'M16 10l5-3v10l-5-3'],
  folder: [_FOLDER],
  qr: [_rect(3, 3, 7, 7, 1), _rect(14, 3, 7, 7, 1), _rect(3, 14, 7, 7, 1), 'M14 14h3v3h-3zM20 14v.01M14 20h.01M17 20h4v-3'],
  arrowRight: ['M5 12h14M13 6l6 6-6 6'],
  arrowUp: ['M12 19V5M6 11l6-6 6 6'],
  arrowDown: ['M12 5v14M6 13l6 6 6-6'],
  chevLeft: ['M15 6l-6 6 6 6'],
  chevRight: ['M9 6l6 6-6 6'],
  check: ['M5 12.5l4.5 4.5L19 7'],
  close: ['M6 6l12 12M18 6L6 18'],
  lock: [_rect(5, 11, 14, 10, 2), 'M8 11V8a4 4 0 0 1 8 0v3'],
  shield: ['M12 3l8 3v6c0 4.5-3.4 8-8 9-4.6-1-8-4.5-8-9V6z', 'M8.5 12l2.5 2.5 4.5-5'],
  copy: [_rect(8, 8, 12, 12, 2.5), 'M16 8V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h2'],
  globe: [_circ(12, 12, 9), 'M3 12h18M12 3c2.5 2.7 3.8 5.7 3.8 9s-1.3 6.3-3.8 9c-2.5-2.7-3.8-5.7-3.8-9S9.5 5.7 12 3z'],
  download: ['M12 4v12M6 11l6 6 6-6M5 20h14'],
};
const _P2D = {};
/** Stroke an app icon centred on (cx, cy) at `size` px. */
function strokeIcon(ctx, name, cx, cy, size, color, sw = 1.9) {
  const ps = _P2D[name] || (_P2D[name] = IP[name].map(d => new Path2D(d)));
  ctx.save();
  ctx.translate(cx - size / 2, cy - size / 2); ctx.scale(size / 24, size / 24);
  ctx.strokeStyle = color; ctx.lineWidth = sw; ctx.lineCap = 'round'; ctx.lineJoin = 'round';
  for (const p of ps) ctx.stroke(p);
  ctx.restore();
}
/** Best-guess device glyph from its name (same heuristic as the app). */
function deviceIcon(name) {
  const n = name.toLowerCase();
  if (/ipad|tablet|\btab\b/.test(n)) return 'tablet';
  if (/macbook|laptop|notebook/.test(n)) return 'laptop';
  if (/imac|desktop|windows|\bpc\b|studio/.test(n)) return 'monitor';
  if (/drive|vault/.test(n)) return 'drive';
  return 'phone';
}

// ---------------------------------------------------------------- the radar

/**
 * Sonar radar on a transparent canvas. `o.peers`: [{name, ang (deg), dist
 * (fraction of the radius), at (appear T), m (metres, optional — Wi-Fi-only
 * peers have none and get a dashed ring), tap (T), hot}]. The nearest peer
 * with a distance glows.
 */
function drawRadar(ctx, w, h, T, o = {}) {
  const dp = o.dp || 1;
  const cx = o.cx ?? w / 2, cy = o.cy ?? h / 2;
  const maxR = o.maxR ?? (Math.min(w - 20 * dp, h - 8 * dp) / 2);
  ctx.clearRect(0, 0, w, h);
  ctx.save();
  // sweep: soft wedge with a crisp leading edge, 5 s per turn
  const th = ((T / 5) * TAU + (o.sweepOff || 0)) % TAU;
  const span = (70 * Math.PI) / 180;
  const cg = ctx.createConicGradient(th - span, cx, cy);
  cg.addColorStop(0, rgba(C.mint, 0));
  cg.addColorStop(span / TAU, rgba(C.mint, 0.25));
  cg.addColorStop(Math.min(1, span / TAU + 0.0015), rgba(C.mint, 0));
  cg.addColorStop(1, rgba(C.mint, 0));
  ctx.fillStyle = cg;
  ctx.beginPath(); ctx.moveTo(cx, cy); ctx.arc(cx, cy, maxR, th - span, th); ctx.closePath(); ctx.fill();
  // two eased pulses, half a cycle apart
  const pt = (T / 3.2) % 1;
  for (let k = 0; k < 2; k++) {
    const ph = (pt + k * 0.5) % 1, e = 1 - (1 - ph) ** 2.4;
    ctx.strokeStyle = rgba(C.mint, 0.7 * (1 - ph)); ctx.lineWidth = 1.5 * dp;
    ctx.beginPath(); ctx.arc(cx, cy, maxR * (0.35 + 0.65 * e), 0, TAU); ctx.stroke();
  }
  // static rings
  ctx.lineWidth = 1 * dp;
  for (const [f, a] of [[0.35, 0.12], [0.676, 0.08], [1, 0.05]]) {
    ctx.strokeStyle = `rgba(255,255,255,${a})`;
    ctx.beginPath(); ctx.arc(cx, cy, maxR * f, 0, TAU); ctx.stroke();
  }
  // peers
  const live = (o.peers || []).filter(p => T >= p.at);
  const nearest = live.filter(p => p.m).sort((a, b) => a.m - b.m)[0];
  const bobT = (T / 4.3) * TAU;
  for (const p of o.peers || []) {
    if (T < p.at) continue;
    const dt = T - p.at;
    const pop = spring(dt, 2.4, 0.42);
    const a = (p.ang * Math.PI) / 180;
    const r = maxR * p.dist;
    const px = cx + r * Math.cos(a), py = cy + r * Math.sin(a) + Math.sin(bobT + (p.seed || 0)) * 4 * dp;
    p._x = px; p._y = py;
    if (dt < 1.1) {                                   // discovery ping
      const q = dt / 1.1;
      ctx.strokeStyle = rgba(C.mint, 0.8 * (1 - q) ** 1.5); ctx.lineWidth = 2 * dp * (1 - q) + 0.5;
      ctx.beginPath(); ctx.arc(px, py, 28 * dp * (0.7 + 2.4 * E.outCubic(q)), 0, TAU); ctx.stroke();
    }
    let hot = p.hot || 0;
    if (p.tap !== undefined && T >= p.tap) {
      const q = (T - p.tap) / 0.9;
      if (q < 1) {
        ctx.strokeStyle = rgba(C.mint, 0.9 * (1 - q)); ctx.lineWidth = 3 * dp * (1 - q) + 0.6;
        ctx.beginPath(); ctx.arc(px, py, 28 * dp * (0.8 + 2.0 * E.outCubic(q)), 0, TAU); ctx.stroke();
      }
      hot = Math.max(hot, 1 - clamp(q * 0.6));
    }
    ctx.save();
    ctx.translate(px, py); ctx.scale(pop, pop); ctx.translate(-px, -py);
    ctx.globalAlpha = clamp(dt / 0.12) * (o.alpha ?? 1);
    drawPeerNode(ctx, px, py, p, dp, p === nearest, hot);
    ctx.restore();
  }
  drawSelfNode(ctx, cx, cy, o.self || 'Pixel 9', o.selfIcon || 'phone', dp, o.selfHint !== false);
  ctx.restore();
}

function drawPeerNode(ctx, x, y, p, dp, nearest, hot) {
  const R = 28 * dp, lit = nearest || hot > 0.02;
  if (lit) {
    const gl = ctx.createRadialGradient(x, y, R * 0.6, x, y, R * 2.1);
    gl.addColorStop(0, rgba(C.mint, 0.20 + 0.35 * hot)); gl.addColorStop(1, rgba(C.mint, 0));
    ctx.fillStyle = gl; ctx.beginPath(); ctx.arc(x, y, R * 2.1, 0, TAU); ctx.fill();
  }
  ctx.fillStyle = C.ink; ctx.beginPath(); ctx.arc(x, y, R, 0, TAU); ctx.fill();
  ctx.fillStyle = `rgba(255,255,255,${p.m ? 0.08 + 0.10 * hot : 0.04 + 0.10 * hot})`; ctx.beginPath(); ctx.arc(x, y, R, 0, TAU); ctx.fill();
  ctx.lineWidth = (1 + 0.6 * hot) * dp;
  if (!p.m && hot < 0.02) ctx.setLineDash([3 * dp, 3 * dp]);
  ctx.strokeStyle = lit ? rgba(C.mint, 0.5 + 0.5 * hot) : `rgba(255,255,255,${p.m ? 0.14 : 0.25})`;
  ctx.beginPath(); ctx.arc(x, y, R - 0.5 * dp, 0, TAU); ctx.stroke();
  ctx.setLineDash([]);
  strokeIcon(ctx, p.icon || deviceIcon(p.name), x, y, 24 * dp, C.text, 1.8);
  ctx.textAlign = 'center'; ctx.textBaseline = 'top';
  ctx.font = `600 ${13 * dp}px Inter`; ctx.fillStyle = C.text;
  ctx.fillText(p.name, x, y + R + 7 * dp);
  ctx.font = `600 ${11 * dp}px Inter`; ctx.fillStyle = nearest ? C.mint : C.dim;
  ctx.fillText(p.m ? `≈ ${p.m} m` : 'Wi-Fi', x, y + R + 25 * dp);
}

function drawSelfNode(ctx, x, y, name, icon, dp, hint) {
  const R = 38 * dp;
  const g = ctx.createRadialGradient(x, y, R * 0.8, x, y, R * 2.3);
  g.addColorStop(0, rgba(C.mint, 0.42)); g.addColorStop(1, rgba(C.mint, 0));
  ctx.fillStyle = g; ctx.beginPath(); ctx.arc(x, y, R * 2.3, 0, TAU); ctx.fill();
  ctx.fillStyle = rgba(C.mint, 0.15); ctx.beginPath(); ctx.arc(x, y, R + 8 * dp, 0, TAU); ctx.fill();
  ctx.fillStyle = C.mint; ctx.beginPath(); ctx.arc(x, y, R, 0, TAU); ctx.fill();
  strokeIcon(ctx, icon, x, y, 28 * dp, C.onMint, 1.9);
  ctx.textAlign = 'center'; ctx.textBaseline = 'top';
  ctx.font = `600 ${14 * dp}px Sora`; ctx.fillStyle = C.text;
  ctx.fillText(name, x, y + R + 12 * dp);
  if (hint) {
    ctx.font = `400 ${11 * dp}px Inter`; ctx.fillStyle = C.dim;
    ctx.fillText('you · tap to rename', x, y + R + 32 * dp);
  }
}

// ------------------------------------------------------ transfer progress ring

/**
 * The transfer ring (TransferScreen.kt): a quiet track, a round-capped mint
 * arc from 12 o'clock and a blurred glow under it. o: level 0..1, lw (px),
 * color, flare 0..1 (completion flash).
 */
function drawRing(ctx, cx, cy, r, o = {}) {
  const level = clamp(o.level ?? 0), lw = o.lw || 12, col = o.color || C.mint, flare = clamp(o.flare ?? 0);
  ctx.save();
  ctx.lineCap = 'round';
  ctx.strokeStyle = 'rgba(255,255,255,0.07)'; ctx.lineWidth = lw;
  ctx.beginPath(); ctx.arc(cx, cy, r, 0, TAU); ctx.stroke();
  if (level > 0.001) {
    const a0 = -Math.PI / 2, a1 = a0 + TAU * level;
    ctx.shadowColor = rgba(col, 0.55 + 0.4 * flare); ctx.shadowBlur = lw * (1.3 + 1.6 * flare);
    ctx.strokeStyle = col; ctx.lineWidth = lw;
    ctx.beginPath(); ctx.arc(cx, cy, r, a0, a1); ctx.stroke();
    ctx.shadowBlur = 0;
  }
  if (flare > 0.01) {
    ctx.strokeStyle = rgba(col, 0.35 * flare); ctx.lineWidth = 1.5;
    ctx.beginPath(); ctx.arc(cx, cy, r + lw * (0.9 + 1.4 * flare), 0, TAU); ctx.stroke();
  }
  ctx.restore();
}

/** The brand mark on a canvas: a ring (drawn on from 12 o'clock by `draw`) and its dot. */
function drawMark(ctx, cx, cy, R, o = {}) {
  const draw = clamp(o.draw ?? 1), dot = o.dot ?? 1, glow = o.glow ?? 0.5, col = o.color || C.mint;
  ctx.save();
  if (glow > 0) {
    const g = ctx.createRadialGradient(cx, cy, R * 0.2, cx, cy, R * 1.55);
    g.addColorStop(0, rgba(col, 0.34 * glow)); g.addColorStop(1, rgba(col, 0));
    ctx.fillStyle = g; ctx.beginPath(); ctx.arc(cx, cy, R * 1.55, 0, TAU); ctx.fill();
  }
  ctx.shadowColor = rgba(col, 0.7 * glow); ctx.shadowBlur = R * 0.3 * glow;
  if (draw > 0.001) {
    ctx.strokeStyle = col; ctx.lineWidth = R / 6; ctx.lineCap = draw < 0.999 ? 'round' : 'butt';
    ctx.beginPath(); ctx.arc(cx, cy, (R * 11) / 12, -Math.PI / 2, -Math.PI / 2 + TAU * draw); ctx.stroke();
  }
  if (dot > 0.001) { ctx.fillStyle = col; ctx.beginPath(); ctx.arc(cx, cy, (R / 3) * dot, 0, TAU); ctx.fill(); }
  ctx.restore();
}

// ------------------------------------------------------------ ink-and-mint stage

const SKY = { off: null, dust: null };

function initSky() {
  const portrait = typeof H !== 'undefined' && H > W;
  SKY.bw = portrait ? 216 : 384; SKY.bh = portrait ? 384 : 216;
  SKY.off = document.createElement('canvas');
  SKY.off.width = SKY.bw; SKY.off.height = SKY.bh;
  SKY.octx = SKY.off.getContext('2d');
  SKY.soft = document.createElement('canvas');
  SKY.soft.width = SKY.bw; SKY.soft.height = SKY.bh;
  SKY.sctx = SKY.soft.getContext('2d');
  const r = rng(42);
  SKY.dust = Array.from({ length: 110 }, () => ({
    x: r(), y: r(), z: 0.25 + r() * 0.75, s: 0.5 + r() ** 3 * 1.6, ph: r() * TAU, sp: 0.4 + r() * 1.4, mint: r() < 0.3,
  }));
}

/**
 * The stage: near-black ink lit by a few slow mint glows, with faint drifting
 * dust for depth. o: level (overall 0..1+), pulse (beat 0..1), drift (px
 * parallax), curtain (0..1 — how wide the key light opens), stars (dust alpha).
 */
function drawSky(ctx, w, h, T, o = {}) {
  const lv = o.level ?? 1, pulse = o.pulse ?? 0, open = o.curtain ?? 0.55;
  const x = SKY.octx, ow = SKY.off.width, oh = SKY.off.height;
  x.globalCompositeOperation = 'source-over';
  x.fillStyle = C.ink; x.fillRect(0, 0, ow, oh);
  x.globalCompositeOperation = 'lighter';
  const glows = [
    [0.50, 0.44, 0.50 + 0.22 * open, 0.150],     // key light, centre stage
    [0.84, 0.16, 0.42, 0.070],
    [0.12, 0.88, 0.46, 0.060],
    [0.92, 0.92, 0.30, 0.035],
  ];
  glows.forEach(([bx, by, rs, a], i) => {
    const px = (bx + 0.05 * Math.sin(T * 0.10 + i * 1.9)) * ow;
    const py = (by + 0.05 * Math.cos(T * 0.08 + i * 1.3)) * oh;
    const rr = rs * Math.max(ow, oh) * 0.75;
    const g = x.createRadialGradient(px, py, 0, px, py, rr);
    const aa = a * lv * (1 + 0.30 * pulse);
    g.addColorStop(0, rgba(C.mint, aa)); g.addColorStop(0.5, rgba(C.mint, aa * 0.32)); g.addColorStop(1, rgba(C.mint, 0));
    x.fillStyle = g; x.fillRect(0, 0, ow, oh);
  });
  x.globalCompositeOperation = 'source-over';
  // smooth away gradient dither before the 5x upscale (it would show as a mesh)
  SKY.sctx.clearRect(0, 0, ow, oh);
  SKY.sctx.filter = 'blur(2px)';
  SKY.sctx.drawImage(SKY.off, -4, -4, ow + 8, oh + 8);
  SKY.sctx.filter = 'none';
  ctx.imageSmoothingEnabled = true; ctx.imageSmoothingQuality = 'high';
  ctx.drawImage(SKY.soft, 0, 0, w, h);
  // dust (parallax)
  const drift = o.drift || 0, sl = (o.stars ?? 1) * 0.55;
  for (const s of SKY.dust) {
    const tw = 0.55 + 0.45 * Math.sin(T * s.sp + s.ph);
    let sx = (s.x * w + drift * s.z * 0.6) % w; if (sx < 0) sx += w;
    const sy = (s.y * h - T * 3 * s.z) % h;
    ctx.globalAlpha = clamp((0.10 + 0.34 * tw) * s.z * sl);
    ctx.fillStyle = s.mint ? C.mint : '#ffffff';
    ctx.beginPath(); ctx.arc(sx, sy < 0 ? sy + h : sy, s.s * (0.6 + 0.4 * s.z), 0, TAU); ctx.fill();
  }
  ctx.globalAlpha = 1;
}

// ------------------------------------------------------------- film grain

const GRAIN = { tiles: [] };
function initGrain() {
  const r = rng(7);
  for (let k = 0; k < 6; k++) {
    const c = document.createElement('canvas'); c.width = c.height = 256;
    const x = c.getContext('2d'); const img = x.createImageData(256, 256);
    for (let i = 0; i < img.data.length; i += 4) {
      const v = r() * 255;
      img.data[i] = img.data[i + 1] = img.data[i + 2] = v; img.data[i + 3] = 255;
    }
    x.putImageData(img, 0, 0);
    GRAIN.tiles.push(c);
  }
}
function drawGrain(ctx, w, h, frame, alpha = 0.035) {
  ctx.clearRect(0, 0, w, h);
  const tile = GRAIN.tiles[frame % GRAIN.tiles.length];
  const pat = ctx.createPattern(tile, 'repeat');
  const r = rng(frame * 31 + 5);
  const ox = Math.floor(r() * 256), oy = Math.floor(r() * 256);
  ctx.save(); ctx.globalAlpha = alpha; ctx.translate(-ox, -oy);
  ctx.fillStyle = pat; ctx.fillRect(0, 0, w + 256, h + 256); ctx.restore();
}

// ------------------------------------------------------- analytic particles

/** Deterministic burst. Returns draw(ctx, T). */
function makeBurst({ seed = 1, n = 80, t0 = 0, x = 0, y = 0, speed = [200, 900], life = [0.6, 1.4], size = [1.2, 4], colors = AURORA, drag = 2.2, gravity = 0, spread = TAU, dir = 0, glow = true }) {
  const r = rng(seed);
  const ps = Array.from({ length: n }, () => {
    const a = dir + (r() - 0.5) * spread;
    const v = lerp(speed[0], speed[1], r() ** 1.5);
    return { vx: Math.cos(a) * v, vy: Math.sin(a) * v, life: lerp(life[0], life[1], r()), s: lerp(size[0], size[1], r() ** 2), c: colors[Math.floor(r() * colors.length)], tw: r() * TAU };
  });
  return (ctx, T, ox = 0, oy = 0) => {
    const dt = T - t0;
    if (dt < 0) return;
    for (const p of ps) {
      if (dt > p.life) continue;
      const k = (1 - Math.exp(-drag * dt)) / drag;
      const px = x + ox + p.vx * k, py = y + oy + p.vy * k + 0.5 * gravity * dt * dt;
      const a = (1 - dt / p.life) ** 1.4 * (0.7 + 0.3 * Math.sin(dt * 18 + p.tw));
      if (glow) {
        const g = ctx.createRadialGradient(px, py, 0, px, py, p.s * 5);
        g.addColorStop(0, rgba(p.c, a * 0.5)); g.addColorStop(1, rgba(p.c, 0));
        ctx.fillStyle = g; ctx.beginPath(); ctx.arc(px, py, p.s * 5, 0, TAU); ctx.fill();
      }
      ctx.fillStyle = rgba('#ffffff', a * 0.9);
      ctx.beginPath(); ctx.arc(px, py, p.s * 0.7, 0, TAU); ctx.fill();
    }
  };
}

/** Glowing expanding ring (sonar shockwave). */
function shock(ctx, x, y, T, t0, { dur = 1.0, r0 = 10, r1 = 900, w = 6, col = C.teal, a = 0.9 } = {}) {
  const dt = T - t0;
  if (dt < 0 || dt > dur) return;
  const q = dt / dur, e = E.outCubic(q);
  const rr = lerp(r0, r1, e);
  ctx.save();
  ctx.strokeStyle = rgba(col, a * (1 - q) ** 1.3);
  ctx.lineWidth = Math.max(0.5, w * (1 - q));
  ctx.shadowColor = col; ctx.shadowBlur = 18;
  ctx.beginPath(); ctx.arc(x, y, rr, 0, TAU); ctx.stroke();
  ctx.restore();
}

// ------------------------------------------------------------------- QR

function qrMatrix(text) {
  const q = qrcode(0, 'M');
  q.addData(text); q.make();
  const n = q.getModuleCount();
  const m = [];
  for (let r = 0; r < n; r++) { m.push([]); for (let c = 0; c < n; c++) m[r].push(q.isDark(r, c)); }
  return m;
}
function qrSvg(text, size, { fg = '#06080C', bg = '#ffffff', quiet = 2, round = 0.0 } = {}) {
  const m = qrMatrix(text), n = m.length, tot = n + quiet * 2, u = size / tot;
  let d = '';
  for (let r = 0; r < n; r++) for (let c = 0; c < n; c++) if (m[r][c]) d += `M${((c + quiet) * u).toFixed(2)} ${((r + quiet) * u).toFixed(2)}h${u.toFixed(2)}v${u.toFixed(2)}h-${u.toFixed(2)}z`;
  return `<svg xmlns="http://www.w3.org/2000/svg" width="${size}" height="${size}" viewBox="0 0 ${size} ${size}" shape-rendering="crispEdges"><rect width="100%" height="100%" rx="${size * round}" fill="${bg}"/><path d="${d}" fill="${fg}"/></svg>`;
}
