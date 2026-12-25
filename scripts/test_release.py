"""Exercise release policy with synthetic metadata and no signing key or network."""

import json
import os
from pathlib import Path
import re
import tempfile
import unittest
from unittest.mock import patch
from urllib.parse import unquote

import release


class ReleaseTests(unittest.TestCase):
    def test_codes_increase_across_devices_channels_and_dates(self):
        versions = ("2026.12.25-alpha", "2026.12.25", "2026.12.26-alpha",
                    "2026.12.31", "2027.1.1-alpha", "2028.2.29", "2028.3.1-alpha")
        codes = [release.version_base(v) + device for v in versions for device in (1, 2)]
        self.assertEqual(codes, sorted(set(codes)))
        self.assertGreater(codes[0], 202612012)  # Last monthly release, v2026.12.1
        self.assertEqual([202612251, 202612252, 202612253, 202612254], codes[:4])
        self.assertEqual(202701011, codes[8])

    def test_only_valid_unpadded_dates_and_supported_channels(self):
        for value in ("2026.12", "2026.0.1", "2026.13.1", "2026.01.1", "2026.1.0",
                      "2026.1.01", "2026.2.29-alpha", "2026.4.31", "2026.12.32",
                      "2026.1.1-alpha.1", "2026.1.1-beta", "26.1.1", "v2026.1.1"):
            with self.subTest(value=value), self.assertRaises(ValueError):
                release.version_base(value)

    def test_matching_tag_required(self):
        with tempfile.TemporaryDirectory() as temp, patch.object(release, "ROOT", Path(temp)):
            (release.ROOT / "gradle.properties").write_text("sureVersionName=2026.12.25-alpha\n")
            self.assertEqual("2026.12.25-alpha", release.release_version("v2026.12.25-alpha"))
            for tag in ("v2026.12.25", "v2026.12.25-alpha/extra", "2026.12.25-alpha", "v2026.12.26-alpha"):
                with self.subTest(tag=tag), self.assertRaises(ValueError):
                    release.release_version(tag)

    def test_apk_identity_and_device(self):
        phone = ("package: name='am.sure.insights' versionCode='202612251' "
                 "versionName='2026.12.25-alpha' platformBuildVersionCode='36'\nminSdkVersion:'26'\n")
        watch = phone.replace("2251'", "2252'").replace("'26'", "'30'")
        feature = "  uses-feature: name='android.hardware.type.watch'\n"
        release.check_manifest(phone, "app", "2026.12.25-alpha")
        release.check_manifest(watch + feature, "wear", "2026.12.25-alpha")
        for invalid in (phone.replace("insights", "insights.debug"), phone + "application-debuggable\n",
                        phone.replace("202612251", "2"), phone.replace("2026.12.25-alpha", "2026.11"),
                        phone.replace("'26'", "'30'"), phone + feature):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                release.check_manifest(invalid, "app", "2026.12.25-alpha")
        with self.assertRaises(ValueError):
            release.check_manifest(watch, "wear", "2026.12.25-alpha")

    def test_release_never_claims_the_shared_sso_callback(self):
        with patch.object(release, "check_manifest"), patch.object(release, "tool") as tool:
            tool.side_effect = ["", 'A: android:scheme="sureapp"']
            with self.assertRaisesRegex(ValueError, "callback"):
                release.inspect("fake.apk", "app", "2026.12.25-alpha")

    def test_pinned_single_signer_required(self):
        line = "Signer #1 certificate SHA-256 digest: " + release.CERT_SHA256 + "\n"
        release.check_signer(line)
        for report in ("", line.replace(release.CERT_SHA256, "a" * 64), line + line.replace("#1", "#2")):
            with self.subTest(report=report), self.assertRaises(ValueError):
                release.check_signer(report)

    def test_no_signing_attempt_without_both_secrets(self):
        for missing in ("SURE_KEYSTORE_BASE64", "SURE_KEYSTORE_PASSWORD"):
            with patch.dict(os.environ, {"SURE_KEYSTORE_BASE64": "x", "SURE_KEYSTORE_PASSWORD": "y"}):
                del os.environ[missing]
                with patch.object(release, "tool") as tool, self.assertRaisesRegex(ValueError, "secrets"):
                    release.sign("2026.12.25-alpha")
                tool.assert_not_called()

    def test_obtainium_links_select_only_phone_and_make_alphas_opt_in(self):
        readme = (release.ROOT / "README.md").read_text()
        prefix = "https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/"
        links = re.findall(re.escape(prefix) + r'([^"]+)"', readme)
        self.assertEqual(2, len(links))
        for encoded, prereleases in zip(links, (False, True)):
            with self.subTest(prereleases=prereleases):
                config = json.loads(unquote(encoded))
                self.assertEqual("https://github.com/we-promise/kotlin-sure", config["url"])
                self.assertEqual(release.PACKAGE, config["id"])
                settings = json.loads(config["additionalSettings"])
                self.assertIs(settings["includePrereleases"], prereleases)
                pattern = re.compile(settings["apkFilterRegEx"])
                names = [*release.APKS, "SHA256SUMS", "sure-android-debug.apk", "test-sure-android.apk"]
                self.assertEqual(["sure-android.apk"], [name for name in names if pattern.search(name)])


if __name__ == "__main__":
    unittest.main()
