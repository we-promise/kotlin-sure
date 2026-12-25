# Swift to Android comparison

Initial review on 24 December 2026 against [swift-sure e4220205a29a](https://github.com/we-promise/swift-sure/commit/e4220205a29a83a8bd654c6b9fa85a14efd7219d), the merge of [#129](https://github.com/we-promise/swift-sure/pull/129). Android targets the same [Sure server revision](https://github.com/we-promise/sure/commit/aef866856b85be1e7047756d18484c5f57b9edbd). These are independently recorded in [upstream.json](upstream.json). This review is a snapshot. No background watcher or scheduled job is installed.

Screens below are from Android emulators using fictional records.

<p>
  <img alt="In dark mode on a wide Android display, the selected transaction stays beside its activity list" src="images/activity-tablet.png" width="66%">
  <img alt="A single budget insight from the test feed on a round Wear OS display" src="images/insights-watch.png" width="28%">
</p>

## Signed release plan

The 25 December audit compared the signed phone and watch packages from [2026.12.1](https://github.com/we-promise/kotlin-sure/tree/01ff250db348ea04a72dfa58b0946d8b80175dd8) with the pinned Swift source. Both Android builds support self-hosting. Settings → Developer is intentionally limited to debug. A failed connection check still offers **Share details** in release.

| Order | Work | Exit check |
| --- | --- | --- |
| Current alpha | Identify the native Android client [#10](https://github.com/we-promise/kotlin-sure/issues/10) | Both authentication modes send `kotlin_mobile`. Check upgrades and verify that an updated server counts Kotlin and Flutter separately. |
| 1. Protect the release path | Test installed and upgraded APKs [#9](https://github.com/we-promise/kotlin-sure/issues/9) | Verify both setup entries, connection recovery and production settings using a signed package. [Check recovery](Testing.md#release-checks) after a watch APK replaces the phone app. Keep developer tools private. |
| 2. Recover connections and data | Save direct ZIP responses [#1](https://github.com/we-promise/kotlin-sure/issues/1) and offer sign-in after an initial download fails [#5](https://github.com/we-promise/kotlin-sure/issues/5) | Compare saved bytes with a synthetic export and verify that failed sign-in never erases a working session. |
| 3. Support larger households | Handle larger files [#2](https://github.com/we-promise/kotlin-sure/issues/2) and improve local Chat inputs [#4](https://github.com/we-promise/kotlin-sure/issues/4) | Confirm bounded memory on a large import and test reporting-month totals, categories and incomplete data offline. |
| 4. Test native integrations | Coordinate push delivery [#3](https://github.com/we-promise/kotlin-sure/issues/3) and a possible local account source [#6](https://github.com/we-promise/kotlin-sure/issues/6) | Start the server and platform discussions early. Require device evidence and consent before enabling either feature. |
| Separate privacy review | Repair debug diagnostics [#7](https://github.com/we-promise/kotlin-sure/issues/7) and decide signed usage reporting [#8](https://github.com/we-promise/kotlin-sure/issues/8) | Verify opt-outs and redaction against an isolated sink. Keep both services off in signed builds until reviewed. |

The current server contract returns the export as a direct ZIP. Both clients expect a redirect. The Android reader also limits Sure text imports to 24 MiB, while Swift accepts up to 200 MiB before further checks. The [shared fixture comparison](Testing.md#local-checks) cannot establish that either workflow succeeds on a device.

## Product coverage

| Surface | Android behavior | Remaining difference or verification |
| --- | --- | --- |
| Setup | Lake artwork, demo, self-hosted HTTPS server check, login, MFA, API keys, sign-up, browser passkey and SSO, linking, import totals and resume | SSO needs a browser with Auth Tabs. Confirm live providers and passkeys on devices. Android has no Apple permission or sales steps. |
| Home | Server net worth, assets and debts, independent spending and summary months, [interactive category breakdowns](images/cash-flow.png), recent activity and insight acknowledgment | Gesture and rendering details follow Compose. |
| Activity | 31-day search and filters, account and recent scopes, detail, create, edit, delete, long-press category changes, new categories, tag and merchant selection | Older downloads keep their actual coverage and fetch time after a confirmed edit. Tag changes also update open details. |
| Plan | Current budget, amounts left, independent whole-month figures, category details and progress | Read-only as required by the pinned contract. |
| Chat | Server conversations and separate on-device history, grouped list, rename, delete, ten-minute resume, starter questions, [formatted replies](images/chat.png), [amount privacy](images/chat-private.png), bounded reply polling, optional model download with separate Send | Actual model downloads and generation need verification on a supported device. Emulator tests inject an assistant. |
| Accounts | Grouped balances, bank status by linked IDs, 31-day account activity, balance history and recorded values | No account creation or editing outside the recorded values API. |
| Bills | Payment matching, per-currency totals, payment detail, recurring income, manual creation, suggestions, tracking, edits, stop and delete | Payment matching uses Sure transactions. An unavailable payment history leaves the status unknown. |
| Investments | Holdings by account, trades over the last year, security facts, 90-day prices, buy and sell entry and changes | Server price and value strings stay opaque. |
| Other data | Rules and runs, sync status, tags, transfers and rejected transfers, CSV imports, archive restore, export request and download | File and sync-history bounds are described in [Architecture](Architecture.md). |
| Settings | Server and verified key replacement, account actions, turn on AI, delete account, amount privacy, eight launcher icons, development information, optional privacy controls, version and logout | No production subscription or diagnostics SDK configuration. |
| Screen sizes | Five-tab navigation, wide list/detail screens, larger text, light and dark appearance, TalkBack labels | Verify on physical foldables and with accessibility services before release. |
| Offline | Keystore-protected session and complete server reads, actual download age, private chat history, retry and cleanup | No offline financial write queue. |
| Watch | Opt-in Wear OS insight display, sequence ordering, clear on disconnect and mirrored amount privacy | The grant is specific to the active connection. A real paired-device transfer still needs verification. |

## Baseline verification

The [Android app code at 52eff4d](https://github.com/we-promise/kotlin-sure/commit/52eff4d638aa9ed4c1c90d712aa8c9dffddecc47) passed a clean build of all four APKs using cached dependencies. The 145 JVM tests passed. Lint found no errors. With online dependency checks enabled, it reported only available dependency and tool updates. All 55 shared Swift JSON fixtures matched the reviewed revision byte for byte.

| Emulator | Passed | Coverage notes |
| --- | ---: | --- |
| Android 8.0, API 26 | 54 | Minimum phone version. Two content-provider cases require API 29. |
| Android 11, API 30 | 56 | Dark appearance with the font set to 115%. |
| Android 15, API 35 | 56 | Phone using the Gradle connected test task. |
| Android 16, API 36 | 56 | Unfolded 2076 × 2152 display with 16 KiB memory pages. |
| Wear OS 5, API 34 | 2 | Small round display with injected snapshots. |

The counts repeat the same phone suite on each target. After addressing keyboard timing in the test driver, the affected form cases also passed a focused rerun on API 26 and 30. Separate layout checks covered all five tabs at 170% text in landscape and 180% text on a wide dark display. Folding and unfolding preserved a partially entered server address including its port and base path.

The signed phone app offers both a self-hosted server and the public demo. A demo user can switch servers from Settings. The watch starts with sharing off. The [Android release workflow](Releasing.md) checks both packages against the same signing certificate. See [Testing](Testing.md) for verification steps and the live provider and hardware checks still needed.

## Explicit gaps

- **Billing** will follow Swift’s model with a free demo and a subscription for self-hosted connections. Until then, users can connect to their own servers without a purchase. There are no Play products or store listing.
- **Wallet and local-only mode** remain unavailable. Swift’s standalone Wallet entry is held back too. Android has no FinanceKit account reader or publisher. A separate data source, consent and backend contract would need a product decision. There is no manually entered local ledger.
- **Push** remains off. The [pinned push subscription contract](https://github.com/we-promise/sure/blob/aef866856b85be1e7047756d18484c5f57b9edbd/docs/api/openapi.yaml#L598) accepts iOS. The app does not fabricate a platform value or register an Android token.
- **Telemetry** stays off in the default builds. [Configured debug reporting](Reporting.md) supports explicit usage events. Sentry initialization currently fails on Android. Live ingestion and distribution disclosures remain unverified.
- **Localization and device coverage** are partial. The introduction, setup, error messages and Wear OS prompts include Spanish. The connected UI is primarily English. The test plan covers emulators and offline fixtures. Live SSO, hardware-backed passkeys, on-device generation and cross-device delivery remain separate checks.

## Changes after the Swift rebuild

The [rebuild in #83](https://github.com/we-promise/swift-sure/pull/83) established the five tabs, visual language, setup and supported server writes. A first-parent comparison from `2c075a5` to the baseline contains 26 additional changes. The table groups related changes. A Swift tooling change can legitimately have no Android runtime change.

| Swift changes | Android treatment |
| --- | --- |
| [#85](https://github.com/we-promise/swift-sure/pull/85), [#94](https://github.com/we-promise/swift-sure/pull/94) | Retain the license and local contribution guidance. GitHub issue templates, repository ownership and merge policy are separate project settings. |
| [#87](https://github.com/we-promise/swift-sure/pull/87), [#120](https://github.com/we-promise/swift-sure/pull/120) | Separate code entry, keyboard actions, focus and synthetic MFA tests. |
| [Version change](https://github.com/we-promise/swift-sure/commit/85f94d7), [#129](https://github.com/we-promise/swift-sure/pull/129) | Version 2026.12 and the installed version and build code at the bottom of Settings. |
| [#99](https://github.com/we-promise/swift-sure/pull/99), [#106](https://github.com/we-promise/swift-sure/pull/106), [#107](https://github.com/we-promise/swift-sure/pull/107), [#119](https://github.com/we-promise/swift-sure/pull/119) | Mac removal, Xcode, Apple distribution and runner selection do not change the Android runtime. Gradle builds both Android targets. |
| [#89](https://github.com/we-promise/swift-sure/pull/89), [#103](https://github.com/we-promise/swift-sure/pull/103) | Same-origin authenticated merchant images, category fallback and bank times matched only by account IDs. |
| [#92](https://github.com/we-promise/swift-sure/pull/92), [#100](https://github.com/we-promise/swift-sure/pull/100) | Grouped settings, distinct connection errors, redacted troubleshooting preview, cancellation and the same-origin probe with home-page fallback. |
| [#102](https://github.com/we-promise/swift-sure/pull/102), [#105](https://github.com/we-promise/swift-sure/pull/105) | Validated cash flow graph with selectable nodes, subcategories, server percentages, zoom and pan, downloaded net worth and a shared sync indicator with age. |
| [#108](https://github.com/we-promise/swift-sure/pull/108), [#122](https://github.com/we-promise/swift-sure/pull/122), [#128](https://github.com/we-promise/swift-sure/pull/128) | Adaptive first run, field resets across addresses and preserved encoded paths and ports. Wallet retry requires a supported source. |
| [#115](https://github.com/we-promise/swift-sure/pull/115), [#114](https://github.com/we-promise/swift-sure/pull/114), [#118](https://github.com/we-promise/swift-sure/pull/118) | Stable date and ID order, native time decoding, bounded atomic cache with an in-memory eviction index. Wallet batching and Foundation-specific performance changes have no direct Android implementation. |
| [#121](https://github.com/we-promise/swift-sure/pull/121) | Authenticated calls send `X-Sure-Client: kotlin_mobile`. The [pinned server](https://github.com/we-promise/sure/blob/aef866856b85be1e7047756d18484c5f57b9edbd/app/models/usage.rb#L5-L12) groups unrecognized categories under `other`. |
| [#116](https://github.com/we-promise/swift-sure/pull/116), [#117](https://github.com/we-promise/swift-sure/pull/117) | Shared category reads and bill matching constrained to eligible amounts. |
| [#126](https://github.com/we-promise/swift-sure/pull/126) | Adaptive layouts for all five tabs, navigation rail and single-column fallback for large fonts. |

## Review a new merge

Run this manually when another comparison is wanted. The tool is read-only. It does not change a pin, create issues, translate code or publish changes.

```sh
./scripts/compare-swift --verify-baseline --check
./scripts/compare-swift --repo ../swift-sure --head origin/main --json
./scripts/compare-swift --repo ../swift-sure --head origin/main --verify-baseline --check
```

Without a checkout the tool creates a temporary bare clone of Swift’s main branch. With `--repo` it never fetches, so the comparison is only as current as the named local ref. A complete first-parent history is required. Default output includes merge and squash PR numbers when present in commit subjects, direct commits and likely Android review areas. JSON also includes all changed paths. With `--check`, status 0 means no commits since the baseline, 1 means there is work to review, and 2 means the comparison could not be made.

With `--verify-baseline`, the tool also reads the **pinned** commit from the selected or temporary clone, checks Swift’s documented Sure revision, and compares the 55 shared JSON fixtures byte for byte. This excludes FinanceKit and push fixtures whose operations have no supported Android equivalent. A missing, extra or changed shared fixture or a mismatched server pin makes the check fail with status 2. Changes after the pin still appear separately. An offline checkout needs the pinned commit and its blobs. If they are missing, omit `--repo` and `--head` for a one-time full clone.

1. Review the change against its first parent, including its tests, product decisions and any OpenAPI pin update. For a stacked merge, examine the complete diff.
2. Describe the Android behavior or record a specific platform gap here. Update Kotlin and fixtures for changes that apply. Keep server-owned workflows on Sure.
3. Run [the relevant checks](Testing.md). Record Android-only decisions and unverified hardware or provider paths.
4. Move `swift_sure` in [upstream.json](upstream.json) to the last reviewed first-parent commit. Move the server pin only when its contract, fixtures and tests have been reviewed too.

An empty comparison confirms the history boundary. It cannot establish feature parity on its own.
