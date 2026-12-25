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

ROOT = Path(__file__).resolve().parents[1]
UNSIGNED = ROOT / "build/unsigned"
SIGNED = ROOT / "build/signed"
PACKAGE = "am.sure.insights"
# Public certificate digest. An accidental key replacement would break every update.
CERT_SHA256 = "5f053d27c4e5056bb9f11e9a3bb4ed857cce2a162f9d6afa649818e9c22fed74"
APKS = {"sure-android.apk": "app", "sure-wear.apk": "wear"}


def version_base(version):
    match = re.fullmatch(r"(20[0-9]{2})\.([1-9][0-9]?)\.([1-9][0-9]?)(-alpha)?", version)
    if not match:
        raise ValueError("Expected YYYY.M.D or YYYY.M.D-alpha")
    year, month, day, suffix = match.groups()
    released = date(int(year), int(month), int(day))
    return int(released.strftime("%Y%m%d")) * 10 + (0 if suffix == "-alpha" else 2)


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
    code = version_base(version) + (2 if watch else 1)
    expected = f"package: name='{PACKAGE}' versionCode='{code}' versionName='{version}'"
    if not badging.startswith(expected) or "application-debuggable" in badging:
        raise ValueError(f"{module}: expected a non-debuggable {PACKAGE} {version} ({code})")
    if f"minSdkVersion:'{30 if watch else 26}'" not in badging.splitlines():
        raise ValueError(f"{module}: unexpected minimum Android version")
    if ("uses-feature: name='android.hardware.type.watch'" in badging) != watch:
        raise ValueError(f"{module}: unexpected device type")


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


def checked_sums(directory, version):
    lines = []
    for filename, module in APKS.items():
        apk = directory / filename
        inspect(apk, module, version)
        check_signer(tool("apksigner", "verify", "--print-certs", apk))
        lines.append(f"{hashlib.sha256(apk.read_bytes()).hexdigest()}  {filename}\n")
    return "".join(lines)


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
        sums = checked_sums(work, version)
        SIGNED.mkdir(parents=True, exist_ok=True)
        for filename in APKS:
            shutil.copyfile(work / filename, SIGNED / filename)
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
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        raise SystemExit(f"Release check failed: {error}") from None
