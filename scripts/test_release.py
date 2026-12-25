"""Exercise release policy with synthetic metadata and no signing key or network."""

import hashlib
import json
import os
from pathlib import Path
import re
import tempfile
import unittest
from unittest.mock import patch
from urllib.parse import unquote
from zipfile import ZipFile

import release


class ReleaseTests(unittest.TestCase):
    def test_codes_increase_across_devices_channels_and_dates(self):
        versions = ("2026.12.25-alpha", "2026.12.25", "2026.12.26-alpha",
                    "2026.12.31", "2027.1.1-alpha", "2028.2.29", "2028.3.1-alpha")
        # The original alpha used phone 251 / watch 252. Both must be recoverable.
        codes = [202612251, 202612252]
        codes.extend(release.version_code(v, device) for v in versions for device in ("wear", "app"))
        self.assertEqual(codes, sorted(set(codes)))
        self.assertGreater(codes[0], 202612012)  # Last monthly release, v2026.12.1
        self.assertEqual(202612254, release.version_code("2026.12.25-alpha", "app"))
        self.assertEqual(202612253, release.version_code("2026.12.25-alpha", "wear"))
        self.assertEqual(202612256, release.version_code("2026.12.25", "app"))
        self.assertLessEqual(release.version_code("2099.12.31", "app"), 2_100_000_000)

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
        phone = ("package: name='am.sure.insights' versionCode='202612254' "
                 "versionName='2026.12.25-alpha' platformBuildVersionCode='36'\nminSdkVersion:'26'\n")
        watch = phone.replace("2254'", "2253'").replace("'26'", "'30'") + "application-label:'Sure for Wear OS'\n"
        feature = "  uses-feature: name='android.hardware.type.watch'\n"
        release.check_manifest(phone, "app", "2026.12.25-alpha")
        release.check_manifest(watch + feature, "wear", "2026.12.25-alpha")
        for invalid in (phone.replace("insights", "insights.debug"), phone + "application-debuggable\n",
                        phone.replace("202612254", "202612253"), phone.replace("2026.12.25-alpha", "2026.11"),
                        phone.replace("'26'", "'30'"), phone + feature):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                release.check_manifest(invalid, "app", "2026.12.25-alpha")
        with self.assertRaises(ValueError):
            release.check_manifest(watch, "wear", "2026.12.25-alpha")
        with self.assertRaisesRegex(ValueError, "installer"):
            release.check_manifest(watch.replace(" for Wear OS", "") + feature, "wear", "2026.12.25-alpha")

    def test_only_phone_is_directly_installable_and_both_signatures_are_verified(self):
        with tempfile.TemporaryDirectory() as tmp:
            source = Path(tmp)
            dest = source / "publish"
            (source / "sure-android.apk").write_bytes(b"phone")
            (source / "sure-wear.apk").write_bytes(b"watch")
            release.package(source, dest)
            self.assertEqual(sorted(p.name for p in dest.iterdir()), ["sure-android.apk", "sure-wear.zip"])
            with ZipFile(dest / "sure-wear.zip") as watch:
                self.assertEqual(watch.namelist(), ["sure-wear.apk"])
                self.assertEqual(watch.read("sure-wear.apk"), b"watch")
            seen = []

            def verify(tool, command, option, apk):
                self.assertEqual((tool, command, option), ("apksigner", "verify", "--print-certs"))
                seen.append(apk.read_bytes())
                return "Signer #1 certificate SHA-256 digest: " + release.CERT_SHA256

            with patch.object(release, "inspect") as inspect, patch.object(release, "tool", side_effect=verify):
                sums = release.checked_sums(dest, "2026.12.25-alpha")
            self.assertEqual(seen, [b"phone", b"watch"])
            self.assertEqual([call.args[1] for call in inspect.call_args_list], ["app", "wear"])
            self.assertEqual(sums, "".join(f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}\n"
                                           for p in sorted(dest.iterdir())))

    def test_rejects_wrong_or_extra_files_in_watch_zip(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = Path(tmp)
            for names in ([], ["../sure-wear.apk"], ["sure-wear.apk", "other.apk"]):
                with self.subTest(names=names):
                    with ZipFile(directory / "sure-wear.zip", "w") as archive:
                        for name in names:
                            archive.writestr(name, b"test")
                    with self.assertRaisesRegex(ValueError, "must contain"):
                        release.checked_sums(directory, "2026.12.25-alpha")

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

    def test_obtainium_alpha_badge_selects_only_the_phone(self):
        readme = (release.ROOT / "README.md").read_text()
        prefix = "https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/"
        link, = re.findall(re.escape(prefix) + r'([^"]+)"', readme)
        config = json.loads(unquote(link))
        self.assertEqual("https://github.com/we-promise/kotlin-sure", config["url"])
        self.assertEqual(release.PACKAGE, config["id"])
        settings = json.loads(config["additionalSettings"])
        self.assertIs(settings["includePrereleases"], True)
        self.assertIs(settings["includeZips"], False)
        pattern = re.compile(settings["apkFilterRegEx"])
        names = [*release.ASSETS, "sure-wear.apk", "SHA256SUMS", "sure-android-debug.apk", "test-sure-android.apk"]
        self.assertEqual(["sure-android.apk"], [name for name in names if pattern.search(name)])


if __name__ == "__main__":
    unittest.main()
