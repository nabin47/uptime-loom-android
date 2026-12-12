#!/usr/bin/env python3
"""Build the website: copy site/ and add data.json from the GitHub releases.

Usage: python3 site/build.py releases.json OUT_DIR
(releases.json = output of `gh api repos/OWNER/REPO/releases`). Run by
.github/workflows/site.yml; no dependencies beyond Python 3.
"""
import json
import os
import re
import shutil
import sys
from datetime import datetime, timezone

SITE = os.path.dirname(os.path.abspath(__file__))


ABI_LABELS = {
    "arm64-v8a": "Most phones (64-bit)",
    "armeabi-v7a": "Older phones (32-bit)",
    "x86_64": "Chromebooks / x86",
}


def apks(rel):
    """APK downloads, best first (64-bit ARM fits nearly every phone)."""
    out = []
    for a in rel.get("assets", []):
        name = a.get("name", "")
        if not name.endswith(".apk"):
            continue
        abi = next((k for k in ABI_LABELS if name.endswith(f"-{k}.apk")), None)
        out.append({
            "url": a["browser_download_url"], "size": a.get("size", 0),
            "abi": abi, "label": ABI_LABELS.get(abi, "APK"),
        })
    order = list(ABI_LABELS)
    out.sort(key=lambda x: order.index(x["abi"]) if x["abi"] in order else len(order))
    return out


def main(releases_path, out):
    with open(releases_path, encoding="utf-8") as f:
        raw = json.load(f)
    releases = []
    for r in raw:
        # Skip drafts, and releases whose files aren't attached (yet): a
        # release created on GitHub gets its APKs a few minutes later.
        if r.get("draft") or not any(a.get("name", "").endswith(".apk") for a in r.get("assets", [])):
            continue
        releases.append({
            "tag": r.get("tag_name", ""),
            "name": r.get("name") or r.get("tag_name", ""),
            "date": (r.get("published_at") or r.get("created_at") or "")[:10],
            "notes": r.get("body") or "",
            "url": r.get("html_url", ""),
            "prerelease": bool(r.get("prerelease")),
            "apks": apks(r),
        })
    latest = next((r for r in releases if not r["prerelease"]), releases[0] if releases else None)
    data = {
        "generated": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "repo": os.environ.get("GITHUB_REPOSITORY", "nabin47/uptime-loom-android"),
        "playUrl": os.environ.get("PLAY_STORE_URL", "").strip(),
        "latest": latest,
        "releases": releases[:15],
    }
    if os.path.exists(out):
        shutil.rmtree(out)
    shutil.copytree(SITE, out, ignore=shutil.ignore_patterns("build.py", "__pycache__"))
    with open(os.path.join(out, "data.json"), "w", encoding="utf-8") as f:
        json.dump(data, f, indent=1)

    # Search engines: Google Search Console verification (repository variable
    # GOOGLE_SITE_VERIFICATION, the "content" value of Google's meta tag), the
    # current version in the structured data, and a sitemap.
    verification = re.sub(r"[^A-Za-z0-9_-]", "", os.environ.get("GOOGLE_SITE_VERIFICATION", ""))
    tag = f'<meta name="google-site-verification" content="{verification}">' if verification else ""
    index_path = os.path.join(out, "index.html")
    with open(index_path, encoding="utf-8") as f:
        html = f.read()
    version = latest["tag"].lstrip("v") if latest else "0.1.0"
    html = html.replace("<!--GOOGLE_SITE_VERIFICATION-->", tag).replace("%%VERSION%%", version)
    with open(index_path, "w", encoding="utf-8") as f:
        f.write(html)

    base = os.environ.get("SITE_URL", "https://nabin47.github.io/uptime-loom-android/")
    today = datetime.now(timezone.utc).date().isoformat()
    pages = [("", "1.0"), ("privacy.html", "0.3")]
    with open(os.path.join(out, "sitemap.xml"), "w", encoding="utf-8") as f:
        f.write('<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n')
        for path, prio in pages:
            f.write(f"  <url><loc>{base}{path}</loc><lastmod>{today}</lastmod><priority>{prio}</priority></url>\n")
        f.write("</urlset>\n")
    print(f"Built {out} with {len(releases)} release(s); latest = {latest['tag'] if latest else 'none'}")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
