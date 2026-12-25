#!/usr/bin/env python3
"""Stage, sign and check the two Sure release APKs using Android Build Tools."""

import argparse
import base64
from datetime import date
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from zipfile import BadZipFile, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parents[1]
UNSIGNED = ROOT / "build/unsigned"
SIGNED = ROOT / "build/signed"
PACKAGE = "am.sure.insights"
# Public certificate digest. An accidental key replacement would break every update.
CERT_SHA256 = "5f053d27c4e5056bb9f11e9a3bb4ed857cce2a162f9d6afa649818e9c22fed74"
PHONE = "sure-android.apk"
WATCH = "sure-wear.apk"
WATCH_ZIP = "sure-wear.zip"
APKS = {PHONE: "app", WATCH: "wear"}
ASSETS = {PHONE: "app", WATCH_ZIP: "wear"}


def version_base(version):
    match = re.fullmatch(r"(20[0-9]{2})\.([1-9][0-9]?)\.([1-9][0-9]?)(-alpha)?", version)
    if not match:
        raise ValueError("Expected YYYY.M.D or YYYY.M.D-alpha")
    year, month, day, suffix = match.groups()
    released = date(int(year), int(month), int(day))
    return int(released.strftime("%Y%m%d")) * 10 + (2 if suffix == "-alpha" else 4)


def version_code(version, module):
    # The phone must repair a sideload of the companion from the same release.
    return version_base(version) + {"wear": 1, "app": 2}[module]


def release_version(tag):
    props = (ROOT / "gradle.properties").read_text()
    version, = re.findall(r"^sureVersionName=(\S+)$", props, re.MULTILINE)
    version_base(version)
    if tag != f"v{version}":
        raise ValueError(f"Release tag must match gradle.properties (v{version})")
    return version


def tool(name, *args, password=None):
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/36.0.0"
    # Signing material never reaches Gradle, a command line, or verification tools.
    env = {key: os.environ[key] for key in ("PATH", "HOME", "JAVA_HOME") if key in os.environ}
    if password is not None:
        env["SURE_KEYSTORE_PASSWORD"] = password
    return subprocess.check_output([tools / name, *args], text=True, env=env)


def check_manifest(badging, module, version):
    watch = module == "wear"
    code = version_code(version, module)
    expected = f"package: name='{PACKAGE}' versionCode='{code}' versionName='{version}'"
    if not badging.startswith(expected) or "application-debuggable" in badging:
        raise ValueError(f"{module}: expected a non-debuggable {PACKAGE} {version} ({code})")
    if f"minSdkVersion:'{30 if watch else 26}'" not in badging.splitlines():
        raise ValueError(f"{module}: unexpected minimum Android version")
    if ("uses-feature: name='android.hardware.type.watch'" in badging) != watch:
        raise ValueError(f"{module}: unexpected device type")
    if watch and "application-label:'Sure for Wear OS'" not in badging.splitlines():
        raise ValueError("The watch installer must identify Wear OS")


def check_signer(report):
    digests = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]+)$", report, re.M)
    if [s.lower() for s in digests] != [CERT_SHA256]:
        raise ValueError("APK signing identity differs from the pinned Sure certificate")


def inspect(apk, module, version):
    check_manifest(tool("aapt2", "dump", "badging", apk), module, version)
    if module == "app":
        manifest = tool("aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", apk)
        if '"sureapp"' in manifest:
            raise ValueError("Global SSO callback in release manifest")
    tool("zipalign", "-c", "-P", "16", "4", apk)


def stage(version):
    UNSIGNED.mkdir(parents=True, exist_ok=True)
    for filename, module in APKS.items():
        source = ROOT / module / "build/outputs/apk/release" / f"{module}-release-unsigned.apk"
        inspect(source, module, version)
        shutil.copyfile(source, UNSIGNED / filename)


def package(signed, destination):
    """Expose just the phone APK to installers that discover APKs by extension."""
    destination.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(signed / PHONE, destination / PHONE)
    with ZipFile(destination / WATCH_ZIP, "w") as archive:
        archive.writestr(ZipInfo(WATCH), (signed / WATCH).read_bytes())


def checked_sums(directory, version):
    with tempfile.TemporaryDirectory(prefix="sure-verify-") as tmp:
        # Only read the single, expected APK. Never extract arbitrary archive paths.
        watch = Path(tmp) / WATCH
        with ZipFile(directory / WATCH_ZIP) as archive:
            if archive.namelist() != [WATCH] or archive.getinfo(WATCH).file_size > 64 * 1024 * 1024:
                raise ValueError(f"{WATCH_ZIP} must contain only {WATCH} (up to 64 MiB)")
            watch.write_bytes(archive.read(WATCH))
        for apk, module in ((directory / PHONE, "app"), (watch, "wear")):
            inspect(apk, module, version)
            check_signer(tool("apksigner", "verify", "--print-certs", apk))
    return "".join(f"{hashlib.sha256((directory / name).read_bytes()).hexdigest()}  {name}\n"
                   for name in ASSETS)


def sign(version):
    encoded = os.environ.pop("SURE_KEYSTORE_BASE64", "")
    password = os.environ.pop("SURE_KEYSTORE_PASSWORD", "")
    if not encoded or not password:
        raise ValueError("Both Android release secrets are required")
    with tempfile.TemporaryDirectory(prefix="sure-sign-") as tmp:
        work = Path(tmp)
        store = work / "signing.p12"
        store.write_bytes(base64.b64decode(encoded.strip(), validate=True))
        for filename in APKS:
            tool("apksigner", "sign", "--ks", store, "--ks-type", "PKCS12",
                 "--ks-key-alias", "sure-android", "--ks-pass", "env:SURE_KEYSTORE_PASSWORD",
                 "--v4-signing-enabled", "false", "--out", work / filename, UNSIGNED / filename,
                 password=password)
        store.unlink()
        assets = work / "assets"
        package(work, assets)
        sums = checked_sums(assets, version)
        SIGNED.mkdir(parents=True, exist_ok=True)
        for filename in ASSETS:
            shutil.copyfile(assets / filename, SIGNED / filename)
        (SIGNED / "SHA256SUMS").write_text(sums)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["stage", "sign", "verify"])
    parser.add_argument("tag")
    parser.add_argument("--directory", type=Path, default=SIGNED, help="Files to check with verify")
    args = parser.parse_args()
    version = release_version(args.tag)
    if args.action == "stage":
        stage(version)
    elif args.action == "sign":
        sign(version)
    else:
        actual = checked_sums(args.directory, version)
        if (args.directory / "SHA256SUMS").read_text() != actual:
            raise ValueError("Checksums do not match the verified APKs")
        print(f"Verified {PACKAGE} {version} for phones, tablets and Wear OS")
        print(f"Signing certificate SHA-256: {CERT_SHA256}")
        print(actual, end="")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, BadZipFile, subprocess.CalledProcessError) as error:
        raise SystemExit(f"Release check failed: {error}") from None
