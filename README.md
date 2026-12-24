# Sure for Android

A native Kotlin and Jetpack Compose client for [Sure](https://github.com/we-promise/sure). Explore the public demo, or connect a development build directly to your own Sure server. Phones, tablets and foldables share the same app. A separate Wear OS app displays insights when you choose to share them.

<p>
  <img alt="Home with net worth and a spending comparison" src="docs/images/home.png" width="31%">
  <img alt="Activity grouped by day and currency" src="docs/images/activity.png" width="31%">
  <img alt="Plan with the current budget and category limits" src="docs/images/plan.png" width="31%">
</p>

The screenshots use offline test data. This is a development build. [Feature comparison and known gaps](docs/Parity.md) tracks the initial [Swift app baseline](https://github.com/we-promise/swift-sure/tree/e4220205a29a83a8bd654c6b9fa85a14efd7219d). The server contract is pinned to [Sure v2026.12.8-alpha](https://github.com/we-promise/sure/tree/aef866856b85be1e7047756d18484c5f57b9edbd).

## Run it

Use JDK 21 and Android SDK Platform 36 with Build Tools 36.0.0. Open the project in Android Studio or set `ANDROID_HOME` to your SDK directory. The Gradle wrapper downloads the pinned Gradle distribution.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The phone app requires Android 8.0 or later. Choose **Get started → Try the demo** for sample data. The public demo is shared. Keep personal information out of it.

For a private instance, choose **My Sure server** in a debug build. Enter an HTTPS address including any port and base path. The app checks the server before offering sign-in. **More options** contains API key, passkey, account creation and any SSO providers the server offers.

**Billing is undecided.** Only the debug variant has the development entitlement for private servers. Release builds allow the public demo. There is no purchase flow, charge, trial or runtime unlock. Debug and release use different application IDs.

## Use Sure

- **Home** shows net worth, spending, cash flow, the last seven days of activity and insights. Tap the eye to hide amounts.
- **Activity** searches and filters 31 days of transactions. Tap a row to view or edit it, or long-press to change its category.
- **Plan** shows the current budget and category limits.
- **Chat** lets you choose Sure or a supported on-device model before the first message. A thread keeps that choice.
- **More** opens accounts, bills, investments, rules, sync status, tags, transfers, imports, exports and settings.

To try the companion, run `./gradlew :wear:assembleDebug` and install `wear/build/outputs/apk/debug/wear-debug.apk` on a paired Wear OS device running API 30 or later. Use the same build variant and signing key on the two devices. On the phone, choose **More → Settings → Privacy → Share insights with watches**. See [data handling and limits](docs/Architecture.md#wear-os).

## Verify a change

```sh
./gradlew :core:test :wearlink:test :app:testDebugUnitTest
./gradlew :app:lintDebug :app:lintRelease :wear:lintDebug :wear:lintRelease
./gradlew :app:assembleDebug :app:assembleRelease :wear:assembleDebug :wear:assembleRelease
python3 scripts/test_compare_swift.py
```

Run each instrumented suite against a matching English-language emulator. Use a disposable test profile. Android's connected test task installs and removes the debug packages. The phone and watch use the same package name.

```sh
ANDROID_SERIAL="$PHONE" ./gradlew :app:connectedDebugAndroidTest
ANDROID_SERIAL="$WATCH" ./gradlew :wear:connectedDebugAndroidTest
```

The tests use a fake Sure server and an injected watch transport. No personal credentials or live finance data are required. See [development and device checks](docs/Testing.md).

## Compare with Swift

```sh
./scripts/compare-swift --repo ../swift-sure --head origin/main --verify-baseline --check
```

This local comparison uses the refs already present in the Swift checkout. It verifies the pinned Sure revision and the shared API fixtures before reporting changes on Swift’s main branch. Running `./scripts/compare-swift` without `--repo` performs a single read-only comparison against GitHub. Add `--json` for each change’s full file list. The tool suggests areas to review. It does not modify either repository or schedule a job. See [how to review a new merge](docs/Parity.md#review-a-new-merge).

## Repository

[Architecture and privacy](docs/Architecture.md) · [Testing](docs/Testing.md) · [Parity](docs/Parity.md) · [Contributor guide](AGENTS.md) · [Notices](docs/Notices.md) · [License](LICENSE.md)
