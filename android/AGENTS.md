# Android Client Guidelines (`android/`)

Applies to all Android Gradle modules (`:app`, `:core-design`, `:core-rust`, `:feature-*`).

## Brand & Design System

- App name: **Mishmish**, domain: `mishmi.sh`, `applicationId = "sh.mishmi.app"`.
- Icon: Pure 2-path sunlit apricot and sage leaf on warm cream (light) / deep espresso (dark) adaptive backgrounds, with no text, speech bubble tail, or seed.
- Follow tokens in `docs/DESIGN.md`: sunlit sandstone / basalt hearth surfaces, flat `1dp` warm hairline cards (`0dp` shadow), espresso/roasted-clay outgoing bubbles (never accent coral), white/espresso floating dock with persimmon-coral active pill, top-right `+` compose action, Figtree typography with `TextStyle.tabular()` on numbers, and Phosphor icons.

## Architecture & Performance

- Keep composables focused and modular (avoid monolithic 600+ line screen files).
- Mark all UI state models `@Immutable` and use `kotlinx.collections.immutable.ImmutableList`. Provide stable `key` and `contentType` on `LazyColumn` items.
- Keep press animations in the draw phase (`tactileClickable`) with `EaseOutQuint` / non-bouncy springs and honor `LocalReducedMotion`.
- Enforce `48dp` minimum touch targets on every clickable control.
- Never run blocking disk I/O, bitmap decoding without `inSampleSize` bounds, or FFI calls on the main thread.

## Security & Reliability

- Use `OutlinedSecureTextField` for passwords.
- Use synchronous `.commit()` on security-critical `SecureSessionStore` writes and wipe all encrypted prefs, `matrix_store`, and sensitive caches on sign-out or session restore failure.
- Keep release `network_security_config.xml` strictly HTTPS-only (`src/debug` handles localhost cleartext).
- Calls must fail closed if SFrame E2EE initialization fails; never fall back to an unencrypted LiveKit room.
- Guard room subscriptions against coroutine cancellation races (`startObservingRoom` / `stopObservingRoom`).

## UI Copy

- No em-dashes (`—`) or en-dashes (`–`) in user-facing strings.
- No protocol jargon (`MatrixRTC`, `LiveKit SFU`, `Sliding Sync`, `SFrame`, `Volatile RAM`, palette codenames) in end-user text.

## Verification

Run `./scripts/check-android.sh` (copy/hygiene audit, `:core-rust:testDebugUnitTest`, and debug Kotlin compile). Run `./scripts/check-android.sh --release` when touching ProGuard/R8, dependencies, manifests, or native libs.
