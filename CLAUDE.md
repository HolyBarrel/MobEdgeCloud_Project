# CLAUDE.md

Guidance for Claude Code and other coding agents working in this repository.

## Project

**DiscLab**, *A Motion-Based Disc Golf Training Simulator*. Always style the name exactly as "DiscLab": capital D and L, no space. This is a university project for **Mobile, Edge and Cloud Computing** at Sapienza University of Rome.

The Android phone is a motion controller for a virtual disc. The player:

1. aims using a physical landmark,
2. holds volume-down,
3. makes a throwing gesture,
4. releases the button at the moment of virtual release, without ever letting go of the phone.

An edge PC or a cloud backend analyzes the recorded motion, simulates the flight and returns a timed trajectory. The app plays the trajectory back on a top-down view of a virtual hole and scores it.

- **Priorities:** consistent power, motion-derived direction and meaningful hyzer/anhyzer control. The phone is a game controller, not a measuring instrument.
- **Guiding rule:** keep the implementation as simple as possible. The game motivates the computation; the distributed architecture and its measured evaluation satisfy the course.
- **Course requirements:** mobile sensing, edge processing connected to the cloud, a cloud API with storage, communication between tiers, and an experimental comparison of latency, execution time, bandwidth, energy or accuracy. These are as interpreted from the intro slides, which haven't been verified independently.
- **Project types:** the course offers Type A, three-tier (mobile ↔ edge ↔ cloud, with the student's own PC as edge), and Type B, two-tier (mobile ↔ cloud). DiscLab supports both.

## Status

- **Stage 0 (Skeleton)** is done (26 Nov 2026, emulator only). `MainActivity` hosts `MainScreen`, a stateless composable that renders `MainUiState` from `MainViewModel` (a `StateFlow`, collected with `collectAsStateWithLifecycle`).
- **Stage 1 (Capture)** is done and released as **v0.1.0** (2 Dec 2026), through issues #2–#7 and #9–#12 of the "Stage 1: Capture" milestone and pull request #8. #13 was closed as not planned. The closed issues hold the per-issue verification details.
  - A real gesture was exported and inspected. Repeated keys, release timing and interruptions were checked on the user's phone, except the notification shade (see "Controller and calibration").
- Don't start a later stage unless asked. Implement one issue at a time, and only when asked.
- There is no backend code in the repo yet. When it's added, record its location and commands here.
- Tests (JVM unless noted):
  - `CaptureMachineTest`: the throw button's rules and the tail phase.
  - `SampleBufferTest` and `SampleRouterTest`: the buffers, the cut 500 ms before the press, a press handled late, the pre-roll kept across gestures, the clears, stray events and delivery lags.
  - `KeyClockTest`, `RecordingBuilderTest` and `RecordingJsonTest`: key-time conversion, the sample window, missing sensors, the JSON round trip, required fields, the format version and non-finite values.
  - `RecordingSummaryTest`: the figures shown on screen.
  - `RecordingStoreTest` and `BackupRulesTest`: the export file, and `recordings/` excluded from backups.
  - `MainViewModelTest`: key consumption, the timers, recorder calls, recordings and the export, using `MainDispatcherRule` and the mocks `FakeRecorder`, `FakeStore` and `MockSamples`.
  - `MockFixtureTest`: the Python mock fixture decodes with `RecordingJson` and has the app's units, components, clocks and limits.
  - `MainActivityTest` (instrumented): arms capture, injects a volume-down press, checks the summary and exports the recording.
  - `tools/test_inspect_recording.py` (Python `unittest`): the inspection script on the mock fixture and on broken copies of it.
- Known test gaps:
  - `MainActivity`'s key, lifecycle and focus wiring has no automated test that fails when it breaks; it's checked by hand. `MainActivityTest` checks the labels on screen, not their values.
  - The app has run only on API 37 (the emulator) and Android 10 (the phone), both with all three sensors. Android 8.0–9 (API 26–28), which `minSdk` allows, and devices without a gyroscope are untested.

## Sources of truth

When sources conflict, higher entries win:

1. The user's latest instructions.
2. `brainstorming/brainstorm-v3.md` is the current incremental plan (v3, 4 Dec 2026). Read its relevant section before starting a stage.
3. This file, which digests brainstorm-v2 plus the decision history from the original ChatGPT design conversation. Its stage, physics, course and scope sections still follow v2; where they differ from v3, v3 wins.

`brainstorming/brainstorm-v2.md` (v2, 26 Nov 2026) is kept as the previous plan. The original `brainstorm.md` (v1) and the course slides (`01_INTRODUCTION_27.pdf`) are referenced by the brainstorm files but are **not** in this repo.

## Build and run

The host is Windows. Use `gradlew.bat` in PowerShell or cmd, and `./gradlew` in Git Bash.

| Task | Command |
|---|---|
| Debug APK | `./gradlew assembleDebug` |
| JVM unit tests | `./gradlew test`. One class: `./gradlew :app:testDebugUnitTest --tests "sapienz.allison.disclab.MainViewModelTest"` |
| Instrumented tests (device or emulator) | `./gradlew connectedAndroidTest` |
| Install on device | `./gradlew installDebug` |
| Publish a test build for the phone | `bash tools/publish_test_apk.sh` in Git Bash, with a clean tree and HEAD pushed. It builds the debug APK of HEAD and replaces the `dev-build` pre-release on GitHub with it |
| Install on the phone (current way) | Open `https://github.com/HolyBarrel/MobEdgeCloud_Project/releases/download/dev-build/disclab-debug.apk` on the phone and install it. Built on this PC, it has the same debug key as local builds, so it installs over them and keeps the exported recordings |
| Launch | `adb shell am start -W -n sapienz.allison.disclab/.MainActivity` |
| Lint | `./gradlew lint` (report: `app/build/reports/lint-results-debug.html`) |
| Emulator | `emulator -avd Medium_Phone_API_37.0` (add `-no-window` for headless) |
| Simulate a throw (emulator) | `adb shell input keyevent --duration 800 KEYCODE_VOLUME_DOWN` holds volume-down for 0.8 s; `--longpress` instead sends one auto-repeat |
| Export a recording | On the capture screen: switch on "Developer export", capture a throw, tap "Export last recording". The screen shows the file's path |
| Copy recordings to the PC (phone) | In the phone's file manager, open `Android/data/sapienz.allison.disclab/files/recordings/` and send the files to `recordings/` in the repo root, which git ignores |
| Copy recordings to the PC (`adb`) | `adb pull /sdcard/Android/data/sapienz.allison.disclab/files/recordings .` from the repo root |
| Set up Python for the tools (once) | `python -m venv tools/.venv`, then `tools/.venv/Scripts/python -m pip install -r tools/requirements.txt` |
| Inspect recordings on the PC | `tools/.venv/Scripts/python tools/inspect_recording.py recordings/*.json` validates each file, prints a summary and saves a PNG plot next to it. `--no-plot` needs no matplotlib |
| Python tests | `tools/.venv/Scripts/python tools/test_inspect_recording.py` |

- `connectedAndroidTest` **uninstalls the app** when it finishes, and with it the exported recordings. Pull them first, and run `installDebug` again before launching by hand.
- In Git Bash, put `MSYS_NO_PATHCONV=1` in front of `adb` commands with device paths such as `/sdcard/…`.
- Emulator scripting:
  - Wait for the app's first frame (`am start -W`) before injecting keys. A key sent before the window has focus ends in an ANR.
  - Injected holds come out 0.2–0.7 s longer than `--duration`, and about 1 s longer while the app's main thread is busy after a throw.
  - The first volume press outside an armed capture only opens the volume panel.
  - A system "isn't responding" dialog after a cold boot takes the window focus, so `MainActivityTest` fails; rerun it once the dialog is gone.
  - `adb shell uiautomator dump /sdcard/ui.xml`, then `adb exec-out cat /sdcard/ui.xml`, reads the screen's texts and bounds. Nodes below the visible area aren't in it, so scroll first.
- Lint: 0 errors and 15 warnings: unused template colors, a redundant activity label, and newer versions available, including the pinned `kotlinx-coroutines-test` and `kotlinx-serialization-json`. They're left alone under the no-migration rule.
- The SDK is at `%LOCALAPPDATA%\Android\Sdk`; `emulator` and `adb` (in `platform-tools`) aren't on `PATH`. `JAVA_HOME` points at Android Studio's bundled JBR (JDK 25), which matches `gradle/gradle-daemon-jvm.properties`.

## Continuous integration

- `.github/workflows/ci.yml` runs on GitHub Actions for every push to `main`, `feature/**` and `setup/**`, and for pull requests into `main`.
  - **Android job:** JDK 25 (Temurin), then `./gradlew test lint assembleDebug`, with the debug APK and the test and lint reports uploaded as artifacts. About 3.5 minutes.
  - **Python job:** Python 3.14 with `tools/requirements.txt`, then the Python tests and the inspection script on the mock fixture. About 20 seconds.
- Left out: instrumented tests, signed releases, deployment and branch protection. The workflow uses no secrets, and its token can only read the repo.
- A CI-built APK is signed with the runner's own debug key, so Android won't install it over a local build. Phone builds come from `tools/publish_test_apk.sh` instead.
- `gradlew` is executable in git (`100755`), and `.gitattributes` keeps `*.sh` at LF line endings, so both run in bash.
- Commands: `gh run list`, `gh run view <id> --log-failed` and `gh run watch <id> --exit-status`.

## Project configuration (preserve it)

- Single module `:app`. The namespace and applicationId are both `sapienz.allison.disclab`.
- Versions: AGP 9.5.3, Gradle 9.6.0, Kotlin 2.2.10, Compose BOM 2026.02.01. compileSdk and targetSdk are 37, minSdk is 26, and bytecode targets Java 11.
- Add dependencies through the version catalog, `gradle/libs.versions.toml`.
  - `lifecycle-runtime-compose` shares the template's `lifecycleRuntimeKtx` version ref, because AndroidX Lifecycle releases them together. Bump both at once.
  - `kotlinx-coroutines-test` (tests only) is pinned to the kotlinx-coroutines version that AndroidX resolves, 1.9.0 with Lifecycle 2.11.0. When bumping Lifecycle, check it with `./gradlew :app:dependencies --configuration debugUnitTestRuntimeClasspath`.
  - `kotlinx-serialization-json` 1.9.0 is the release built with Kotlin 2.2, so bump it together with Kotlin. Its compiler plugin, `org.jetbrains.kotlin.plugin.serialization`, shares the `kotlin` version ref.
  - `MainActivity` gets its ViewModel with `by viewModels()` from `androidx.activity`; there is no `lifecycle-viewmodel-compose`.
- Kotlin uses AGP 9's built-in support. Only `com.android.application`, `org.jetbrains.kotlin.plugin.compose` and `org.jetbrains.kotlin.plugin.serialization` are applied; don't add `org.jetbrains.kotlin.android`.
- R8 keep rules go in `app/src/main/keepRules/`; there is no `proguard-rules.pro`. Optimization is enabled for release builds, and the Gradle configuration cache is on.
- Don't migrate or upgrade the generated setup unless a feature needs it. When a stage needs a library, pick a compatible version from the official docs. Don't add dependencies for deferred features.

## Architecture (agreed)

### Android app

- Native Android with Kotlin and Jetpack Compose, using **lightweight MVVM**:
  - Compose screens render observable ViewModel state, with coroutines and StateFlow.
  - Device and data services handle sensors, files and networking.
  - Pure functions hold the game rules and coordinate transforms.
- Use unidirectional data flow. Keep high-frequency raw sensor samples out of UI state.
- Use one app module with ordinary packages. Add repositories, interfaces, DI or more modules only when a working feature needs them. Don't create empty packages, speculative layers or full Clean Architecture.
- Gameplay is an explicit finite-state machine: a sealed class or enum plus transition logic, not one class per state. The phases are calibration → ready → recording → processing → awaiting playback → playback → result → completed, with cancel and retry handling. Only one throw can be active at a time.

### Edge and cloud

- The same motion-analysis and physics code runs on the edge PC and in the cloud. Deployment configuration chooses the service integrations.
  - **Two-tier:** Android → cloud for computation and persistence.
  - **Three-tier:** Android → PC for computation, then PC → cloud for persistence and retrieval.
- The PC does real computation; it doesn't just forward simulations to the cloud.
- The backend is a small modular monolith: HTTP handlers, pure numerical modules and storage integrations. No microservices, Kubernetes or custom auth.
- Fully offline, on-device simulation is outside the baseline.
- Use one **versioned** JSON-over-HTTP request/result schema:
  - Define only the fields the current stage needs, and keep Android-specific types out of the wire format.
  - Include throw IDs and timings from the first API call.
  - Document units, the clock basis and rotation conventions.
- The cloud stack is Google Cloud with Firebase, confirmed by the user on 4 Dec 2026. Cloud Run, Firebase Anonymous Auth and Firestore are the candidate services within it.
- These are candidates, not commitments: Python + FastAPI, Docker (one image on edge and cloud), CameraX for the aim preview, and a conventional HTTP client.
- **Get approval before provisioning anything billable.**

### Routing, idempotency and persistence

- Start with a manually configured PC address, then add forced cloud, then automatic routing. The final modes are **force edge**, **force cloud** and **auto** (prefer the edge, fall back to the cloud).
- Forced modes never silently switch tiers.
- Use bounded timeouts, and don't probe an unavailable PC on every throw.
- Retry only connection and timeout failures. Invalid sensor input is never re-run on another tier.
- Reuse the same throw ID and frozen inputs across retries and fallback. Accept one result per throw, ignore stale responses, and never apply a score twice.
- A completed simulation is separate from a completed save, so playback can continue while a save is pending. For saves:
  - Store the accepted record locally before treating it as queued.
  - Pending saves must survive app restarts, and a small file-backed list is enough. Show their status as pending, saved or error.
  - Retry saves without re-simulating.
- Cloud writes deduplicate on owner, session and throw identity, and reject conflicting records instead of overwriting them.
- Authentication arrives together with cloud storage, as an anonymous but *authenticated* identity with server-side ownership checks. A random player ID alone is not authentication. Never fingerprint the device hardware.

## Domain rules

### Controller and calibration

- Pressing volume-down starts capture, and releasing it is the authoritative release. Repeated key events are ignored, interrupted gestures are cancelled, and the key is consumed only while capture is armed; elsewhere volume works normally. Add an alternative button only if the phone needs one; so far the user found volume-down responsive.
- `capture/CaptureMachine.kt` is one pure transition function over sealed, immutable states, with no class per state.
  - Phases: **Idle** (capture off) ↔ **Ready** (armed by the on-screen control) → **Recording** (volume-down held) → **Finalizing** (released, while the tail is recorded). A throw ends as **Captured**(press, release) or **Cancelled**(reason); the phase then returns to Ready, and the outcome stays visible.
  - In Ready, the first `ACTION_DOWN` (`repeatCount == 0`) starts recording. Repeats and any press while recording or finalizing are ignored, so only one throw is ever active.
  - `ACTION_UP` is the release, except that `FLAG_CANCELED` or a key-up more than 5 s after the press ("held too long") cancels. A ViewModel timer also cancels at 5 s if no key-up arrives.
  - The Activity pausing or the window losing focus also cancels, and the reason shown is whichever signal arrives first. Home and screen-off usually show "key press cancelled by the system", because Android sends a canceled key-up before `onPause`.
  - On the user's phone, pulling down the notification shade during a hold doesn't cancel the throw. The user treats it as an edge case and left it as is.
  - Volume-down is consumed in every phase but Idle (`consumesThrowKey`), in `MainActivity.onKeyDown`/`onKeyUp`. Don't override `dispatchKeyEvent`: androidx's `ComponentActivity` marks it library-internal, and lint fails with `RestrictedApi`.
  - Disarming is ignored while recording or finalizing. While capture is armed, the screen stays on and the orientation is locked, so a timeout or a rotation can't cancel a throw.
  - Key times are `KeyEvent.getEventTime()` values: whole milliseconds in the `SystemClock.uptimeMillis()` base. On the user's phone, Android holds a volume-down key-down about 150 ms before dispatching it, for the screenshot chord (inferred from sample counts); key-ups aren't held.
- **Grip:** any comfortable, secure grip. The screen doesn't need to match the disc plane. A captured **neutral grip offset** maps phone orientation to disc orientation.
- **Aim:** a camera preview with a crosshair maps the direction of a stationary physical landmark, such as a door or tree, onto the chosen virtual aim direction.
  - No AR tracking and no stored image.
  - The landmark's distance is irrelevant.
  - Calibration only defines a coordinate frame. It must never snap the flight toward the landmark or the basket.
- Track relative orientation from the aiming pose to the throwing grip. Recalibrate when the sensor session restarts or the reference is lost. The game rotation vector drifts, so don't assume a calibration can be reused indefinitely.

### Sensor recording

- `capture/SensorRecorder.kt` implements the pure `MotionRecorder` interface. `MainViewModel` owns it, created in `MainActivity` through a `viewModelFactory` on the application context, so the samples survive rotation.
- `capture/SampleRouter.kt` (pure) holds the buffering: the pre-roll rings, the gesture logs, the stray-event count and the delivery lags. `SensorRecorder` keeps the sensor registration, the `HandlerThread` and the lock.
- Streams: `TYPE_ACCELEROMETER` (m/s², gravity included), `TYPE_GYROSCOPE` (rad/s) and `TYPE_GAME_ROTATION_VECTOR` (quaternion x, y, z, w), in device axes and natural orientation. A missing sensor is listed as missing, and the others still record.
- Requested period: 5000 µs (200 Hz), the cap for apps targeting Android 12+ without `HIGH_SAMPLING_RATE_SENSORS`. Listeners are registered in `onStart` and unregistered in `onStop`.
- Between throws each stream fills a pre-roll ring. On the press, the ring's samples from 500 ms before the press's event time (on the sensor clock) move into the gesture log, which takes everything up to the end of the tail. When a gesture finishes or is discarded, the log's newest samples go back into the ring, so a quick re-press keeps its pre-roll.
- Buffers are sized for 500 Hz. The ring holds 1 s: the pre-roll plus 500 ms for a press that is handled late. The log holds that second, the 5 s maximum hold, the tail and a 500 ms margin, and counts drops.
- `finishGesture()` returns `StreamSamples`: copies of the timestamps and values, the drop count, and the mean and max delivery lag (`elapsedRealtimeNanos()` at delivery minus `SensorEvent.timestamp`, over the samples delivered after the press was handled). `eventsWhileStopped` counts events sampled after `stop()` returned; it must stay 0.
- The emulator delivers 100 Hz on all three streams. After each throw its main thread is busy for about 1 s, building the recording and its JSON (inferred from injected holds).
- **The user's phone** is a Huawei P20 Pro (`HUAWEI CLT-L29`) running Android 10 (SDK 29):
  - Accelerometer and gyroscope: `icm20690` (invensense), delivered at 250 Hz (minimum delay 2000 µs), with ranges of ±78.45 m/s² and ±34.9 rad/s.
  - Game rotation vector (huawei): 100 Hz, which is the sensor's own maximum (minimum delay 10 000 µs).
  - Delivery lag: mean 7–9 ms, max under 20 ms. No drops were seen.
  - The key-clock offset was about 69 hours on one throw (time spent in deep sleep), so key times must always be converted.
  - A real throw: the phone is still for most of the hold, and the swing takes the last 350 ms. Angular velocity peaks at about 10 rad/s 60 ms before the release, and acceleration peaks at about 35 m/s² 20 ms after it.

### Throw recording

- A captured throw becomes one `ThrowRecording` in **format version 1**, documented in `docs/recording-format.md`: the fields, units, clock, axes and quaternion order. A cancelled throw makes no recording.
- **Time base:** every time is in ns on the `elapsedRealtimeNanos()` clock of the sensor timestamps. `KeyClock` converts key times with one offset, `elapsedRealtimeNanos() − uptimeMillis() × 1 000 000`, read when the press is handled. Key times keep their 1 ms resolution, because `KeyEvent` has no public nanosecond event time.
- **Release:** the key-up time and nothing else. `RecordingBuilder` keeps the samples from 500 ms before the press (`PRE_ROLL_MS`) to 200 ms after the release (`TAIL_MS`). Both are upper limits, and neither moves the press or the release.
- **Tail:** Finalizing lasts the tail plus 50 ms for late deliveries; then the throw is Captured and the recording is built. While finalizing, presses, Disarm and interruptions are ignored, and a pause only shortens the tail.
- **JSON:** `RecordingJson` uses kotlinx.serialization and writes plain numbers and strings only. Decoding rejects a missing field, an unknown field and any other format version. A non-finite sample value, and a sensor `resolution` or `maximumRange` that isn't finite, is written as `null`.
- Recordings stay in memory: `MainViewModel.lastRecording` and its JSON text, `lastRecordingJson`. The JSON is encoded once per throw, on the main thread; the screen shows its size, and the export writes it.
- Each recording holds the app version (`AppInfo`) and the device's manufacturer, model and Android version (`DeviceInfo`). No device identifiers are recorded.

### Capture diagnostics

- The capture screen is the diagnostics view, left-aligned and scrolling: the phase and the arm control, the last throw (its key times or cancel reason), the recording summary, and the sensor panel (each stream's sensor name and vendor, or "missing").
- `RecordingSummary.of` (pure) computes every figure, and only the summary reaches UI state, never samples.
  - Per recording: the ID, format version, JSON size, hold time, clock offset, and whether the press and the release lie inside every stream.
  - Per stream: the sample count, the measured and requested rate, the pre-roll and tail covered against their limits, the largest and mean gap, the delivery lag, and whether the timestamps increase.
- Figures use the phone's locale, so the user's phone shows a decimal comma. The JSON always uses a decimal point.

### Developer export

- The "Developer export" switch is off at every app start: the flag lives in `MainUiState` and isn't saved. While it's on, "Export last recording" writes the kept JSON text on `Dispatchers.IO`.
- The status line belongs to the recording on screen. It's cleared when a new throw replaces the recording or a throw is cancelled, and an export that ends after its recording is gone shows no result.
- `FileRecordingStore` writes into `getExternalFilesDir(null)/recordings/`, which needs no permission, and touches storage only on the first save. File name: `throw-<creation time>-<first 8 characters of the ID>.json`; exporting the same recording again replaces its file.
- Recordings are left out of Android's backup: `res/xml/backup_rules.xml` (Auto Backup on Android 11 and lower, so the user's phone) and `res/xml/data_extraction_rules.xml` (cloud backup and device transfer on Android 12+) exclude `recordings/` in the `external` domain.
- Copied recordings go to `recordings/` in the repo root, which `.gitignore` excludes: the repo is public and captures stay private.

### Recording inspection

- `tools/inspect_recording.py` is plain Python functions: `load`, `validate`, `summarize`, `plot` and `main`. It runs on Python 3.14.7, with matplotlib 3.11.2 pinned in `tools/requirements.txt` and installed in `tools/.venv/`, which git ignores.
- `validate` mirrors the app's strict decoder and adds the checks a reader needs: units and components, one value list per timestamp, no null sample value, increasing timestamps, samples inside the pre-roll and tail limits, the press and the release inside each stream, and every stream either recorded or listed as missing. A sensor's `resolution` and `maximumRange` may be `null`.
- Each problem prints with its location, and the exit code is 1. A recording without streams is valid but gets no plot; it and any other plot error print "no plot: …" with exit code 1.
- The plot has three panels on one time axis in ms relative to the release: the accelerometer and the gyroscope (axes and magnitude) and the quaternion, with the hold shaded and markers at the press, the release and the tail limit. The PNG is saved next to the input.
- `tools/fixtures/mock_recording.json` is a synthetic mock, written by `tools/make_mock_recording.py`; a test keeps the two in step.

### Motion processing (backend, pure functions)

Build this against exported recordings before wiring it into gameplay.

- Android captures timestamped accelerometer, gyroscope and fused-orientation samples, plus the release time and calibration metadata. Record each sensor's source, units, sampling interval and coordinate conventions, and handle missing sensors explicitly.
- Normalize key and sensor timestamps to one documented time base. `KeyEvent.getEventTime()` uses `SystemClock.uptimeMillis()`, while `SensorEvent.timestamp` is in nanoseconds on the `elapsedRealtimeNanos()` base. The two drift apart after deep sleep.
- Pipeline:
  1. Validate and align the streams, then filter noise.
  2. Rotate the samples into the calibrated game frame.
  3. Remove gravity **exactly once**.
  4. Estimate release velocity over the short gesture, with an explicit initial-velocity assumption and bias/drift mitigation.
  5. Take direction and launch angle from the motion, and bank from orientation plus the grip offset.
  6. Bound the inputs, and reject invalid or too-small gestures.
- Start with a fixed release height. Nose angle comes later.
- Don't double-integrate position. Spin comes from the technique and disc profile, because a phone held in the hand can't measure a released disc's spin.
- Samples before or after the release may help filtering, but they never move the release event.
- **Stage 2 feasibility gate:** a labeled dataset from one phone and one technique must show:
  - repeatable power and direction, with the spread reported,
  - gentle and strong throws that can be told apart,
  - correct responses to deliberate left/right gestures and to opposite bank angles.
- Fix the tolerances after a pilot run and before evaluating a separate capture set.
- **Fallback if velocity is unstable:** a documented, bounded mapping from motion features to power, keeping motion-derived direction.

### Flight physics

- One engine, with versioned models and configurable disc profiles.
- Test known launch inputs first, so sensing errors and physics errors stay separate.
- Increments, in order:
  1. **Ballistic.** Check it against the analytical solution. It's enough for the first playable and stays as the regression baseline.
  2. **Bank-responsive.** Simplified lift and drag, plus orientation-dependent curvature.
  3. **Disc behavior.** Driver, midrange and putter profiles, simplified spin and stability, turn and fade, and wind.
  4. **Obstacles** with simple deflection.
- Choose coefficients, the integrator and the timestep within the increment that needs them.
- Never build advanced rotational physics to compensate for weak sensor input.

### Course, coordinates and rules

- The first course is bundled locally: ID, tee, target cylinder, par, flat ground and rectangular bounds. Courses are single-hole only.
- Work in meters in a local Cartesian frame. Define axis handedness, the forward and up axes and the quaternion conventions before writing transforms; Y-up is the candidate. GPS is separate metadata.
- The hole is complete when the trajectory intersects the target volume. Check for crossings *between* samples, so a fast disc can't tunnel through the target.
- Initially, ground contact stops the disc.
- Score is throws plus penalties, shown relative to par.
- A landing out of bounds costs one penalty throw and a rethrow from the previous lie. This is a documented simplification, not the official rules. Keep landing position and next lie as separate values.
- One pure client-side rules function updates score and lie once per accepted throw. Persist the accepted result together with its score change, and never compute scores separately per tier.

## Delivery stages (brainstorm-v2 §6)

This is v2's stage list. The current one is `brainstorming/brainstorm-v3.md` §7, which splits Stages 2 and 3 into sub-stages, adds a driving range to Stage 3 and widens Stage 4.

Work one stage at a time, or a smaller slice of one. Keep the app buildable and record what was actually verified. Stages 2 and 3 can proceed independently using recordings and synthetic inputs, but real-gesture gameplay needs both.

| Stage | Deliverable | Acceptance |
|---|---|---|
| **0 — Skeleton** (done; emulator only) | One screen, a ViewModel and observable state on the existing project; documented build and run commands | Build succeeds and the screen launches. Report separately if the launch couldn't be tested on a device |
| **1 — Capture** (done, v0.1.0) | Lifecycle-aware sensor recording, volume-key release and cancel, diagnostics, local export | A real gesture is exported and inspected; repeated keys, interruptions and release timing are checked on the phone |
| 2 — Controller feasibility | Aim reference, then grip offset, then recordings analyzed by pure backend functions | Passes the feasibility gate above |
| 3 — Simulation integration | PC API, ballistic engine, synthetic and recorded inputs, timed top-down playback, IDs, timing logs, replay script | Known inputs match the expected physics, and the phone shows the returned trajectory |
| 4 — First playable | Real gestures sent to the PC; one course, target/ground/OB rules, score, next lie, manual playback | A hole is finished on the device, and cancel, error or retry can't corrupt the active throw |
| 5a–5d | Cloud computation with forced tiers, then durable protected saves, then automatic routing with fallback, then the academic baseline | Identical replays run on both routes, saves survive restarts without duplication, and measured comparisons are documented |
| 6 — Refinements | Bank-responsive flight first, then one backlog feature at a time | Each feature gets its own check first |

The completion levels are:

1. **First playable:** Stage 4.
2. **Academic baseline:** Stage 5d. This is the complete stopping point.
3. Virtual refinements.
4. Later extensions such as AR, ML and coaching.

A demo presented as convincing disc golf should also include tested bank-responsive flight.

## Evaluation (measure from the first backend call)

- Replay identical recordings through both edge and cloud. Record the hardware, network, versions, trial order, cold or warm state and retries.
- Measure these separately:
  - the phone's request-to-result round trip,
  - release-to-result time,
  - backend time for motion analysis, physics and the total, using local monotonic clocks.
- Never subtract unsynchronized device and server timestamps.
- Also record payload sizes, the tier used, fallback attempts and the success rate. Report median and tail latency with sample counts, and keep persistence timing separate.
- Offloading may bring little benefit for this workload. Report that honestly, and don't inflate the physics to make the computation look expensive.
- Tests should protect deterministic behavior: transforms and calibration, release-time handling, analytical ballistics, target crossings, scoring and OB, duplicate and stale results, and persistence retries.
- Label mock fixtures as mocks. The final demo uses real capture and offloaded computation.

## Scope guardrails

- **Baseline:**
  - MEMS sensors, 2D graphics, camera calibration, async state, REST, signal and numerical processing, local files, MVVM and unit tests
  - a cloud API and database, edge–cloud communication, authentication, container deployment, logging and durable pending saves
- **Later or optional:**
  - putting practice, both fixed and progressive distance, using only the putter
  - backhand, forehand and putting selection, plus a persistent handedness setting
  - a toggleable trail, replay, playback that starts at a stable viewing orientation, and a first-person/3D view
  - wind: none first, then custom, then GPS-based weather, frozen per session
  - obstacles
  - haptics, notifications, object storage, Terraform and autoscaling
  - AR with manually anchored targets
  - ML Kit, OpenCV and an on-device technique classifier
  - an asynchronous cloud LLM "throw coach", parked as a nice-to-have that never affects physics or scoring
- **Out of scope:** multiplayer, public leaderboards, account recovery, a course editor or generated courses, multi-hole rounds, automatic environment reconstruction, offline on-device simulation and microservices.
- The professor's provisional 28-entry checklist is a priority map, not a requirement list. The user wants as many points as possible without diverging from the concept or complicating the implementation. Never add a feature just to tick a box. Whether overlapping entries earn separate credit needs the professor's confirmation. The entries, by group, each with its goal issue:
  - **Mobile:** GPS (#15), MEMS sensors (#16), 2D graphics (#17), CameraX (#18), notifications (#19), Coroutines/Flow (#20), REST (#21), other (#22).
  - **Processing:** OpenCV or image processing (#23), ML Kit (#24), on-device LLM/NN (#25), other libraries (#26), other (no issue).
  - **Storage:** local DB or files (#28), external cloud storage (#29), other (#27).
  - **Architecture and quality:** MVVM (#30), unit tests (#31), other (#32).
  - **Cloud:** Firebase (#33), authentication (#34), VM/container (#35), serverless (#36), autoscaling (#37), load balancer (#38), database (#39), Terraform (#40), other (#41).
- **Goal issues:** the issues labeled `Goal Functionality` are the user's reference list of the requested functionality. List them with `gh issue list --label "Goal Functionality" --state all --limit 50`, or open https://github.com/HolyBarrel/MobEdgeCloud_Project/issues?q=is%3Aissue+label%3A%22Goal+Functionality%22.
  - There is one per entry of the checklist as the user pasted it on 4 Dec 2026, which has 27 entries (no "other" under Processing), and #42 for the three-tier app.
  - Each one states what the entry means for DiscLab and its status: done, planned with its stage, candidate, optional, under consideration or not planned.
  - Each one also has the label `Planned` or `Not Planned`. A delivered entry keeps `Planned`, and its issue is closed as completed.
  - When a stage plans, delivers or drops an entry, mention its goal issue in the stage's issue and update the goal issue's status line and label.
  - Where a status differs from the lists above, the issue is newer.

## Decision history

These come from the design conversation. Don't re-propose a rejected option without new evidence.

- The idea started as an AR throwing simulator, with paper planes and stones considered. It became disc golf because a turn-based sport fits the throw-then-observe loop.
- Throwing and viewing are separate phases, because the phone can't be the controller and the viewfinder at the same time.
- Aiming uses a physical landmark, because the player can't look at a virtual target while throwing. This applies in virtual mode too.
- **Release is a physical button (volume-down), as the user proposed.** This replaced backend automatic release detection, which was rejected as ambiguous and harder to build.
- A flat, disc-like grip was rejected because a phone can't be held like a disc. Instead the player uses a comfortable grip and the app calibrates the neutral offset.
- Spin is approximated: from the profile first, with a wrist-gyroscope contribution possibly added later. Hyzer/anhyzer, direction and power matter more.
- The user wanted physics that grows incrementally toward a simplified advanced model; the stage list above sequences it. The user also leaned toward playback triggered by the viewing orientation, but brainstorm-v2 starts with manual playback and adds the orientation trigger as a refinement.
- Rejected for throw mechanics: GPS (it's only for weather and hole metadata), magnetometer or compass headings, and continuous ARCore tracking during the throw.
- Device identity uses an app-scoped identifier with real anonymous auth, not a hardware fingerprint. Raw sensor recording is a developer setting, off by default.
- The MVP is virtual-only, and AR is a later extension; the intro slides reportedly don't require AR. Courses are single-hole only.
- The project was first called Discscape, then renamed to **DiscLab**.
- MVVM was chosen over MVC, MVP, MVI and full Clean Architecture, and the backend is a layered modular monolith. Use the Strategy pattern only where implementations really differ; identical edge and cloud APIs just need a configurable endpoint.

## Development workflow

As the user described it (30 Nov 2026, updated 2 Dec 2026). The diagram is `docs/diagrams/dev-workflow.puml`.

- **Start of the project:** the user's ideas, then brainstorming them with ChatGPT, which produces very intuitive graphical showcases of the ideas.
- **Plan the stage:** Claude turns it into issues grouped into a milestone.
- **The loop, once per issue:**
  1. **Implement:** Claude.
  2. **Test on the emulator:** Claude.
  3. **Commit, push and publish the test build:** Claude. This comes before the phone test, so the work is saved to the remote repo early, and the phone downloads the build from the `dev-build` pre-release.
  4. **Test on the physical phone:** the user. The phone checks of several issues can share one session.
  5. **Fix or confirm.**
  6. **Commit, push and publish the fixes:** Claude.
- An issue stays open until the phone has confirmed it, even though its code is already committed.
- **After each stage:**
  1. **Impartial review:** at most two separate review agents with fresh context. They are read-only and bounded: one pass each and a capped list of findings. Between them they look for quick optimizations, check that the tests really verify the behaviour (negative tests included) and cross-check the intended features against the issues.
  2. **Evaluate the feedback:** Claude checks each finding against the code and creates GitHub issues only for those that are needed. The agents never write to GitHub.
  3. **Work the new issues** through the loop above.
  4. **Tag the version** once every check has passed in the app (rule 7).
  5. **Compress this file:** Claude, on its own branch as a pull request. Cut what the closed issues keep, such as per-issue verification logs, and keep what an agent needs.
  6. **Review:** the user reviews the pull request and merges it.

## Working rules for agents

1. Inspect the actual repository first and preserve the existing configuration.
2. Implement only the requested increment. Keep UI, device capture, network orchestration and pure computation separable, without speculative frameworks.
3. Record new choices, units, conventions, limitations and run commands next to the code. Update this file when they change, and keep it to what an agent needs: the closed issues hold per-issue verification details.
4. Report what changed, what was actually verified (build, tests, device) and the smallest next step. Never claim a device test, deployment or measurement that wasn't performed.
5. The repo is **public**. Keep secrets, credentials and private sensor captures out of git. Camera calibration is transient, and raw recording or export only happens when a developer explicitly triggers it.
   - Don't commit screenshots or other images of test evidence. Write their figures into the issue comment as text; the user attaches the image on GitHub if they want it there. `docs/screenshots/2026-11-30-throw-recording-phone.webp` predates this rule.
   - One exception, at the user's request: `docs/images/example-recording-plot.png`, the plot of a real throw, is shown in the README.
6. Get approval before provisioning billable cloud infrastructure.
7. Mark versions with annotated git tags once an iteration delivers useful, working functionality, such as a finished stage or a completion level. Stage 0 is deliberately untagged.
   - The scheme, agreed with the user on 2 Dec 2026: `v0.<stage>.<fix>`, so Stage 1 is `v0.1.0` and a fix release would be `v0.1.1`. Version numbers stay below 1.0.
   - `versionName` in `app/build.gradle.kts` is the tag without the `v`, and `versionCode` goes up by one with each version tag (1 for `v0.1.0`).
   - A stage is tagged at the end of its after-stage steps, on the merge commit on `main` after the user merges the stage's pull request. Each version tag gets a GitHub release with the debug APK built from the tagged commit.
   - Confirm the tag name and target commit before pushing a tag.
   - The `dev-build` tag of the test build isn't a version tag. The publish script moves it to each new build without asking.
8. Code comments: KDoc `/** … */` on declarations and `//` on non-obvious lines, each one present-tense sentence stating what the code does, with units and time bases where they apply. No rationale, history, analogies, or references to issues, stages, plans, docs or other external things; that context goes here or in the issues. Generated template files are left as they are.
9. Work on one branch per stage, created from `main` and named `feature/stage<N>-<milestone>`: Stage 1 was `feature/stage1-capture`, and Stage 0 used `setup/stage0-wiring`. Other work gets its own short branch with a type prefix, such as `docs/claude-md-compression`. The user merges each pull request into `main` and deletes the merged branch.
   - Implement the stage's issues on its branch one at a time. After each commit, push the branch to `origin` and check that it arrived.
   - Then update the issue. Tick only the "Done when" items that were actually verified, and comment with the commit, the changes, any deviations from the plan, what was verified (and where), and what's still open.
10. Diagrams are PlantUML sources in `docs/diagrams/*.puml`, each with an exported SVG of the same name committed beside it, which GitHub shows.
    - Diagram only the core app flows. `dev-workflow` is the exception, because the user asked for it.
    - Export the SVG again whenever its source changes, with (PowerShell, from the repo root) `& "$env:JAVA_HOME\bin\java.exe" -jar "$env:USERPROFILE\plantuml.jar" -tsvg -nometadata docs\diagrams`. The PlantUML jar is in the user's home folder, not in the repo. Graphviz isn't installed, and sequence and activity diagrams don't need it.
