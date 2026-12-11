Private, ad-free file sharing between nearby devices — no accounts, no cloud, no internet. This release fixes what a round of testing on every platform found.

## What's fixed

- **Wireless Drive: no writes from web pages** (Android, Windows, Mac, Linux) — when a drive let guests edit and had no passcode, a web page open in a browser on the same Wi-Fi could upload files into it, and a page could reach it through a look-alike web address (DNS rebinding). The drive now only accepts changes from its own page and from file managers (Finder, File Explorer), and only answers to addresses and local names. The iPhone, iPad and Mac App Store app already did this.
- **Wireless Drive: the passcode locks for everyone** (Android, Windows, Mac, Linux) — five wrong tries lock that device out for a minute, and wrong tries from many devices at once lock the drive for a minute. This held for browsers and file managers before, but not for the CrossDrop app's own connection, where the four digits could be guessed in a few minutes. Both now share one count.
- **My devices: no more "Not here" right after pairing** (all apps) — a device added while it was already on the radar could stay "Not here" until it left and came back, which also held up shared clipboard and "Send when it's back".
- **Tab names fit** (Android, computers, iPhone, iPad) — the selected tab is as wide as its name, so longer words in Georgian, Portuguese, Russian or Indonesian are no longer cut off.
- **Smaller drive fixes** — the browser page's file details are valid JSON again, and a move or copy aimed at another server is refused.
- Every app moves to 0.14.1 (the iPhone, iPad and Mac App Store app to 1.8.1).

Everything still travels straight between your devices, end-to-end encrypted. See the [privacy policy](https://github.com/GranTurismo/crossdrop/blob/main/PRIVACY.md).
