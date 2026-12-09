# Antares → current Servo rebase: conflicts and intent record

Base: Servo `main` @ `b26e81f4f32` (2026-12-09) + Antares' 40 ahead-commits replayed
(non-merge, non-root), conflicts resolved toward Servo (`-X ours` + explicit ours
checkouts), then manual fixes below. 28 commits applied, 2 duplicates became empty,
9 merges + 1 root commit skipped (their content arrives via the non-merge commits).

## Conflicts hit during replay (resolved to Servo, intent recorded)

- `7b1c2217` Initial Antares release: `MediaSession.kt`, `ServoView.kt` (add/add vs
  restructured upstream) → Servo. Manual fix below.
- `d1d9958d`/`b7e6818` IME bridge (duplicate pair): `ServoView.kt` → Servo. Manual fix below.
- `58d5fc86` release 0.1.2: `serviceworker/cache.rs`, `ServoView.kt`, WPT MANIFESTs → Servo.
  cache.rs intent (malloc-size attribute) re-applied manually; MANIFESTs are generated
  upstream, correctly dropped.
- `a07d39e4` release 0.2.0: `cookiestore/{cookiestore,cookiestoremanager,mod}.rs` → Servo.
  Antares intent there was deleting CookieChangeEvent machinery (759 lines). **Not ported**:
  on current Servo that machinery is integrated upstream functionality; deleting it would
  remove features, and the original deletion was against an older base. Recorded as dropped.
- `8a97b623` engine integration: WPT MANIFEST → Servo (generated, dropped).
- `8d0b4319` upstream API alignment, `b37d5eb4` merge compat fix: `ServoView.kt` → Servo.
  Manual fix below.
- `5e173446` Android build fix: `MediaSession.kt` → Servo (file deleted upstream; its only
  caller was the old demo `MainActivity`, itself replaced by upstream's Compose demo).
  **Not restored** — no caller in the rebased tree.

## Manual fixes after replay (intent looked up per commit, adapted to new Servo)

New Servo replaced `ServoView` (SurfaceView) + public `Servo` class with a Compose
`Servo()` + internal `Servo` engine class. Antares' `AntaresEngineService` still speaks
the old API, so:

- Added compatibility `ServoView` in the servoview module delegating to the new internal
  `Servo` (lifecycle, touch, keys, IME, navigation). `click` synthesized as touch
  down/up; `scroll` approximated as a touch drag (no native equivalents in new JNI);
  `mediaSessionAction` dropped with a log line (no native entry point; media-session
  callbacks likewise never fire — Antares media handling now goes through the JS bridge).
- `Servo.Client` → `ServoView.Client` (same callback surface, media methods defaulted);
  `AntaresEngineService` updated to the new type name.
- Restored JNI declarations dropped by upstream's Compose rewrite but still implemented
  natively in `ports/servoshell`: `evaluateJavascript`, `setUserAgent`, `setTheme`,
  `setContentBlocking`; added matching passthroughs on the internal `Servo`.
- Fixed replay artifacts in `Servo.kt`: duplicated `imeInsertText`/`imeDismissed`
  definitions (duplicate IME-bridge commits both applied), duplicated
  `jni.addPlatformWindow` call, undefined `runOnEngine` helper (replaced with the class's
  standard `scope.launch(glDispatcher)`), missing `userAgent`/`darkTheme` constructor
  params its `init` already referenced, and `onDoFrame()` now passes a timestamp to the
  replayed native `doFrame(Long)`.
- Fixed duplicate `addPlatformWindow` declaration in `JNIServo.kt`.
- `servoapp/build.gradle.kts`: restored `buildFeatures { aidl = true; buildConfig = true }`
  (replay dropped them; AIDL interfaces themselves replayed cleanly).
- `cache.rs`: re-applied `#[ignore_malloc_size_of = "GenericCallback"]` (the only real
  intent in that conflict; the missing `CacheNames` match arm was old-base artifact).
- Version-bump commits (0.3.0–0.5.0) replayed onto upstream's versioning scheme
  (`generatedVersionCode` / upstream `versionName`); Antares' old versionName intent
  was overwritten by Servo per conflict policy.

## Verification

- `:servoview:compileX64DebugKotlin` and `:servoapp:compileX64DebugKotlin` pass.
- Rust: see commit history / PR description for `cargo check` results on the
  servoshell crate (native JNI surface exercised by the Kotlin compile plus native
  symbol presence in `ports/servoshell/egl/android/mod.rs`).
