# CrossDrop: ideas

Round 3, noted 2026-12-02 against 0.13.0. Rounds 1 and 2 are all built or parked; they live in git history
(`git show 787e194:IDEAS.md`). Related: [AGENTS.md](AGENTS.md) (architecture and wire protocol).

## What the numbers say

Google Play bulk reports for 1–27 November 2026, plus the promo video results:

- **People install it and remove it.** 214 installs, 131 uninstalls (61 %). The newest build (0.12.2) is no better: 37 in,
  22 out. Console's own funnel (to Nov 26) says only ~31 % of installs are ever opened.
- **Almost everyone arrives from GCamator.** Its "More apps" card brought 634 of ~1,040 listing visitors and 96 of 160
  listing installs. No Play search traffic shows up at all.
- **Who they are:** India 85 installs (57 uninstalls), Bangladesh 19, Philippines 15, then Mexico, Colombia, Egypt.
  Android phone owners and camera enthusiasts. Most likely **one phone and nothing else running CrossDrop**.
- **Ads don't work; searches do.** Four promo reels stopped at ~95 views each on TikTok, and viewers left within 1–2 s.
  YouTube gave v7 40 views from *search*, and the best video on the same channel is a how-to
  ("Install GCam on Honor 400 Pro", 4,276 views).
- No written reviews yet, one 5-star rating. There is no in-app telemetry (on purpose), so Play stats are all we see.

**So round 3 is about the first five minutes on one phone, a reason to keep it, and being found by people who are
searching.** The app already has more features than these users ever reach.

| # | Idea | Why | Size |
| --- | --- | --- | --- |
| 1 | The other device needs nothing | A phone on its own can already move files to and from a PC | M |
| 2 | Start where they came from (GCamator hand-off) | 6 in 10 visitors come from one card; make its promise come true on first open | S |
| 3 | Screenshots and new photos land on your computer by themselves | A daily reason to keep the app; makes backups work with the app closed | M |
| 4 | Open on my computer | Share a link on the phone, it opens on the PC (and back) | S |
| 5 | Counter mode (print shops, offices) | Every customer sees CrossDrop; no app or phone number needed | M |
| 6 | "To phone" folder on the computer | Save anything there, it goes to the phone next time it's around | S |

---

## 1. The other device needs nothing

*Status 2026-12-13: the short address is built (branch `short-share`): "Send to anyone" shows `<ip>:8090` and a 6-digit
code for computers, and the radar/help copy says it works on phones and computers. Still open: uploads from the computer
into the inbox and install links on the page.*

Someone installs CrossDrop on their phone and opens it. The radar is empty because their PC (or a friend's phone)
doesn't run CrossDrop, and that's probably where most of the 61 % give up. Instead, the empty radar should say:

> **Your computer doesn't need CrossDrop.** Open its browser and type **192.168.1.23:8080**, code **4821**.

That page lets the computer download what the phone picked, drop files onto the page to send them to the phone's
inbox, and offers "Get CrossDrop for this computer" links (Microsoft Store, Mac App Store, Linux releases).

- **Already there:** "Send to anyone" (QR → browser downloads, `HttpShareServer`) and the Wireless Drive's browser page
  with upload (`VaultHttp`: multipart `POST /upload`, Range, the jail, the PIN throttle).
- **New:**
  - A phone-first entry point on the empty radar and in the send sheet ("To a computer without the app").
  - An address someone can *type*, because a computer can't scan a QR code: IP:port plus a 4-digit code, rather than
    the 32-character token. Use the same throttle the drive PIN has.
  - Uploads go into the inbox (published to `Download/CrossDrop` like any receive).
  - Install links on the page.
- **Later:** a `.local` name (`crossdrop-4821.local:8080`) through our own mDNS responder (`LinkMdns`). It needs
  proving on Windows Chrome before we rely on it.
- **Risk:** guest networks with client isolation (the phone and PC can't reach each other) are common in offices and
  colleges. The page can't fix that; the help card should say so plainly.

## 2. Start where they came from (GCamator hand-off)

GCamator's card decides what people expect CrossDrop to do. Today it is a generic "more apps" entry, and most people
who install from it never open CrossDrop.

- **In GCamator:** pitch the one thing that works on a single phone ("Send your GCam photos to your PC in full quality.
  Nothing to install on the PC."). Keep `utm_source=gcamator_app`.
- **In CrossDrop:** read the Play Install Referrer on first run (`com.android.installreferrer`, ~20 KB, read locally
  from the Play Store, nothing sent to us). When it says GCamator, the tour's last page goes straight to idea 1 with
  the photo picker open.
- Measure it with Play's per-UTM listing numbers and the uninstall rate. Change one thing at a time.

## 3. Screenshots and new photos land on your computer by themselves

Take a screenshot on the phone and it is on the paired computer a few seconds later: in a "From phone" folder, and
shown in the computer's notification. Photos can do the same. This is the daily reason to keep the app that a one-off
transfer never gives.

- **Already there:** pairing and proofs (My devices), `BackupRunner` (ledger, batches, BLAKE3 roots),
  `PairedPresence`, the desktop's receivers.
- **New:**
  - An Android job with a content trigger (`JobInfo.Builder.addTriggerContentUri` on MediaStore images). It runs when
    a new image appears, *even with CrossDrop closed*. That also fixes the backup's biggest gap ("only while the app is
    open").
  - A per-device setting: Off / Screenshots / All new photos.
  - The desktop side: a "From phone" folder, a notification, and a click to reveal.
- **Risks:** the job has minutes, not forever. Discovery plus a PAIR_CHECK inside it must be quick, or it waits for
  the next trigger. Battery-saver modes on Xiaomi, Honor and Oppo phones may delay it. Needs proving on a real phone
  with the app swiped away.

## 4. Open on my computer

Share a link from the phone's browser → "CrossDrop" → it opens in the computer's browser. Right-click a link on the
computer → it opens on the phone.

- **Already there:** text offers with Copy/Open, paired auto-accept, the shared clipboard path.
- **New:** an offer kind `link` that a device with "Accept without asking" opens straight away, but only `http(s)`
  links, and never for an unpaired sender (anyone else gets the normal prompt). On the desktop, a tray menu item
  "Send clipboard link to phone".
- Small, and it shows off "My devices" in one second, which also makes it a good demo clip.

## 5. Counter mode (print shops, offices)

In India and Bangladesh, people often send documents to a print shop through the owner's WhatsApp. The shop gets their
number, and the files stay in a chat forever. Counter mode puts a QR code on the shop PC's screen. Customers scan it
with the phone camera (no app), upload, and the files appear in a queue on that PC with Print / Open buttons. The
files are wiped when printed or at the end of the day.

- **Builds on idea 1's browser upload.** New: the desktop's full-screen counter view, the queue, wipe-after rules and
  the system print dialog (`java.awt.Desktop.print` or the OS print command).
- **Growth:** every customer sees the name ("Sent with CrossDrop"), and every shop is a place people return to.
- **Unknown:** whether shops will take it up. Try it with one real shop before polishing it. The same mode also fits
  a reception desk or a classroom collecting homework.

## 6. "To phone" folder on the computer

The desktop app keeps a `To phone` folder (in Downloads, next to the inbox). Anything saved or dragged there goes to
the paired phone the next time it is on the network, and is then moved to `To phone/Sent`.

- **Already there:** `Outbox` / `OutboxRunner` (send when it's back, proven pairing, retries, limits).
- **New:** a folder watcher (Java `WatchService`, plus a poll fallback for network drives), and the rule that a file
  is only sent once it has stopped growing.

## Getting found (no code)

- **How-to videos titled as searches**, not ads: "Transfer photos from Android to PC without a cable", "iPhone to
  Windows", "Send a big video from phone to laptop", "Android to Mac". Each is 60 s, real hands or a real screen, and
  answers the question in the first 5 s. Post them as Shorts and as landscape videos, and link the store pages.
  This is what the channel's numbers favour.
- **Play listing words.** No Play search traffic at all means the title and short description aren't matching what
  people type. Rework them around "file transfer", "send files to PC" and "share photos without internet", in all 11
  languages. Don't name competitors (Play policy).
- **Already planned** (growth plan, 2026-11-30): launch posts (Show HN and the relevant subreddits), "Sent with
  CrossDrop" on the share page, AlternativeTo / Homebrew / Flathub listings.

## Small things

- A shareable receipt card: "4.2 GB in 58 s · 0 MB of mobile data".
- A lifetime counter in Settings: "moved without the internet: 38 GB".
- A home-screen widget: "Send latest photo to <my PC>".
- Mac: drop files on the menu-bar icon to send them to the last device.
- Wi-Fi speed check between two devices, with a plain hint when the router is the bottleneck.

## Not now

- **Phone as a webcam.** Huge search demand, but it needs a virtual camera driver per OS plus signing; too big for now.
- **Notifications / SMS on the computer.** Phone Link and KDE Connect territory; background-heavy and off our pillar.
- **In-app analytics.** Breaks "nothing is sent by us". We learn from Play stats, reviews and the support inbox.
- **Internet relay, chat.** Still no (cost per byte; a different product).
- **Still open from round 2** (see git history): collect everyone's photos, TVs on the radar, pass CrossDrop on
  offline, scan to PDF, appear in Quick Share. Idea 1's browser upload is the first step of "collect everyone's
  photos" too.
