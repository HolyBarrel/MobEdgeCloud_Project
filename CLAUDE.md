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

- **Stage 0 is done** (26 Nov 2026). `MainActivity` hosts `MainScreen` (stateless composable), which renders `MainUiState` from `MainViewModel` (a `StateFlow`, collected with `collectAsStateWithLifecycle`).
  - Verified on the `Medium_Phone_API_37.0` emulator (API 37): build, unit tests, instrumented tests, cold launch, and state surviving rotation.
  - Stage 0 itself never ran on a phone. The app's first phone run came with #2 (below).
- **Stage 1 (Capture) is in progress** on branch `feature/stage1-capture`, as GitHub issues #2–#7, #9 and the review issues #10–#13 in the "Stage 1: Capture" milestone. Implement one issue at a time, and only when asked. Don't start later stages unless asked.
  - **#2, the volume-down throw button, is done** (closed 27 Nov 2026) and replaced the Stage 0 tap counter. Its rules are under "Controller and calibration" below.
    - Verified on the emulator: build, unit tests, instrumented tests, lint, and scripted `adb` key injection (hold and release, repeats, the 5 s timeout, the notification shade, Home, screen off, rotation while armed, volume pass-through in Idle).
    - **On the user's physical phone** (27 Nov 2026, debug APK sideloaded), the user reported that it works: the button works, the app responds quickly, and the shortest press-to-release seen was about 50 ms. The interruption cancels and the comfort of a full throwing motion weren't reported separately.
    - The user later asked for the remaining boxes to be ticked without an item-by-item phone report; the closing comment says which checks rest on the emulator.
  - **#3, sensor recording, is done** (closed 29 Nov 2026). Its rules are under "Sensor recording" below.
    - Verified on the emulator: build, unit tests, instrumented tests, lint, the sensor list (all three present), per-stream stats for an injected throw (100 Hz, about 5 ms mean delivery lag), and 0 events while in the background.
    - **On the user's phone** (29 Nov 2026, six screenshots): the sensor list, three captured throws with their rates and delivery lags, a "held too long" cancel followed by a normal throw, the last throw's stats kept after disarming, and 0 sensor events while in the background. The numbers are under "Sensor recording" below.
    - The background check was the user's reported sequence (a throw, Home, a wait, reopen) plus a screenshot with the last throw still on screen and a count of 0. A restart resets the counter, so a screenshot showing "No throws yet" doesn't count.
  - **#4, the throw recording, is done** (closed 30 Nov 2026). Its rules are under "Throw recording" below.
    - Verified on the emulator (30 Nov 2026): build, unit tests, instrumented tests, lint, and a scripted throw (`--duration 800`, held 1330 ms): 203 samples per stream at 100 Hz, 50 before the press and 20 after the release, timestamps increasing, the release inside every stream, and 26 kB of JSON.
    - **On the user's phone** (30 Nov 2026, one screenshot, kept as `docs/screenshots/2026-11-30-throw-recording-phone.webp`): a real throw gave a recording with increasing timestamps on all three streams and the release inside every stream. The numbers are under "Throw recording" below.
  - **#5, the capture diagnostics screen, is done** (closed 30 Nov 2026). Its rules are under "Capture diagnostics" below.
    - Verified on the emulator (30 Nov 2026): build, unit tests, instrumented tests, lint, a scripted throw (held 1123 ms: 182 samples per stream at 100 Hz against 200 Hz requested, pre-roll 491–495 of 500 ms, tail 192–196 of 200 ms, largest gap 10.0 ms, the release inside every stream) and a scripted 6 s hold (cancelled as "held too long", with no recording shown).
    - **On the user's phone** (30 Nov 2026, two screenshots, not committed): a real throw showed steady rates, no unexpected gaps and the release inside every stream, and a hold of more than 5 s showed "cancelled (held too long)" with no recording. The numbers are under "Capture diagnostics" below.
  - **#6, the developer export, is done** (closed 30 Nov 2026). Its rules are under "Developer export" below.
    - Verified on the emulator (30 Nov 2026): build, unit tests, instrumented tests, lint, and a scripted run:
      - After a throw with the switch off, the app's external files folder didn't exist.
      - After switching it on and exporting, the folder held one 24 kB file.
      - `adb pull` copied it into `recordings/`, and git ignored it.
      - A Python read of the file showed format 1 and all three streams, with increasing timestamps and the release inside each.
    - **On the user's phone** (30 Nov 2026): the user exported a real throw, opened the folder in the phone's file manager and copied the file into `recordings/` on the PC ("the process went really easy"). A Python read of that file showed format 1 with every field. The numbers are under "Developer export" below.
  - **#7, the recording inspection script, is done** (closed 30 Nov 2026). It's under "Recording inspection" below.
    - Verified on the PC (30 Nov 2026, Python 3.14.7): the Python tests pass, the script accepts the mock fixture and rejects broken copies with a named problem, and it inspected the phone's real recording from #6.
    - That recording's plot: the phone is still for the first 1.2 s of the hold, the swing takes the last 350 ms, the angular velocity peaks at 10 rad/s 60 ms before the release and collapses at it, and the orientation stops changing there. The acceleration peaks at 35 m/s² 20 ms after the release and is back at gravity by the end of the tail.
  - **#9, continuous integration, is done** (closed 30 Nov 2026). It's under "Continuous integration" below.
  - **The planned issues (#2–#7, #9) are closed, and the after-stage review ran** (30 Nov 2026): two review agents, one on the production code and one on the tests. Neither found a serious defect. Four issues came out of it; #10, #12 and #11 are done (closed 2 Dec 2026, in that order):
    - #10: the recorder's buffering. A quick re-press can lose the start of its hold unnoticed, and the buffering has no JVM test. **Done**; its rules are under "Sensor recording" below.
      - Verified on the emulator: JVM, Python and instrumented tests, lint, the three deliberate breaks of the router (each fails its tests), and two double throws. In both, the second throw kept a 491–494 ms pre-roll. In the first it was handled about 1 s late after the app's first throw; in the second it was pressed about 100 ms after the first throw's tail.
      - Seen on the emulator: after each throw the main thread is busy for about 1 s (building the recording and its JSON, inferred from the injected holds), and a press during that time is handled late.
    - #12: six quick fixes, one of them an optimization (stale export status, double JSON encoding, unguarded sensor metadata, backup of recordings, two script crashes, unpinned format constants), plus test builds on GitHub (the `dev-build` pre-release, added at the user's request). **Done**.
      - Verified on the emulator: JVM, Python and instrumented tests, lint (15 warnings, none new), and each fix's test failing once with its fix reverted. Export check: exporting throw C named C's file, capturing D removed that line, and exporting D named D's file, with both files in `recordings/`.
    - #11: the phone check of the interruptions that the stage's acceptance asks for. **Done**.
    - **The shared phone session** (2 Dec 2026, the build installed from the `dev-build` pre-release through the GitHub app): the user reported that all phone checks of #10, #12 and #11 passed, except that pulling down the notification shade during a hold didn't cancel the capture (see "Controller and calibration"). They found that pressing volume-down starts recording very responsively. No screenshots or figures were reported.
    - Next: `versionName` is 0.1.0. Once the user merges pull request #8, the merge commit on `main` gets the annotated tag `v0.1.0` and a GitHub release with the APK. Then this file's compression.
  - #13, the cross-check on an API 26 device and on a device without a gyroscope, is closed as not planned (2 Dec 2026), and #11 no longer includes tests for `MainActivity`'s wiring. Both gaps are under "Known test gaps" below.
  - The stage branch is open as pull request #8 into `main`; merging it is the user's call.
  - **After the after-stage steps: compress this file** to its most important content (the user's request, 30 Nov 2026). Keep additions short until then.
- Tests (JVM unless noted):
  - `CaptureMachineTest`: the throw button's rules and the tail phase.
  - `SampleBufferTest`: ring wrap-around, capacity bound, pre-roll cutoff, copies, copying the newest samples.
  - `SampleRouterTest`: the cut 500 ms before the press, a press handled late, the pre-roll kept across gestures, the clear at the press and on a discard, stray events after a stop, and the delivery lags.
  - `KeyClockTest`: key-time conversion.
  - `RecordingBuilderTest`: release anchoring, the sample window, missing sensors.
  - `RecordingJsonTest`: round trip, required fields, format version.
  - `RecordingSummaryTest`: the figures shown on screen (hold, pre-roll and tail lengths, rate, gaps, press and release inside every stream), on mock samples.
  - `RecordingStoreTest`: the export file in a temporary folder, no storage access before the first save, and the file name.
  - `MainViewModelTest`: key consumption, the hold and tail timers, recorder calls, recordings and the export (nothing is written while it's off or already running, the kept JSON text is written, and the status follows the recording), using `MainDispatcherRule` and the mocks `FakeRecorder`, `FakeStore` and `MockSamples`.
  - `BackupRulesTest`: both backup rule files exclude `recordings/`.
  - `MainActivityTest` (instrumented): arms capture, injects a volume-down press through the system's input pipeline, checks the sensor list and the recording summary, then switches the export on and exports the recording.
  - `MockFixtureTest`: the Python mock fixture decodes with the app's own `RecordingJson` and has the app's units, components, clocks and limits.
  - The template examples.
  - `tools/test_inspect_recording.py` (Python `unittest`): the inspection script on the mock fixture and on broken copies of it.
- Known test gaps:
  - `MainActivity`'s key, lifecycle and focus wiring has no automated test that fails when it breaks; it's checked by hand. `MainActivityTest` checks the labels on screen, not their values.
  - The app has run only on API 37 (the emulator) and Android 10 (the phone), both with all three sensors. Android 8.0–9 (API 26–28), which `minSdk` allows, and a device without a gyroscope are untested; `RecordingBuilderTest` covers a missing sensor on the JVM.
- There is no backend code in the repo yet. When it's added, record its location and commands here.

## Sources of truth

When sources conflict, higher entries win:

1. The user's latest instructions.
2. `brainstorm-v2.md` (repo root) is the current incremental plan (v2, 26 Nov 2026). Read its relevant section before starting a stage.
3. This file, which digests brainstorm-v2 plus the decision history from the original ChatGPT design conversation.

The original `brainstorm.md` (v1) and the course slides (`01_INTRODUCTION_27.pdf`) are referenced by brainstorm-v2 but are **not** in this repo.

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
| Copy recordings to the PC (phone, no USB) | In the phone's file manager, open `Android/data/sapienz.allison.disclab/files/recordings/` and send the files to the PC, into `recordings/` in the repo root, which git ignores |
| Copy recordings to the PC (`adb`) | `adb pull /sdcard/Android/data/sapienz.allison.disclab/files/recordings .` from the repo root. It fills `recordings/`. In Git Bash, put `MSYS_NO_PATHCONV=1` in front |
| Set up Python for the tools (once) | `python -m venv tools/.venv`, then `tools/.venv/Scripts/python -m pip install -r tools/requirements.txt` |
| Inspect recordings on the PC | `tools/.venv/Scripts/python tools/inspect_recording.py recordings/*.json` validates each file, prints a summary and saves a PNG plot next to it. `--no-plot` needs no matplotlib |
| Python tests | `tools/.venv/Scripts/python tools/test_inspect_recording.py` |

- All of these were run successfully on 26 Nov 2026, and again on 27 Nov 2026 for #2. A cold build takes about a minute.
- `connectedAndroidTest` **uninstalls the app** when it finishes, so run `installDebug` again before launching by hand. Uninstalling also deletes the exported recordings, so pull them first.
- Emulator key injection:
  - Wait for the app's first frame (`am start -W`) before injecting keys. The first cold start after an install once took 14 s, and a key sent before the window has focus ends in an ANR.
  - Injected holds come out 0.2–0.7 s longer than `--duration`, because the shell injects them synchronously. The app shows the event times exactly as stamped.
  - On the API 37 emulator, the first volume press outside an armed capture only opens the volume panel, and the second changes the volume.
  - Right after a cold boot the emulator can show a system "isn't responding" dialog (seen for Gboard on 29 Nov 2026). It takes the window focus, so injected volume keys go to the system and `MainActivityTest` fails. The test waits for window focus before it injects keys; rerun it once the dialog is gone.
- Lint: 0 errors and 15 warnings: unused template colors, a redundant activity label, and newer versions available (including `kotlinx-coroutines-test` and `kotlinx-serialization-json`, which are pinned on purpose; see below). They're left alone under the no-migration rule below.
- `emulator` lives in the SDK's `emulator` folder; the SDK is at `%LOCALAPPDATA%\Android\Sdk`.
- `JAVA_HOME` points at Android Studio's bundled JBR (JDK 25). That matches the daemon toolchain in `gradle/gradle-daemon-jvm.properties`.
- `adb` isn't on `PATH`; it's in the Android SDK's `platform-tools`.

## Continuous integration (#9, as implemented)

- `.github/workflows/ci.yml` runs on GitHub Actions for every push to `main`, `feature/**` and `setup/**`, and for pull requests into `main`. A push to a branch with an open pull request starts two runs.
- **Android job:** JDK 25 (Temurin), then `./gradlew test lint assembleDebug`. It uploads the debug APK (`disclab-debug-apk`) and the test and lint reports (`android-reports`) as artifacts. About 3.5 minutes.
- **Python job:** Python 3.14 with `tools/requirements.txt`, then the Python tests and the inspection script on the mock fixture. About 20 seconds.
- Left out: instrumented tests, signed releases, deployment and branch protection. The workflow uses no secrets, and its token can only read the repo.
- A CI-built APK is signed with the runner's debug key. Android won't install it over a locally built one, and uninstalling first deletes the exported recordings.
- `gradlew` is executable in git (`100755`), which the Linux runner needs.
- The README badge shows the last run on `main`, so it has no status until the workflow is merged there.
- Commands: `gh run list` shows the runs, `gh run view <id> --log-failed` shows why one failed, and `gh run download <id> -n disclab-debug-apk` fetches the APK.
- Verified on 30 Nov 2026: the push run and the pull-request run for `3129ddd` passed, the APK from the run downloaded intact, and a throwaway branch with a deliberately failing test made the Android job fail (the branch is deleted).

## Project configuration (preserve it)

- Single module `:app`. The namespace and applicationId are both `sapienz.allison.disclab`.
- Versions: AGP 9.5.3, Gradle 9.6.0, Kotlin 2.2.10, Compose BOM 2026.02.01. compileSdk and targetSdk are 37, minSdk is 26, and bytecode targets Java 11.
- Add dependencies through the version catalog, `gradle/libs.versions.toml`.
  - `lifecycle-runtime-compose` (added in Stage 0) shares the template's `lifecycleRuntimeKtx` version ref, because AndroidX Lifecycle releases them together. Bump both at once.
  - `kotlinx-coroutines-test` (tests only, added for #2) is pinned to the kotlinx-coroutines version that AndroidX resolves, which is 1.9.0 with Lifecycle 2.11.0. When bumping Lifecycle, check that version with `./gradlew :app:dependencies --configuration debugUnitTestRuntimeClasspath`, and ignore lint's newer-version warning for it.
  - Stage 0's `lifecycle-viewmodel-compose` was removed in #2. `MainActivity` now gets its ViewModel with `by viewModels()`, which `androidx.activity` 1.13 already provides.
  - `kotlinx-serialization-json` 1.9.0 (added for #4) is the release built with Kotlin 2.2, so bump it together with Kotlin. Its compiler plugin, `org.jetbrains.kotlin.plugin.serialization`, shares the `kotlin` version ref and works with AGP 9's built-in Kotlin.
- Kotlin uses AGP 9's built-in support. Only `com.android.application`, `org.jetbrains.kotlin.plugin.compose` and `org.jetbrains.kotlin.plugin.serialization` are applied; don't add `org.jetbrains.kotlin.android`.
- R8 keep rules go in `app/src/main/keepRules/`; there is no `proguard-rules.pro`. Optimization is enabled for release builds, and the Gradle configuration cache is on.
- Don't migrate or upgrade the generated setup unless a feature needs it. When a stage needs a library, pick a compatible version from the official docs. Don't add dependencies for deferred features.

## Architecture (agreed)

### Android app

- Native Android with Kotlin and Jetpack Compose, using **lightweight MVVM**:
  - Compose screens render observable ViewModel state. Coroutines and StateFlow are the starting candidates.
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
- These are candidates, not commitments: Python + FastAPI, Docker (one image on edge and cloud), Cloud Run, Firebase Anonymous Auth + Firestore, CameraX for the aim preview, and a conventional HTTP client.
- **Get approval before provisioning anything billable.**

### Routing, idempotency and persistence

- Start with a manually configured PC address, then add forced cloud, then automatic routing. The final modes are:
  - **force edge**
  - **force cloud**
  - **auto**: prefer the edge, fall back to the cloud.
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

- Pressing volume-down starts capture, and releasing it is the authoritative release:
  - Ignore repeat key events (`repeatCount > 0`) and cancel interrupted gestures.
  - Consume the key only during the throw; elsewhere volume works normally.
  - Test ergonomics on the real phone, and add an alternative button only if needed.
- **The throw button as implemented (#2)** lives in `capture/CaptureMachine.kt`: one pure transition function over sealed, immutable states, with no class per state.
  - Phases: **Idle** (capture off) ↔ **Ready** (armed by the on-screen control) → **Recording** (volume-down held) → **Finalizing** (released, while the tail is recorded; added in #4). A throw ends as **Captured**(press, release) or **Cancelled**(reason). The phase then returns to Ready, and the outcome stays visible.
  - In Ready, the first `ACTION_DOWN` (`repeatCount == 0`) starts recording. Repeats and any press while recording are ignored, so only one throw is ever active.
  - `ACTION_UP` ends recording, and its event time is the release, with two exceptions that cancel instead: `FLAG_CANCELED`, or a key-up more than 5 s after the press ("held too long"). A ViewModel timer also cancels at 5 s if no key-up arrives.
  - Other cancels: the Activity pauses (switching apps, screen off), or the window loses focus (notification shade, system dialogs). The reason shown is whichever signal arrives first. Home and screen-off usually show "key press cancelled by the system", because Android sends a canceled key-up before `onPause`.
  - On the user's phone (Android 10), pulling down the notification shade during a hold doesn't cancel the throw (reported 2 Dec 2026). The user treats it as an edge case and left it as is.
  - Volume-down is consumed only in Ready and Recording, in `MainActivity.onKeyDown`/`onKeyUp`. Don't override `dispatchKeyEvent`: androidx's `ComponentActivity` marks it library-internal, and lint fails with `RestrictedApi`.
  - Disarming is ignored while recording or finalizing, so a palm on the screen can't end a throw.
  - While capture is armed, the screen stays on and the orientation is locked (`SCREEN_ORIENTATION_LOCKED`). A screen timeout or a rotation (which recreates the Activity) would otherwise cancel the throw.
  - Key times are `KeyEvent.getEventTime()` values: whole milliseconds in the `SystemClock.uptimeMillis()` base. The state machine keeps them as they are, and `RecordingBuilder` converts them.
- **Grip:** any comfortable, secure grip. The screen doesn't need to match the disc plane. A captured **neutral grip offset** maps phone orientation to disc orientation.
- **Aim:** a camera preview with a crosshair maps the direction of a stationary physical landmark, such as a door or tree, onto the chosen virtual aim direction.
  - No AR tracking and no stored image.
  - The landmark's distance is irrelevant.
  - Calibration only defines a coordinate frame. It must never snap the flight toward the landmark or the basket.
- Track relative orientation from the aiming pose to the throwing grip. Recalibrate when the sensor session restarts or the reference is lost. The game rotation vector drifts, so don't assume a calibration can be reused indefinitely.

### Sensor recording (#3, as implemented)

- `capture/SensorRecorder.kt` implements the pure `MotionRecorder` interface (`capture/MotionRecorder.kt`); `MainViewModel` owns it, created in `MainActivity` through a `viewModelFactory` on the application context, so the samples survive rotation.
- `capture/SampleRouter.kt` (pure, added in #10) holds the buffering: the pre-roll rings, the gesture logs, the stray-event count and the delivery lags. `SensorRecorder` keeps the sensor registration, the thread and the lock, and calls the router under that lock.
- Streams: `TYPE_ACCELEROMETER` (m/s², gravity included), `TYPE_GYROSCOPE` (rad/s) and `TYPE_GAME_ROTATION_VECTOR` (quaternion x, y, z, w). Device axes, natural orientation. Missing sensors are listed as missing and the others still record.
- Requested period: 5000 µs (200 Hz), the cap for apps targeting Android 12+ without `HIGH_SAMPLING_RATE_SENSORS`. The emulator delivers 100 Hz.
- Listeners are registered in `onStart` and unregistered in `onStop`. Events arrive on a `HandlerThread` and are copied into `SampleBuffer`s (preallocated primitive arrays) under one lock.
- Between throws each stream fills a pre-roll ring. On the press, the ring's samples from 500 ms before the press's event time (converted to the sensor clock) onward move into the gesture log, which takes everything up to the end of the tail.
- When a gesture finishes or is discarded, the log's newest samples go back into the ring, so a press right after a throw still has its full pre-roll.
- Buffers are sized for 500 Hz. The ring holds 1 s: the pre-roll plus 500 ms for a press that is handled late. The log holds that second, the 5 s maximum hold, the tail and a 500 ms margin, and counts drops.
- A captured throw keeps its samples in the recorder until the next press; a cancelled one is cleared. `finishGesture()` returns `StreamSamples`: copies of the timestamps and values, the drop count, and the mean and max delivery lag (`elapsedRealtimeNanos()` at delivery minus `SensorEvent.timestamp`, over the samples delivered after the press was handled).
- `eventsWhileStopped` counts events sampled after `stop()` returned; the screen shows it, and it must stay 0.
- **The user's phone** is a Huawei P20 Pro, reported by the app as `HUAWEI CLT-L29`. Its sensors:
  - accelerometer: `accelerometer-icm20690` (invensense),
  - gyroscope: `gyroscope-icm20690` (invensense),
  - game rotation vector: `game Rotation Vector` (huawei).
- **That phone's sensor limits**, read from its first exported recording (30 Nov 2026). The phone runs Android 10 (SDK 29).
  - Accelerometer: minimum delay 2000 µs (500 Hz), range ±78.45 m/s² (8 g).
  - Gyroscope: minimum delay 2000 µs (500 Hz), range ±34.9 rad/s (2000 °/s).
  - Game rotation vector: minimum delay 10 000 µs. **So 100 Hz is that sensor's own maximum**, and no request can raise it.
- Measured on that phone for three real throws (29 Nov 2026, held 1400, 1264 and 1036 ms, read from screenshots):
  - Accelerometer and gyroscope: 250.0 Hz with equal sample counts (438, 405 and 347). That's faster than the 200 Hz requested, so the request is only a hint on this phone.
  - Game rotation vector: 100.0 Hz (175, 162 and 138 samples). Orientation arrives at 0.4 times the rate of the other two streams.
  - Delivery lag: mean 7.0–9.2 ms, max 18.8 ms, so the sensor timestamps are on the `elapsedRealtimeNanos()` base. No drops.
- **In #3 the pre-roll before the press was about 350 ms on the phone, not 500 ms.** Each gesture log spanned about 150 ms less than the hold plus 500 ms, on all three throws and all three streams.
  - In #3, `beginGesture()` cut the pre-roll 500 ms before the time of the call, not before the press's event time.
  - The likely cause is that Android holds a volume-down key-down for 150 ms before dispatching it, to detect the screenshot chord with the power key. Key-ups aren't held. This is inferred from the sample counts, not measured directly.
  - No samples were lost and the release time was unaffected. #4 cuts the pre-roll from the converted press time instead, and the phone then showed the full 500 ms (30 Nov 2026).
  - Until #10 the recorder itself still kept only the samples from 1000 ms before the call. On the emulator a press handled about 1 s late (inferred from the injected hold) then kept 18 ms of pre-roll. Since #10 the recorder also cuts from the press's event time.

### Throw recording (#4, as implemented)

- A captured throw becomes one `ThrowRecording` (`capture/ThrowRecording.kt`) in **format version 1**. `docs/recording-format.md` documents it: the fields, units, clock, axes and quaternion order. A cancelled throw makes no recording.
- **Time base:** every time is in ns on the `elapsedRealtimeNanos()` clock, which is the clock of the sensor timestamps.
  - `KeyClock` (pure) converts key times with one offset, `elapsedRealtimeNanos() − uptimeMillis() × 1 000 000`, read through `MotionRecorder.keyClockOffsetNs()` when the press is handled. The same offset converts the release.
  - Key times keep their 1 ms resolution. `KeyEvent` has no public nanosecond event time: in the API 37 SDK, `getEventTimeNanos()` exists only on `MotionEvent` (API 34+) and `VerifiedInputEvent`.
- **Release:** the key-up time and nothing else. `RecordingBuilder` (pure) keeps the samples from 500 ms before the press (`PRE_ROLL_MS`) to 200 ms after the release (`TAIL_MS`). Both are upper limits, and neither moves the press or the release.
- **Tail phase:** the key-up moves the state machine to Finalizing, and the ViewModel's phase timer sends `TailElapsed` after the tail plus 50 ms for late deliveries. Then the throw is Captured and the recording is built.
  - While finalizing, a new press, Disarm and interruptions are ignored, so only one throw is active.
  - If the app is paused during the tail, the recording is still built, with a shorter tail.
- **JSON:** `RecordingJson` uses kotlinx.serialization and writes plain numbers and strings only. Decoding rejects a missing field, an unknown field and any other format version. A non-finite sample value, and a sensor `resolution` or `maximumRange` that isn't finite (`SensorDetails.of`), is written as `null`.
- Recordings stay in memory. `MainViewModel.lastRecording` holds the last captured one and is null after a cancel. A file is written only by the developer export; see "Developer export" below.
- The screen shows a `RecordingSummary`; see "Capture diagnostics" below.
- The JSON is encoded once per throw, on the main thread. `MainViewModel.lastRecordingJson` keeps the text: the screen shows its size, and the export writes it.
- `MainActivity` passes the app version (`AppInfo`) and the device's manufacturer, model and Android version (`DeviceInfo`) into the ViewModel. No device identifiers are recorded.
- **Measured on the user's phone** for one real throw (30 Nov 2026, held 1072 ms, read from a screenshot):
  - Accelerometer and gyroscope: 443 samples at 250.0 Hz, with 125 before the press and 50 after the release.
  - Game rotation vector: 178 samples at 100.0 Hz, with 50 before the press and 20 after the release.
  - So every stream has the full 500 ms pre-roll and the full 200 ms tail, and the counts match the 1772 ms window exactly.
  - Timestamps increase on all three streams, and the release lies inside every stream.
  - Delivery lag: mean 6.9–8.8 ms, max 10.8 ms. No drops were shown.
  - The JSON is 55 462 bytes.
  - The clock offset was 249 504 341 ms: the phone had spent about 69 hours in deep sleep since boot, so unconverted key times would be that far from the sample times.

### Capture diagnostics (#5, as implemented)

- The capture screen is the diagnostics view. From top to bottom it shows:
  - the phase and the arm control,
  - the last throw: its key times, or its cancel reason,
  - the recording summary,
  - the sensor panel: each stream's sensor name and vendor, or "missing".
- The diagnostics are left-aligned, and the screen scrolls.
- `RecordingSummary.of` (pure) computes every figure from the recording. Only the summary reaches UI state, never samples.
  - Per recording: the ID, format version, JSON size, hold time and clock offset, and whether the press and the release lie inside every stream (each stream starts at or before the press and ends at or after the release).
  - Per stream: the sample count, the measured and the requested rate, the pre-roll and tail it actually covers (in ms and in samples) against their limits, the largest and the mean gap between samples, the delivery lag, and whether the timestamps increase.
- The delivery lags come from the recorder's `StreamSamples`, because a recording doesn't hold them.
- "Held for" is computed from the recording, so a cancelled throw shows only its press time and reason.
- The issue's optional `Canvas` plot of |acceleration| and |angular velocity| was left out.
- The screen formats its figures in the phone's locale, so the user's phone shows a decimal comma ("250,0 Hz"). The JSON always uses a decimal point.
- **Measured on the user's phone** for one real throw (30 Nov 2026, held 1468 ms, read from a screenshot):
  - Accelerometer and gyroscope: 542 samples at 250.0 Hz against 200 Hz requested, with 125 before the press and 50 after the release. Pre-roll 497–498 of 500 ms, tail 198–199 of 200 ms, largest gap 4.3 ms (mean 4.0).
  - Game rotation vector: 217 samples at 100.0 Hz against 200 Hz requested, with 50 before the press and 20 after the release. Pre-roll 498 of 500 ms, tail 194 of 200 ms, largest gap 10.0 ms (mean 10.0).
  - So the largest gap is within 0.3 ms of the mean on every stream, and the counts match the 2168 ms window.
  - The rates are the phone's own, the same as in #3 and #4, and not the requested 200 Hz. The recording holds each sensor's minimum delay (`minDelayUs`), which the screen doesn't show.
  - Timestamps increase on all three streams, and the release lies inside every stream.
  - Delivery lag: mean 7.1–8.8 ms, max 12.9 ms. No drops were shown.
  - The JSON is 67 619 bytes, and the clock offset was 261 919 191 ms.
- **A cancelled throw on the phone** (30 Nov 2026, held for more than 5 s): the screen showed "Last throw: cancelled (held too long)" with the press time and no recording, and 0 sensor events while in the background.

### Developer export (#6, as implemented)

- The capture screen ends with a "Developer export" switch. It's off at every app start: the flag lives in `MainUiState` and isn't saved.
- While the switch is on, an "Export last recording" button is shown. It's enabled when a recording exists and no export is running, and the screen shows the written file's path or the error.
- The status line belongs to the recording on screen. It's cleared when a new throw replaces the recording or a throw is cancelled, and an export that ends after its recording was replaced shows no result.
- `MainViewModel.onExportLastRecording` writes the kept JSON text on `Dispatchers.IO`. It does nothing while the switch is off.
- Recordings are left out of Android's backup: `res/xml/backup_rules.xml` (Auto Backup on Android 11 and lower, so the user's phone) and `res/xml/data_extraction_rules.xml` (cloud backup and device transfer on Android 12+) exclude `recordings/` in the `external` domain.
- `FileRecordingStore` (`capture/RecordingStore.kt`, behind the `RecordingStore` interface) writes into `getExternalFilesDir(null)/recordings/`, which needs no permission. It asks Android for that directory only when it saves, so nothing touches storage before the first export.
- File name: `throw-<creation time>-<first 8 characters of the ID>.json`. Exporting the same recording again replaces its file.
- On the emulator the path is `/storage/emulated/0/Android/data/sapienz.allison.disclab/files/recordings/`, which `adb` reaches as `/sdcard/Android/data/…`.
- Pulled recordings go to `recordings/` in the repo root, which `.gitignore` excludes: the repo is public and captures stay private.
- **Copying from the user's phone** goes through its file manager, which opens `Android/data/sapienz.allison.disclab/files/recordings/` (confirmed by the user, 30 Nov 2026). The phone runs Android 10 (SDK 29), so it has no wireless debugging, and `adb pull` would need USB. No share sheet is needed.
- **The phone's first exported file** (30 Nov 2026, `throw-20261130T190643885Z-99ec975c.json`, read on the PC with Python):
  - 69 682 bytes of UTF-8 JSON on one line, format 1, with all 13 top-level fields, no missing streams and no dropped samples.
  - Held 1548 ms. Accelerometer and gyroscope: 562 samples at 250.0 Hz, 125 before the press and 50 after the release. Game rotation vector: 224 samples at 100.0 Hz, 50 and 20.
  - Timestamps increase on every stream, the release lies inside each, and the largest gaps are 4.1, 4.2 and 10.0 ms.
  - Every sample has its 3 or 4 values, none is null, and the quaternions have length 1.
  - Peak values: 34.7 m/s² and 10.2 rad/s, well inside the sensors' ranges (see "Sensor recording").

### Recording inspection (#7, as implemented)

- `tools/inspect_recording.py` is plain Python functions: `load`, `validate`, `summarize`, `plot` and `main`. It was run with Python 3.14.7; matplotlib 3.11.2 is pinned in `tools/requirements.txt` and lives in `tools/.venv/`, which git ignores.
- `validate` mirrors the app's strict decoder and adds the checks a reader needs:
  - format version 1, every field present and typed, and no unknown field;
  - each stream's unit and components, one value list per timestamp, and no null value;
  - increasing timestamps, samples inside the pre-roll and tail limits, and the press and the release inside each stream;
  - every stream either recorded or listed as missing.
- An invalid file prints each problem with its location, and the exit code is 1.
- A sensor's `resolution` and `maximumRange` may be `null`. A recording without streams is valid but gets no plot, and that or any other plot error is printed as "no plot: …" with exit code 1.
- The plot has three panels on one time axis in ms relative to the release: accelerometer and gyroscope (axes and magnitude) and the quaternion, with the hold shaded and markers at the press, the release and the tail limit. The PNG is saved next to the input, so plots of real recordings stay in the ignored `recordings/`.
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

Work one stage at a time, or a smaller slice of one. Keep the app buildable and record what was actually verified. Stages 2 and 3 can proceed independently using recordings and synthetic inputs, but real-gesture gameplay needs both.

| Stage | Deliverable | Acceptance |
|---|---|---|
| **0 — Skeleton** (done; emulator only) | One screen, a ViewModel and observable state on the existing project; documented build and run commands | Build succeeds and the screen launches. Report separately if the launch couldn't be tested on a device |
| **1 — Capture** (in progress) | Lifecycle-aware sensor recording, volume-key release and cancel, diagnostics, local export | A real gesture is exported and inspected; repeated keys, interruptions and release timing are checked on the phone |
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
- Tests should protect deterministic behavior:
  - transforms and calibration,
  - release-time handling,
  - analytical ballistics,
  - target crossings,
  - scoring and OB,
  - duplicate and stale results,
  - persistence retries.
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
- The professor's provisional 28-entry checklist is a priority map, not a requirement list. The user wants as many points as possible without diverging from the concept or complicating the implementation. Never add a feature just to tick a box. Whether overlapping entries earn separate credit needs the professor's confirmation. The entries, by group:
  - **Mobile:** GPS, MEMS sensors, 2D graphics, CameraX, notifications, Coroutines/Flow, REST, other.
  - **Processing:** OpenCV or image processing, ML Kit, on-device LLM/NN, other libraries, other.
  - **Storage:** local DB or files, external cloud storage, other.
  - **Architecture and quality:** MVVM, unit tests, other.
  - **Cloud:** Firebase, authentication, VM/container, serverless, autoscaling, load balancer, database, Terraform, other.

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

Recorded on 30 Nov 2026 as the user described it. The diagram is `docs/diagrams/dev-workflow.puml`.

- **Start of the project:** the user's ideas, then brainstorming them with ChatGPT. ChatGPT was used because it produces very intuitive graphical showcases of the ideas.
- **Plan the stage:** Claude turns it into issues grouped into a milestone.
- **The loop, once per issue:**
  1. **Implement:** Claude.
  2. **Test on the emulator:** Claude.
  3. **Commit, push and publish the test build:** Claude. This comes before the phone test, so the work is saved to the remote repo early, and the phone downloads the build from the `dev-build` pre-release.
  4. **Test on the physical phone:** the user.
  5. **Fix or confirm.**
  6. **Commit, push and publish the fixes:** Claude.
- An issue stays open until the phone has confirmed it, even though its code is already committed.
- **After each stage** (the user's rule, 30 Nov 2026, updated 2 Dec 2026; it applies to every stage, not only Stage 1):
  1. **Impartial review:** at most two separate review agents with fresh context. They are read-only and bounded: one pass each and a capped list of findings, so they can't run forever. Between them they look for quick optimizations, check that the tests really verify the behaviour (negative tests included) and cross-check the intended features against the issues.
  2. **Evaluate the feedback:** Claude checks each finding against the code and creates GitHub issues only for those that are needed. The agents never write to GitHub.
  3. **Work the new issues** through the loop above.
  4. **Tag the version** once every check has passed in the app. Version numbers stay below 1.0.

## Working rules for agents

1. Inspect the actual repository first and preserve the existing configuration.
2. Implement only the requested increment. Keep UI, device capture, network orchestration and pure computation separable, without speculative frameworks.
3. Record new choices, units, conventions, limitations and run commands next to the code. Update this file when they change.
4. Report what changed, what was actually verified (build, tests, device) and the smallest next step. Never claim a device test, deployment or measurement that wasn't performed.
5. The repo is **public**. Keep secrets, credentials and private sensor captures out of git. Camera calibration is transient, and raw recording or export only happens when a developer explicitly triggers it.
   - Don't commit screenshots or other images of test evidence (the user's rule, 30 Nov 2026). Write their figures into the issue comment as text; the user attaches the image on GitHub if they want it there. `docs/screenshots/2026-11-30-throw-recording-phone.webp` was committed before this rule.
   - One exception, at the user's request (30 Nov 2026): `docs/images/example-recording-plot.png`, the plot of their throw from #7, is shown in the README as an example.
6. Get approval before provisioning billable cloud infrastructure.
7. Mark versions with git tags once an iteration delivers useful, working functionality, such as a finished stage or a completion level. Stage 0 is deliberately untagged.
   - The scheme, agreed with the user on 2 Dec 2026: annotated tags `v0.<stage>.<fix>`, so Stage 1 is `v0.1.0` and a fix release would be `v0.1.1`. Version numbers stay below 1.0.
   - `versionName` in `app/build.gradle.kts` is the tag without the `v`, and `versionCode` goes up by one with each version tag (1 for `v0.1.0`).
   - The tag goes on the merge commit on `main` after the user merges the stage's pull request. Each version tag gets a GitHub release with the debug APK built from the tagged commit.
   - A stage is tagged at the end of its after-stage steps; see "Development workflow".
   - Confirm the tag name and target commit before pushing a tag.
   - The `dev-build` tag of the test build isn't a version tag. The publish script moves it to each new build without asking.
8. Code comments: KDoc `/** … */` on declarations and `//` on non-obvious lines, each one present-tense sentence stating what the code does, with units and time bases where they apply. No rationale, history, analogies, or references to issues, stages, plans, docs or other external things; that context goes here or in the issues. Generated template files are left as they are.
9. Work on one branch per stage, created from `main` and named `feature/stage<N>-<milestone>`: Stage 1 is `feature/stage1-capture`, and Stage 0 used `setup/stage0-wiring`. Implement the stage's issues on that branch one at a time.
   - Always work towards the remote repo. After each commit, push the stage branch to `origin` and check that it arrived.
   - Then update the issue. Tick only the "Done when" items that were actually verified, and comment with the commit, the changes, any deviations from the plan, what was verified (and where), and what's still open.
10. Diagrams are PlantUML sources in `docs/diagrams/*.puml`, each with an exported SVG of the same name committed beside it, which GitHub shows (the user's choice, 30 Nov 2026).
    - Diagram only the core app flows. `dev-workflow` is the exception, because the user asked for it.
    - Export the SVG again whenever its source changes.
    - Export command (PowerShell, from the repo root; run on 30 Nov 2026 with PlantUML 1.2026.10): `& "$env:JAVA_HOME\bin\java.exe" -jar "$env:USERPROFILE\plantuml.jar" -tsvg -nometadata docs\diagrams`
    - The PlantUML jar is in the user's home folder, downloaded by the user from PlantUML's GitHub releases; it isn't in the repo. Graphviz isn't installed, and sequence and activity diagrams don't need it.
