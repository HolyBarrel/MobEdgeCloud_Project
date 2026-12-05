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
- **Stage 2 (Controller feasibility)** is in progress on `feature/stage2-controller-feasibility`. Its milestone, "Stage 2: Controller feasibility", holds #44–#51 and #53: batch 1 is #44–#47 (motion estimation and the feasibility gate), and batch 2 is #48–#51 (calibration).
  - #44 is done: the backend package with the recording loader and the quality check.
  - #45 is done: the release estimate and the synthetic gestures.
  - #46 is done: the report per labeled set.
  - #47 is done: the pilot set fixed the gate's quantities, and the calibrated set serves as the held-out check for direction and bank. With the release at the key-up, the power separates, and the direction spread and the bank sign fail; at the speed peak every calibrated sign is right. The release moment is chosen in Stage 3.
  - #48 is done: the aim step with the CameraX preview.
  - #49 is done: the grip step, the calibration state, the heading readout and the prompt to aim again.
  - #50 is done: recording format version 2 with the calibration.
  - #51 is done: the direction against the aim and the bank against the grip.
  - #53 is done: the fixes and tests from the after-stage review.
- Don't start a later stage unless asked. Implement one issue at a time, and only when asked.
- The backend is in `backend/`: the Python package `disclab` of pure functions, and `backend/report.py`. It has no HTTP API yet.
- Tests (JVM unless noted):
  - `CaptureMachineTest`: the throw button's rules and the tail phase.
  - `SampleBufferTest` and `SampleRouterTest`: the buffers, the cut 500 ms before the press, a press handled late, the pre-roll kept across gestures, the clears, stray events and delivery lags.
  - `KeyClockTest`, `RecordingBuilderTest` and `RecordingJsonTest`: key-time conversion, the sample window, missing sensors, the JSON round trip with and without a calibration, required fields, the format version and non-finite values.
  - `RecordingSummaryTest`: the figures shown on screen.
  - `RecordingStoreTest` and `BackupRulesTest`: the export file, and `recordings/` excluded from backups.
  - `AimTest`: the camera axis from known quaternions, the aim tracker's upright, steady, confirm and gap rules, the window sliding past old samples, zero and non-finite quaternions ignored, and the readout's sign, age and prompt, on mock poses from `MockPoses`. One quaternion with a known camera axis and disc-up axis is checked here and in `backend/tests/test_release.py`.
  - `GripTest`: the grip tracker's steady and confirm rules, the mean across sign-flipped quaternions, zero and non-finite quaternions ignored, the disc's up axis and the screen's tilt, on mock orientations from `MockPoses`.
  - `MainViewModelTest`: key consumption, the timers, recorder calls, recordings, the export, the calibration steps, the loss of the calibration, the volume-down confirm (only with the aim's preview), the calibration taken at the press, the paths that must do nothing and the readout, using `MainDispatcherRule` and the mocks `FakeRecorder`, `FakeStore` and `MockSamples`.
  - `MockFixtureTest`: the Python mock fixture decodes with `RecordingJson` and has the app's units, components, clocks and limits.
  - `MainActivityTest` (instrumented): arms capture, injects a volume-down press, checks the summary and exports the recording.
  - `tools/test_inspect_recording.py` (Python `unittest`): the inspection script on the mock fixture and on broken copies of it.
  - `backend/tests/test_quality.py` (Python `unittest`): clipping, the still window, the noise and the report's exit codes, on the mock fixture and on changed copies of it.
  - `backend/tests/test_release.py` (Python `unittest`): the quaternion helpers, and the release estimate on synthetic gestures with a known speed, peak speed, direction, launch angle, bank and heading, recovered within 0.2% and 0.1°, and the release moved to the speed peak.
  - `backend/tests/test_throw_set.py` (Python `unittest`): the report of a mock set: the values against the neutral throws across the half turn, each label's mean and spread, the recordings that are left out, the JSON file and the plot.
  - `backend/tests/test_gate.py` (Python `unittest`): the gate's metrics, its choice of quantities and its checks on made-up sets, and the sorting of a session's files into label folders.
  - `backend/tests/test_power.py` (Python `unittest`): the mapping from the phone's peak speed onto the virtual disc's speed.
- Known test gaps:
  - `MainActivity`'s key, lifecycle and focus wiring has no automated test that fails when it breaks; it's checked by hand. `MainActivityTest` checks the labels on screen, not their values.
  - The aim and grip screens (camera preview, permission, crosshair, confirm) have no automated test; they're checked by hand on the emulator.
  - The emulator's game rotation vector doesn't follow `adb emu sensor set gyroscope`, so the readout's sign is tested on the JVM and on the phone only.
  - The app has run only on API 37 (the emulator) and Android 10 (the phone), both with all three sensors. Android 8.0–9 (API 26–28), which `minSdk` allows, and devices without a gyroscope are untested.

## Sources of truth

When sources conflict, higher entries win:

1. The user's latest instructions.
2. `brainstorming/brainstorm-v3.md` is the current incremental plan (v3, 4 Dec 2026). Read its relevant section before starting a stage.
3. This file, which digests brainstorm-v3 plus the decision history from the original ChatGPT design conversation.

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
| Set up Python for the tools and the backend (once) | `python -m venv tools/.venv`, then `tools/.venv/Scripts/python -m pip install -r tools/requirements.txt -r backend/requirements.txt` |
| Inspect recordings on the PC | `tools/.venv/Scripts/python tools/inspect_recording.py recordings/*.json` validates each file, prints a summary and saves a PNG plot next to it. `--no-plot` needs no matplotlib |
| Python tests | `tools/.venv/Scripts/python tools/test_inspect_recording.py` and `tools/.venv/Scripts/python -m unittest discover -s backend` |
| Check recordings with the backend | `tools/.venv/Scripts/python backend/report.py recordings/*.json` prints each recording's clipping figures, still window, noise and estimated release. The exit code is 1 when a recording is invalid, unusable or can't be estimated |
| Report a labeled set | `tools/.venv/Scripts/python backend/report.py recordings/<set>`, where the set's folder has one subfolder per label, such as `neutral`, `left` and `strong`. It prints each throw and each label's mean and spread, and writes `report.json` and `report.png` into the folder. `--no-plot` skips the plot, `--gate` adds the feasibility gate's checks, and `--at-peak` moves each release to its swing's speed peak and writes `report-peak.json` and `report-peak.png` instead. Recordings with a calibration also get their direction against the aim and bank against the grip |
| Sort a capture session into labels | `tools/.venv/Scripts/python backend/label_set.py recordings/<set>` moves the session's 14 files into label folders by their order in time, following `docs/capture-protocol.md`. It moves nothing for another number of files. A calibrated set of 10 throws takes `--labels neutral,left,right,hyzer,anhyzer` |

- `connectedAndroidTest` **uninstalls the app** when it finishes, and with it the exported recordings. Pull them first, and run `installDebug` again before launching by hand.
- In Git Bash, put `MSYS_NO_PATHCONV=1` in front of `adb` commands with device paths such as `/sdcard/…`.
- Emulator scripting:
  - Wait for the app's first frame (`am start -W`) before injecting keys. A key sent before the window has focus ends in an ANR.
  - Injected holds come out 0.2–0.7 s longer than `--duration`, and about 1 s longer while the app's main thread is busy after a throw.
  - The first volume press outside an armed capture only opens the volume panel.
  - A system "isn't responding" dialog after a cold boot takes the window focus, so `MainActivityTest` fails; rerun it once the dialog is gone.
  - `adb shell uiautomator dump /sdcard/ui.xml`, then `adb exec-out cat /sdcard/ui.xml`, reads the screen's texts and bounds. Nodes below the visible area aren't in it, so scroll first. The dump can stall the app's main thread for a moment, and it comes back empty over the camera permission dialog.
  - The AVD's back camera is a virtual scene, which shows black when the emulator runs headless. Start it with `-camera-back emulated` for a moving test pattern.
- Lint: 0 errors and 18 warnings: unused template colors, a redundant activity label, and newer versions available, including the pinned `kotlinx-coroutines-test`, `kotlinx-serialization-json` and CameraX. They're left alone under the no-migration rule.
- The SDK is at `%LOCALAPPDATA%\Android\Sdk`; `emulator` and `adb` (in `platform-tools`) aren't on `PATH`. `JAVA_HOME` points at Android Studio's bundled JBR (JDK 25), which matches `gradle/gradle-daemon-jvm.properties`.

## Continuous integration

- `.github/workflows/ci.yml` runs on GitHub Actions for every push to `main`, `feature/**` and `setup/**`, and for pull requests into `main`.
  - **Android job:** JDK 25 (Temurin), then `./gradlew test lint assembleDebug`, with the debug APK and the test and lint reports uploaded as artifacts. About 3.5 minutes.
  - **Python job:** Python 3.14 with `tools/requirements.txt` and `backend/requirements.txt`, then the backend tests, the inspection script's tests and the inspection script on the mock fixture. About 20 seconds.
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
  - CameraX is 1.6.2 (`camera-camera2`, `camera-lifecycle`, `camera-compose`): the newest release whose `camera-compose` needs no Compose UI newer than the Compose BOM's 1.10. CameraX 1.7 needs Compose UI 1.11, so bump CameraX together with the Compose BOM.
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
  - The app owns the course data and sends the geometry a simulation needs in each request. The backend keeps none, so the edge and the cloud can't disagree.
- The phone reaches the PC over plain HTTP on the local network. The app needs a cleartext exception for it (Android blocks cleartext HTTP from API 28), the PC's firewall must allow the port, and a network that isolates its clients needs a phone hotspot or a private router.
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
- Every save and read goes through the cloud API: the phone calls it in two-tier mode, and the PC calls it in three-tier mode with the player's sign-in passed on. The phone never writes to the database itself, and it needs internet to sign in even when its throws go through the PC.
- A notification reports a change of the available route between the edge and cloud-only (Stage 5c), not every reachability check. The tier that computed a throw is shown with its result.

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
- **Grip:** any comfortable, secure grip. The screen doesn't need to match the disc plane. A captured **neutral grip offset** maps phone orientation to disc orientation, one per technique and kept for the session only.
- **Aim:** a camera preview with a crosshair takes the direction of a stationary physical landmark, such as a door or tree, as "forward": toward the basket in disc golf, and the fixed forward direction on the driving range.
  - `virtual launch heading = heading from the lie to the basket + physical release deviation`. After each accepted throw the same physical direction maps to the line from the new lie to the basket, and the player doesn't aim again.
  - No AR tracking and no stored image; the camera closes after the calibration.
  - The landmark's distance doesn't enter the mapping, but a near landmark adds parallax, because the phone aims from in front of the face and is released to the side. Recommend a landmark as far away as the space allows, and throwing from where the aim was taken.
  - Calibration only defines a coordinate frame. It must never snap the flight toward the landmark or the basket.
- Track relative orientation from the aiming pose to the throwing grip. Recalibrate when the sensor session restarts or the reference is lost. The game rotation vector drifts and the app can't detect it, so the app shows the time since the aim was taken and asks for a new one after a time set from the measured drift rate.
- Calibration (Stage 2c) comes after the feasibility gate. It is stored in each recording, which takes a new recording format version, and a live readout of the heading against the aim checks it.
- **Calibration (#48, #49):** two steps, the aim and then the grip, in the `calibration` package.
  - `Steadiness.kt` is shared and pure. `SampleWindow` keeps the samples of the last 400 ms, and a gap of more than 1 s between samples restarts it. A confirm takes the mean pose of the newest steady window, up to 500 ms after it, so the jolt of a tap or a key press doesn't lose the pose. `CalibrationStep` is the open step's kind, number, `StepStatus` and whether a confirm would take the pose.
  - `Aim.kt` is pure. `CameraAxis.of` rotates the back camera's axis, device −z, by the game rotation vector's quaternion: the heading is in degrees in [−180, 180), counter-clockwise seen from above from the frame's x axis, as in the backend, and the elevation is the angle above the horizontal. `AimTracker` takes the aim when the camera axis is within 30° of the horizontal (upright) and every heading of the window lies within 1.5° of the newest (steady).
  - `Grip.kt` is pure. `GripTracker` takes the grip when the disc's up axis in device axes, the frame's z axis turned back by the orientation, stays within 2° of the newest. `GripReference` keeps the mean orientation quaternion; its `discUp` is what the backend's bank needs, and `screenTiltDeg` is the angle between the screen's plane and the disc's plane.
  - `AimReadout` compares the camera axis with the aim: the heading difference, positive to the left, or none when the phone isn't upright, and the aim's age. It asks for a new aim at 2.5 minutes (`REFRESH_NS`), which keeps the drift measured on the user's phone near the plan's 5°.
  - `MainViewModel`: `onCalibrate` clears the calibration and opens the aim step of two; `onAimAgain` opens one aim step and keeps the grip; `onStepConfirm` and `onStepCancel` act on the open step, and a cancel keeps the poses taken so far; `onFrame` passes `MotionRecorder.latestRotation()` to the open step and publishes the readout at most every 100 ms. Calibrating disarms a ready capture and does nothing while recording or finalizing.
  - `onCalibrationKey`: the first key-down of a volume-down press confirms the open step (the aim step only while `AimScreen` reports its preview through `onAimPreviewChange`), and that press's repeats and key-up are consumed, so the press can't also confirm the next step. `MainActivity` offers volume-down to the calibration before the throw button.
  - `onScreenStopped` clears the aim and the grip, because a new sensor session has a new heading frame. An open calibration restarts at its aim step; otherwise `calibrationLost` makes the main screen say that the calibration was cleared.
  - `MainActivity` shows `AimScreen` or `GripScreen` while a step is open, and calls `onFrame` once per frame while a step is open or an aim is set. It locks portrait and keeps the screen on while calibrating and while calibrated, because a rotation recreates the Activity and a screen timeout stops it, and either stops the sensors; while calibrating it also shows light system bar icons.
  - `AimScreen.kt`: the preview is camera-compose's `CameraXViewfinder` in the embedded mode, centered and cropped, so the crosshair at its center lies on the camera axis; the SurfaceView mode shows black on the headless emulator. The preview binds only the `Preview` use case and unbinds it when the screen closes, which closes the camera. The camera permission is asked when the step opens; a refusal shows a message with "Allow camera" and "Open settings", and a permission granted in the settings is picked up on resume. The status and Confirm show only with a preview.
  - `GripScreen.kt` shows a flat disc as a guide. `StepParts.kt` holds the top bar and the bottom panel that both steps share.
  - The trackers skip a rotation sample whose quaternion is zero or not finite (`isUsable` in `Steadiness.kt`).
  - Each recording holds the calibration in effect at the press (format version 2): the aim's heading, elevation and time and the grip's quaternion and time, each null when that step wasn't taken.
- **Haptics (Stage 3b):** the release confirmation vibrates only after the recording's tail has ended, so it isn't in the samples. A different pattern says the result is ready, and a setting switches both off.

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

- A captured throw becomes one `ThrowRecording` in **format version 2**, documented in `docs/recording-format.md`: the fields, units, clock, axes, quaternion order and the calibration. A cancelled throw makes no recording. Version 1 was the same with `calibration` always null; the app reads only version 2, and the PC tools read both.
- **Time base:** every time is in ns on the `elapsedRealtimeNanos()` clock of the sensor timestamps. `KeyClock` converts key times with one offset, `elapsedRealtimeNanos() − uptimeMillis() × 1 000 000`, read when the press is handled. Key times keep their 1 ms resolution, because `KeyEvent` has no public nanosecond event time.
- **Release:** the key-up time and nothing else. `RecordingBuilder` keeps the samples from 500 ms before the press (`PRE_ROLL_MS`) to 200 ms after the release (`TAIL_MS`). Both are upper limits, and neither moves the press or the release.
- **Tail:** Finalizing lasts the tail plus 50 ms for late deliveries; then the throw is Captured and the recording is built. While finalizing, presses, Disarm and interruptions are ignored, and a pause only shortens the tail.
- **JSON:** `RecordingJson` uses kotlinx.serialization and writes plain numbers and strings only. Decoding rejects a missing field, an unknown field and any other format version. A non-finite sample value, and a sensor `resolution` or `maximumRange` that isn't finite, is written as `null`.
- Recordings stay in memory: `MainViewModel.lastRecording` and its JSON text, `lastRecordingJson`. The JSON is encoded once per throw, on the main thread; the screen shows its size, and the export writes it.
- Each recording holds the app version (`AppInfo`) and the device's manufacturer, model and Android version (`DeviceInfo`). No device identifiers are recorded.

### Capture diagnostics

- The capture screen is the diagnostics view, left-aligned and scrolling: the phase and the arm control, the last throw (its key times or cancel reason), the recording summary, and the sensor panel (each stream's sensor name and vendor, or "missing").
- `RecordingSummary.of` (pure) computes every figure, and only the summary reaches UI state, never samples.
  - Per recording: the ID, format version, JSON size, hold time, clock offset, calibration (aim and grip, aim only or none), and whether the press and the release lie inside every stream.
  - Per stream: the sample count, the measured and requested rate, the pre-roll and tail covered against their limits, the largest and mean gap, the delivery lag, and whether the timestamps increase.
- Figures use the phone's locale, so the user's phone shows a decimal comma. The JSON always uses a decimal point.

### Developer export

- The "Developer export" switch is off at every app start: the flag lives in `MainUiState` and isn't saved. While it's on, "Export last recording" writes the kept JSON text on `Dispatchers.IO`.
- The status line belongs to the recording on screen. It's cleared when a new throw replaces the recording or a throw is cancelled, and an export that ends after its recording is gone shows no result.
- `FileRecordingStore` writes into `getExternalFilesDir(null)/recordings/`, which needs no permission, and touches storage only on the first save. File name: `throw-<creation time>-<first 8 characters of the ID>.json`; exporting the same recording again replaces its file.
- Recordings are left out of Android's backup: `res/xml/backup_rules.xml` (Auto Backup on Android 11 and lower, so the user's phone) and `res/xml/data_extraction_rules.xml` (cloud backup and device transfer on Android 12+) exclude `recordings/` in the `external` domain.
- Copied recordings go to `recordings/` in the repo root, which `.gitignore` excludes: the repo is public and captures stay private.

### Recording inspection

- `tools/inspect_recording.py` is plain Python functions: `summarize`, `plot` and `main`, with `load` and `validate` imported from the backend's `disclab/recording.py`. It runs on Python 3.14.7, with matplotlib 3.11.2 pinned in `tools/requirements.txt` and installed in `tools/.venv/`, which git ignores.
- `validate` mirrors the app's strict decoder and adds the checks a reader needs: units and components, one value list per timestamp, no null sample value, increasing timestamps, samples inside the pre-roll and tail limits, the press and the release inside each stream, and every stream either recorded or listed as missing. A sensor's `resolution` and `maximumRange` may be `null`.
- Each problem prints with its location, and the exit code is 1. A recording without streams is valid but gets no plot; it and any other plot error print "no plot: …" with exit code 1.
- The plot has three panels on one time axis in ms relative to the release: the accelerometer and the gyroscope (axes and magnitude) and the quaternion, with the hold shaded and markers at the press, the release and the tail limit. The PNG is saved next to the input.
- `tools/fixtures/mock_recording.json` is a synthetic mock, written by `tools/make_mock_recording.py`; a test keeps the two in step.

### Backend package

- `backend/disclab/` holds pure Python functions. `backend/requirements.txt` pins NumPy 2.5.5, the version that matplotlib already resolves in `tools/.venv/`, and the backend shares that environment.
- `recording.py` loads and validates format versions 1 and 2 with the standard library only, including version 2's calibration object: the aim's heading in [−180, 180), the grip's quaternion within 0.001 of unit length, and both taken at or before the press. It is the one validator: the inspection script imports it.
- `quality.py` decides whether a valid recording's motion can be analyzed; `check` returns a `Quality` with the problems, or none for a usable recording:
  - The accelerometer and the gyroscope must both be recorded.
  - A sample is clipped when a component reaches 98% of the sensor's `maximumRange`, which is a per-axis limit. Clipping between the press and the release makes the recording unusable. Clipping after the release doesn't count, and a sensor without a maximum range has unknown clipping.
  - The still window is the last run of accelerometer samples before the hold's strongest motion, at least 100 ms long, in which the acceleration's magnitude stays within 1.5 m/s² of standard gravity and the angular speed stays at or below 1.0 rad/s. A recording without one is unusable. A phone that coasts at a steady velocity looks still to these sensors, so the window has to end before the strongest motion.
  - The noise is the mean and the population standard deviation per axis inside the still window.
  - The stillness limits come from the one real throw recorded so far and are provisional until the pilot (#47).
- `rotation.py` holds the quaternion helpers. A quaternion is (x, y, z, w) and rotates device coordinates into the orientation frame, which is the game rotation vector's: Z points up, and the horizontal heading holds for one sensor session.
- `release.py` estimates the release of a usable recording; `estimate` returns a `Release`:
  - The 100 Hz orientation is interpolated at the accelerometer's timestamps, and the specific force is rotated into the orientation frame. Gravity is removed once, as the mean specific force of the still window up to the start of the integration.
  - The integration uses the trapezoid rule from zero velocity. It starts 100 ms before the end of the still window (`ONSET_MARGIN_NS`) and runs to the release.
  - `speed` is taken at the release, and `peak_speed` is the largest speed before it.
  - `direction_deg` and `launch_angle_deg` come from the velocity averaged over the 40 ms before the release (`DIRECTION_WINDOW_NS`). `heading_deg` is the phone's turn about the vertical at the release.
  - `bank_deg` is the disc's tilt about the launch direction, against a reference orientation in which the disc lies flat. Without a reference the screen is the disc's upper face.
  - Signs: directions and headings are in degrees counter-clockwise seen from above, so a larger angle lies further left. The launch angle is positive upward. The bank is positive with the disc's right edge down, seen along the launch direction.
  - Below 0.2 m/s of horizontal speed the release has no direction, launch angle or bank.
- `synthetic.py` makes mock recordings with a known release (`Gesture`), sampled like the phone: 250 Hz motion streams and a 100 Hz rotation vector.
- `release.at_speed_peak` returns a copy of a recording with its release moved to the swing's speed peak, for `report.py --at-peak`; the app's release stays the key-up.
- `release.calibrated` gives a version 2 recording's direction against its aim (the velocity direction minus the aim's heading, positive to the left) and its bank with its grip as the flat disc; each is None without that calibration step.
- `throw_set.py` compares the throws of one labeled set, captured in one sensor session; `analyze` returns a `SetReport`:
  - The label `neutral` marks the throws that the others are compared with. The direction and the phone's heading are differences from the neutral mean, and the bank takes the mean neutral orientation at the release as the flat disc.
  - Each label gets the mean and the sample standard deviation of the speed, the peak speed, the launch angle and the three values against neutral.
  - A recording that is invalid, unusable or can't be estimated is listed with its reason and left out of every mean. Without an estimated neutral throw nothing is measured against neutral.
- `gate.py` judges a labeled set; `evaluate` returns one `Check` per line below, and `Thresholds` holds the judged quantities and the limits:
  - Estimated throws: every label has at least 80% of its throws estimated.
  - Power variation: the largest sample deviation over mean among gentle, neutral and strong, at most 0.20.
  - Power separation: the smallest gap between the means of gentle, neutral and strong, in pooled deviations, at least 2.0.
  - Direction sign: the fraction of left throws above zero and right throws below it, at least 0.90.
  - Direction spread: the largest sample deviation among neutral, left and right, at most 10°.
  - Bank sign: the fraction of hyzer and anhyzer throws on their label's side, at least 0.90. Which label is positive is read from the means, because it depends on the technique and the hand.
  - The power is judged on the peak speed and the direction on the velocity direction; the pilot set of 4 Dec 2026 fixed both. The limits stay at the plan's targets, because two throws per label are too few to tune them.
- `power.py` maps the phone's peak speed onto the virtual disc's release speed: 2.0–7.0 m/s onto 8–24 m/s, linear and held at the ends, and a peak below 1.5 m/s is too small to be a throw. The phone's range comes from the pilot set. The virtual range is a first guess that Stage 3b tunes.
- `docs/capture-protocol.md` defines a set: 2 rounds of the 7 kinds neutral, gentle, strong, left, right, hyzer and anhyzer, in that order, in one sensor session, so 14 throws. The developer set 14 throws as the most for one session, so each label's spread comes from two throws. Neutral is also the medium power. Rounds spread every label over the session, so drift affects all labels alike. `backend/label_set.py` sorts the session's files into label folders.
- `backend/report.py` prints the quality figures and the estimate of a recording file. For a set's folder it prints the set's report and writes `report.json` and `report.png` there; the plot needs matplotlib from `tools/requirements.txt`.
- In the real throw the hand isn't at rest during the hold: the angular speed is 0.2–0.7 rad/s, and the still window (1144 ms, ending 401 ms before the release) has a gyroscope mean of 0.32 rad/s on one axis. The sensors' own noise needs a capture with the phone lying on a table.
- The estimate of that throw: 2.61 m/s at the release after a peak of 4.26 m/s, a launch angle of +6°, and gravity measured as (+0.06, −0.08, +9.66) m/s², which confirms the frame's convention on the phone. The player released while braking: 10 ms of release timing changes the speed by about 11%, the launch angle by about 3° and the phone's heading by up to 5°, but the velocity direction by under 1°. The peak speed doesn't depend on the release time.
- The pilot set of 4 Dec 2026 (`recordings/pilot1/`, 14 throws, two per label):
  - All 14 are usable. The first strong throw peaked at 76% of the accelerometer's range.
  - The peak speed separates the powers: gentle 2.5–2.9 m/s, neutral 3.7–4.3 m/s and strong 5.1–6.9 m/s.
  - The key-up comes 30–200 ms after the speed peak, when the phone moves at 0.5–4.8 m/s. At the key-up the velocity direction has a spread of 40°, and the two anhyzer throws have banks of opposite signs.
  - Evaluated at each throw's speed peak instead: left is at +14° and +17°, right at −8° and −41°, and the straight throws lie within 12° of the neutral mean. Hyzer is at −32° and −44°, and anhyzer stays unclear at −18° and +11°.
  - The developer's direction (4 Dec 2026): the key-up and the speed peak are both data points of a throw, and the release that feels realistic probably lies between them. That point is chosen in the simulation stage (Stage 3), by how the flight feels. Until then the release stays the key-up; don't change it without the developer's word.
  - The set was thrown backhand with the right hand. A hyzer is then the left edge down, which is a negative bank, and both hyzer throws came out negative.
  - The launch angle comes out at +11° to +32° at the speed peak, which is unverified.

### Motion processing (backend, pure functions)

Build this against exported recordings before wiring it into gameplay.

- Android captures timestamped accelerometer, gyroscope and fused-orientation samples, plus the release time and calibration metadata. Record each sensor's source, units, sampling interval and coordinate conventions, and handle missing sensors explicitly.
- Normalize key and sensor timestamps to one documented time base. `KeyEvent.getEventTime()` uses `SystemClock.uptimeMillis()`, while `SensorEvent.timestamp` is in nanoseconds on the `elapsedRealtimeNanos()` base. The two drift apart after deep sleep.
- Pipeline:
  1. Validate and align the streams, then filter noise.
  2. Rotate the samples into the calibrated game frame.
  3. Remove gravity **exactly once**.
  4. Estimate release velocity over the short gesture, integrating from a still window inside the hold, with bias/drift mitigation. A gesture without a still window is rejected.
  5. Take direction and launch angle from the motion, and bank from orientation plus the grip offset. The direction is averaged over a short window that ends at the release (40 ms now; the pilot fixes it).
  6. Bound the inputs, and reject invalid, clipped or too-small gestures. Samples at a sensor's range limit count as clipped.
- Start with a fixed release height. Nose angle comes later.
- Don't double-integrate position. Spin comes from the technique and disc profile, because a phone held in the hand can't measure a released disc's spin.
- Samples before or after the release may help filtering, but they never move the release event.
- **Stage 2 feasibility gate:** a labeled dataset from one phone and one technique must show:
  - repeatable power and direction, with the spread reported,
  - gentle and strong throws that can be told apart,
  - correct responses to deliberate left/right gestures and to opposite bank angles.
- The gate comes before the calibration screens. Each set of captures is taken in one sensor session, with the app kept open, in the current export format, and compared with its own neutral throws.
- Fix the tolerances after a pilot run and before evaluating a separate capture set.
- **Fallback if velocity is unstable:** a documented, bounded mapping from motion features to power, keeping motion-derived direction.
- **Fallback if the integrated direction is unstable:** the phone's heading at the release, taken from its orientation, with no integration. The gate compares both methods on the same captures.
- Each technique added later passes a small version of the gate before it is enabled.
- Still to characterize: clipping on strong gestures (the one recorded throw peaked at 33% of the accelerometer's range and 22% of the gyroscope's, per axis), and the sensors' noise at rest.
- Measured with the calibration (4 Dec 2026, developer's readings on the user's phone, backhand with the right hand): pointing back at the landmark read close to 0°, and pointing about 25° left and right of it read about +25° and −25°. The heading drifted about 10° in 5 minutes with the app open.
- The calibrated set of 4 Dec 2026 (`recordings/calibrated1/`, 10 throws, one left out for starting the swing without a still moment), against its own aim and grip:
  - At each throw's speed peak (`report.py recordings/calibrated1 --at-peak`): the neutral throws are +0.8° and +4.0° from the aim and −2.1° and −0.8° from the grip; left +26.2°, right −10.0° and −42.2°; hyzer −47.6° and −24.2°, anhyzer +40.5° and +32.7°. Every sign is right.
  - At the key-up, which comes 76–223 ms after the peak: every direction lies 13°–56° further right, 35° on average (the neutral throws read −12.0° and −36.2°), and 5 of 7 signs are right. The banks of the neutral throws still read +3.0° and +1.6°.
  - This is the strongest evidence so far for the release-moment decision of Stage 3: the direction is right at the speed peak and biased to the right at the key-up.

### Flight physics

- One engine, with versioned models and configurable disc profiles.
- Test known launch inputs first, so sensing errors and physics errors stay separate.
- Increments, in order:
  1. **Ballistic** (Stage 3a). Check it against the analytical solution. It stays as the regression baseline. Its flights are short, so distances and the power mapping are tuned on the next increment.
  2. **Bank-responsive** (Stage 3b). Simplified lift and drag, plus orientation-dependent curvature, for one disc profile.
  3. **Disc behavior** (Stage 6). Wind, then driver, midrange and putter profiles, simplified spin and stability, turn and fade.
  4. **Obstacles and terrain** (Stage 6). An obstacle ends the flight and drops the disc below the contact point, with no bounce.
- Choose coefficients, the integrator and the timestep within the increment that needs them.
- Never build advanced rotational physics to compensate for weak sensor input.

### Course, coordinates and rules

- The driving range (Stage 3b) is a permanent mode: free throws from a fixed tee toward a fixed forward direction on a distance grid, with no scoring, obstacles or penalties. It keeps the session's attempts, last distance and best distance in memory.
- The first course (Stage 4) is bundled locally: ID, tee, target cylinder, par, flat ground and rectangular bounds. Courses are single-hole only. Further holes, with obstacles and then terrain height, come in Stage 6.
- Work in meters in a local Cartesian frame. Define axis handedness, the forward and up axes and the quaternion conventions before writing transforms; Y-up is the candidate. GPS is separate metadata.
- The hole is complete when the trajectory intersects the target volume. Check for crossings *between* samples, so a fast disc can't tunnel through the target. If the pilot shows that holes rarely finish, a landing within a tap-in radius also completes the hole and adds one throw.
- Initially, ground contact stops the disc.
- Score is throws plus penalties, shown relative to par.
- A landing out of bounds costs one penalty throw and a rethrow from the previous lie. This is a documented simplification, not the official rules. Keep landing position and next lie as separate values.
- One pure client-side rules function updates score and lie once per accepted throw. Persist the accepted result together with its score change, and never compute scores separately per tier.

## Delivery stages (brainstorm-v3 §7)

Work one stage at a time, or a smaller slice of one. Keep the app buildable and record what was actually verified. Stages 2a–2b and Stage 3a's synthetic physics can proceed independently, but real-gesture play needs both. Stage 5 builds on Stage 3's API and results, not on Stage 4's rules.

| Stage | Deliverable | Acceptance |
|---|---|---|
| **0 — Skeleton** (done; emulator only) | One screen, a ViewModel and observable state on the existing project; documented build and run commands | Done |
| **1 — Capture** (done, v0.1.0) | Lifecycle-aware sensor recording, volume-key release and cancel, diagnostics, local export | Done |
| 2a — Motion estimation | Pure backend functions over exported recordings, with a plot or report; clipping and noise characterized | Fixtures with known answers pass, and real recordings give plausible speed, direction, launch angle and bank |
| 2b — Feasibility gate | A labeled pilot measured against neutral throws; the direction method and power mapping chosen; tolerances fixed; a held-out set | Tolerances and pass/fail evidence are recorded |
| 2c — Calibration | CameraX aim, neutral grip, the calibration in a new recording format version, a live heading readout, a timed re-aim prompt | Throws left and right of the landmark get the right sign, and drift over five minutes is measured |
| 3a — PC simulation | PC API and contract, ballistic engine, the phone sending a stored recording, timing logs, top-down animation, the edge address setting | Known inputs match the analytical physics, and the phone shows the returned trajectory |
| 3b — Driving range | In slices: real gestures with ballistic flight and manual playback; lift, drag and bank; the height-colored trail, replay and result sheet; haptics and their setting | Repeated real throws behave meaningfully, and replay, cancel and retry are safe |
| 4 — First playable | One flat hole: target/ground/OB rules, score, next lie, forward remapped per lie | The hole is finished on the device, and cancel, error or retry can't corrupt the active throw |
| 5a–5d | Cloud computation with forced tiers, Terraform and logging; then durable protected saves; then automatic routing with fallback and the route-change notification; then the academic baseline | Identical replays run on both routes, saves survive restarts without duplication, and measured comparisons are documented |
| 6 — Refinements | One at a time, in this order: wind (custom, then GPS weather), disc profiles, a second hole with obstacles, more techniques, putting practice, a third hole with terrain, presentation extras | Each feature gets its own check first |

The completion levels are:

1. **First playable:** Stage 4.
2. **Academic baseline:** Stage 5d. This is the complete stopping point.
3. Virtual refinements.
4. Later extensions such as AR, ML and coaching.

## Evaluation (measure from the first backend call)

- Replay identical recordings through both edge and cloud, from the phone: a developer tool resends a stored recording a set number of times through the forced route. Record the hardware, network, versions, trial order, cold or warm state and retries.
- Measure these separately:
  - the phone's request-to-result round trip,
  - release-to-result time,
  - backend time for motion analysis, physics and the total, using local monotonic clocks.
- Never subtract unsynchronized device and server timestamps.
- Also record payload sizes, the tier used, fallback attempts and the success rate. Report median and tail latency with sample counts, and keep persistence timing separate.
- Offloading may bring little benefit for this workload. Report that honestly, and don't inflate the physics to make the computation look expensive.
- Tests should protect deterministic behavior: transforms and calibration, release-time handling, analytical ballistics, the bank response, target crossings, scoring and OB, duplicate and stale results, and persistence retries.
- Label mock fixtures as mocks. The final demo uses real capture and offloaded computation.

## Scope guardrails

- **Baseline:**
  - MEMS sensors, 2D graphics, camera calibration, async state, REST, signal and numerical processing, local files, a key-value settings store, haptics, MVVM and unit tests
  - the driving range, bank-responsive flight, a height-colored trail with replay, a result sheet and one flat hole
  - a cloud API and database, edge–cloud communication, authentication, container deployment, Terraform, logging, durable pending saves and a route-change notification
- **Stage 6, one at a time and in this order:**
  - wind: custom first, then GPS-based weather, frozen per session; only the wind's speed is real, and its bearing is applied with the course's forward axis as north
  - driver, midrange and putter profiles
  - a second hole with cylinder obstacles
  - forehand and putting, with a dominant-hand setting; each technique passes its own small gate
  - putting practice, both fixed and progressive distance, using only the putter
  - a third hole with out-of-bounds regions and terrain elevation
  - a range target, an overlay of earlier trajectories, drawn release figures, playback that starts at a stable viewing orientation, historical statistics and an optional player profile
- **Later or optional:**
  - a first-person/3D view, object storage and autoscaling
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
  - Goal issues stay open during a stage. A stage's own issues are GitHub sub-issues of the goal issues they serve, and those are the ones closed within the stage. The delivered goal issues are closed in the after-stage steps; one that a stage delivers only in part stays open.
  - Attach a sub-issue with `gh api repos/HolyBarrel/MobEdgeCloud_Project/issues/<goal>/sub_issues -X POST -F sub_issue_id=<id>`, where `<id>` is the stage issue's `id` from the API, not its number.
  - When a stage plans, delivers or drops an entry, update the goal issue's status line and label.
  - Where a status differs from the lists above, the issue is newer.

## Decision history

These come from the design conversation. Don't re-propose a rejected option without new evidence.

- The idea started as an AR throwing simulator, with paper planes and stones considered. It became disc golf because a turn-based sport fits the throw-then-observe loop.
- Throwing and viewing are separate phases, because the phone can't be the controller and the viewfinder at the same time.
- Aiming uses a physical landmark, because the player can't look at a virtual target while throwing. This applies in virtual mode too.
- **Release is a physical button (volume-down), as the user proposed.** This replaced backend automatic release detection, which was rejected as ambiguous and harder to build.
- A flat, disc-like grip was rejected because a phone can't be held like a disc. Instead the player uses a comfortable grip and the app calibrates the neutral offset.
- Spin is approximated: from the profile first, with a wrist-gyroscope contribution possibly added later. Hyzer/anhyzer, direction and power matter more.
- The user wanted physics that grows incrementally toward a simplified advanced model; the stage list above sequences it. The user also leaned toward playback triggered by the viewing orientation, but the plan starts with manual playback and adds the orientation trigger as a refinement.
- Rejected for throw mechanics: GPS (it's only for weather and hole metadata), magnetometer or compass headings, and continuous ARCore tracking during the throw.
- Device identity uses an app-scoped identifier with real anonymous auth, not a hardware fingerprint. Raw sensor recording is a developer setting, off by default.
- The MVP is virtual-only, and AR is a later extension; the intro slides reportedly don't require AR. Courses are single-hole only.
- Brainstorm v3 (4 Dec 2026) added the driving range as the first usable mode, moved bank-responsive flight into Stage 3 and chose basket-relative aiming over a manually adjustable virtual heading, which is deferred. After a review the same day the user adopted: the feasibility gate before the calibration screens, an orientation-based fallback for direction, one flat hole as Stage 4, and further holes, obstacles, elevation, disc profiles and extra techniques in Stage 6.
- The project was first called Discscape, then renamed to **DiscLab**.
- MVVM was chosen over MVC, MVP, MVI and full Clean Architecture, and the backend is a layered modular monolith. Use the Strategy pattern only where implementations really differ; identical edge and cloud APIs just need a configurable endpoint.

## Development workflow

As the user described it (30 Nov 2026, updated 2 and 4 Dec 2026). The diagram is `docs/diagrams/dev-workflow.puml`.

- **Start of the project:** the user's ideas, then brainstorming them with ChatGPT, which produces very intuitive graphical showcases of the ideas.
- **Plan the stage:** Claude turns it into issues grouped into a milestone, and groups the issues into batches that each end in one phone session.
- **The loop, once per batch of issues:**
  1. **Implement, test on the emulator, commit and push:** Claude, one issue after the other, so each issue is saved to the remote repo early.
  2. **Publish the test build:** Claude, once the batch is pushed. The phone downloads the build from the `dev-build` pre-release.
  3. **Test the batch on the physical phone:** the user, in one session.
  4. **Fix or confirm.**
  5. **Commit, push and publish the fixes:** Claude.
- An issue stays open until the phone has confirmed it, even though its code is already committed.
- **After each stage:**
  1. **Impartial review:** at most two separate review agents with fresh context. They are read-only and bounded: one pass each and a capped list of findings. Between them they look for quick optimizations, check that the tests really verify the behaviour (negative tests included) and cross-check the intended features against the issues.
  2. **Evaluate the feedback:** Claude checks each finding against the code and creates GitHub issues only for those that are needed. The agents never write to GitHub.
  3. **Work the new issues** through the loop above.
  4. **Tag the version** once every check has passed in the app (rule 7), then close the goal issues that the stage delivered.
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
