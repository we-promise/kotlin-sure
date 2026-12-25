# Android releases

[Android release](../.github/workflows/release.yml) publishes two signed APKs and `SHA256SUMS` to [GitHub Releases](https://github.com/we-promise/kotlin-sure/releases). The phone and watch use `am.sure.insights` and the same signing certificate so they can exchange data through the [Wear OS Data Layer](https://developer.android.com/training/wearables/data/overview). The Flutter app uses `am.sure.mobile`. Debug builds use `am.sure.insights.debug`.

Signed builds support both self-hosted HTTPS servers and the free public demo. The [release checks](Testing.md#release-checks) cover both paths. Google Play distribution and implementation of Swift’s subscription model are deferred.

## Verify a download

The SHA-256 fingerprint of the Sure Android signing certificate is

```text
5f053d27c4e5056bb9f11e9a3bb4ed857cce2a162f9d6afa649818e9c22fed74
```

Download `SHA256SUMS`, `sure-android.apk` and `sure-wear.apk` from the same release into an empty directory. From there, run the following with Android SDK Build Tools 36.0.0 installed.

```sh
shasum -a 256 -c SHA256SUMS
for apk in sure-android.apk sure-wear.apk; do
  "$ANDROID_HOME/build-tools/36.0.0/apksigner" verify --print-certs "$apk" || exit 1
done
```

Both checksums must pass. Compare each **certificate SHA-256 digest** to the fingerprint above. The file hashes change every release. The certificate stays the same. If you only need one APK, run the `apksigner` command for that file and check its digest before installing.

With the matching source tag checked out, the following command also checks the package, version, device type and alignment. Substitute the downloaded version and directory.

```sh
python3 scripts/release.py verify v2026.12 --directory /path/to/downloads
```

## Publish a version

1. Use a version newer than the latest published release. Set `sureVersionName` in [gradle.properties](../gradle.properties) to `YYYY.M` for the first release of a month or `YYYY.M.patch` for patches 1 through 99. Omit leading zeroes on the month and patch. Add `docs/releases/v<version>.md` with the changes, limitations and install instructions.
2. Run the [release checks](Testing.md#release-checks) and merge the changes into `main`. Changes to the version, notes, release workflow or release scripts on `main` test, lint and build both unsigned APKs without signing or publishing. You can also start this check under **Actions → Android release → Run workflow**.
3. From a clean, up-to-date checkout of `main`, review the commit and push the matching tag. Pushing the tag authorizes publication.

```sh
tag="v$(sed -n 's/^sureVersionName=//p' gradle.properties)"
git tag -a "$tag" -m "Sure for Android ${tag#v}"
git push origin "refs/tags/$tag"
```

4. Check the [workflow run](https://github.com/we-promise/kotlin-sure/actions/workflows/release.yml), download the published assets and verify them. Retry a failed job only with the same reviewed inputs. Correct a published release with a new patch and tag. Never replace published APKs.

The version code is `year × 100000 + month × 1000 + patch × 10 + device`. An omitted patch counts as zero. Device 1 is the phone and tablet, and 2 is Wear OS. For example, `v2026.12` produces `202612001` and `202612002`. The same tag always gives the same codes.

## Signing and access

The tag must match the Gradle version and point to a commit on the history of `main`. The first runner executes tests, release lint and R8 without signing access. A separate job signs and verifies the APKs with [Android Build Tools](https://developer.android.com/tools/apksigner). Only the publication job has repository contents write permission. It checks the hashes and creates the release on the existing tag. No personal access token is required in the workflow.

The `android-release` GitHub [environment](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments) should allow only tags matching `v*`. Limit tag creation to trusted release maintainers. Review changes to the workflow, signing script and pinned actions before tagging. Set these environment secrets using a secure input method.

| Name | Value |
| --- | --- |
| `SURE_KEYSTORE_BASE64` | Single-line base64 of the encrypted PKCS#12 release keystore, alias `sure-android` |
| `SURE_KEYSTORE_PASSWORD` | Password shared by the keystore and its private key |

Keep recoverable, encrypted backups of the original key and its password separately from GitHub. GitHub does not provide a way to read a saved environment secret back. The [signing script](../scripts/release.py) checks the public certificate fingerprint before it makes either file available for publishing. Stop on a mismatch and recover the original key. Generating a fresh key breaks updates for existing installs.

## Obtainium

The [README badge](../README.md#install) imports the GitHub source `https://github.com/we-promise/kotlin-sure` with prereleases disabled and an APK filter of `^sure-android[.]apk$`. Use these settings to add the app manually in Obtainium. Both APKs share an ID, so the exact file filter matters. Keep the filenames stable across releases. Install the watch APK separately.
