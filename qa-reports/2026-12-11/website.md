# QA report: https://crossdrop.gtgroup.dev/ (2026-12-11, read-only GET/HEAD, desktop Chrome for Testing via Playwright 1.64)

**Summary: 27 PASS / 0 FAIL / 2 NOT TESTED** (4 WARN rows in the table; 8 problems listed in section 2, none blocking)

Raw data: `/private/tmp/claude-501/s/358394726243/scratchpad/qa/web-work/results.json`
Scripts: `/private/tmp/claude-501/s/358394726243/scratchpad/qa/web-work/qa.mjs`, `crops.mjs`
Screenshots: `/private/tmp/claude-501/s/358394726243/scratchpad/qa/web-work/shots/` (w320..w1920-full.png, desktop-1280-viewport.png, focus-1-first.png, focus-download.png, focus-appstore.png, reduced-motion-1280.png, w320-langs.png, w375-drive-bar.png)

## 1. Results table

| Check | Result | Evidence |
|---|---|---|
| 1a In-page anchors | PASS | #top, #how, #anyone, #drive, #privacy, #download all resolve to an element with that id (also checked #features, which exists but is not linked) |
| 1b External links, final 200 | PASS | Play 200 (title "CrossDrop: File Transfer to PC - Apps on Google Play"); App Store 200 after 1 redirect (`/us/app/crossdrop/id6824914660`); Microsoft Store 200 after 2 redirects; GitHub repo 200 ("GranTurismo/crossdrop"); releases/latest 200 after 1 redirect to tag v0.14.0; PRIVACY.md 200; youtu.be 200 after 1 redirect (title "How to Transfer Files from Android to PC or Mac Without a Cable"). No bot blocking seen with a browser User-Agent. |
| 2a Assets 200 + Content-Type | PASS | `/robots.txt` text/plain, `/sitemap.xml` text/xml, `/og.png` image/png, `/favicon.svg` image/svg+xml, `/favicon-32.png`, `/apple-touch-icon.png` image/png, `/fonts/OFL.txt` text/plain, `/fonts/Sora.woff2`, `Inter.woff2`, `JetBrainsMono.woff2` font/woff2. All byte-identical to the source files. |
| 2b og.png 1200x630 | PASS | PNG IHDR = 1200 x 630 |
| 2c sitemap.xml well-formed | PASS | Parsed with Python minidom; one URL, lastmod 2026-12-11 |
| 2d JSON-LD parses, shape | PASS | Parses as JSON. SoftwareApplication, offers price 0 USD, license Apache-2.0 (matches repo LICENSE), image, sameAs list of 4 store/repo URLs. |
| 2e OG / Twitter meta | WARN | og:title, description, url, image (absolute), image width/height/alt, og:type, site_name all present and absolute. `twitter:card` is present but there is no twitter:title, twitter:description or twitter:image (see P1). |
| 3a http to https | PASS | `http://` returns 308 to `https://crossdrop.gtgroup.dev/` |
| 3b Security headers | PASS | HSTS `max-age=31536000` (no includeSubDomains/preload); `X-Content-Type-Options: nosniff`; `Referrer-Policy: strict-origin-when-cross-origin`; CSP `default-src 'none'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; font-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'` |
| 3c Compression | PASS | With Accept-Encoding gzip, zstd, br: zstd, 9673 B. Identity: 55531 B. Vary: Accept-Encoding present. |
| 3d Cache-Control | PASS | `/`: `no-cache`. `/fonts/*` and `/og.png`: `public, max-age=31536000, immutable` |
| 3e 404 for missing path | PASS | `/nope` returns 404 (empty body, Caddy default) |
| 3f TLS | PASS | Let's Encrypt (YE1). CN and SAN = crossdrop.gtgroup.dev. notBefore Dec 11 2026, notAfter Mar 11 2027. Verify return code 1 (ok). Renewal is needed in about 90 days. |
| 3g /index.html duplicate | WARN | `/index.html` returns 200 with the same content as `/` (canonical is set, so this is minor, see P6) |
| 4a Console errors / CSP violations / pageerrors | PASS | Zero console errors or warnings, zero pageerrors, zero CSP violations |
| 4b Failed or 4xx/5xx requests | PASS | None |
| 4c Third-party hosts | PASS | Every request went to crossdrop.gtgroup.dev only |
| 4d Fonts load | PASS | document.fonts: Sora (100-800), Inter (100-900), JetBrains Mono (100-800) all "loaded". Text rendered in each: Sora 29 elements, Inter 135, JetBrains Mono 32. |
| 4e Total transfer | PASS | 124,471 B for a cold first load (HTML 9.8 KB encoded, fonts, og etc.). Note: the 3 OG/favicon files are fetched only when needed. |
| 5a No horizontal scroll | PASS | scrollWidth == viewport width at 320, 375, 390, 768, 1024, 1280, 1440, 1920 |
| 5b Overlapping / clipped text (programmatic) | WARN | 320 px: 6 reported overlaps, all between inline `<bdi>` language names that wrap onto two lines. Visually checked (w320-langs.png): no real overlap, so these are false positives from inline bounding boxes. At 375/390: text clipped in the drive bar ("passcode on" truncated to "p…"), see P3. Other widths: none. |
| 5c Nav hidden below 820, visible above | PASS | `.navlinks` display none at 320/375/390/768; flex at 1024 and up. Exact 820/821 boundary NOT TESTED (widths sampled only). |
| 5d Full-page screenshots reviewed | PASS | 320, 390, 1280 full-page viewed. 320 is too small to read the footer, so it was checked with a crop (w320-langs.png). Other widths: programmatic checks only, plus the overlap and clip scan. |
| 6a Heading structure | PASS | One h1; heading levels never skip (h1 > h2 > h3) |
| 6b lang attributes | PASS | `<html lang="en">`; each footer language `<bdi lang>` has the correct code (en, ka, hi, id, ar, fa, es, pt, ru, tr) |
| 6c SVG labelling | PASS | All svgs are aria-hidden or role=img with aria-label (the QR svg is labelled) |
| 6d Accessible names on links | PASS | 25 links all have a name, none empty. No target=_blank links. External links have rel=noopener. |
| 6e Contrast | PASS | 167 text elements checked, computed over the real backgrounds (ancestor backgrounds composited, opacity applied). 0 fail. Lowest 4.94:1 (footer labels at 50% alpha, 11-12 px, need 4.5). No background-image gradients behind text. |
| 6f Keyboard order and focus | PASS | 25 focus stops in DOM order, all reachable. Every focused link shows `:focus-visible` with a 2px solid #5CF2C0 outline, 3px offset. Focus screenshots saved (focus-1-first.png, focus-download.png, focus-appstore.png) but not visually reviewed (NOT TESTED visually, outline verified via computed style). |
| 6g Reduced motion | PASS | Default: `.sweep` rotates (transform changes over 700 ms), `.ping` animating. With reducedMotion reduce: animation-name none, transform static, ping opacity 1. |
| 7a TTFB and load (this Mac) | WARN | curl TTFB 0.30-0.57 s; browser cold navigation TTFB 1490 ms, DOMContentLoaded 1584 ms, load 2134 ms. Single sample, includes DNS and TLS handshake. See P5. |
| 7b Lighthouse | NOT TESTED | `lighthouse` not installed. Running via npx would download packages, which the brief excluded. |
| 3h 820/821 breakpoint boundary | NOT TESTED | only 768 and 1024 sampled |

## 2. Problems in detail

**P1 (low): Twitter card incomplete.** Where: index.html line 26-ish, `<meta name="twitter:card" content="summary_large_image">`. Only the card type is set; no twitter:title, twitter:description or twitter:image. X and most clients fall back to og:*, so it works, but it is not explicit. Fix: add `twitter:title`, `twitter:description` and `twitter:image` (`https://crossdrop.gtgroup.dev/og.png`).

**P2 (low): Footer language count is a non-semantic aria-label.** Where: index.html line 396, `<span aria-label="Available in 10 languages">`. A span has no role, and screen readers do not reliably announce aria-label on generic elements. Fix: give it `role="group"` with the label, or move the text into visible or visually-hidden copy.

**P3 (low, visual): Drive mockup truncates the passcode status at phone widths.** Where: index.html line 231, the `div` containing `http://192.168.1.24:8080 · read-only · passcode on` with `text-overflow: ellipsis`. At 375 and 390 it renders as "…read-only · p…", so the passcode state the copy describes is hidden. Fix: let it wrap at narrow widths, or shorten the string at small sizes (e.g. drop the host).

**P4 (low, privacy nit): Real-looking LAN address and token prefix in mockups.** Where: index.html line 195 (`192.168.1.24:44623/7eb6…/`) and line 231 (`http://192.168.1.24:8080`). The address is an RFC1918 LAN address, not public, but it looks like the owner's real network. Also check whether the `7eb6…` prefix is from a real session. Fix: use a placeholder like `192.168.x.x` or `10.0.0.12`.

**P5 (info): First-load TTFB measured at 1.5 s in the browser vs 0.35 s in curl.** Single sample, includes DNS, TCP and TLS setup. Re-measure several times before treating this as a problem. Caddy with HTTP/2 and zstd is already fast.

**P6 (info): `/index.html` serves the page with 200.** Where: Caddy config (not in the repo). The canonical is `/`, so search engines will mostly follow it, but a redirect from `/index.html` to `/` would remove duplicate content. Fix: add a redirect in the Caddyfile.

**P7 (info): Video card has no poster image.** Where: the "How it works" video card (index.html around line 72, `href="https://youtu.be/HB_F1kOtYlA"`). The thumbnail is an empty dark box with a play icon. Fix: add a YouTube poster or a real thumbnail image; it also helps the user recognise the video.

**P8 (info): HSTS lacks includeSubDomains.** Fine for this single-host site. Only add includeSubDomains if all subdomains serve HTTPS.

## 3. Not tested and open items

- Lighthouse (7b): not run.
- 820/821 px breakpoint boundary: not sampled.
- Focus screenshots and most full-page screenshots were checked programmatically, not all visually (only 320 crop, 390, 1280 viewed).
- Only desktop Chrome was tested. No Safari, Firefox or real mobile device.
- Repeated timing samples: not done.

## 4. Notes

- The site is stable: no console errors, all links resolve, contrast passes, and the layout has no horizontal scroll at any tested width.
- No files in the website folder were changed. The only writes are in the scratch directory.
