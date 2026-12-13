#!/usr/bin/env python3
"""Read or update CrossDrop's App Store page (name, subtitle, description, promo text, keywords, screenshots) through the
App Store Connect API.

    appstore_listing.py show [--all]                               # read-only: the newest versions (--all: every one), name/subtitle, screenshots
    appstore_listing.py reviews                                    # read-only: review submissions and their items
    appstore_listing.py prepare --version 1.9.0                    # make a draft of the next iPhone/iPad version, unless one is editable
    appstore_listing.py set --dir store-assets/appstore [--apply]  # write <dir>/<locale>/... (without --apply: only print what would change)

Files per locale, each optional: name.txt and subtitle.txt (app level, so shared by the iPhone/iPad and the Mac page),
description.txt, promotional_text.txt, keywords.txt, and screenshots/<display type>/*.png|jpg (for example APP_IPHONE_67,
APP_IPAD_PRO_3GEN_129; file-name order is store order; a set that differs is replaced as a whole).

What Apple lets us change, and when:
- name, subtitle, description, keywords and screenshots: only on a version that is still editable (a draft, or one Apple
  rejected). `prepare` makes the draft. The release's App Store step (appstore_submit.py) renames that draft to the release's
  version, attaches the build and submits it, so whatever `set` wrote to it goes to review with the next release.
- promotional text: at any time, without review. When nothing is editable, `set` writes it to the live version.
A version that is waiting, in review or live is otherwise never touched. Locales in <dir> that the App Store page doesn't
have yet are reported and skipped (adding a language is done in App Store Connect).

Apple's text rule (Guideline 2.3.10): the page must not mention other mobile platforms such as Android, so `show` warns
about those words and `set` refuses to write them.

Needs ASC_KEY_ID, ASC_ISSUER_ID and ASC_KEY_PATH (run by GitHub Actions: the key only exists there).
"""
import argparse, difflib, glob, hashlib, os, re, sys, time, urllib.request
from appstore_submit import Asc, ApiError, BUNDLE_ID, EDITABLE, DRAFT, state_of

PLATFORMS = ("IOS", "MAC_OS")   # `show` reads both; `set` defaults to IOS because the Mac page has its own, shorter text
FIELDS = {"description": "description", "promotional_text": "promotionalText", "keywords": "keywords"}
INFO_FIELDS = {"name": "name", "subtitle": "subtitle"}
LIMITS = {"description": 4000, "promotionalText": 170, "keywords": 100, "name": 30, "subtitle": 30}
LIVE = {"READY_FOR_DISTRIBUTION", "READY_FOR_SALE"}
IN_FLIGHT = {"WAITING_FOR_REVIEW", "IN_REVIEW", "PENDING_DEVELOPER_RELEASE", "PENDING_APPLE_RELEASE", "ACCEPTED",
             "PROCESSING_FOR_APP_STORE", "PROCESSING_FOR_DISTRIBUTION"}   # Apple allows no new version while one of these exists
IMAGES = (".png", ".jpg", ".jpeg")
MAX_SHOTS = 10
OTHER_PLATFORMS = re.compile(r"\b(android|google play|play store|chromebook|samsung|pixel)\b", re.I)


def versions_of(asc, app_id, platform):
    return asc.get(f"/v1/apps/{app_id}/appStoreVersions", **{"filter[platform]": platform, "limit": "20"}).get("data", [])


def info_state(info):
    a = info["attributes"]
    return a.get("state") or a.get("appStoreState") or "UNKNOWN"


def flag(text):
    return sorted({m.group(0).lower() for m in OTHER_PLATFORMS.finditer(text or "")})


def read(dirpath, locale, file):
    path = os.path.join(dirpath, locale, file + ".txt")
    if not os.path.exists(path):
        return None
    return open(path, encoding="utf-8").read().strip()


def checked(dirpath, locale, file, attr):
    """The file's text, or None when there is no file; refuses text Apple would reject."""
    new = read(dirpath, locale, file)
    if new is None:
        return None
    if len(new) > LIMITS[attr]:
        raise SystemExit(f"{locale}/{file}.txt has {len(new)} characters; Apple allows {LIMITS[attr]}")
    if flag(new):
        raise SystemExit(f"{locale}/{file}.txt mentions {', '.join(flag(new))}: Apple rejects that (Guideline 2.3.10)")
    return new


def diff(old, new, what):
    return "".join(difflib.unified_diff((old + "\n").splitlines(True), (new + "\n").splitlines(True),
                                        f"{what} (App Store Connect now)", f"{what} (file)", n=1))


def screenshot_sets(asc, loc_id):
    r = asc.get(f"/v1/appStoreVersionLocalizations/{loc_id}/appScreenshotSets",
                **{"include": "appScreenshots", "limit": "50", "limit[appScreenshots]": str(MAX_SHOTS)})
    shots = {i["id"]: i for i in r.get("included", []) if i["type"] == "appScreenshots"}
    out = {}
    for s in r.get("data", []):
        ids = [d["id"] for d in ((s.get("relationships") or {}).get("appScreenshots") or {}).get("data") or []]
        out[s["attributes"]["screenshotDisplayType"]] = (s, [shots.get(i, {"id": i, "attributes": {}}) for i in ids])
    return out


def show(asc, app_id, everything):
    for platform in PLATFORMS:
        versions = versions_of(asc, app_id, platform)
        for v in versions if everything else versions[:2]:
            print(f"=== {platform} {v['attributes']['versionString']}: {state_of(v)}")
            for loc in asc.get(f"/v1/appStoreVersions/{v['id']}/appStoreVersionLocalizations").get("data", []):
                a = loc["attributes"]
                print(f"--- locale {a['locale']}")
                for name in ("description", "promotionalText", "keywords", "whatsNew"):
                    text = a.get(name) or ""
                    bad = flag(text)
                    print(f"[{name}] ({len(text)} chars)" + (f"   <-- mentions: {', '.join(bad)}" if bad else ""))
                    print(text)
                    print()
                for display, (_, shots) in sorted(screenshot_sets(asc, loc["id"]).items()):
                    sizes = [f"{(s['attributes'].get('imageAsset') or {}).get('width')}x{(s['attributes'].get('imageAsset') or {}).get('height')}"
                             for s in shots]
                    print(f"[screenshots {display}] {len(shots)}: " + ", ".join(
                        f"{s['attributes'].get('fileName')} {size} {((s['attributes'].get('assetDeliveryState') or {}).get('state') or '')}"
                        for s, size in zip(shots, sizes)))
                print()
    for info in asc.get(f"/v1/apps/{app_id}/appInfos").get("data", []):
        print(f"=== appInfo {info['id']}: {info_state(info)}")
        for loc in asc.get(f"/v1/appInfos/{info['id']}/appInfoLocalizations").get("data", []):
            a = loc["attributes"]
            for name in ("name", "subtitle"):
                bad = flag(a.get(name))
                print(f"[{a['locale']} {name}] {a.get(name)!r}" + (f"   <-- mentions: {', '.join(bad)}" if bad else ""))


def reviews(asc, app_id):
    for platform in PLATFORMS:
        print(f"=== {platform}")
        subs = asc.get(f"/v1/apps/{app_id}/reviewSubmissions", **{"filter[platform]": platform, "limit": "20", "include": "items"})
        items = {i["id"]: i for i in subs.get("included", [])}
        for sub in subs.get("data", []):
            a = sub["attributes"]
            print(f"submission {sub['id']}: {a.get('state')} submitted={a.get('submittedDate')}")
            for ref in ((sub.get("relationships") or {}).get("items") or {}).get("data") or []:
                it = items.get(ref["id"], {})
                rel = it.get("relationships", {}).get("appStoreVersion", {}).get("data") or {}
                print(f"   item {ref['id']}: {it.get('attributes')} version={rel.get('id')}")


def prepare(asc, app_id, version, platforms):
    for platform in platforms:
        versions = versions_of(asc, app_id, platform)
        editable = [v for v in versions if state_of(v) in EDITABLE | DRAFT]
        if editable:
            v = editable[0]
            print(f"[{platform}] {v['attributes']['versionString']} is already editable ({state_of(v)}): nothing to make")
            continue
        busy = [v for v in versions if state_of(v) in IN_FLIGHT]
        if busy:
            print(f"[{platform}] {busy[0]['attributes']['versionString']} is {state_of(busy[0])}: Apple allows no draft meanwhile")
            continue
        v = asc.call("POST", "/v1/appStoreVersions", {"data": {
            "type": "appStoreVersions", "attributes": {"platform": platform, "versionString": version, "releaseType": "AFTER_APPROVAL"},
            "relationships": {"app": {"data": {"type": "apps", "id": app_id}}}}})["data"]
        print(f"[{platform}] made draft {version} ({state_of(v)}); the next release's App Store step renames and submits it")


def upload_screenshot(asc, set_id, path):
    data = open(path, "rb").read()
    shot = asc.call("POST", "/v1/appScreenshots", {"data": {
        "type": "appScreenshots", "attributes": {"fileName": os.path.basename(path), "fileSize": len(data)},
        "relationships": {"appScreenshotSet": {"data": {"type": "appScreenshotSets", "id": set_id}}}}})["data"]
    for op in shot["attributes"].get("uploadOperations") or []:
        chunk = data[op["offset"]:op["offset"] + op["length"]]
        req = urllib.request.Request(op["url"], data=chunk, method=op["method"],
                                     headers={h["name"]: h["value"] for h in op.get("requestHeaders") or []})
        with urllib.request.urlopen(req, timeout=120) as r:
            r.read()
    asc.call("PATCH", f"/v1/appScreenshots/{shot['id']}", {"data": {
        "type": "appScreenshots", "id": shot["id"], "attributes": {"uploaded": True, "sourceFileChecksum": hashlib.md5(data).hexdigest()}}})
    deadline = time.time() + 300
    while True:
        state = asc.get(f"/v1/appScreenshots/{shot['id']}")["data"]["attributes"].get("assetDeliveryState") or {}
        if state.get("state") == "COMPLETE":
            break
        if state.get("state") == "FAILED":
            raise RuntimeError(f"{os.path.basename(path)}: Apple could not use it: {state.get('errors')}")
        if time.time() > deadline:
            raise RuntimeError(f"{os.path.basename(path)}: still {state.get('state')} after 5 minutes")
        time.sleep(3)
    print(f"    uploaded {os.path.basename(path)}")
    return shot["id"]


def set_screenshots(asc, loc, locale_dir, apply):
    """Replaces each screenshot set that differs from the files (compared by MD5). Returns how many sets changed (or would)."""
    root = os.path.join(locale_dir, "screenshots")
    if not os.path.isdir(root):
        return 0
    locale = loc["attributes"]["locale"]
    current = screenshot_sets(asc, loc["id"])
    changed = 0
    for display in sorted(os.listdir(root)):
        files = sorted(f for f in glob.glob(os.path.join(root, display, "*")) if f.lower().endswith(IMAGES))
        if not files:
            continue
        if len(files) > MAX_SHOTS:
            raise SystemExit(f"{root}/{display} has {len(files)} images; Apple allows {MAX_SHOTS}")
        s, shots = current.get(display, (None, []))
        want = [hashlib.md5(open(f, "rb").read()).hexdigest() for f in files]
        if [x["attributes"].get("sourceFileChecksum") for x in shots] == want:
            print(f"  {locale}: screenshots {display}: nothing to change")
            continue
        changed += 1
        print(f"  {locale}: {'replacing' if apply else 'would replace'} screenshots {display}: {len(shots)} now -> "
              + ", ".join(os.path.basename(f) for f in files))
        if not apply:
            continue
        if s is None:
            s = asc.call("POST", "/v1/appScreenshotSets", {"data": {
                "type": "appScreenshotSets", "attributes": {"screenshotDisplayType": display},
                "relationships": {"appStoreVersionLocalization": {"data": {"type": "appStoreVersionLocalizations", "id": loc["id"]}}}}})["data"]
        # a set holds at most 10, so the old ones go first (this only ever runs on a draft or a rejected version)
        for old in shots:
            asc.call("DELETE", f"/v1/appScreenshots/{old['id']}")
        ids = [upload_screenshot(asc, s["id"], f) for f in files]
        asc.call("PATCH", f"/v1/appScreenshotSets/{s['id']}/relationships/appScreenshots",
                 {"data": [{"type": "appScreenshots", "id": i} for i in ids]})
    return changed


def set_version(asc, v, dirpath, apply, fields, shots):
    """Writes the files' text (only `fields`) and, with `shots`, the screenshots to every localization of version v."""
    changed = 0
    present = set()
    for loc in asc.get(f"/v1/appStoreVersions/{v['id']}/appStoreVersionLocalizations").get("data", []):
        locale = loc["attributes"]["locale"]
        present.add(locale)
        attrs = {}
        for file, attr in FIELDS.items():
            new = checked(dirpath, locale, file, attr) if file in fields else None
            if new is None:
                if flag(loc["attributes"].get(attr)) and read(dirpath, locale, file) is None:
                    print(f"  WARNING {locale}: {attr} mentions {', '.join(flag(loc['attributes'].get(attr)))} and has no file in {dirpath}")
                continue
            old = (loc["attributes"].get(attr) or "").strip()
            if old != new:
                attrs[attr] = new
                print(diff(old, new, f"{locale}/{attr}"))
        if attrs:
            print(f"  {locale}: {'updating' if apply else 'would update'} {', '.join(attrs)}")
            if apply:
                asc.call("PATCH", f"/v1/appStoreVersionLocalizations/{loc['id']}", {"data": {
                    "type": "appStoreVersionLocalizations", "id": loc["id"], "attributes": attrs}})
            changed += 1
        else:
            print(f"  {locale}: text: nothing to change")
        if shots:
            changed += set_screenshots(asc, loc, os.path.join(dirpath, locale), apply)
    missing = sorted(d for d in os.listdir(dirpath) if os.path.isdir(os.path.join(dirpath, d)) and d not in present)
    if missing:
        print(f"  not on this App Store page (add the language in App Store Connect first), skipped: {', '.join(missing)}")
    return changed


def set_app_info(asc, app_id, dirpath, apply):
    infos = asc.get(f"/v1/apps/{app_id}/appInfos").get("data", [])
    editable = [i for i in infos if info_state(i) in EDITABLE | DRAFT]
    target = editable[0] if editable else (infos[0] if infos else None)
    if target is None:
        return 0
    changed = 0
    for loc in asc.get(f"/v1/appInfos/{target['id']}/appInfoLocalizations").get("data", []):
        locale = loc["attributes"]["locale"]
        attrs = {}
        for file, attr in INFO_FIELDS.items():
            new = checked(dirpath, locale, file, attr)
            old = (loc["attributes"].get(attr) or "").strip()
            if new is not None and new != old:
                attrs[attr] = new
                print(f"  {locale} {attr}: {old!r} -> {new!r}")
        if not attrs:
            continue
        if not editable:
            print(f"  {locale}: name/subtitle need an editable version (run `prepare` first): left alone")
            continue
        print(f"  {locale}: {'updating' if apply else 'would update'} {', '.join(attrs)}")
        if apply:
            asc.call("PATCH", f"/v1/appInfoLocalizations/{loc['id']}", {"data": {
                "type": "appInfoLocalizations", "id": loc["id"], "attributes": attrs}})
        changed += 1
    return changed


def set_listing(asc, app_id, dirpath, apply, platforms):
    changed = 0
    for platform in platforms:
        versions = versions_of(asc, app_id, platform)
        editable = [v for v in versions if state_of(v) in EDITABLE | DRAFT]
        if editable:
            v = editable[0]
            print(f"[{platform}] version {v['attributes']['versionString']} is {state_of(v)}: writing text and screenshots")
            changed += set_version(asc, v, dirpath, apply, set(FIELDS), shots=True)
            continue
        live = next((v for v in versions if state_of(v) in LIVE), None)
        if live is None:
            print(f"[{platform}] no editable or live version: left alone")
            continue
        print(f"[{platform}] nothing editable: only the promotional text can change now (on the live {live['attributes']['versionString']}); "
              "run `prepare` for the rest")
        changed += set_version(asc, live, dirpath, apply, {"promotional_text"}, shots=False)
    print("[app name and subtitle]")
    changed += set_app_info(asc, app_id, dirpath, apply)
    print(f"{changed} change(s) {'made' if apply else 'would be made (pass --apply)'}")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("show")
    s.add_argument("--all", action="store_true", help="every version, not just the newest two per platform")
    sub.add_parser("reviews", help="read-only: every review submission and its items per platform")
    s = sub.add_parser("prepare")
    s.add_argument("--version", required=True, help="the draft's version string; the release renames it to its own anyway")
    s.add_argument("--platforms", default="IOS")
    s = sub.add_parser("set")
    s.add_argument("--dir", default="store-assets/appstore")
    s.add_argument("--apply", action="store_true")
    s.add_argument("--platforms", default="IOS", help="IOS and/or MAC_OS, comma separated (the files hold the iPhone/iPad text)")
    a = p.parse_args()
    asc = Asc(os.environ["ASC_KEY_ID"], os.environ["ASC_ISSUER_ID"], os.environ["ASC_KEY_PATH"])
    apps = asc.get("/v1/apps", **{"filter[bundleId]": BUNDLE_ID, "limit": "1"}).get("data", [])
    if not apps:
        sys.exit(f"no app with bundle id {BUNDLE_ID} in this App Store Connect account")
    try:
        if a.cmd == "show":
            show(asc, apps[0]["id"], a.all)
        elif a.cmd == "reviews":
            reviews(asc, apps[0]["id"])
        elif a.cmd == "prepare":
            prepare(asc, apps[0]["id"], a.version, a.platforms.split(","))
        else:
            set_listing(asc, apps[0]["id"], a.dir, a.apply, a.platforms.split(","))
    except ApiError as e:
        sys.exit(f"App Store Connect said: {e}")


if __name__ == "__main__":
    main()
