# Android architecture and privacy

This client follows the [Swift app’s product rules](https://github.com/we-promise/swift-sure/blob/e4220205a29a83a8bd654c6b9fa85a14efd7219d/AGENTS.md). The target server is [Sure v2026.12.8-alpha](https://github.com/we-promise/sure/releases/tag/v2026.12.8-alpha). Check the [OpenAPI contract](https://github.com/we-promise/sure/blob/aef866856b85be1e7047756d18484c5f57b9edbd/docs/api/openapi.yaml), [mobile authentication and clients](https://github.com/we-promise/sure/blob/aef866856b85be1e7047756d18484c5f57b9edbd/docs/clients.md), [transaction guide](https://github.com/we-promise/sure/blob/aef866856b85be1e7047756d18484c5f57b9edbd/docs/api/transactions.md) and [chat guide](https://github.com/we-promise/sure/blob/aef866856b85be1e7047756d18484c5f57b9edbd/docs/api/chats.md) at that commit. [The two revision pins](upstream.json) change independently.

## Where things live

| Module | Owns |
| --- | --- |
| [app](../app/src/main/kotlin/am/sure/insights) | Activity, ViewModel, Compose screens, Android adapters and the production composition root |
| [core](../core/src/main/kotlin/am/sure/core) | Kotlin financial values, typed API clients, transport, credential rotation, private downloads, on-device history and sharing policy |
| [wearlink](../wearlink/src/main/kotlin/am/sure/wearlink) | Bounded, versioned insight packets and sequence checks |
| [wear](../wear/src/main/kotlin/am/sure/wear) | The Wear OS Data Layer reader and the round display |
| [brand](../brand/res) | Manrope, the primary launcher art and backup exclusions shared by both Android targets |

`SureApplication` constructs Android dependencies. `MainActivity` passes them into `SureModel`. Compose renders state and submits intents. Network, decoding and disk work run off the UI thread. A separate navigation stack per tab keeps pushed screens in place. A wide window combines list and detail, and the navigation bar becomes a rail at larger widths. Very large text switches back to a single column.

## Setup and authentication

1. The public demonstration uses the published sample sign-in at `https://demo.sure.am`. The self-hosted path requires `BuildConfig.DEVELOPMENT_ACCESS`. Gradle sets it only for debug. Release builds have no self-hosted unlock. There is no billing SDK or hosted-login exception.
2. A submitted address must be HTTPS. The app accepts an omitted scheme, preserves the port and encoded base path, and rejects user information, queries, fragments, dot segments and invalid separators. No cleartext or trust-all TLS configuration is installed.
3. The server probe asks for SSO providers without credentials. It retries once for timeouts and refused connections. A missing provider list allows password sign-in. A failed server response or redirect loop can trigger a home-page check. Credentials remain outside that probe.
4. Password login supports verification codes. Sign-up validates the email and password locally. API key and OAuth credentials use different authorizers. SSO can exchange a one-time code or hand off to account linking or creation. Passkeys use the system browser, dynamic OAuth client registration, PKCE, state validation and the loopback callback at `127.0.0.1:53921/oauth/callback`. The custom SSO scheme is registered only in debug.
5. A candidate must read all account pages from the live server. Only then does the app replace the active credential record. A failed replacement leaves the old identity and downloads intact. Settings offers a collapsed key entry for the verified private server in development builds. It never brings a stored key back into the form. Closing it discards unsent input. The public demo has no key replacement control. A new verified login gets a new connection ID. A refresh keeps the same ID, replaces rotated credentials atomically and retries a rejected request at most once. Concurrent requests share the refresh.
6. The setup checkpoint stores the path and whether a verified connection opened Home. Unsubmitted passwords, API keys and verification codes stay out of saved state. Import totals use the transactions endpoint’s count independently of the recent date windows.

A failed check or sign-in offers a preview of the latest connection details. Only an explicit Share action opens Android’s chooser. The in-memory report holds a fixed action, outcome, status, time and attempt counters. It describes an address by host category and whether it uses a custom port or path. It carries no actual address, credentials or response text. Asking for a verification code is an intermediate step. Rejecting a submitted code is an error. Editing the address cancels pending checks and clears the previous report.

Every transport operation checks access. The pinned client-category enum has no Kotlin-native value. Authenticated calls use `X-Sure-Client: other`, and unauthenticated calls omit it. A GET redirect must stay on the original HTTPS origin. Writes are never redirected. The HTTP adapter suppresses OkHttp’s built-in replay of 503 responses with an immediate retry header, including POST, PATCH and DELETE. An unexpected login page, proxy authentication or gateway is classified before a 401 can initiate token refresh.

Merchant images must be the exact authenticated logo endpoint on the configured server, including the base path. No third-party logo URL is fetched. Images have a 5 MiB response limit, bounded decoding and a memory-only cache. A failed image does not initiate credential refresh. A signed export can point at another HTTPS host. That follow-up is a fresh, unauthenticated GET without cookies or redirects.

## Persistence and freshness

`AndroidVault` uses a non-exportable Android Keystore AES key, AES-GCM, per-write IVs and authenticated storage keys. It uses atomic files under `noBackupFilesDir` and hashes file names. The app disables backup and device transfer. A stable random installation ID supports mobile sign-in. Log out removes the credential record, downloaded reads, connection preferences and local transcripts. Installation identity, the launcher’s icon selection and a nonfinancial watch sequence can remain. Files exported to a chosen document provider remain outside of this cleanup.

Complete validated reads for accounts, balance sheets, insights, budgets, monthly cash flow, transactions and remote conversations use a versioned private cache. Each record has a fetch time and an owner. Downloads are capped at 256 files and 64 MiB. A revision check prevents late reads from repopulating invalidated data. For overlapping reads of one resource or the latest window marker, a later successful request takes priority regardless of completion order. A cancellation or failure never displaces a complete download. A failed cache write does not discard a live response.

Only loss of connectivity or suspended access can fall back to downloaded responses. Authorization, validation, decoding and server errors stay distinct. While the first live request is running, Home can preview a saved balance. The sync indicator explains its age and clears the preview if the server rejects it. It reports the oldest affected download, supports retry and can be dismissed until the status changes.

The foreground app checks the device date on start, at midnight and when the device clock or time zone changes. A new date refreshes the seven-day and 31-day windows, including open account lists. Transaction reads are keyed by the exact account and date range. In the absence of an exact download, a rolling list can show an older complete window with its original dates. Bill matching uses only the exact requested window. Bank connection times are fetched live and matched by `linked_account_ids`. The sync history explicitly labels the newest page and the server’s total.

## Money and writes

Amounts use `BigDecimal` or integer minor units with the pinned Sure currency registry. The transaction mapper uses signed minor units, or derives the sign once from classification when only absolute minor units are supplied. All-account net worth comes from the balance sheet. The app never constructs its own cross-currency balance. Holdings and trade prices supplied as formatted strings remain opaque.

Home’s income summary starts on the previous month on days 1–3, then defaults to the current month for new sessions. Its stepper can reach earlier history. Spending always starts on the current month, with the preceding eleven months available. On a change of month, an open summary keeps its selected month. Spending follows the current month unless the person chose a historical month still in the picker.

Investments groups holdings by account on the latest reported day. Holdings, trades and security facts are live-only. An edit or deletion changes the visible list only after Sure confirms it. A failed list refresh retains the confirmed change and uses the shared sync indicator. New trades trigger a fresh read because the create response contains a transaction reference.

Bills requests exact history only when there are active monthly schedules. A missing history leaves the bills visible without a payment verdict. The next successful check restores the summary. An edit reuses any completed history, including an empty one. Each payment can match once, with the closest eligible date first and the lowest ID breaking ties. Outgoing totals use the actual payment when matched and the scheduled amount otherwise. Currencies stay separate and income has its own section. Changing a bill’s day updates its suggested next date, clamped to the length of the month.

The Plan budget and its category spending form one validated download. The separate whole-month figures come from a live read keyed to that budget and currency. A failed supplemental read omits that card without hiding the categories. A previous card for the same budget may remain in memory during a network outage.

Balance history reads 30, 90 or 365 inclusive days. The history headline shows the latest point and its date. Switching the date range clears the old plot. Recorded values are read live. A formatted server amount stays opaque, so the edit form starts empty until the person types a number. The form allows zero and negative values and includes a sign switch. A confirmed value remains visible during a failed follow-up read.

Price and balance plots use the observed range and real date intervals. A single value stays centered. Spending uses a zero baseline and aligns the two months by day. Taps, horizontal drags and accessibility adjustments select only available points. Axis values and the inspection readout use the amount privacy setting.

The app validates complete pages and required IDs. The optional net-by-category Sankey graph is checked separately so an invalid graph can’t discard valid monthly totals. Cash flow uses the server’s amounts and percentages. The layout preserves each node’s identity, keeps related endpoints together and omits subcategories when the labels would overlap. Selecting a category opens its children. Zooming from 1× to 4× recomputes the layout. The explorer supports panning, labelled buttons, Fit to screen and Android Back. Confirmed transactions and tag changes update open lists, details and the latest complete rolling downloads in place. Each list uses its original account and actual date coverage. Its saved time stays unchanged. Arbitrary filtered reads are invalidated. Balances, budget and cash flow are read from Sure again after a transaction change. A pending insight dismissal can temporarily hide its row. An error restores it, and success revises the saved feed while preserving the original fetch time. No financial mutation is queued for later.

The document picker grants access to the file the person selects. CSV imports accept UTF-8 up to 10 MiB. Sure archive imports accept UTF-8 NDJSON up to 24 MiB, in chunks up to 8 MiB. Preflight applies to files up to 10 MiB. Repeating an upload in the same open flow reuses its client session ID and skips confirmed chunks. Export downloads are bounded at 64 MiB. Larger files need Sure on the web.

## Chat and privacy

A thread stays with the destination chosen before its first message. Sure chat uses the connected server and its configured AI provider. A separate [ML Kit on-device adapter](https://developers.google.com/ml-kit/genai/prompt/android) checks local model availability and never forwards a local question to Sure. If the model needs a download, Android asks first, displays available progress and lets the person stop waiting. This operation carries no prompt. Once the model is ready, the person must tap Send again. Only that explicit send builds the prompt with bounded downloaded context. Local history belongs to the verified connection. Logging out or replacing it clears that history.

**Hide amounts** blurs figures on API 31 and later and masks them on older devices. TalkBack retains the text. Insight and chat prose conceal words containing digits. The setting is a visual privacy control. It does not remove the underlying financial data.

PostHog and Sentry are off in default builds and absent from release and Wear OS. A separate debug configuration supports [explicit events and redacted crash reports](Reporting.md). Opt-outs persist through logout. The app [disables ML Kit’s startup provider](https://developers.google.com/android/reference/com/google/mlkit/common/MlKit) and initializes it on the first explicit on-device send. Google documents [SDK metrics](https://developers.google.com/ml-kit/android-data-disclosure) including device and app information, identifiers, configured languages and performance data. Review SDK disclosures and Play Data safety before distribution.

## Wear OS

Sharing starts off. Settings asks before publishing text and explains that insights can contain sensitive data. The grant is owned by the current connection. The watch has no Sure API, account credentials or server address. Both apps must have matching package names and signatures. Google Play services can route data over Bluetooth or through Google Cloud. See the [Wear OS Data Layer overview](https://developer.android.com/training/wearables/data/overview).

A [single persistent Data Item](https://developer.android.com/training/wearables/data/data-items) at `/sure/insights/v1` holds the latest copy. Its fields are an independent stream and revision, fetch time, sharing status, insight type, priority, title, body and an overflow flag. The app transmits no record IDs. With Hide amounts enabled, words containing digits are masked before transmission. A packet holds up to 64 complete insights within 90 KiB. The watch directs the reader to the phone for any remainder.

Turning off sharing, replacing a connection or logging out sends a higher-revision empty item. An interrupted clear is retried on the next connection reconciliation. A disconnected watch can still show the previous copy until synchronization resumes. The watch uses the Data Layer copy directly. It does not keep a second local database.
