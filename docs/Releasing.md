# Android releases

[Android release](../.github/workflows/release.yml) publishes `sure-android.apk`, `sure-wear.zip` and `SHA256SUMS` to [GitHub Releases](https://github.com/we-promise/kotlin-sure/releases). The watch ZIP contains one signed APK. The phone and watch use `am.sure.insights` and the same signing certificate so they can exchange data through the [Wear OS Data Layer](https://developer.android.com/training/wearables/data/overview). The Flutter app uses `am.sure.mobile`. Debug builds use `am.sure.insights.debug`.

Signed builds support both self-hosted HTTPS servers and the free public demo. The [release checks](Testing.md#release-checks) cover both paths. Google Play distribution and implementation of Swift’s subscription model are deferred.

## Restore the phone app

Seeing **Insights** and a message about connecting to your phone on the phone itself means the watch APK is running there. Both apps use the same Android ID, so sideloading a newer watch APK can replace the phone app.

1. **Keep Sure installed.** Uninstalling or clearing storage removes your sign-in, downloaded records and local conversations.
2. Download [`sure-android.apk` from the replacement alpha](https://github.com/we-promise/kotlin-sure/releases/download/v2026.12.25-alpha/sure-android.apk) or a newer release. On the original alpha, the watch code was `202612252` and Android rejected the lower phone code `202612251`. The replacement phone APK uses `202612254`. Download a fresh copy, even if Obtainium says the app is current.
3. Open the phone APK and choose **Update**. After updating, open Sure from your app drawer. If Android refuses the update, check the version and [signing certificate](#verify-a-download) before trying again.

## Verify a download

The SHA-256 fingerprint of the Sure Android signing certificate is

```text
5f053d27c4e5056bb9f11e9a3bb4ed857cce2a162f9d6afa649818e9c22fed74
```

Download `SHA256SUMS`, `sure-android.apk` and `sure-wear.zip` from the same release into an empty directory. From there, run the following with Android SDK Build Tools 36.0.0 installed.

```sh
shasum -a 256 -c SHA256SUMS || exit 1
unzip -p sure-wear.zip sure-wear.apk > sure-wear.apk || exit 1
for apk in sure-android.apk sure-wear.apk; do
  "$ANDROID_HOME/build-tools/36.0.0/apksigner" verify --print-certs "$apk" || exit 1
done
```

Both checksums must pass. Compare each **certificate SHA-256 digest** to the fingerprint above. The file hashes change every release. The certificate stays the same. If you only need one APK, run the `apksigner` command for that file and check its digest before installing.

With the matching source tag checked out, the following command also checks the package, version, device type and alignment. Substitute the downloaded version and directory.

```sh
python3 scripts/release.py verify v2026.12.25-alpha --directory /path/to/downloads
```

## Publish a version

1. Use the UTC release date with unpadded month and day as in [Sure’s CalVer guide](https://github.com/we-promise/sure/blob/main/docs/releases/versioning.md#version-names). Set `sureVersionName` in [gradle.properties](../gradle.properties) to `YYYY.M.D-alpha` for a prerelease or `YYYY.M.D` for a stable build. Android supports one of each per date, in that order. Check that both codes exceed the last published ones, including prereleases. Add `docs/releases/v<version>.md` with the changes, limitations and install instructions.
2. Run the [release checks](Testing.md#release-checks) and merge the changes into `main`. Changes to the version, notes, release workflow or release scripts on `main` test, lint and build both unsigned APKs without signing or publishing. You can also start this check under **Actions → Android release → Run workflow**.
3. From a clean, up-to-date checkout of `main`, review the commit and push the matching tag. Pushing the tag authorizes publication.

```sh
tag="v$(sed -n 's/^sureVersionName=//p' gradle.properties)"
git tag -a "$tag" -m "Sure for Android ${tag#v}"
git push origin "refs/tags/$tag"
```

4. Check the [workflow run](https://github.com/we-promise/kotlin-sure/actions/workflows/release.yml), download the published assets and verify them. The only direct APK must be `sure-android.apk`. Check that an alpha has GitHub’s prerelease flag and the release does not become the latest stable download. Retry a failed job only with the same reviewed inputs. Correct a published release with a newer version and tag. Never replace published APKs.

Android displays the version string without the tag’s initial `v`. Its numeric version code is the eight-digit date `YYYYMMDD` followed by one digit identifying the channel and device. Starting with the replacement alpha, the phone has the higher code in every pair. This lets a phone replace a sideloaded companion from that release.

| Example tag | Phone and tablet | Wear OS |
| --- | ---: | ---: |
| `v2026.12.25-alpha` (withdrawn) | 202612251 | 202612252 |
| `v2026.12.25-alpha` (replacement) | 202612254 | 202612253 |
| `v2026.12.25` | 202612256 | 202612255 |
| `v2026.12.26-alpha` | 202612264 | 202612263 |

The original [25 December build](https://github.com/we-promise/kotlin-sure/tree/794679c6d37c2aec48ecdf2b015bc461b5028285) and the earlier monthly tags published the watch APK directly. The maintainer withdrew the original alpha to correct this packaging under the same display version. The replacement reserves the first two codes and keeps the phone above the watch. Use the original commit for checks of withdrawn binaries. GitHub download counts for replacement assets start at zero.

## Check APK download counts

Run `python3 scripts/downloads.py` for the public GitHub counters by release and device, including alphas. To compare dates, save a snapshot outside the checkout.

```sh
python3 scripts/downloads.py --csv > "$HOME/sure-apks-$(date -u +%Y%m%dT%H%M%SZ).csv"
```

The report reads [release metadata](https://docs.github.com/en/rest/releases/releases#list-releases) without downloading any files. It counts `sure-android.apk` for phones and `sure-wear.zip` (previously `sure-wear.apk`) for watches. A blank CSV cell means the asset is absent. Subtract two snapshots for the same tag and asset to get the change in the cumulative count.

Obtainium and direct GitHub downloads use the same GitHub asset. These counts include upgrades, repeats and verification downloads. GitHub provides no per-source breakdown or unique installation count. Servers that recognize `kotlin_mobile` can separately count daily activity per participating server installation, which can serve many devices.

## Signing and access

The tag must match the Gradle version and point to a commit on the history of `main`. The first runner executes tests, release lint and R8 without signing access. A separate job signs and verifies the APKs with [Android Build Tools](https://developer.android.com/tools/apksigner). Only the publication job has repository contents write permission. It checks the hashes and creates the release on the existing tag. No personal access token is required in the workflow.

The `android-release` GitHub [environment](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments) should allow only tags matching `v*`. Limit tag creation to trusted release maintainers. Review changes to the workflow, signing script and pinned actions before tagging. Set these environment secrets using a secure input method.

| Name | Value |
| --- | --- |
| `SURE_KEYSTORE_BASE64` | Single-line base64 of the encrypted PKCS#12 release keystore, alias `sure-android` |
| `SURE_KEYSTORE_PASSWORD` | Password shared by the keystore and its private key |

Keep recoverable, encrypted backups of the original key and its password separately from GitHub. GitHub does not provide a way to read a saved environment secret back. The [signing script](../scripts/release.py) checks the public certificate fingerprint before it makes either file available for publishing. Stop on a mismatch and recover the original key. Generating a fresh key breaks updates for existing installs.

## Obtainium

The [README badge](../README.md#install) imports the GitHub source `https://github.com/we-promise/kotlin-sure` with **Include prereleases** enabled, ZIP scanning off and the APK filter `^sure-android[.]apk$`. Existing users can change those settings on their Sure entry. Keep direct download links on the explicit tag while only prereleases are offered. Update the README links and channel when publishing a new release. The [Obtainium GitHub source](https://github.com/ImranR98/Obtainium/blob/v1.7.6/lib/app_sources/github.dart#L695-L719) treats archives as optional. Extract the watch APK separately and install it only on the paired watch.
