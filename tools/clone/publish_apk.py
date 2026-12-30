#!/usr/bin/env python3
"""Puts a built RimDroid Clone APK into a checkout of the fork's `apk` branch, with the latest.json that
the app's own update check reads (AppUpdate.java). Commit and push that checkout afterwards.

  python3 tools/clone/publish_apk.py <checkout of branch apk>

Version and What's new come from app/build.gradle and release_notes_body (values, values-in).
"""
import hashlib, html, json, pathlib, re, shutil, sys

root = pathlib.Path(__file__).resolve().parents[2]
target = pathlib.Path(sys.argv[1])
gradle = (root / "app/build.gradle").read_text()
code = int(re.search(r"versionCode (\d+)", gradle)[1])
name = re.search(r'versionName "([^"]+)"', gradle)[1]


def notes(folder):
    text = (root / "app/src/main/res" / folder / "strings.xml").read_text(encoding="utf-8")
    body = re.search(r'<string name="release_notes_body">(.*?)</string>', text, re.S)[1]
    body = re.sub(r"\\n\\n<i>.*?</i>\s*$", "", body, flags=re.S)       # the "unofficial build" line
    body = html.unescape(re.sub(r"<[^>]+>", "", body))
    return re.sub(r"\\(['\"@?])", r"\1", body.replace("\\n", "\n")).strip()


apk = root / f"app/build/outputs/apk/release/rimdroid-release-{name}.apk"
data = apk.read_bytes()
if len(data) >= 100 * 1024 * 1024:
    sys.exit("GitHub refuses files of 100 MB and more")
info = target / "latest.json"
if info.exists() and json.loads(info.read_text(encoding="utf-8"))["versionCode"] >= code:
    sys.exit("raise versionCode and versionName first: phones would not see this APK as new")
out = f"RimDroid-Clone-{name}.apk"
shutil.copyfile(apk, target / out)
info.write_text(json.dumps({
    "versionCode": code, "versionName": name, "apk": out, "size": len(data),
    "sha256": hashlib.sha256(data).hexdigest(), "notes": notes("values"), "notes_in": notes("values-in"),
}, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print("ready:", out)
