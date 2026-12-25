# Sure Android client

This repository holds the Android phone, tablet and Wear OS clients. Read [the architecture](docs/Architecture.md), [the parity map](docs/Parity.md) and [the test guide](docs/Testing.md) for the area you are changing. Keep those documents with the behavior they describe.

## Product boundaries

- Use the Swift revision in [the baseline](docs/upstream.json) for product intent and the pinned Sure OpenAPI document for the wire contract. Check controllers and pinned fixtures for documented exceptions. Keep both revisions independent.
- Android uses Kotlin and Jetpack Compose. Respect platform back navigation, configuration changes, display cutouts, large text, TalkBack, reduced motion and the system appearance. Keep the five tabs in Home, Activity, Plan, Chat, More order.
- The demo is free. Allow self-hosted connections in debug and release while billing is deferred. Future Android subscriptions will follow Swift’s model. Protect credential entry and every server request with the access policy.
- Leave unsupported sources unavailable. Never label Android as iOS, Swift or Flutter to enter a server flow.
- Accounts, budgets, rules, transfers and holdings stay read-only. Use the documented operations for supported edits. The server confirms every write. Never queue a financial write. Confirm destructive actions and preserve the last good UI on failure.
- Opening an account or Activity shows the rolling last 31 days. Home’s recent list covers seven days. An older offline window must label its true dates.

## Code ownership

- `core` contains domain values, typed API clients and session logic. Keep it usable on the JVM without Android. Create small service boundaries for side effects, clock, IDs, storage and transport.
- `app` composes production dependencies in `SureApplication` and `MainActivity`. Keep networking, file operations and credential handling outside Compose. Reuse the design components and place screens by feature.
- `wearlink` contains only the watch payload and sequencing rules. `wear` consumes it. Keep credentials, account identifiers and server URLs out of this payload. The phone must have consent for the active connection before sharing.
- Preserve structured concurrency and cancellation. A late task must never restore data from a previous connection or undo a confirmed change. Keep the transport and endpoint mapping separate.

## Financial correctness and privacy

Use `BigDecimal` or minor units with currency. Respect classifications and signs, server net worth, date windows and pagination. Never infer a balance from the first page or sum holdings into an FX-adjusted total. Keep server-formatted amounts opaque.

Store private data under Android Keystore protection and outside backups. Never log credentials, URLs, finance records, prompts or raw error responses. Preserve the HTTPS and same-origin redirect restrictions. Local chat and server chat must remain separate destinations. Keep [reporting](docs/Reporting.md) off in default builds. Use the closed event vocabulary and injected adapters. Do not add collectors without revisiting the privacy documentation and opt-out controls.

## Verification

Exercise changed behavior with deterministic fixtures. Run the relevant commands in [Testing](docs/Testing.md), including Android instrumented tests for UI changes. Keep generated output, SDK configuration, signing files, personal data and secrets out of git. Update fixtures and tests together when changing a contract pin.
