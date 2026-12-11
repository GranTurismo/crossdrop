// DOM builders: devices, desktops and the CrossDrop screens in the "Sonar"
// design, recreated from the Compose sources (Root.kt, RadarScreen.kt,
// TransferScreen.kt, IncomingOfferSheet.kt, QrShareScreen.kt,
// DriveHostScreen.kt) and the share.html web client.
'use strict';

// --------------------------------------------------------------- icons
const svg = (s, body, extra = '') => `<svg width="${s}" height="${s}" viewBox="0 0 24 24" fill="none" ${extra}>${body}</svg>`;
/** An app stroke icon (path data lives in draw.js so the canvas can use it too). */
const appIcon = name => (c, s = 22, sw = 1.9) => svg(s, `<g stroke="${c}" stroke-width="${sw}" stroke-linecap="round" stroke-linejoin="round">${IP[name].map(d => `<path d="${d}"/>`).join('')}</g>`);
const ICON = {
  ...Object.fromEntries(Object.keys(IP).map(k => [k, appIcon(k)])),
  // OS-chrome glyphs (status bars, Finder, Explorer, the video player)
  gear: (c, s = 22) => {
    let p = '';
    for (let i = 0; i < 8; i++) { const a = i * Math.PI / 4 + Math.PI / 8; p += `M${(12 + Math.cos(a) * 7.44).toFixed(2)} ${(12 + Math.sin(a) * 7.44).toFixed(2)}L${(12 + Math.cos(a) * 10.56).toFixed(2)} ${(12 + Math.sin(a) * 10.56).toFixed(2)}`; }
    return svg(s, `<g stroke="${c}" stroke-width="1.7" stroke-linecap="round"><path d="${p}"/><circle cx="12" cy="12" r="6.24"/><circle cx="12" cy="12" r="2.16"/></g>`);
  },
  wifi: (c, s = 16) => svg(s, `<g fill="${c}"><path d="M12 19.5l3.2-3.6a4.6 4.6 0 0 0-6.4 0z"/><path d="M5.4 12.6l1.8 2a6.9 6.9 0 0 1 9.6 0l1.8-2a9.6 9.6 0 0 0-13.2 0z" opacity=".95"/><path d="M2 9l1.8 2a11.9 11.9 0 0 1 16.4 0L22 9A14.6 14.6 0 0 0 2 9z" opacity=".95"/></g>`),
  signal: (c, s = 16) => svg(s, `<g fill="${c}"><rect x="2" y="15" width="3.6" height="5" rx="1"/><rect x="7.4" y="11.5" width="3.6" height="8.5" rx="1"/><rect x="12.8" y="8" width="3.6" height="12" rx="1"/><rect x="18.2" y="4.5" width="3.6" height="15.5" rx="1"/></g>`),
  battery: (c, w = 26) => `<svg width="${w}" height="${w * 0.5}" viewBox="0 0 26 13" fill="none"><rect x=".7" y=".7" width="21.6" height="11.6" rx="3.2" stroke="${c}" stroke-opacity=".55" stroke-width="1.2"/><rect x="2.4" y="2.4" width="16.4" height="8.2" rx="1.8" fill="${c}"/><path d="M23.8 4.4v4.2c.9-.3 1.5-1.1 1.5-2.1s-.6-1.8-1.5-2.1z" fill="${c}" fill-opacity=".55"/></svg>`,
  search: (c, s = 16) => svg(s, `<g stroke="${c}" stroke-width="2" stroke-linecap="round"><circle cx="10.5" cy="10.5" r="6.5"/><path d="M15.5 15.5L20 20"/></g>`),
  play: (c, s = 16) => svg(s, `<path d="M7 4.5v15l12.5-7.5z" fill="${c}"/>`),
  pause: (c, s = 16) => svg(s, `<g fill="${c}"><rect x="6" y="4.5" width="4" height="15" rx="1.2"/><rect x="14" y="4.5" width="4" height="15" rx="1.2"/></g>`),
  clock: (c, s = 16) => svg(s, `<g stroke="${c}" stroke-width="1.7" stroke-linecap="round"><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3.5 2"/></g>`),
  home: (c, s = 16) => svg(s, `<path d="M4 11l8-6.5 8 6.5V20h-5.5v-5.5h-5V20H4z" stroke="${c}" stroke-width="1.7" stroke-linejoin="round"/>`),
};

/** The brand mark: mint ring + dot (24 / 2 / 8). */
const markSvg = (s, c = '#5CF2C0') => `<svg width="${s}" height="${s}" viewBox="0 0 24 24" fill="none"><circle cx="12" cy="12" r="11" stroke="${c}" stroke-width="2"/><circle cx="12" cy="12" r="4" fill="${c}"/></svg>`;

// macOS-style blue folder and Windows-11-style yellow folder (original vector art).
function folderMac(s = 84) {
  return `<svg width="${s}" height="${s * 0.8}" viewBox="0 0 100 80"><defs><linearGradient id="fmb" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#8dd0fa"/><stop offset="1" stop-color="#4aa6ec"/></linearGradient></defs><path d="M6 10a6 6 0 0 1 6-6h22l7 7h47a6 6 0 0 1 6 6v53a6 6 0 0 1-6 6H12a6 6 0 0 1-6-6z" fill="#3c8fd8"/><rect x="4" y="18" width="92" height="60" rx="6" fill="url(#fmb)"/><rect x="4" y="18" width="92" height="2" rx="1" fill="#c4e8ff" opacity=".7"/></svg>`;
}
function folderWin(s = 84) {
  return `<svg width="${s}" height="${s * 0.8}" viewBox="0 0 100 80"><defs><linearGradient id="fwy" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffd86b"/><stop offset="1" stop-color="#f4b400"/></linearGradient></defs><path d="M4 12a5 5 0 0 1 5-5h24l8 8h50a5 5 0 0 1 5 5v50a5 5 0 0 1-5 5H9a5 5 0 0 1-5-5z" fill="#d99a00"/><path d="M4 26a5 5 0 0 1 5-5h82a5 5 0 0 1 5 5v44a5 5 0 0 1-5 5H9a5 5 0 0 1-5-5z" fill="url(#fwy)"/></svg>`;
}
/** Generated "photo" thumbnail: a little landscape at some hour of the day, seeded. */
function photoThumb(w, hh, seed, radius = 10) {
  const r = rng(seed * 97 + 3);
  const skies = [['#FFC163', '#FF7A59'], ['#7FD8FF', '#2B6CB0'], ['#B8F5DD', '#1F8F7A'], ['#FFC9B0', '#8E6BD6'], ['#FFE2A8', '#3E8FB0'], ['#C3B5FF', '#34408F']];
  const [a, b] = skies[Math.floor(r() * skies.length)];
  const sun = 0.2 + r() * 0.6, hill = 0.55 + r() * 0.2;
  return `<svg width="${w}" height="${hh}" viewBox="0 0 100 100" preserveAspectRatio="none" style="display:block;border-radius:${radius}px"><defs><linearGradient id="pt${seed}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${b}"/><stop offset="1" stop-color="${a}"/></linearGradient></defs><rect width="100" height="100" fill="url(#pt${seed})"/><circle cx="${sun * 100}" cy="34" r="${9 + r() * 6}" fill="#fff" opacity=".88"/><path d="M0 ${hill * 100} Q 30 ${hill * 100 - 18} 55 ${hill * 100 - 4} T 100 ${hill * 100 - 10} V100 H0z" fill="#0B1A1E" opacity=".55"/><path d="M0 ${hill * 100 + 14} Q 40 ${hill * 100} 70 ${hill * 100 + 10} T 100 ${hill * 100 + 6} V100 H0z" fill="#06080C" opacity=".75"/></svg>`;
}

const STATUS_ICONS = (os) => os === 'ios'
  ? `${ICON.signal('#F4F7F9', 17)}${ICON.wifi('#F4F7F9', 17)}${ICON.battery('#F4F7F9', 27)}`
  : `${ICON.wifi('#F4F7F9', 15)}${ICON.signal('#F4F7F9', 15)}${ICON.battery('#F4F7F9', 24)}`;

// ------------------------------------------------------------ app icon
// Brand mark on ink with a glow, a radar sweep and two faint sonar rings.
const APP_ICON_SVG = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108"><defs><radialGradient id="icg" cx="50%" cy="50%" r="50%"><stop offset="0" stop-color="#5CF2C0" stop-opacity=".34"/><stop offset=".55" stop-color="#5CF2C0" stop-opacity=".08"/><stop offset="1" stop-color="#5CF2C0" stop-opacity="0"/></radialGradient><linearGradient id="icw" x1="52" y1="12" x2="90" y2="38" gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="#5CF2C0" stop-opacity="0"/><stop offset="1" stop-color="#5CF2C0" stop-opacity=".34"/></linearGradient></defs><rect width="108" height="108" fill="#06080C"/><circle cx="54" cy="54" r="54" fill="url(#icg)"/><path d="M54 54L54 4A50 50 0 0 1 97.3 29Z" fill="url(#icw)"/><circle cx="54" cy="54" r="36" fill="none" stroke="#fff" stroke-opacity=".11"/><circle cx="54" cy="54" r="49.5" fill="none" stroke="#fff" stroke-opacity=".07"/><circle cx="54" cy="54" r="21.3" fill="none" stroke="#5CF2C0" stroke-width="3.9"/><circle cx="54" cy="54" r="7.7" fill="#5CF2C0"/></svg>`;

const NAV = ['radar', 'transfers', 'inbox', 'sliders'];
const anyCard = () => `<div class="tile">${ICON.qr('#5CF2C0', 22)}</div><div><div class="t">Send to anyone</div><div class="s">No app needed. They scan a QR code.</div></div><div class="go">${ICON.arrowRight('#04130D', 18, 2.2)}</div>`;

// ---------------------------------------------------------- mobile app
/**
 * CrossDrop on a phone: brand row, "Radar", the radar itself, the "Send to
 * anyone" card and the floating pill nav. Returns handles scenes poke each frame.
 */
function buildMobileApp(ui, os, self) {
  const W = os === 'ios' ? 393 : 412, H = os === 'ios' ? 846 : 903;
  const top = os === 'ios' ? 60 : 46;
  const app = h('div', 'app ' + os, ui);
  h('div', 'glowbg', app);
  h('div', 'sb', app, `<span>9:41</span><span class="r">${STATUS_ICONS(os)}</span>`);
  if (os === 'ios') h('div', 'island', app); else h('div', 'punch', app);
  const main = h('div', 'main', app);
  css(main, { position: 'absolute', inset: '0' });
  css(h('div', 'brandrow', main, `<div class="bm">${markSvg(24)}CrossDrop</div><span class="gchip"><i></i>Wi-Fi · local only</span>`), { top: top + 'px' });
  css(h('div', 'ptitle', main, 'Radar'), { top: (top + 52) + 'px' });
  const sub = css(h('div', 'psub', main, 'Looking for devices…'), { top: (top + 98) + 'px' });
  const navTop = H - (os === 'ios' ? 26 : 28) - 64, cardTop = navTop - 12 - 72;
  const rTop = top + 118, rH = cardTop - 6 - rTop;
  const rbox = h('div', 'radarbox', main); css(rbox, { top: rTop + 'px', height: rH + 'px' });
  const cv = makeCanvas(rbox, W, rH, 2);
  css(h('div', 'anycard', main, anyCard()), { top: cardTop + 'px' });
  css(h('div', 'pillnav', main, NAV.map((n, i) => i === 0 ? `<div class="it on">${ICON[n]('#04130D', 22, 2)}<span>Radar</span></div>` : `<div class="it">${ICON[n]('#AEB8C2', 22)}</div>`).join('')), { top: navTop + 'px' });
  if (os === 'ios') h('div', 'homebar', app); else h('i', 'handle', app);
  const scrim = h('div', 'scrim', app); op(scrim, 0);
  const touch = h('div', 'touch', app); op(touch, 0);
  return { os, W, H, app, main, cv, sub, scrim, touch, rTop, rH, peerN: -1, layers: {} };
}

/** Draw the radar into a mobile/desktop app handle and keep the count line in step. */
function renderRadar(st, T, peers, opts = {}) {
  const c = st.cv;
  drawRadar(c.ctx, c.width, c.height, T, { dp: c.k * (opts.dpMul || 1), peers, self: opts.self || 'Pixel 9', selfIcon: opts.selfIcon || 'phone', sweepOff: opts.sweepOff || 0, selfHint: opts.hint !== false });
  let n = 0;
  for (const p of peers) if (T >= p.at) n++;
  if (n !== st.peerN) { st.peerN = n; st.sub.textContent = n ? `${n} device${n === 1 ? '' : 's'} nearby` : 'Looking for devices…'; }
}

/** The send sheet: who it goes to, then two big tiles. */
function buildChooser(st, peerName, meta = '≈ 1 m · Wi-Fi') {
  const sh = h('div', 'sheet', st.app, `<div class="grab"></div>
    <div class="sendto"><div class="av">${ICON[deviceIcon(peerName)]('#5CF2C0', 28)}</div><div><div class="l">Send to</div><div class="n">${peerName}</div><div class="m">${meta}</div></div></div>
    <div class="tiles"><div class="tile2 mint" data-k="media">${ICON.photo('#04130D', 30)}<div class="tt">Photos &amp;<br>videos</div><div class="ts">Gallery, albums, Google Photos</div></div>
      <div class="tile2">${ICON.doc('#F4F7F9', 30)}<div class="tt">Files</div><div class="ts">Any type, pick several</div></div></div>
    <div class="infocard">${ICON.shield('#5CF2C0', 20)}<span>Straight to this device, end-to-end encrypted, never through a server.</span></div>
    <div class="pbtn glass">Cancel</div>`);
  st.layers.chooser = sh;
  st.layers.chooserOpt = sh.querySelector('[data-k=media]');
  tf(sh, { y: 600, o: 0 });
  return sh;
}

/** Transfer screen: route, progress ring, speed, 6-digit code. */
function buildXfer(st, { dir = 'up', me = 'Pixel 9', peer = 'MacBook Pro', sas = '482917', ring = 250, compact = false } = {}) {
  const ov = h('div', 'ovl', st.app);
  h('div', 'backdrop', ov);
  const col = h('div', 'xfer' + (compact ? ' compact' : ''), ov);
  const node = (name, mine) => `<div class="rn${mine ? ' me' : ''}"><b>${ICON[deviceIcon(name)](mine ? '#04130D' : '#F4F7F9', 22)}</b><span>${name}</span></div>`;
  const up = dir === 'up';
  col.innerHTML = `<div class="xtop"><span class="cbtn">${ICON.chevLeft('#F4F7F9', 20)}</span><span class="spill"><i></i><b></b></span></div>
    <div class="route">${up ? node(me, true) : node(peer, false)}<div class="rl"></div>${up ? node(peer, false) : node(me, true)}</div>
    <div class="ringc"><div class="rc"><div class="rwait">Waiting for<br>${peer}…</div><div class="pct"><b>0</b><small>%</small></div><div class="fn"></div><div class="fi"></div></div>
      <div class="rdone"><span class="ck">${ICON.check('#04130D', 34, 2.6)}</span><em>${up ? 'Delivered' : 'Received'}</em></div></div>
    <div class="stats"><div class="stat"><span>Speed</span><b class="sp">—</b></div><div class="stat"><span>${up ? 'Sent' : 'Received'}</span><b class="by"></b></div></div>
    <div class="codecard"><div class="ch">${ICON.shield('#5CF2C0', 18)}<b>Verification code</b><span>match it on ${peer}</span></div><div class="digits">${[...sas].map(d => `<i>${d}</i>`).join('')}</div></div>
    <div class="xbtns"></div>`;
  const q = sel => col.querySelector(sel);
  const host = q('.ringc'); css(host, { width: ring + 'px', height: ring + 'px' });
  const cv = makeCanvas(null, ring, ring, 2); host.insertBefore(cv, host.firstChild);
  const rlW = Math.min(st.W, compact ? 400 : 440) - 36 - 176;
  const rcv = makeCanvas(q('.rl'), rlW, 46, 2);
  st.layers.xfer = ov;
  st.xfer = { ov, cv, rcv, ring, up, pill: q('.spill b'), rc: q('.rc'), wait: q('.rwait'), pct: q('.pct'), num: q('.pct b'), fn: q('.fn'), fi: q('.fi'), done: q('.rdone'), sp: q('.sp'), by: q('.by'), btns: q('.xbtns'), last: {} };
  op(ov, 0);
  return ov;
}

/** s: { state: 'wait' | 'go' | 'done', level, pct, file, fi, speed, bytes, doneT } */
function renderXfer(st, T, s) {
  const x = st.xfer, c = x.cv, k = c.k, ctx = c.ctx, cx = c.width / 2, cy = c.height / 2;
  const R = (x.ring / 2 - 22) * k, lw = 13 * k;
  ctx.clearRect(0, 0, c.width, c.height);
  if (s.state === 'wait') {
    drawRing(ctx, cx, cy, R, { level: 0, lw });
    const a = T * 2.6;
    ctx.save(); ctx.lineCap = 'round'; ctx.strokeStyle = rgba(C.mint, 0.8); ctx.lineWidth = lw; ctx.shadowColor = rgba(C.mint, 0.6); ctx.shadowBlur = lw * 1.2;
    ctx.beginPath(); ctx.arc(cx, cy, R, a, a + 0.85); ctx.stroke(); ctx.restore();
  } else drawRing(ctx, cx, cy, R, { level: s.state === 'done' ? 1 : s.level, lw, flare: s.state === 'done' ? Math.exp(-s.doneT * 2.2) : 0 });
  // route: dashed link with packets flowing sender -> receiver
  const r = x.rcv, rc = r.ctx, y = r.height / 2;
  rc.clearRect(0, 0, r.width, r.height);
  rc.setLineDash([4 * k, 5 * k]); rc.strokeStyle = 'rgba(255,255,255,0.24)'; rc.lineWidth = 1.5 * k;
  rc.beginPath(); rc.moveTo(4 * k, y); rc.lineTo(r.width - 4 * k, y); rc.stroke(); rc.setLineDash([]);
  if (s.state === 'go') for (let i = 0; i < 3; i++) {
    const u = (T * 0.85 + i / 3) % 1, px = lerp(8 * k, r.width - 8 * k, u), a = Math.min(1, u * 8, (1 - u) * 8);
    const g = rc.createRadialGradient(px, y, 0, px, y, 11 * k);
    g.addColorStop(0, rgba(C.mint, 0.55 * a)); g.addColorStop(1, rgba(C.mint, 0));
    rc.fillStyle = g; rc.beginPath(); rc.arc(px, y, 11 * k, 0, TAU); rc.fill();
    rc.fillStyle = rgba(C.mint, a); rc.beginPath(); rc.arc(px, y, 4.2 * k, 0, TAU); rc.fill();
  }
  const set = (key, el, v, prop = 'textContent') => { if (x.last[key] !== v) { el[prop] = v; x.last[key] = v; } };
  set('pill', x.pill, s.state === 'wait' ? 'Waiting to accept' : s.state === 'done' ? 'Complete' : x.up ? 'Sending' : 'Receiving');
  if (x.last.state !== s.state) {
    x.last.state = s.state;
    show(x.wait, s.state === 'wait'); show(x.pct, s.state !== 'wait'); show(x.fn, s.state !== 'wait'); show(x.fi, s.state !== 'wait');
    x.btns.innerHTML = s.state !== 'done' ? '<div class="pbtn danger">Cancel transfer</div><div class="pbtn glass">Hide</div>'
      : x.up ? '<div class="pbtn glass">Done</div><div class="pbtn mint">Send more</div>'
        : `<div class="pbtn glass">Done</div><div class="pbtn mint">${ICON.inbox('#04130D', 19, 2)}Open inbox</div>`;
  }
  set('num', x.num, String(s.pct ?? 0));
  set('fn', x.fn, s.file || '');
  set('fi', x.fi, s.fi || '');
  set('sp', x.sp, s.speed || '—');
  set('by', x.by, s.bytes || '');
  const d = s.state === 'done' ? s.doneT : -1;
  op(x.rc, d < 0 ? 1 : 1 - clamp(d / 0.12));
  tf(x.done, { s: d < 0 ? 0.6 : 0.6 + 0.4 * spring(d, 2.3, 0.5), o: d < 0 ? 0 : clamp(d / 0.14) });
}

/** "Send to anyone": the QR overlay with its three-step strip. */
function buildQrShare(st, url, files) {
  const ov = h('div', 'ovl', st.app);
  h('div', 'backdrop', ov);
  const col = h('div', 'qrs', ov);
  col.innerHTML = `<div class="phead"><span class="cbtn">${ICON.chevLeft('#F4F7F9', 20)}</span>Send to anyone</div>
    <div class="steps"><div class="on">Waiting for a scan</div><div>Receiver connected</div><div>Delivered</div></div>
    <div class="qrwrap"><div class="qrcard">${qrSvg(url, 232, { quiet: 0 })}</div></div>
    <div class="cap">Scan with any camera — no app needed</div>
    <div class="linkrow"><span class="u">${url.replace('http://', '').replace(/\/$/, '')}</span><span class="cp">${ICON.copy('#04130D', 16, 2.1)}Copy link</span></div>
    <div class="gcard list">${files.map(f => `<div class="frow"><div class="ftile ${f.k}">${ICON[f.icon](f.col, 19)}</div><div class="nm">${f.name}</div><div class="sz">${f.size}</div></div>`).join('')}</div>
    <div class="pbtn danger">Stop sharing</div>`;
  st.layers.qrs = ov;
  st.qrs = { ov, steps: [...col.querySelectorAll('.steps div')], cap: col.querySelector('.cap'), wrap: col.querySelector('.qrwrap'), last: '' };
  op(ov, 0);
  return ov;
}

/** Wireless Drive, switched on. */
function buildDrive(st, url, pin) {
  const ov = h('div', 'ovl', st.app);
  h('div', 'backdrop', ov);
  const col = h('div', 'drv', ov);
  col.innerHTML = `<div class="phead"><span class="cbtn">${ICON.chevLeft('#F4F7F9', 20)}</span>Wireless Drive</div>
    <div class="livecard"><div class="on"><i></i>Drive is on</div><div class="fo">Sharing <b style="color:#F4F7F9;font-weight:600">DCIM</b> · view &amp; download only</div><div class="cn">No devices connected</div>
      <div class="io"><div>↑ Sent<b class="up">0 B</b></div><div>↓ Received<b>0 B</b></div></div></div>
    <div class="gcard addrcard"><div class="q">${qrSvg(url, 108, { quiet: 0 })}</div><div><label>Address</label><div class="u">${url}</div><label>Passcode</label><div class="pin">${pin}</div></div></div>
    <div class="gcard togcard"><div class="tog"><div><div class="tt">Guests can add &amp; edit files</div><div class="ts">View &amp; download only</div></div><span class="sw"></span></div>
      <div class="tog"><div><div class="tt">4-digit passcode</div><div class="ts">Needed to open the drive</div></div><span class="sw on"></span></div></div>
    <div class="gcard concard"><div class="ct">Connect from another device</div><div class="seg"><span class="on">Mac</span><span>Windows</span><span>Browser</span></div></div>
    <div class="pbtn danger">Stop sharing drive</div>`;
  st.layers.drv = ov;
  st.drv = { ov, dot: col.querySelector('.on i'), cn: col.querySelector('.cn'), up: col.querySelector('.up') };
  op(ov, 0);
  return ov;
}

// -------------------------------------------------------------- devices
function buildAndroid(parent, self = 'Pixel 9') {
  const el = h('div', 'dev phone android', parent);
  h('div', 'shadow', el);
  h('i', 'btn', el).style.cssText = 'top:138px;height:44px';
  h('i', 'btn', el).style.cssText = 'top:206px;height:86px';
  h('div', 'body', el);
  const scr = h('div', 'screen', el);
  const ui = h('div', 'ui', scr);
  const st = buildMobileApp(ui, 'android', self);
  h('div', 'glare', scr);
  const sweep = h('div', 'sweep', scr);
  return { el, w: 300, h: 636, scr, ui, app: st, sweep };
}

function buildIPhone(parent, { color = '', self = "Maya's iPhone", app = true } = {}) {
  const el = h('div', 'dev phone iphone ' + color, parent);
  h('div', 'shadow', el);
  h('i', 'btn', el).style.cssText = 'left:-3px;top:112px;height:30px';
  h('i', 'btn', el).style.cssText = 'left:-3px;top:162px;height:54px';
  h('i', 'btn', el).style.cssText = 'left:-3px;top:228px;height:54px';
  h('i', 'btn', el).style.cssText = 'right:-3px;top:180px;height:86px';
  h('div', 'body', el);
  h('div', 'bezel', el);
  const scr = h('div', 'screen', el);
  const ui = h('div', 'ui', scr);
  const st = app ? buildMobileApp(ui, 'ios', self) : null;
  h('div', 'glare', scr);
  const sweep = h('div', 'sweep', scr);
  return { el, w: 300, h: 623, scr, ui, app: st, sweep };
}

/** Desktop CrossDrop window: the pill nav on its side as a rail, then the radar. */
function buildDesktopApp(parent, kind, self) {
  const win = h('div', 'window cdwin' + (kind === 'win' ? ' w11' : ''), parent);
  const tbH = kind === 'win' ? 34 : 30;
  if (kind === 'win') {
    h('div', 'titlebar', win, `<span style="width:18px;height:18px;border-radius:5px;overflow:hidden;display:block">${APP_ICON_SVG}</span><span>CrossDrop</span><span class="ctl"><span>—</span><span>▢</span><span>✕</span></span>`);
  } else {
    h('div', 'titlebar', win, `<span class="lights"><i></i><i></i><i></i></span><span class="ttl">CrossDrop</span>`);
  }
  const body = h('div', 'cdbody', win); css(body, { top: tbH + 'px' });
  h('div', 'rail', body, `<div class="pill">${NAV.map((n, i) => `<div class="it${i === 0 ? ' on' : ''}">${ICON[n](i === 0 ? '#04130D' : '#AEB8C2', 22, i === 0 ? 2 : 1.9)}</div>`).join('')}</div>`);
  const content = h('div', 'cdcontent', body);
  h('div', 'glowbg', content);
  const CW = 1000, CH = 760 - tbH;
  css(h('div', 'ptitle', content, 'Radar'), { left: '22px', top: '22px' });
  const sub = css(h('div', 'psub', content, 'Looking for devices…'), { left: '23px', top: '68px' });
  css(h('span', 'gchip', content, '<i></i>Local network only'), { position: 'absolute', right: '26px', top: '26px' });
  const cardTop = CH - 22 - 72, rTop = 84, rH = cardTop - 6 - rTop;
  const rbox = h('div', 'radarbox', content); css(rbox, { top: rTop + 'px', height: rH + 'px' });
  const cv = makeCanvas(rbox, CW, rH, 1.25);
  css(h('div', 'anycard', content, anyCard()), { top: cardTop + 'px', left: '240px', right: '240px' });
  const scrim = h('div', 'scrim', content); op(scrim, 0);
  return { win, content, app: content, cv, sub, scrim, W: CW, H: CH, layers: {}, peerN: -1, touch: null };
}

function buildMac(parent, self = 'MacBook Pro') {
  const el = h('div', 'dev mac', parent);
  h('div', 'shadow', el);
  const lid = h('div', 'lid', el);
  const scr = h('div', 'screen', lid);
  const desk = h('div', 'desk mac-desk', scr);
  css(desk, { width: '1280px', height: '829px', transform: 'scale(0.682813)' });
  h('div', 'menubar', desk, `<b>CrossDrop</b><span>File</span><span>Edit</span><span>View</span><span>Window</span><span>Help</span><span class="r">${ICON.battery('#fff', 26)}${ICON.wifi('#fff', 17)}${ICON.search('#fff', 15)}<span>Sun Nov 1&nbsp;&nbsp;9:41 AM</span></span>`);
  const dapp = buildDesktopApp(desk, 'mac', self);
  css(dapp.win, { left: '100px', top: '52px' });
  h('div', 'notch', lid);
  h('div', 'glare', scr);
  const sweep = h('div', 'sweep', scr);
  const base = h('div', 'base', el); h('div', 'lip', base);
  return { el, w: 1010, h: 622, desk, scr, app: dapp, sweep };
}

function buildWin(parent, self = 'Studio PC') {
  const el = h('div', 'dev wlap', parent);
  h('div', 'shadow', el);
  const lid = h('div', 'lid', el);
  const scr = h('div', 'screen', lid);
  const desk = h('div', 'desk win-desk', scr);
  css(desk, { width: '1280px', height: '834px', transform: 'scale(0.66875)' });
  const dapp = buildDesktopApp(desk, 'win', self);
  css(dapp.win, { left: '100px', top: '14px' });
  h('div', 'taskbar', desk, `<div class="search">${ICON.search('rgba(255,255,255,.75)', 15)}<span>Search</span></div>
    <div class="ti">${folderWin(28)}</div><div class="ti">${ICON.globe('#7cc4ff', 24)}</div>
    <div class="ti act"><span style="width:26px;height:26px;border-radius:7px;overflow:hidden;display:block">${APP_ICON_SVG}</span></div>
    <div class="ti">${ICON.gear('#c9d1e0', 24)}</div>
    <div class="tray">${ICON.wifi('#fff', 16)}${ICON.battery('#fff', 24)}<span>9:41 AM<br>11/1/2026</span></div>`);
  h('div', 'cam', lid);
  h('div', 'glare', scr);
  const sweep = h('div', 'sweep', scr);
  const base = h('div', 'base', el); h('div', 'lip', base);
  return { el, w: 990, h: 612, desk, scr, app: dapp, sweep };
}

/** Incoming offer: takes the whole window, with the auto-decline countdown ring. */
function buildDesktopOffer(dapp, { from = 'Pixel 9', files, total, count = 24 }) {
  const ov = h('div', 'ovl', dapp.content);
  h('div', 'backdrop', ov);
  const col = h('div', 'ocol', ov);
  col.innerHTML = `<span class="spill up"><i></i><b>INCOMING FILES</b></span>
    <div class="oav"><div class="in">${ICON[deviceIcon(from)]('#F4F7F9', 42, 1.6)}</div></div>
    <div class="ot">${from} wants to send<br>you ${count} photos</div>
    <div class="os">${total} · auto-declines in <b class="cd">45 s</b></div>
    <div class="gcard ocard">${files.map((f, i) => `<div class="frow"><div class="ftile">${photoThumb(36, 36, 300 + i, 0)}</div><div class="nm">${f.name}</div><div class="sz">${f.size}</div></div>`).join('')}<div class="more">+ ${count - files.length} more</div></div>
    <div class="xbtns"><div class="pbtn glass dec">Decline</div><div class="pbtn mint acc">${ICON.check('#04130D', 19, 2.5)}<span>Accept</span></div></div>`;
  const av = col.querySelector('.oav');
  const cv = makeCanvas(null, 150, 150, 2); av.insertBefore(cv, av.firstChild);
  dapp.layers.offer = ov;
  dapp.layers.accept = col.querySelector('.acc');
  dapp.offer = { cv, cd: col.querySelector('.cd'), last: '' };
  op(ov, 0);
  return ov;
}

// ------------------------------------------------- floating OS windows (S8)
function buildFinder(parent) {
  const w = h('div', 'window finder', parent);
  const items = [['Camera', 'f'], ['Movies', 'f'], ['Music', 'f'], ['Documents', 'f'], ['Screenshots', 'f'], ['aurora-trip.mp4', 'v'], ['beach-day.mp4', 'v2'], ['sunset.jpg', 'p'], ['itinerary.pdf', 'd'], ['notes.txt', 'd2']];
  w.innerHTML = `<div class="side"><span class="lights"><i></i><i></i><i></i></span>
      <div class="sec">Favorites</div>
      <div class="row">${ICON.clock('#4aa6ec', 17)}Recents</div><div class="row">${ICON.home('#4aa6ec', 17)}Home</div><div class="row">${ICON.monitor('#4aa6ec', 17)}Desktop</div><div class="row">${ICON.doc('#4aa6ec', 17)}Documents</div><div class="row">${ICON.arrowDown('#4aa6ec', 17)}Downloads</div>
      <div class="sec">Locations</div>
      <div class="row">${ICON.monitor('rgba(255,255,255,.7)', 17)}MacBook Pro</div>
      <div class="row sel">${ICON.drive('#5CF2C0', 17)}Pixel Drive<span class="ej">⏏</span></div>
      <div class="row">${ICON.globe('rgba(255,255,255,.7)', 17)}Network</div></div>
    <div class="main"><div class="tb"><span class="nav">‹ ›</span><span>Pixel Drive</span><span class="r"><span>▦</span><span>⋯</span>${ICON.search('rgba(255,255,255,.6)', 16)}</span></div>
      <div class="grid">${items.map(([n, k], i) => `<div class="fitem" data-n="${n}"><div class="ico">${k === 'f' ? folderMac(86) : k[0] === 'v' || k === 'p' ? `<div style="padding:4px 0">${photoThumb(84, 60, 40 + i, 6)}</div>` : `<div style="width:56px;height:70px;margin:0 14px;border-radius:6px;background:linear-gradient(#f4f6fb,#d8dde8);display:grid;place-items:center;font:700 11px Inter;color:#6a7390">${n.split('.').pop().toUpperCase()}</div>`}</div><span class="lbl">${n}</span></div>`).join('')}</div>
      <div class="path">${ICON.drive('rgba(255,255,255,.55)', 13)}<span>Pixel Drive</span><span style="margin-left:auto">10 items · read only</span></div></div>`;
  return { el: w, video: w.querySelector('[data-n="aurora-trip.mp4"]') };
}

function buildExplorer(parent) {
  const w = h('div', 'window explorer', parent);
  const items = [['Camera', 'f'], ['Movies', 'f'], ['Music', 'f'], ['Documents', 'f'], ['Screenshots', 'f'], ['aurora-trip.mp4', 'v'], ['beach-day.mp4', 'v'], ['sunset.jpg', 'p'], ['itinerary.pdf', 'd'], ['notes.txt', 'd']];
  w.innerHTML = `<div class="tabs"><div class="tab">${ICON.drive('#5CF2C0', 16)}<span>Pixel Drive</span><span class="x">✕</span></div><span style="padding:0 12px 9px;opacity:.8;align-self:flex-end">+</span><span class="ctl"><span>—</span><span>▢</span><span>✕</span></span></div>
    <div class="addr"><span style="opacity:.7">←  →  ↑  ⟳</span><div class="box">${ICON.globe('rgba(255,255,255,.7)', 15)}<span>Network</span><span style="opacity:.5">›</span><span>Pixel Drive</span><span style="opacity:.5">›</span></div><div class="srch">Search Pixel Drive</div></div>
    <div class="cmd"><span>⊕ New</span><span style="opacity:.6">✂  ⧉  ⎘</span><span>⇅ Sort</span><span>☰ View</span><span style="margin-left:auto;opacity:.8">⋯</span></div>
    <div class="bx"><div class="nav">
        <div class="row">${ICON.home('#c9d1e0', 16)}Home</div><div class="row">${ICON.photo('#c9d1e0', 16)}Gallery</div>
        <div class="row" style="margin-top:10px">${ICON.monitor('#7cc4ff', 16)}This PC</div><div class="row">${ICON.globe('#7cc4ff', 16)}Network</div>
        <div class="row sel" style="padding-left:28px">${ICON.drive('#5CF2C0', 16)}Pixel Drive</div></div>
      <div class="files">${items.map(([n, k], i) => `<div class="fitem" data-n="${n}"><div class="ico" style="padding:4px 8px">${k === 'f' ? folderWin(84) : k === 'd' ? `<div style="width:56px;height:70px;margin:0 14px;border-radius:4px;background:linear-gradient(#f4f6fb,#d8dde8);display:grid;place-items:center;font:700 11px Inter;color:#6a7390">${n.split('.').pop().toUpperCase()}</div>` : photoThumb(84, 62, 60 + i, 3)}</div><span class="lbl">${n}</span></div>`).join('')}</div></div>
    <div class="status">10 items  |  Pixel Drive (\\\\192.168.1.24)</div>`;
  return { el: w };
}

function buildPlayer(parent) {
  const w = h('div', 'window player', parent);
  const cv = makeCanvas(w, 900, 560, 1);
  w.insertAdjacentHTML('beforeend', `<div class="ptl"><span class="lights"><i></i><i></i><i></i></span><span class="ttl">aurora-trip.mp4 — Pixel Drive</span></div>
    <div class="ctrls"><span class="pp">${ICON.pause('#fff', 18)}</span><span class="tc">0:00</span><div class="bar"><s></s><i></i></div><span>3:41</span></div>`);
  return { el: w, cv, bar: w.querySelector('.bar i'), buf: w.querySelector('.bar s'), tc: w.querySelector('.tc') };
}

/** Procedural "video": northern lights over mountains, slowly panning. */
function drawVideoFrame(ctx, w, hh, t) {
  const g = ctx.createLinearGradient(0, 0, 0, hh);
  g.addColorStop(0, '#02060B'); g.addColorStop(0.6, '#071A22'); g.addColorStop(1, '#0C2A2C');
  ctx.fillStyle = g; ctx.fillRect(0, 0, w, hh);
  const r = rng(11);
  for (let i = 0; i < 120; i++) { const x = (r() * w + t * 6) % w, y = r() * hh * 0.6; ctx.fillStyle = `rgba(255,255,255,${0.2 + 0.6 * r() * (0.6 + 0.4 * Math.sin(t * 2 + i))})`; ctx.fillRect(x, y, 1.6, 1.6); }
  ctx.globalCompositeOperation = 'lighter';
  for (let b = 0; b < 3; b++) {
    const col = [C.mint, '#7FE8D8', C.sky][b];
    for (let i = 0; i < 60; i++) {
      const u = i / 59, x = u * w;
      const y = hh * (0.18 + b * 0.06) + Math.sin(u * 6 + t * 0.7 + b * 2) * hh * 0.06;
      const hg = hh * (0.22 + 0.08 * Math.sin(u * 9 + t + b));
      const lg = ctx.createLinearGradient(0, y, 0, y + hg);
      const a = 0.16 * (0.6 + 0.4 * Math.sin(u * 19 + t * 1.3 + b));
      lg.addColorStop(0, rgba(col, 0)); lg.addColorStop(0.2, rgba(col, a)); lg.addColorStop(1, rgba(col, 0));
      ctx.fillStyle = lg; ctx.fillRect(x - w / 59, y, (w / 59) * 2.2, hg);
    }
  }
  ctx.globalCompositeOperation = 'source-over';
  const layer = (base, amp, freq, col, sp) => {
    ctx.beginPath(); ctx.moveTo(0, hh);
    for (let x = 0; x <= w; x += 8) { const u = x / w + t * sp; ctx.lineTo(x, hh * base - Math.abs(Math.sin(u * freq)) * hh * amp - Math.sin(u * freq * 2.7) * hh * amp * 0.3); }
    ctx.lineTo(w, hh); ctx.closePath(); ctx.fillStyle = col; ctx.fill();
  };
  layer(0.78, 0.16, 5, '#0A1F24', 0.006);
  layer(0.88, 0.12, 8, '#061318', 0.012);
  layer(0.97, 0.08, 11, '#03090C', 0.02);
}

// ----------------------------------------------------- friend's phone (S7)
function buildFriendPhone(parent) {
  const d = buildIPhone(parent, { color: 'blue', app: false });
  const ui = d.ui;
  const root = h('div', 'app ios', ui);
  h('div', 'sb', root, `<span>9:41</span><span class="r">${STATUS_ICONS('ios')}</span>`);
  h('div', 'island', root);
  h('div', 'homebar', root);
  // camera
  const cam = h('div', 'cam', root);
  const vf = h('div', 'vf', cam);
  const vfc = makeCanvas(vf, 393, 560, 1.6);
  const qrImg = h('div', 'abs', vf, qrSvg(SHARE_URL, 160, { quiet: 1 }));
  css(qrImg, { left: '116px', top: '196px', width: '160px', height: '160px', borderRadius: '14px', overflow: 'hidden' });
  const brackets = h('div', 'abs', vf);
  css(brackets, { left: '0', top: '0', width: '393px', height: '560px' });
  const bk = [];
  for (let i = 0; i < 4; i++) { const b = h('div', 'qrbracket', brackets); bk.push(b); }
  const chip = h('div', 'urlchip', vf, `${ICON.globe('#111', 16)}<span>Open 192.168.1.24</span>`);
  css(chip, { top: '470px' });
  h('div', 'bot', cam, `<div class="modes"><span>TIME-LAPSE</span><span>VIDEO</span><span class="on">PHOTO</span><span>PORTRAIT</span></div><div class="thumb"></div><div class="shutter"><i></i></div>`);
  // browser: the share.html client
  const saf = h('div', 'safari', root);
  const page = h('div', 'webpage', saf);
  page.innerHTML = `<div class="mark">${markSvg(24)}CrossDrop</div>
    <div class="big">Pixel 9 sent you<br>3 files</div>
    <div class="from">Straight from their phone over this Wi-Fi. <b>Nothing touches the cloud.</b></div>
    ${SHARE_FILES.map(f => `<div class="wcard"><div class="ftile ${f.k}" style="width:42px;height:42px;border-radius:13px">${ICON[f.icon](f.col, 21)}</div><div class="nm">${f.name}<div>${f.size}</div></div><span class="dl">Save</span><i class="prog" style="width:0"></i></div>`).join('')}
    <div class="all">${ICON.download('#04130D', 19, 2.2)}Save all as .zip</div>
    <div class="foot">device-to-device · no account · no app needed</div>`;
  const toast = h('div', 'dltoast', saf, `<span class="ck">${ICON.check('#04130D', 17, 2.8)}</span><div><div>3 files saved</div><div style="font:400 12px Inter;color:#9AA6B2">Downloads · 155.7 MB</div></div>`);
  const bar = h('div', 'sbar', saf, `<div class="url"><span class="aa">AA</span><span>192.168.1.24</span><span class="rl">↻</span></div><i class="loadbar" style="width:0"></i>`);
  const touch = h('div', 'touch', root); op(touch, 0);
  return { ...d, root, cam, vfc, qrImg, bk, chip, saf, page, toast, loadbar: bar.querySelector('.loadbar'), progs: [...page.querySelectorAll('.prog')], allBtn: page.querySelector('.all'), touch };
}

const SHARE_URL = 'http://192.168.1.24:8721/9f3c1a7e5b2d4c60a8e1f4b7c3d2e9a1/';
const SHARE_FILES = [
  { name: 'beach-day.mp4', size: '148.2 MB', k: 'v', icon: 'video', col: '#C3B5FF' },
  { name: 'sunset.jpg', size: '6.1 MB', k: 'p', icon: 'photo', col: '#7FD8FF' },
  { name: 'itinerary.pdf', size: '1.4 MB', k: 'd', icon: 'doc', col: '#FFC163' },
];
const DRIVE_URL = 'http://192.168.1.24:8080/';
