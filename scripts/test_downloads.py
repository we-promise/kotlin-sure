import io
import json
import unittest
from unittest.mock import patch

import downloads


def page(*releases):
    return io.BytesIO(json.dumps(releases).encode())


class DownloadTests(unittest.TestCase):
    def test_counts_the_watch_archive_and_ignores_other_zips(self):
        replacement = {
            "tag_name": "v2026.12.25-alpha", "draft": False, "prerelease": True,
            "assets": [
                {"name": "sure-android.apk", "download_count": 3},
                {"name": "sure-wear.zip", "download_count": 2},
                {"name": "sources.zip", "download_count": 7},
            ],
        }
        with patch.object(downloads, "urlopen", return_value=page(replacement)):
            self.assertEqual(list(downloads.downloads()), [("v2026.12.25-alpha", "prerelease", 3, 2)])

    def test_only_published_apks_across_all_pages(self):
        draft = {"draft": True}
        alpha = {
            "tag_name": "v2026.12.25-alpha", "draft": False, "prerelease": True,
            "assets": [
                {"name": "sure-android.apk", "download_count": 8},
                {"name": "sure-wear.apk", "download_count": 0},
                {"name": "SHA256SUMS", "download_count": 10},
                {"name": "other.apk", "download_count": 4},
            ],
        }
        stable = dict(alpha, tag_name="v2026.12.1", prerelease=False, assets=alpha["assets"][:1])
        with patch.object(downloads, "urlopen", side_effect=[page(alpha, *([draft] * 99)), page(stable)]) as get:
            self.assertEqual(list(downloads.downloads()), [
                ("v2026.12.25-alpha", "prerelease", 8, 0),
                ("v2026.12.1", "stable", 8, None),
            ])
        self.assertEqual([call.args[0].full_url for call in get.call_args_list],
                         [downloads.RELEASES + f"?per_page=100&page={i}" for i in (1, 2)])
