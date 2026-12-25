#!/usr/bin/env python3
"""Report cumulative GitHub release asset downloads. Never fetch an APK."""

import argparse
import csv
from datetime import datetime, timezone
import json
import sys
from urllib.request import Request, urlopen

from release import APKS, ASSETS

RELEASES = "https://api.github.com/repos/we-promise/kotlin-sure/releases"
# Earlier releases published the watch APK directly.
DOWNLOADS = {**APKS, **ASSETS}


def downloads():
    page = 1
    while True:
        request = Request(f"{RELEASES}?per_page=100&page={page}",
                          headers={"Accept": "application/vnd.github+json", "User-Agent": "kotlin-sure-downloads"})
        with urlopen(request, timeout=30) as response:
            releases = json.load(response)
        for release in releases:
            if release["draft"]:
                continue
            counts = {DOWNLOADS[a["name"]]: a["download_count"] for a in release["assets"]
                      if a["name"] in DOWNLOADS}
            if counts:
                yield (release["tag_name"], "prerelease" if release["prerelease"] else "stable",
                       counts.get("app"), counts.get("wear"))
        if len(releases) < 100:
            return
        page += 1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--csv", action="store_true", help="Write a dated snapshot with one row per release")
    args = parser.parse_args()
    rows = list(downloads())
    checked = datetime.now(timezone.utc).isoformat(timespec="seconds")
    if args.csv:
        table = csv.writer(sys.stdout, lineterminator="\n")
        table.writerow(("checked_at_utc", "tag", "channel", "phone_apk_downloads", "wear_apk_downloads"))
        table.writerows((checked, *row) for row in rows)
        return

    print(f"GitHub APK downloads as of {checked}")
    print(f"{'Release':<24} {'Channel':<12} {'Phone':>10} {'Wear OS':>10}")
    for tag, channel, phone, wear in rows:
        counts = (n if n is not None else "-" for n in (phone, wear))
        print(f"{tag:<24} {channel:<12}", *(f"{n:>10}" for n in counts))
    phone_total = sum(phone or 0 for _, _, phone, _ in rows)
    wear_total = sum(wear or 0 for _, _, _, wear in rows)
    print(f"{'Total':<37} {phone_total:>10} {wear_total:>10}")
    print("Includes Obtainium, direct downloads, retries and verification. Counts do not measure installs.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError) as error:
        raise SystemExit(f"Could not read GitHub release counts: {error}") from None
