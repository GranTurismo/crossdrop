// node gfx.mjs <scene> <arg> <seconds|0> <out.png | out-dir> [--alpha] [--at t]
import { chromium } from '/Users/gogitakupatadze/StudioProjects/crossdrop/promo/v5s/node_modules/playwright-core/index.mjs';
import http from 'node:http'; import fs from 'node:fs'; import path from 'node:path';
const ROOT = path.dirname(new URL(import.meta.url).pathname);
const [scene, arg, secs, out] = process.argv.slice(2); const alpha = process.argv.includes('--alpha');
const at = process.argv.includes('--at') ? Number(process.argv[process.argv.indexOf('--at') + 1]) : null;
const types = { '.html': 'text/html', '.png': 'image/png', '.jpg': 'image/jpeg', '.woff2': 'font/woff2' };
const srv = http.createServer((q, r) => { const p = path.join(ROOT, decodeURIComponent(new URL(q.url, 'http://x').pathname));
  if (!fs.existsSync(p)) { r.writeHead(404); r.end(); return; } r.writeHead(200, { 'Content-Type': types[path.extname(p)] || 'application/octet-stream' }); fs.createReadStream(p).pipe(r); });
await new Promise(r => srv.listen(0, '127.0.0.1', r));
const b = await chromium.launch({ executablePath: process.env.HOME + '/Library/Caches/ms-playwright/chromium-1243/chrome-mac-arm64/Google Chrome for Testing.app/Contents/MacOS/Google Chrome for Testing',
  headless: true, args: ['--headless=new', '--force-color-profile=srgb', '--hide-scrollbars', '--font-render-hinting=none'] });
const pg = await b.newPage({ viewport: { width: 1920, height: 1080 }, deviceScaleFactor: 1 });
pg.on('pageerror', e => console.log('[pageerror]', e.message));
await pg.goto(`http://127.0.0.1:${srv.address().port}/gfx.html?scene=${scene}&arg=${encodeURIComponent(arg)}`);
await pg.waitForFunction(() => window.__ready === true);
const shot = async (t, file) => { await pg.evaluate(tt => window.seek(tt), t); await pg.screenshot({ path: file, omitBackground: alpha }); };
if (Number(secs) === 0) await shot(at ?? 0, out);
else { fs.mkdirSync(out, { recursive: true }); const n = Math.round(Number(secs) * 30);
  for (let i = 0; i < n; i++) { await shot(i / 30, path.join(out, String(i).padStart(4, '0') + '.png')); if (i % 30 === 0) process.stdout.write(`\r[${'#'.repeat(Math.round(i / n * 20)).padEnd(20, '-')}] ${scene} ${i}/${n}`); }
  process.stdout.write(`\r[${'#'.repeat(20)}] ${scene} ${n}/${n}\n`); }
await b.close(); srv.close();
