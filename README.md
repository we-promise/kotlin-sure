# Sure for Android

A native Kotlin and Jetpack Compose client for [Sure](https://github.com/we-promise/sure). Connect to your own Sure server or explore the public demo. Phones, tablets and foldables share the same app. A separate Wear OS app displays insights when you choose to share them.

## Install

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22am.sure.insights%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fwe-promise%2Fkotlin-sure%22%2C%22author%22%3A%22we-promise%22%2C%22name%22%3A%22Sure%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22%5Esure-android%5B.%5Dapk%24%5C%22%2C%5C%22includePrereleases%5C%22%3Afalse%7D%22%7D"><img src="docs/images/obtainium.png" alt="Get it on Obtainium" width="192"></a>

- **Android 8 or later** · [Download the phone and tablet APK](https://github.com/we-promise/kotlin-sure/releases/latest/download/sure-android.apk). The badge configures [Obtainium](https://github.com/ImranR98/Obtainium) to track this APK for updates.
- **Wear OS 3 or later** · [Download the optional watch APK](https://github.com/we-promise/kotlin-sure/releases/latest/download/sure-wear.apk) and install it on the paired watch. On the phone, open **More → Settings → Privacy → Share insights with watches**.

In Obtainium, confirm the import, open **Sure** and tap **Install**. If the installer doesn’t appear after Android asks for permission, reopen Obtainium and tap **Install** again.

**Alpha builds** · <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22am.sure.insights%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fwe-promise%2Fkotlin-sure%22%2C%22author%22%3A%22we-promise%22%2C%22name%22%3A%22Sure%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22%5Esure-android%5B.%5Dapk%24%5C%22%2C%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D">Include prereleases in Obtainium</a> or choose a signed alpha from [all releases](https://github.com/we-promise/kotlin-sure/releases). If you already track Sure, turn on **Include prereleases** in its Obtainium settings. Keep the phone filter `^sure-android[.]apk$`. The badge and download links above follow stable releases.

Both APKs use `am.sure.insights` and can coexist with the Flutter app. [Release notes and checksums](https://github.com/we-promise/kotlin-sure/releases/latest) · [Verify a download](docs/Releasing.md#verify-a-download) · [APK download counts](docs/Releasing.md#check-apk-download-counts)

## Connect to Sure

1. Choose **Get started → My Sure server**. If you’re using the demo, update the app and open **More → Settings → Server → Connect to a server**.
2. Enter your server’s HTTPS address, including any port and base path, such as `https://finance.example:9443/family`. Use an address your device can reach and a certificate Android trusts.
3. Sign in with your email and password, or open **More options** for an API key, passkey, account creation or a provider your server offers. Provider sign-in requires a default browser that supports [Android Auth Tabs](https://developer.chrome.com/docs/android/custom-tabs/guide-auth-tab).

Self-hosted connections are available without a purchase in this release. Android will follow Swift’s subscription model when billing launches. The public demo stays free. Choose **Get started → Try the demo** and use fictional data because everyone shares it.

<p>
  <img alt="Home with net worth and a spending comparison" src="docs/images/home.png" width="31%">
  <img alt="Activity grouped by day and currency" src="docs/images/activity.png" width="31%">
  <img alt="Plan with the current budget and category limits" src="docs/images/plan.png" width="31%">
</p>

The screenshots use offline test data. [Feature comparison and known gaps](docs/Parity.md) tracks the initial [Swift app baseline](https://github.com/we-promise/swift-sure/tree/e4220205a29a83a8bd654c6b9fa85a14efd7219d). The server contract is pinned to [Sure v2026.12.8-alpha](https://github.com/we-promise/sure/tree/aef866856b85be1e7047756d18484c5f57b9edbd).

## Development

Use JDK 21 and Android SDK Platform 36 with Build Tools 36.0.0. Open the project in Android Studio or set `ANDROID_HOME` to your SDK directory. The Gradle wrapper downloads the pinned Gradle distribution.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Debug builds use `am.sure.insights.debug` so they can be installed alongside the signed app.

## Use Sure

- **Home** shows net worth, spending, cash flow, the last seven days of activity and insights. Tap the eye to hide amounts.
- **Activity** searches and filters 31 days of transactions. Tap a row to view or edit it, or long-press to change its category.
- **Plan** shows the current budget and category limits.
- **Chat** lets you choose Sure or a supported on-device model before the first message. A thread keeps that choice.
- **More** opens accounts, bills, investments, rules, sync status, tags, transfers, imports, exports and settings.

To try the companion, run `./gradlew :wear:assembleDebug` and install `wear/build/outputs/apk/debug/wear-debug.apk` on a paired Wear OS device running API 30 or later. Use the same build variant and signing key on the two devices. On the phone, choose **More → Settings → Privacy → Share insights with watches**. See [data handling and limits](docs/Architecture.md#wear-os).

## Verify a change

```sh
./gradlew :core:test :wearlink:test :app:testDebugUnitTest :app:testReleaseUnitTest
./gradlew :app:lintDebug :app:lintRelease :wear:lintDebug :wear:lintRelease
./gradlew :app:assembleDebug :app:assembleRelease :wear:assembleDebug :wear:assembleRelease
python3 -m unittest discover -s scripts -p 'test_*.py'
```

Run each instrumented suite against a matching English-language emulator. Use a disposable test profile. Android's connected test task installs and removes the debug packages. The phone and watch use the same package name.

```sh
ANDROID_SERIAL="$PHONE" ./gradlew :app:connectedDebugAndroidTest
ANDROID_SERIAL="$WATCH" ./gradlew :wear:connectedDebugAndroidTest
```

The tests use a fake Sure server and an injected watch transport. No personal credentials or live finance data are required. See [development and device checks](docs/Testing.md).

## Compare with Swift

```sh
./scripts/compare-swift --verify-baseline --check
```

This performs one read-only comparison against GitHub in a temporary clone. It verifies the pinned Sure revision and shared API fixtures before reporting changes on Swift’s main branch. For an offline comparison, add `--repo ../swift-sure --head origin/main` with a complete, up-to-date checkout. Add `--json` for each change’s full file list. The tool suggests areas to review. It does not modify either repository or schedule a job. See [how to review a new merge](docs/Parity.md#review-a-new-merge).

## Repository

[Architecture and privacy](docs/Architecture.md) · [Testing](docs/Testing.md) · [Releasing](docs/Releasing.md) · [Parity](docs/Parity.md) · [Contributor guide](AGENTS.md) · [Notices](docs/Notices.md) · [License](LICENSE.md)
