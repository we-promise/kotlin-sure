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
    def test_codes_increase_between_devices_patches_and_months(self):
        versions = ("2026.11.99", "2026.12", "2026.12.1", "2026.12.99", "2027.1")
        codes = [release.version_base(v) + device for v in versions for device in (1, 2)]
        self.assertEqual(codes, sorted(set(codes)))
        self.assertEqual([202612001, 202612002], codes[2:4])

    def test_only_unambiguous_versions(self):
        for value in ("2026.0", "2026.13", "2026.01", "2026.1.00", "2026.1.0",
                      "2026.1.01", "2026.1.100", "2026.1-rc1", "26.1"):
            with self.subTest(value=value), self.assertRaises(ValueError):
                release.version_base(value)

    def test_matching_tag_required(self):
        with tempfile.TemporaryDirectory() as temp, patch.object(release, "ROOT", Path(temp)):
            (release.ROOT / "gradle.properties").write_text("sureVersionName=2026.12\n")
            self.assertEqual("2026.12", release.release_version("v2026.12"))
            for tag in ("v2026.11", "v2026.12/extra", "2026.12", "v2026.12.1"):
                with self.subTest(tag=tag), self.assertRaises(ValueError):
                    release.release_version(tag)

    def test_apk_identity_and_device(self):
        phone = ("package: name='am.sure.insights' versionCode='202612001' "
                 "versionName='2026.12' platformBuildVersionCode='36'\nminSdkVersion:'26'\n")
        watch = phone.replace("2001'", "2002'").replace("'26'", "'30'")
        feature = "  uses-feature: name='android.hardware.type.watch'\n"
        release.check_manifest(phone, "app", "2026.12")
        release.check_manifest(watch + feature, "wear", "2026.12")
        for invalid in (phone.replace("insights", "insights.debug"), phone + "application-debuggable\n",
                        phone.replace("202612001", "2"), phone.replace("2026.12", "2026.11"),
                        phone.replace("'26'", "'30'"), phone + feature):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                release.check_manifest(invalid, "app", "2026.12")
        with self.assertRaises(ValueError):
            release.check_manifest(watch, "wear", "2026.12")

    def test_release_never_claims_the_shared_sso_callback(self):
        with patch.object(release, "check_manifest"), patch.object(release, "tool") as tool:
            tool.side_effect = ["", 'A: android:scheme="sureapp"']
            with self.assertRaisesRegex(ValueError, "callback"):
                release.inspect("fake.apk", "app", "2026.12")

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
                    release.sign("2026.12")
                tool.assert_not_called()

    def test_obtainium_import_selects_only_phone_from_our_releases(self):
        readme = (release.ROOT / "README.md").read_text()
        prefix = "https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/"
        encoded, = re.findall(re.escape(prefix) + r'([^"]+)"', readme)
        config = json.loads(unquote(encoded))
        self.assertEqual("https://github.com/we-promise/kotlin-sure", config["url"])
        self.assertEqual(release.PACKAGE, config["id"])
        settings = json.loads(config["additionalSettings"])
        self.assertIs(settings["includePrereleases"], False)
        pattern = re.compile(settings["apkFilterRegEx"])
        names = [*release.APKS, "SHA256SUMS", "sure-android-debug.apk", "test-sure-android.apk"]
        self.assertEqual(["sure-android.apk"], [name for name in names if pattern.search(name)])


if __name__ == "__main__":
    unittest.main()
