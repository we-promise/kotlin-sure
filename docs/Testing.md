# Build and test

Use JDK 21, Android SDK Platform 36, Build Tools 36.0.0, platform tools and the Gradle wrapper. Set `ANDROID_HOME` or use an ignored `local.properties` containing `sdk.dir`. Both apps read `sureVersionName` from `gradle.properties`. Their version codes are distinct for the shared application ID. Release builds run R8 with resource shrinking. The wrapper verifies its Gradle 9.3.1 distribution against the pinned SHA-256. A first build needs network access to download public dependencies.

## Local checks

```sh
./gradlew :core:test :wearlink:test :app:testDebugUnitTest :app:testReleaseUnitTest
./gradlew :app:lintDebug :app:lintRelease :wear:lintDebug :wear:lintRelease
./gradlew :app:assembleDebug :app:assembleRelease :wear:assembleDebug :wear:assembleRelease
python3 -m unittest discover -s scripts -p 'test_*.py'
```

Core tests run without Android. The transport suite starts a loopback HTTPS server with an ephemeral certificate. Only its test client trusts that certificate. It checks that API-key and OAuth reads send `X-Sure-Client: kotlin_mobile` and that probes and login omit it. Other cases cover token refresh, file downloads, cookie isolation, cancellation, body limits, redirects, gateway responses and single delivery of writes on a 503 with an immediate retry header.

The core fixtures cover typed contract decoding, complete page validation, redirects, redacted reports, credentials, token rotation, server changes, private downloads, date windows, classification and minor units, budgets, cash flow, bills, investments, chats, imports, exports and watch consent. Month tests cover the first three days, leap years and the year boundary. A phone test moves the date forward offline and checks every open list after reconnection.

The app unit tests check both variants’ self-hosted access policy, including a custom port, base path, credential-free probe, API key verification and session restore. They also check UI state independent of device rendering, the exact anonymous event payload and synthetic crash report filtering. The [reporting tests](Reporting.md) use no live projects. The shared Wear tests check packet ordering, limits and logout. Phone and watch privacy cases cover Latin, Arabic-Indic, Devanagari, fullwidth and supplementary decimal digits in title, body and type fields.

The comparison tests build temporary Git histories locally. To check the committed Swift and Sure revisions and every shared API fixture in a local clone, run `./scripts/compare-swift --repo ../swift-sure --head origin/main --verify-baseline --check`. The comparison ignores uncommitted Swift edits and does not fetch. The Kotlin tests exercise the shared fixture set, including the distinction between an absent budget and one with no categories offline, a valid empty insight feed after failed reads, and conversation isolation after a mismatched server reply.

## Instrumented checks

Start a disposable phone or tablet emulator and a separate Wear OS emulator. Use English (United States) for the text assertions. A separate test supplies Spanish resources to verify setup, validation and login choices. Run `adb devices` to get their serial numbers. In these examples replace the values of `PHONE` and `WATCH` with the corresponding serials.

```sh
PHONE=emulator-5554
WATCH=emulator-5556
ANDROID_SERIAL="$PHONE" ./gradlew :app:connectedDebugAndroidTest
ANDROID_SERIAL="$WATCH" ./gradlew :wear:connectedDebugAndroidTest
```

These suites install and remove debug apps. Both debug targets have the package name `am.sure.insights.debug`. Keep them on different devices. The release package is `am.sure.insights`. Never give instrumented tests real financial data.

The phone suite uses the production Compose views with a controlled exchange, a controlled clock, fictional records and injected device services. Bitmap tests use a locally generated PNG to verify resizing, repeated requests, malformed input and disposal during a load. Separate tests exercise the real Android Keystore and launcher aliases within the debug package.

Transaction tests rebuild the editor with a delayed save, navigate to another tab, deliver a single response and separately verify cancellation on logout. In scrollable forms, the tests bring the Save button into view and use its accessibility action so keyboard motion cannot move the target between lookup and activation.

Picker tests use a temporary registry, including cancellation, invalidation of a previously checked mapping and rebuilding the UI during an active upload. Export tests leave and return to the page mid-request, verifying cancellation of status reads and a single creation request. On API 29 and later a private in-process content provider exercises the production file reader and writer with temporary files, malformed UTF-8, size limits and truncation.

The API key replacement test checks a rejected submission through the keyboard’s Done action, then uses the Verify button’s accessibility action for the accepted key. The original credential and private downloads must survive a rejection.

Chat tests exercise both Send controls, the ten-minute resume boundary and the complete spoken table when visual amounts are hidden. The read-only screens use populated rules and runs, pending and rejected multi-currency payments, and a partial sync page containing parent and child jobs. Wear UI tests inject synthetic snapshots.

Setup tests cover local sign-up validation, filtering of 422 messages, removal of validation text on retry, verification codes, linking an existing account, and the separate explicit creation choice when a provider permits it. The tests scroll to each form's enabled submit button and use its accessibility action so the keyboard can resize the form without moving the tap target. Account tests use an injected server to check AI remaining off, failed deletion, and cleanup only after confirmed deletion.

The Android browser adapter tests capture the Auth Tab launch, deliver synthetic activity results, recreate the activity registry, cancel and reopen a sign-in and check the unsupported-browser path. Passkey tests send synthetic callbacks to the production listener on the emulator’s loopback interface. No browser or external identity provider receives the test values. Neither suite signs into a live server.

To check a second layout without another emulator, use a disposable AVD, then restore its defaults.

```sh
adb -s "$PHONE" shell wm size 2240x1900
adb -s "$PHONE" shell cmd uimode night yes
ANDROID_SERIAL="$PHONE" ./gradlew :app:connectedDebugAndroidTest
adb -s "$PHONE" shell wm size reset
adb -s "$PHONE" shell cmd uimode night no
```

For large text or a short display, inspect the form above the software keyboard, the tab actions, the focused field, monetary rows, graph controls and scrollable confirmation sheets. Confirm the privacy control affects drawing while accessibility services can still read the values.

## Install local builds

```sh
adb -s "$PHONE" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$WATCH" install -r wear/build/outputs/apk/debug/wear-debug.apk
```

The watch is optional. With a paired phone and watch using the same signing identity, check that sharing starts off. Enable it from Privacy on the phone, refresh Home, hide amounts, dismiss an insight and confirm the corresponding watch updates. Disable sharing or log out with the watch offline. After reconnecting, verify that the previous insights disappear. A Data Layer submission alone cannot prove delivery to a particular watch.

## Release checks

Gradle produces unsigned release builds. The [release workflow](Releasing.md) checks their identity, signs both APKs in a separate job and verifies the published files against the pinned certificate. The Python tests cover version codes, tag and manifest checks, the certificate pin and the Obtainium filter. Local tests need no signing material.

- Check the downloaded assets with the [verification commands](Releasing.md#verify-a-download). Only `sure-android.apk` should be directly installable. Confirm the watch ZIP contains just `sure-wear.apk`. Check that the README badge selects only `sure-android.apk` in Obtainium.
- On a disposable phone emulator with API 30 or later, start from a demo session in `v2026.12.1`. Update in place with the original alpha watch APK (code `202612252`, [source](https://github.com/we-promise/kotlin-sure/tree/794679c6d37c2aec48ecdf2b015bc461b5028285)) and confirm the Insights screen. Install the new phone APK over it and verify the demo session survives. Repeat with the new watch APK over an older phone version. This time the installer should say **Sure for Wear OS** and opening it should show phone recovery steps. Verify that the same release’s phone APK restores the session and blocks a subsequent watch downgrade. Use the same signing identity for each step. Never run this test on a personal device.
- Check that **My Sure server** and **Try the demo** are both enabled. Use a controlled HTTPS server with a custom port and base path. Verify the probe sends no credentials, a rejected key leaves the current connection intact, and a verified sign-in survives a relaunch.
- Update an existing demo install in place and choose **More → Settings → Server → Connect to a server**. Confirm the watch starts with sharing off. Verify that the release manifest does not register a global handler for the shared `sureapp` SSO scheme.

## Live services and hardware

- Use a test household on a supported HTTPS instance for end-to-end account creation, MFA, SSO, linking, browser passkeys, refresh and logout. Use fictional records to check writes and document-provider imports and exports. Keep production credentials out of tests.
- Try device chat on supported hardware with the model available, unavailable and offline. Verify there is no switch to server chat. Check physical paired watches, TalkBack, keyboard navigation, device rotation, split-screen and foldables.
- Revisit data disclosures, access policy and store requirements before any future store submission.
