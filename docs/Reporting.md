# Optional reports in Android development builds

The default build sends no PostHog events or Sentry reports. Both are independent of access to Sure. The watch and release app have no reporting adapters, keys or Sentry dependency. The server’s own feedback settings and Google’s on-device SDK metrics are separate. See [Architecture](Architecture.md#chat-and-privacy).

## Local configuration

Only use a dedicated test project and fictional records for development. The ignored file `config/Debug.local.properties` can contain these public ingestion settings.

```properties
SURE_POSTHOG_HOST=https://us.i.posthog.com
SURE_POSTHOG_PROJECT_TOKEN=
SURE_SENTRY_DSN=
```

The build reads these keys only with `./gradlew -PsureReporting=true :app:assembleDebug`. A missing value or invalid configuration keeps the affected service off. The PostHog project token must start with `phc_`. The host must be an HTTPS origin. A Sentry DSN needs HTTPS, a public key, a host and a numeric project ID. The build rejects deprecated DSN secrets. Never use a personal token, upload credential or private key. A configured APK contains the public ingestion values. Keep the APK private to your test group.

Each configured service tries to start enabled. Use **Privacy** in setup or **More → Settings → Privacy** after connecting. The independent opt-outs persist under Keystore protection across app restarts and logout. Turning a service off stops new collection and closes its adapter. It cannot recall reports that already left the device. An unreadable preference prevents startup.

## Usage analytics

Account creation messages never enter reporting. The expired or unavailable provider paths retain the fixed account-link category. The [PostHog capture API](https://posthog.com/docs/api/capture) receives a random anonymous ID unrelated to the installation ID or any Sure identity. The ID changes after a committed sign-in and after logout. The successful sign-in event uses the earlier ID. Opt-out removes the ID. The transport disallows redirects, sends no cookies or Sure headers and keeps no on-disk queue. Person profiles and GeoIP processing are disabled on each event.

| Event | App properties |
| --- | --- |
| `app_opened` | None, once per process |
| `$screen` | `$screen_name` is overview, activity, budget, assistant, more, connection_settings, sign_in or onboarding |
| `server_check_succeeded`, `server_check_failed` | Fixed failure category on failure only |
| `sign_in_succeeded`, `sign_in_failed` | Method, demo or own server, and a fixed category on failure |

There is no PostHog Android SDK, screen replay, automatic interaction capture, user identification or feature flag fetch. The manual connection report shown in the app contains more detail than the events above. Sharing it uses the Android chooser and requires a separate action.

## Crash reports and diagnostics

**Known limitation** · The configured debug build cannot initialize Sentry on Android. The current JVM initializer rejects the Android runtime before sending an event. The switch stays off and Privacy shows a preference error. [Issue #7](https://github.com/we-promise/kotlin-sure/issues/7) tracks the fix. The filtering rules below describe the adapter and its offline tests.

The JVM Sentry client has no Android view, network or interaction collectors. Its [event filter](https://docs.sentry.io/platforms/java/configuration/filtering/) builds new records from a closed vocabulary. Crashes keep up to 40 app stack locations, a generic exception type, app version, build, timestamp and event ID. Raw exception text, paths, variables, user, server, request, breadcrumb and thread fields are omitted. The app drops unrecognized messages. Like any direct network service, the receiving infrastructure can observe the network address and request metadata.

| Record | Detail |
| --- | --- |
| `app.launched`, `cleanup.failed` | [Log entries](https://docs.sentry.io/platforms/java/logs/) for startup and a local app data reset failure |
| `server.check_failed` | Failure category, bounded attempt count and HTTP status when available |
| `sign_in.failed` | Method, failure category and HTTP status when available |
| `transactions.load_failed` | Source, scope and failure category only after the view needs to show a failure without downloaded data |
| `budgets.load_failed` | Failure category and whether a downloaded response remains available |

Cancellation and a request for a verification code create no failure report. No report includes a Sure record ID, amount, server address, chat content or credential. Never add telemetry to a distribution build before reviewing its privacy policy, Play Data safety disclosures, event schema and crash symbol handling.

## Offline verification

```sh
./gradlew :core:test :app:testDebugUnitTest
ANDROID_SERIAL="$PHONE" ./gradlew :app:connectedDebugAndroidTest
```

Tests use injected sinks, an in-memory HTTP interceptor and synthetic crash events. They do not initialize a live project. Inspect the release runtime classpath and generated manifest before distribution. A configured development build still requires separate end-to-end verification with a dedicated project.
