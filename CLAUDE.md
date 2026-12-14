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
- **Stage 2 (Controller feasibility)** is done and released as **v0.2.0** (5 Dec 2026), through #44–#51 and #53 of the "Stage 2: Controller feasibility" milestone and pull request #52. The closed issues hold the per-issue verification details; "Stage 2 results" below keeps the figures an agent needs.
- **Stage 3 (Driving range)** is done and released as **v0.3.0** (7 Dec 2026), through #56–#58, #60–#65 and #68–#71 of the "Stage 3: Driving range" milestone and pull request #59, in three batches that each ended in a phone session. The closed issues hold the per-issue verification details; "Stage 3 results" below keeps what an agent needs.
- **v0.3.1** adds the app icon (`docs/images/disclab-icon.svg`, the developer's design, shown in the README), as the adaptive launcher icon and a short launch screen.
- **Stage 4 (Cloud)** is done and released as **v0.4.0** (13 Dec 2026), through #74, #75, #77–#79, #82 and #83 of the "Stage 4: Cloud" milestone and pull request #76, in two batches that each ended in a phone session. The closed issues hold the per-issue verification details; "Stage 4 results" below keeps what an agent needs.
- **Stage 5 (final stage)** is under way on `feature/stage5-final-stage`, planned in `brainstorming/brainstorm-v6.md` for the delivery on 18 Dec 2026, as the milestone "Stage 5: Final stage" tagged v0.5.0. Batch 1 is #86 (the Auto route), #87 (the two notifications) and #88 (the measured comparison); batch 2 is #89 (the wind in the throw API and the flight model) and #90 (the phone's regional wind); batch 3 is #91 (the flat hole), dropped first if time runs short. #92 is the submission. #94, a load balancer in front of Cloud Run in Terraform, is optional and done only if time allows; it is billable and applied only with the developer's approval.
- **Later, in no stage yet:**
  - #67, the design revision. It covers the release-speed card's size and look, the result sheet's details, the flight path's look, and where #66 goes. Design comes after the main components (the developer, 7 Dec 2026). One thing seen on the emulator: a flight far to one side is fitted by the canvas's width, which leaves most of its height empty.
  - #66, a live view of the disc's tilt and spin in the playback's upper right.
- Don't start a later stage unless asked. Implement one issue at a time, and only when asked.
- The backend is in `backend/`: the Python package `disclab` of pure functions, `backend/report.py`, and `backend/server.py`, which serves the throw API (`docs/throw-api.md`).
- Tests (JVM unless noted; the Python ones use `unittest`):
  - `CaptureMachineTest`: the throw button's rules and the tail phase.
  - `SampleBufferTest` and `SampleRouterTest`: the buffers, the cut 500 ms before the press, a press handled late, the pre-roll kept across gestures, the clears, stray events and delivery lags.
  - `KeyClockTest`, `RecordingBuilderTest` and `RecordingJsonTest`: key-time conversion, the sample window, missing sensors, the JSON round trip with and without a calibration, required fields, the format version and non-finite values.
  - `RecordingSummaryTest`: the figures shown on screen.
  - `RecordingStoreTest` and `BackupRulesTest`: the export file, the newest recording file, and `recordings/` and `evaluation/` excluded from backups.
  - `AimTest` and `GripTest`, on mock poses from `MockPoses`: the camera axis from known quaternions, the aim tracker's upright, steady, confirm and gap rules, the grip tracker's steady and confirm rules, the window sliding past old samples, the mean across sign-flipped quaternions, zero and non-finite quaternions ignored, the readout's sign, age and prompt, the disc's up axis and the screen's tilt. One quaternion with a known camera axis and disc-up axis is checked here and in `test_release.py`.
  - `MainViewModelTest`, with `MainDispatcherRule` and the mocks `FakeRecorder`, `FakeStore`, `FakeSettings`, `FakeThrowClient`, `FakeEdgeFinder`, `FakeHaptics`, `FakeNotifier`, `FakeEvaluationLog`, `FakeTokens`, `FakeSaveStore` and `MockSamples`:
    - Capture and calibration: key consumption, the timers, recorder calls, recordings, the export, the calibration steps and their loss, the volume-down confirm (only with the aim's preview), the calibration taken at the press, the readout, and the paths that must do nothing.
    - The Auto route: a confirmed edge PC used and the cloud otherwise (an edge PC that answers with another status, tier or version, or not at all), one fallback with the same bytes and a token after a failed connection or a timeout, counted, vibrated and saved once with the computing tier, no fallback after an answer of any status, forced routes that never switch, "Send again" to the tier tried last without a fallback, Auto without a cloud, the checks when Auto is chosen and on "Find PC" but not before a throw, the minute's re-check that waits for the started screen, and saves and reads through a confirmed edge PC. `FakeSettings` forces the edge route unless a test chooses another.
    - The notifications: the route notice when the edge PC is lost and the cloud computed a throw, and when it is back; none for a check alone, on the forced routes or with the switch off; one for saves that waited, none for an immediate save or with the switch off.
    - The measured comparison: a run that replays the last computed throw's bytes on both tiers in the schedule's order, with the token only to the cloud; a row for every request, timeouts, failed connections and 503 and 422 answers included, while the run goes on; each flight checked against the run's first; the after-idle request first and a stopped run keeping its rows; a run only with the export, a computed throw (captured or sent from a file), both tiers and no other run; nothing counted, saved, vibrated or notified and the throw on screen kept; live attempts and saves written while the export is on, a fallback linked to the attempt it repeats; and the reads of the session's saved throws through both paths in alternating order.
    - Sending: each throw once and only with an address, its timings, a late answer for an older throw, "Send again" after a timeout only, refused and unreadable answers, the newest export and the saved address. On the cloud route: the token sent to the cloud and none to the edge, one renewal after a 401, the route kept by "Send again", no cloud in the build, sign-ins that can't reach Firebase or are refused, and a 429, 502, 503 or 504 offering "Send again" whatever its body.
    - The search for the edge PC: at the start, its address saved, the address kept when none answers, one search at a time, a search that can't run.
    - The playback (opened only for a computed throw and not during a throw, closed back to the armed capture without a resend, Next throw arming the capture) and the settings (opened, saved and closed, not during a throw), with volume-down not a throw while either shows.
    - The session's statistics (a throw ID counted once, refused and failed throws left out, the frozen power mode) and the vibrations (once per recorded release and per computed result, none for a refused or cancelled throw or when switched off).
    - Saves: a computed capture saved once on the Edge route with a sign-in, a file-sent throw never saved, kept saves sent at the start (showing the sign-in) and on retry, and nothing saved without a store or a sign-in.
    - Saved throws: the list by the route in force with the sign-in and its round trip, one renewal after a 401, "Load again" only after a failed connection, a timeout or a 503, a saved throw played from its stored copy with its read time and nothing sent, saved or counted, Back to the list and Next throw closing both, a read that fails, and no list without a cloud or during a throw.
  - `CloudTest`: the cloud's configuration, Firebase Auth's sign-up, renewal and error answers, the renewal's body, a session printed without its tokens, the session file, and the `Authenticator`: a first sign-up kept, a fresh token reused, renewal near expiry and on request, only an ended session signing in anew, a temporary failure or another refusal keeping the session, a refused or unreachable sign-in, and a session that can't be kept staying in memory.
  - `SaveStoreTest`: the save files read back after a restart (oldest first, replaced, removed, unreadable ones left out, file names).
  - `SaveQueueTest`: a save kept before it is sent, 200 with the stored answer (any other 200 left pending), the pending cases (a failed connection, 429, 500, 502, 503, 504 with any body, a sign-in that can't be made, no server) with the saves after them shown as waiting, a pending save going again with the next save and on a tap, the oldest first and each throw once, 400/409/413 failing for good, one renewal after a 401, the route in force, kept saves counted at the start, and a save that can't be kept, and the saves that waited (pending, waiting behind one, kept from an earlier run) passed on once per delivery with their count, none for an immediate save or one that failed for good, and each PUT passed on with its answer or failure and its round trip.
  - `ResultsApiTest` and `SavedThrowsTest`: the save body (the answer verbatim, the fields, no release-to-result time, the modes), the URLs, an answer's description, the list's decoding (its order, another API version, missing fields), a saved throw read back from its save body (its answer, figures and power mode; another throw's, an unknown mode or route, or an uncomputed result refused), and a saved time in the local zone.
  - `ThrowApiTest`: the request body (the recording verbatim, alpha, the knots of each power mode, the range's launch, the throw ID as a JSON string), the answer's decoding (computed, a clipped throw's fields and their values when an answer lacks them, refused, for another throw or API version, outside the API, samples that are missing, short or out of order) the edge address's parsing and URLs, and an edge PC's health answer (version, tier, status, a page that isn't JSON).
  - `TrajectoryTest`: the disc's position between samples, at a sample, before the release and after the landing, and the path flown by a time.
  - `RangeViewTest`: the forward line up the middle, a left throw drawn to the left and a right one to the right, one scale in both directions, the flight and its margin on the canvas, at least 20 m ahead, the flight's area below a top inset with the scale unchanged where the width limits it, and the grid lines every 10 m.
  - `ReleaseOverlayTest`: the overlay's speed and caption from the app's string resources, the locale's decimal separator, km/h, and the mark of a clipped throw.
  - `RouteWatchTest`: the route notice's rules: the first known tier silent, a lost edge PC posted once the cloud computed a throw and only once, the edge PC back after cloud-only, and an edge PC that answers again before the cloud computed silent.
  - `ComparisonTest` and `EvaluationCsvTest`: a comparison run's order (the warm-ups outside the sample, 10 pairs alternating which tier goes first, the after-idle request first), the flight check (the tier and the timings left out, any position or release figure counted, the landing gap), the CSV's columns (none a location or a token), a row's fields, empty values, quoting, the decimal point in every locale, the file name in UTC, a route's figures (the requests outside the sample left out, the median of the answered ones), and `FileEvaluationLog`'s header and appends.
  - `RangeStatsTest` and `ResultFiguresTest`: the session's statistics (attempts, last and best per power mode, a throw ID once) and the result sheet's figures (left or right, hyzer or anhyzer and flat by sign, an angle that shows as zero, the amplification).
  - `HeightStyleTest`: the trail's colors (the ground, 10 m and above, each stop, the mix between stops, continuity, the lightness order of both scales), its width (narrowest at and below the release height, widest at the highest point) and its segments up to a playback time.
  - `SettingsStoreTest`: the edge address and the range's settings read back from a DataStore file, the address cleared, the defaults with the Auto route, each saved route kept, the notifications switch (on by default), unknown names, and an unreadable file counted as empty.
  - `MockFixtureTest`: the Python mock fixture decodes with `RecordingJson` and has the app's units, components, clocks and limits.
  - `MainActivityTest` (instrumented): arms capture, injects a volume-down press, checks the summary with its format version and the edge section, and exports the recording.
  - `EdgeFinderTest` (instrumented): `NsdEdgeFinder` finds the port of a `_disclab._tcp` service that the device announces itself.
  - `tools/test_inspect_recording.py`: the inspection script on the mock fixture and on broken copies of it.
  - `tools/test_make_sensor_diagram.py`: the diagram's steps end at the backend's release and flight, its curves pass through the figures at the release, a figure that differs from the backend's stops the script, and the diagram in the repo holds the figures that the script works out.
  - `tools/test_evaluate.py`: the app's columns, a file read with typed values, the nearest-rank p95, each tier's sample (median, p95, counts with failures, a tiny sample's values), the server times, the payload rate, the pairing within a file and run, the summary's tables, the written summary, plot and sanitized rows, and files that can't be read.
  - In `backend/tests/`:
    - `test_quality.py`: clipping (the accelerometer's counted, the gyroscope's unusable), the still window in the hold, in the pre-roll only when the hold has none, and across the press, the calmest window of a clipped throw that never rests (the calmest run, the latest of equals, before the strongest motion), the noise, and the report's exit codes and wording, on the mock fixture and on changed copies of it.
    - `test_release.py`: the quaternion helpers; the estimate on synthetic gestures with a known speed, peak speed, direction, launch angle, bank and heading, recovered within 0.2% and 0.1°; the effective release at alpha (its time, direction, bank and speed, a peak speed that doesn't depend on alpha, the alpha limits); a gyroscope clipped between the effective release and the key-up refused at alpha 0 and 0.25, and an accelerometer clipped there making a clipped throw, each with the same sample after the key-up as the control; a clipped throw's peak speed from its peak angular speed and its integration through the clipped samples as they are, and an unclipped throw's integrated peak speed; a swing that starts before the press recovered from the pre-roll; a clipped throw that never rests recovered from its calmest window with standard gravity; `report.py --alpha` and `--at-peak`; and the hand's turn rate about the disc's axis.
    - `test_throw_set.py`: a mock set's report (the values against the neutral throws across the half turn, each label's mean and spread, the recordings that are left out, the JSON file and the plot, the file names and figures at an alpha), with each estimated throw flown on the range (left lands left, right right, strong farther than neutral) and a throw too small to count not flown.
    - `test_gate.py`: the gate's metrics, its choice of quantities and its checks on made-up sets, and the sorting of a session's files into label folders.
    - `test_power.py`: the Enhanced knots (values, slopes, continuity, cap, the hold below 2 m/s and the too-small rule), other knots, and unusable knots.
    - `test_flight.py`: the ballistic flight against the closed form within 1 µm and 1 ns, a hop from the ground that lands within the first step, a launch that lands at once, the 20 ms samples and the landing, headings left and right, the tee offset and the refused launches. Lift and drag: without both the flight is the ballistic one, a flat disc stays on the forward line, opposite banks curve toward the lowered edge as mirror images, a bank curves the disc off its launch heading, drag alone shortens and lift lengthens a flight, less drag glides better, faster flies farther, the flight is repeatable and ends at the first ground contact, the disc's normal, and the best glide of 2.96 at 6.7°. Turn and fade: without a pitching moment the spin changes nothing, a flat right-handed backhand turns right early and fades left late, a faster throw turns more, more spin flies straighter, the opposite spin mirrors the flight, and the normal stays a unit vector.
    - `test_throw.py`: a throw's release against its calibration at alpha, each kind of rejection, its launch heading, position and the disc's angles, the angle mapping (the scales, limits and continuity), the disc's spin from the hand's turn (the factor, the limits, the default direction, and the spin reaching the launch), and a clipped throw counted with its power from its turn rate.
    - `test_mock_throw.py`: the mock throw's recording is valid and calibrated, and is computed with its speed, direction, launch angle and bank.
    - `test_cloud.py`: Firebase tokens signed with a test key (valid, expired, another audience, issuer or key, no user, malformed), the certificates kept for their max-age, certificates that can't be fetched or read (503, not 401), every route but the health route refused without a token on the cloud tier (the API description included), the health route without a token, a computed throw with `tier: cloud`, the edge tier without a token and with its API description open, the request log's fields and JSON format, and the start options.
    - `test_results.py`: the result routes on the cloud tier with an in-memory store (stored once, the same bytes again unchanged, other bytes 409, 11 malformed bodies 400, a null release-to-result time, the 413 limit, no token 401, the read-back byte for byte, 404 for another user, a second user's save under the same throw ID kept apart, the list's order, summary fields and limits, an unreachable store 503, the log's `storeMs`); the bad bodies of another throw's result, a boolean version, an infinite or huge distance and UTF-16, and limits such as `²` or 5000 digits; the edge tier passing the routes on to a mock cloud on this computer (the token, body and query, the path encoded as received, the cloud's 401, 404 and 409 relayed with their bodies, 503 without a cloud address, 502, 504, 413 on the PC, nothing kept); and `FirestoreResultStore` against a mock HTTP client (the create with its document ID and fields, 409 as an existing result, the read, the ordered query, errors, an error page that isn't JSON) and, in a fresh process without the developer's sign-in, with google-auth's default credentials from a mock Cloud Run metadata server, whose token reaches a mock Firestore.
    - `test_server.py` (FastAPI's test client): a computed answer (its release, flight, samples and durations, left and right landings, the forward heading as a rotation of the flight, repeatability, the tee and release height, the tier, the rounding, the identity as knots), each 422 kind, also a gyroscope clipped before the key-up, oversized numbers and a zero rotation, a clipped throw and a swing from before the press computed, the 400 cases (format, the angle mapping's scales and limits, range, types, knots, throw ID and its length, non-finite numbers, bad and deeply nested JSON, the throw ID kept), a recording JSON can't hold refused and not saved with `--save`, the 413 limit, also for a chunked body, which is read only until it passes the limit (checked at the ASGI level), the phone addresses from the interfaces, also where the hostname resolves to loopback, and the mDNS announcement's name, host, address, port and TXT record.
- Known test gaps:
  - `MainActivity`'s key, lifecycle and focus wiring has no automated test that fails when it breaks; it's checked by hand. `MainActivityTest` checks the labels on screen, not their values.
  - The aim and grip screens (camera preview, permission, crosshair, confirm) have no automated test; they're checked by hand on the emulator.
  - The emulator's game rotation vector doesn't follow `adb emu sensor set gyroscope`, so the readout's sign is tested on the JVM and on the phone only.
  - `OkHttpThrowClient`, the "Connection" section, the local network permission, `PlaybackScreen`'s drawing and animation, the result sheet's gestures, `SettingsScreen`, `SavedThrowsScreen`, `VibratorHaptics`, `AndroidNotifier`, the notifications notice and the measured comparison's section have no automated test; they're checked by hand on the emulator, the vibrations in `adb shell dumpsys vibrator_manager` and the notifications in `adb shell dumpsys notification --noredact`.
  - The emulator's network carries no multicast, so finding the PC's mDNS announcement is checked on the phone only, and so is `NsdEdgeFinder`'s resolve path for API 33 and lower.
  - The app has run only on API 37 (the emulator) and Android 10 (the phone), both with all three sensors. Android 8.0–9 (API 26–28), which `minSdk` allows, and devices without a gyroscope are untested.

## Sources of truth

When sources conflict, higher entries win:

1. The developer's latest instructions.
2. `brainstorming/brainstorm-v6.md` is the current incremental plan (v6, 14 Dec 2026), for the final Stage 5. Read its relevant section before starting a batch.
3. This file, which digests the brainstorm files plus the decision history from the original ChatGPT design conversation.

`brainstorming/brainstorm-v5.md` (7 Dec 2026), the plan of Stage 4, `brainstorming/brainstorm-v4.md` (5 Dec 2026), the design record of Stages 0–3, `brainstorming/brainstorm-v3.md` (4 Dec 2026) and `brainstorming/brainstorm-v2.md` (26 Nov 2026) are kept as earlier plans. The original `brainstorm.md` (v1) and the course slides (`01_INTRODUCTION_27.pdf`) are referenced by the brainstorm files but are **not** in this repo.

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
| Set up Python for the tools and the backend (once) | `python -m venv tools/.venv`, then `tools/.venv/Scripts/python -m pip install -r tools/requirements.txt -r backend/requirements.txt -r backend/requirements-cloud.txt` |
| Inspect recordings on the PC | `tools/.venv/Scripts/python tools/inspect_recording.py recordings/*.json` validates each file, prints a summary and saves a PNG plot next to it. `--no-plot` needs no matplotlib |
| Summarize the measured comparison | Copy `Android/data/sapienz.allison.disclab/files/evaluation/` from the phone to `evaluation/` in the repo root, which git ignores (or `adb pull /sdcard/Android/data/sapienz.allison.disclab/files/evaluation .`), then `tools/.venv/Scripts/python tools/evaluate.py evaluation/*.csv` prints the tables and writes `evaluation-summary.md` and `evaluation-pairs.png` beside the first file (`--out DIR`, `--no-plot`). `--sanitized FILE.csv` writes the rows without their throw IDs. `docs/evaluation.md` holds the protocol |
| Python tests | `tools/.venv/Scripts/python tools/test_inspect_recording.py`, `tools/.venv/Scripts/python tools/test_make_sensor_diagram.py`, `tools/.venv/Scripts/python tools/test_evaluate.py` and `tools/.venv/Scripts/python -m unittest discover -s backend` |
| Draw the sensor-to-formula diagram again | `tools/.venv/Scripts/python tools/make_sensor_diagram.py` writes `docs/diagrams/sensor-to-formula.svg`; a path that ends in `.png` gives a PNG to look at. Run it whenever the estimate, the knots, the angle mapping or the flight model changes: its test fails while the diagram in the repo holds older figures |
| Check recordings with the backend | `tools/.venv/Scripts/python backend/report.py recordings/*.json` prints each recording's clipping figures, still window, noise and estimated release. The exit code is 1 when a recording is invalid, unusable or can't be estimated |
| Report a labeled set | `tools/.venv/Scripts/python backend/report.py recordings/<set>`, where the set's folder has one subfolder per label, such as `neutral`, `left` and `strong`. It prints each throw and each label's mean and spread, and writes `report.json` and `report.png` into the folder. `--no-plot` skips the plot, and `--gate` adds the feasibility gate's checks. `--alpha A` estimates every throw at the effective release A and writes `report-alpha-A.json` and `.png`; `--at-peak` is `--alpha 0` and writes `report-peak.json` and `.png`. Recordings with a calibration also get their direction against the aim and bank against the grip. Each throw's flight (`distanceM`, `landingYM`) is the app's only at the app's alpha 0, so with `--at-peak` |
| Run the throw API on the PC | `tools/.venv/Scripts/python backend/server.py` listens on port 8000 on every interface (`--host`, `--port`), prints the addresses the phone can use and announces itself over mDNS on the interface of each of them, which lets the app find it (`--no-announce` turns that off). `--save recordings/<set>` keeps every recording it receives, refused ones included, for `report.py`. Windows asks to let Python through the firewall the first time; allowing it on private networks covers the port and mDNS. Each throw logs one line with its distance, sideways landing, direction, bank, launch angle, peak speed, durations and sizes. `http://<address>/openapi.json` checks from the phone's browser that the PC is reachable |
| Deploy and check the cloud tier | `docs/cloud-setup.md`: Terraform in `infra/` (state and `terraform.tfvars` git-ignored), the image built by Cloud Build, the service applied with the commit's `image_tag` in the git-ignored `infra/terraform.tfvars`, which every later apply keeps (a plan that destroys `disclab-api` means the tag is missing). `tools/.venv/Scripts/python backend/cloud_smoke.py <URL>` signs in a new anonymous user (the key from `local.properties`), renews its token with the app's body, and checks health, a 401 without a token and a computed throw with the renewed token; it also checks `server.py --tier cloud --firebase-project <project> --port 8001` on the PC. In this desktop app's shells, gcloud is `%LOCALAPPDATA%\Google\Cloud SDK\google-cloud-sdk\bin\gcloud.cmd` and Terraform is in `%LOCALAPPDATA%\Microsoft\WinGet\Packages\Hashicorp.Terraform_*` until a new shell picks up `PATH` |
| Send a mock throw from the emulator | `tools/.venv/Scripts/python backend/mock_throw.py <file>` writes a calibrated mock recording (`--speed`, `--direction`, `--launch-angle`, `--bank`; `--turn-rate -12 --clip 30` makes it a clipped throw), and `MSYS_NO_PATHCONV=1 adb push <file> /sdcard/Android/data/sapienz.allison.disclab/files/recordings/` copies it to the emulator. The folder must be the app's: export a recording once to create it, because a folder that `adb` creates belongs to the shell and the app can't list it. `adb shell touch <file on the device>` makes the copy the newest file. With the throw API running and `10.0.2.2:8000` saved as the edge address, "Send newest export" sends it. The emulator's network adds about 0.5 s to each round trip; the same request takes 15 ms from the PC itself |
| Sort a capture session into labels | `tools/.venv/Scripts/python backend/label_set.py recordings/<set>` moves the session's 14 files into label folders by their order in time, following `docs/capture-protocol.md`. It moves nothing for another number of files. A calibrated set of 10 throws takes `--labels neutral,left,right,hyzer,anhyzer` |

- `connectedAndroidTest` **uninstalls the app** when it finishes, and with it the exported recordings. Pull them first, and run `installDebug` again before launching by hand.
- In Git Bash, put `MSYS_NO_PATHCONV=1` in front of `adb` commands with device paths such as `/sdcard/…`.
- Emulator scripting:
  - Wait for the app's first frame (`am start -W`) before injecting keys. A key sent before the window has focus ends in an ANR.
  - Injected holds come out 0.2–0.7 s longer than `--duration`, and about 1 s longer while the app's main thread is busy after a throw.
  - The first volume press outside an armed capture only opens the volume panel.
  - A system "isn't responding" dialog after a cold boot takes the window focus, so `MainActivityTest` fails; rerun it once the dialog is gone. `adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS` closes it. While it shows, taps don't reach the app, and `uiautomator dump` fails with "null root node" and leaves an older `/sdcard/ui.xml` in place, so delete that file before a dump.
  - A headless emulator stays slow for about ten minutes after a cold boot: the app can take 25 s to start and a tap a few seconds to show, so wait for a text to appear before the next step.
  - `adb shell uiautomator dump /sdcard/ui.xml`, then `adb exec-out cat /sdcard/ui.xml`, reads the screen's texts and bounds. Nodes below the visible area aren't in it, so scroll first. The dump can stall the app's main thread for a moment, and it comes back empty over the camera permission dialog.
  - The AVD's back camera is a virtual scene, which shows black when the emulator runs headless. Start it with `-camera-back emulated` for a moving test pattern.
  - Until the emulator is unlocked after a boot, the shell can't reach `/sdcard`; `adb shell wm dismiss-keyguard` unlocks it.
- Lint: 0 errors and 18 warnings: unused template colors, a redundant activity label, and newer versions available, including the pinned `kotlinx-coroutines-test`, `kotlinx-serialization-json` and CameraX. They're left alone under the no-migration rule.
- The SDK is at `%LOCALAPPDATA%\Android\Sdk`; `emulator` and `adb` (in `platform-tools`) aren't on `PATH`. `JAVA_HOME` points at Android Studio's bundled JBR (JDK 25), which matches `gradle/gradle-daemon-jvm.properties`.
- In a Claude desktop app session, `TEMP` is an 8.3 short path (`C:\Users\TESTAD~1\...`), where Java can't open its internal Unix-domain sockets, so Gradle fails with "Unable to establish loopback connection", and `JAVA_HOME` is a Temurin JDK in `~/.jdks`, on which two `SettingsStoreTest` cases fail to replace the DataStore file. There, run Gradle with `JAVA_HOME` set to `C:\Program Files\Android\Android Studio\jbr` and `JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=C:/Users/TestAdmin/.gradle/uds`. Gradle can also pick a newer Java 25 JRE that VS Code's Java extension installs (`~/.vscode/extensions/redhat.java-*/jre`), which has no `jlink`, so AGP fails with "jlink executable … does not exist"; after `./gradlew --stop`, add `-Porg.gradle.java.installations.auto-detect=false "-Porg.gradle.java.installations.paths=C:/Program Files/Android/Android Studio/jbr"`.

## Continuous integration

- `.github/workflows/ci.yml` runs on GitHub Actions for every push to `main`, `feature/**` and `setup/**`, and for pull requests into `main`.
  - **Android job:** JDK 25 (Temurin), then `./gradlew test lint assembleDebug`, with the debug APK and the test and lint reports uploaded as artifacts. About 3.5 minutes.
  - **Python job:** Python 3.14 with `tools/requirements.txt`, `backend/requirements.txt` and `backend/requirements-cloud.txt`, then the backend tests, the inspection script's tests, the inspection script on the mock fixture, the diagram's tests and the evaluation script's tests, and `test_results.py` and `test_cloud.py` again in a fresh environment with only `backend/requirements.txt` and `backend/requirements-cloud.txt`, as the image has them. About 50 seconds.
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
  - DataStore Preferences is 1.3.0, which needs kotlinx-coroutines 1.9.0, as Lifecycle does.
  - OkHttp is 5.5.1, the newest release whose dependencies (Okio 3.18, androidx.annotation 1.10, androidx.startup 1.2) need no Kotlin newer than 2.2.
  - Core SplashScreen is 1.2.0 (`androidx.core:core-splashscreen`), whose Kotlin standard library (2.0.21) is older than the project's Kotlin.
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
- Each full-screen composable sits in a `Surface` or a `Scaffold`, which gives its text the theme's color. A screen that draws its own background leaves plain text black, which the developer's phone, set to a dark theme, can't show.
- **App icon and launch screen:** the adaptive icon is vector drawables only (`drawable/ic_launcher_foreground.xml`, `ic_launcher_background.xml` and `ic_launcher_monochrome.xml`), which `mipmap-anydpi` serves to every density. `MainActivity` runs `installSplashScreen()` before `super.onCreate`, under `Theme.DiscLab.Starting`, which shows the disc on `splash_background` until the first frame and then switches to `Theme.DiscLab`, also on Android 10.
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
- The phone reaches the PC over plain HTTP on the local network. The app needs a cleartext exception for it (Android blocks cleartext HTTP from API 28), the PC's firewall must allow the port, and a network that isolates its clients needs a phone hotspot or a private router. On API 37, an app that targets it also needs the runtime permission `ACCESS_LOCAL_NETWORK` (the NEARBY_DEVICES group) to reach the local network; without it, connections time out.
- The cloud stack is Google Cloud with Firebase, confirmed by the developer on 4 Dec 2026: Cloud Run, Firebase Anonymous Auth and Firestore.
- The developer's decisions for the cloud, of 7 Dec 2026 (brainstorm-v5 §3.1):
  - The region is Milan (`europe-west8`), and the budget is the course's credit of 50 USD on the developer's Google Cloud account. The project is `disclabproject`, with Firebase's anonymous sign-in switched on and the monthly budget alert "DiscLab 50 USD".
  - The phone signs in through Firebase Auth's REST API, not the Android SDK.
  - Saves through the PC carry the sign-in token over plain HTTP on a private network. This is a stated limit, and TLS on the PC is later hardening.
  - A saved result holds the computed answer with its mode, tier and timings, never the raw recording, the calibration or a device identifier.
  - The cloud's address and Firebase's key are built into the test build from the git-ignored `local.properties`, and neither goes into git.
- **Get approval before provisioning anything billable.**

### Routing, idempotency and persistence

- The Route setting offers **Auto** (prefer the edge, fall back to the cloud), the default, and the forced **Edge PC** and **Cloud**.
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
- Two notifications, and the developer wants only a few: a change of the available route between the edge and cloud-only (not every reachability check), and a save that waited on the phone being saved in the cloud later. The tier that computed a throw is shown with its result.

## Domain rules

### Controller and calibration

- Pressing volume-down starts capture, and releasing it is the authoritative release. Repeated key events are ignored, interrupted gestures are cancelled, and the key is consumed only while capture is armed; elsewhere volume works normally. Add an alternative button only if the phone needs one; so far the developer found volume-down responsive.
- `capture/CaptureMachine.kt` is one pure transition function over sealed, immutable states, with no class per state.
  - Phases: **Idle** (capture off) ↔ **Ready** (armed by the on-screen control) → **Recording** (volume-down held) → **Finalizing** (released, while the tail is recorded). A throw ends as **Captured**(press, release) or **Cancelled**(reason); the phase then returns to Ready, and the outcome stays visible.
  - In Ready, the first `ACTION_DOWN` (`repeatCount == 0`) starts recording. Repeats and any press while recording or finalizing are ignored, so only one throw is ever active.
  - `ACTION_UP` is the release, except that `FLAG_CANCELED` or a key-up more than 5 s after the press ("held too long") cancels. A ViewModel timer also cancels at 5 s if no key-up arrives.
  - The Activity pausing or the window losing focus also cancels, and the reason shown is whichever signal arrives first. Home and screen-off usually show "key press cancelled by the system", because Android sends a canceled key-up before `onPause`.
  - On the developer's phone, pulling down the notification shade during a hold doesn't cancel the throw. The developer treats it as an edge case and left it as is.
  - Volume-down is consumed in every phase but Idle (`consumesThrowKey`), in `MainActivity.onKeyDown`/`onKeyUp`, except while the settings, the playback or the saved throws list show. Don't override `dispatchKeyEvent`: androidx's `ComponentActivity` marks it library-internal, and lint fails with `RestrictedApi`.
  - Disarming is ignored while recording or finalizing. While capture is armed, the screen stays on and the orientation is locked, so a timeout or a rotation can't cancel a throw.
  - Key times are `KeyEvent.getEventTime()` values: whole milliseconds in the `SystemClock.uptimeMillis()` base. On the developer's phone, Android holds a volume-down key-down about 150 ms before dispatching it, for the screenshot chord; key-ups aren't held.
- **Grip:** any comfortable, secure grip. The screen doesn't need to match the disc plane. A captured **neutral grip offset** maps phone orientation to disc orientation, one per technique and kept for the session only.
- **Aim:** a camera preview with a crosshair takes the direction of a stationary physical landmark, such as a door or tree, as "forward": toward the basket in disc golf, and the fixed forward direction on the driving range.
  - `virtual launch heading = heading from the lie to the basket + physical release deviation`. After each accepted throw the same physical direction maps to the line from the new lie to the basket, and the player doesn't aim again.
  - No AR tracking and no stored image; the camera closes after the calibration.
  - The landmark's distance doesn't enter the mapping, but a near landmark adds parallax, because the phone aims from in front of the face and is released to the side. Recommend a landmark as far away as the space allows, and throwing from where the aim was taken.
  - Calibration only defines a coordinate frame. It must never snap the flight toward the landmark or the basket.
- Track relative orientation from the aiming pose to the throwing grip. Recalibrate when the sensor session restarts or the reference is lost. The game rotation vector drifts and the app can't detect it, so the app shows the time since the aim was taken and asks for a new one after a time set from the measured drift rate.
- **Calibration:** two steps, the aim and then the grip, in the `calibration` package.
  - `Steadiness.kt` is shared and pure. `SampleWindow` keeps the samples of the last 400 ms, and a gap of more than 1 s between samples restarts it. A confirm takes the mean pose of the newest steady window, up to 500 ms after it, so the jolt of a tap or a key press doesn't lose the pose. `CalibrationStep` is the open step's kind, number, `StepStatus` and whether a confirm would take the pose. The trackers skip a rotation sample whose quaternion is zero or not finite (`isUsable`).
  - `Aim.kt` is pure. `CameraAxis.of` rotates the back camera's axis, device −z, by the game rotation vector's quaternion: the heading is in degrees in [−180, 180), counter-clockwise seen from above from the frame's x axis, as in the backend, and the elevation is the angle above the horizontal. `AimTracker` takes the aim when the camera axis is within 30° of the horizontal (upright) and every heading of the window lies within 1.5° of the newest (steady).
  - `Grip.kt` is pure. `GripTracker` takes the grip when the disc's up axis in device axes, the frame's z axis turned back by the orientation, stays within 2° of the newest. `GripReference` keeps the mean orientation quaternion; its `discUp` is what the backend's bank needs, and `screenTiltDeg` is the angle between the screen's plane and the disc's plane.
  - `AimReadout` compares the camera axis with the aim: the heading difference, positive to the left, or none when the phone isn't upright, and the aim's age. It asks for a new aim at 2.5 minutes (`REFRESH_NS`), which keeps the drift measured on the developer's phone near the plan's 5°.
  - `MainViewModel`: `onCalibrate` clears the calibration and opens the aim step of two; `onAimAgain` opens one aim step and keeps the grip; `onStepConfirm` and `onStepCancel` act on the open step, and a cancel keeps the poses taken so far; `onFrame` passes `MotionRecorder.latestRotation()` to the open step and publishes the readout at most every 100 ms. Calibrating disarms a ready capture and does nothing while recording or finalizing.
  - `onCalibrationKey`: the first key-down of a volume-down press confirms the open step (the aim step only while `AimScreen` reports its preview through `onAimPreviewChange`), and that press's repeats and key-up are consumed, so the press can't also confirm the next step. `MainActivity` offers volume-down to the calibration before the throw button.
  - `onScreenStopped` clears the aim and the grip, because a new sensor session has a new heading frame. An open calibration restarts at its aim step; otherwise `calibrationLost` makes the main screen say that the calibration was cleared.
  - `MainActivity` shows `AimScreen` or `GripScreen` while a step is open, and calls `onFrame` once per frame while a step is open or an aim is set. It locks portrait and keeps the screen on while calibrating and while calibrated, because a rotation recreates the Activity and a screen timeout stops it, and either stops the sensors.
  - `AimScreen.kt`: the preview is camera-compose's `CameraXViewfinder` in the embedded mode (the SurfaceView mode shows black on the headless emulator), centered and cropped, so the crosshair at its center lies on the camera axis. It binds only the `Preview` use case and unbinds it when the screen closes, which closes the camera. The camera permission is asked when the step opens, and a grant in the settings is picked up on resume. The status and Confirm show only with a preview. `GripScreen.kt` shows a flat disc as a guide, and `StepParts.kt` holds the bars that both steps share.
  - Each recording holds the calibration in effect at the press (format version 2): the aim's heading, elevation and time and the grip's quaternion and time, each null when that step wasn't taken.
- **Haptics:** `haptics/Haptics.kt`. `MainViewModel` calls `releaseRecorded` once a captured throw's recording is built, after its tail, so the vibration isn't in the samples, and `resultReady` when the throw sent last is computed. `VibratorHaptics` plays one 40 ms pulse for the release and two 40 ms pulses 90 ms apart for the result, on the default vibrator (`VibratorManager` from API 31), and nothing without one. The haptics setting switches both off. The manifest has VIBRATE.
- **Notifications** (`notices/`): `RouteWatch.after` (pure) turns the Auto route's events (the edge PC answered, couldn't be reached, the cloud computed a throw) into notices: the first known tier posts nothing, the edge PC counts as lost only once the cloud then computed a throw (`EDGE_LOST`), and an edge PC that answers again after cloud-only posts `EDGE_BACK`; on a forced route it forgets what it knew. `SaveQueue` counts the throws whose saves waited (left pending, or kept from an earlier run) and passes the number saved to `onWaitingSaved` once per delivery, each throw once. `MainViewModel` posts both through `Notifier` while the `notifications` setting is on. `AndroidNotifier` posts on the channels `route` and `saves` (IDs 1 and 2, each replacing the last), with `drawable/ic_notification.xml` and a tap that opens the app, and nothing without the permission or with the app's notifications off. From Android 13 the permission (POST_NOTIFICATIONS) is asked when the switch is turned on, and the main screen offers "Allow notifications" and "Open settings" while the switch is on and Android doesn't allow them. No background work: notifications come only while the app runs.

### Sensor recording

- `capture/SensorRecorder.kt` implements the pure `MotionRecorder` interface. `MainViewModel` owns it, created in `MainActivity` through a `viewModelFactory` on the application context, so the samples survive rotation.
- `capture/SampleRouter.kt` (pure) holds the buffering: the pre-roll rings, the gesture logs, the stray-event count and the delivery lags. `SensorRecorder` keeps the sensor registration, the `HandlerThread` and the lock.
- Streams: `TYPE_ACCELEROMETER` (m/s², gravity included), `TYPE_GYROSCOPE` (rad/s) and `TYPE_GAME_ROTATION_VECTOR` (quaternion x, y, z, w), in device axes and natural orientation. A missing sensor is listed as missing, and the others still record.
- Requested period: 5000 µs (200 Hz), the cap for apps targeting Android 12+ without `HIGH_SAMPLING_RATE_SENSORS`. Listeners are registered in `onStart` and unregistered in `onStop`.
- Between throws each stream fills a pre-roll ring, which holds 1 s at up to 500 Hz: the pre-roll plus 500 ms for a press that is handled late. On the press, the ring's samples from 500 ms before the press's event time (on the sensor clock) move into the gesture log, which takes everything up to the end of the tail. The log holds that second, the 5 s maximum hold, the tail and a 500 ms margin, and counts drops. When a gesture finishes or is discarded, the log's newest samples go back into the ring, so a quick re-press keeps its pre-roll.
- `finishGesture()` returns `StreamSamples`: copies of the timestamps and values, the drop count, and the mean and max delivery lag (`elapsedRealtimeNanos()` at delivery minus `SensorEvent.timestamp`, over the samples delivered after the press was handled). `eventsWhileStopped` counts events sampled after `stop()` returned; it must stay 0.
- The emulator delivers 100 Hz on all three streams. After each throw its main thread is busy for about 1 s, building the recording and its JSON.
- **The developer's phone** is a Huawei P20 Pro (`HUAWEI CLT-L29`) running Android 10 (SDK 29):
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

- The capture screen is the diagnostics view: the phase and the arm control, the last throw, the recording summary and the sensor panel.
- `RecordingSummary.of` (pure) computes every figure of the recording and of each stream (rates, the pre-roll and tail covered, gaps, the delivery lag, whether the press and the release lie inside every stream), and only the summary reaches UI state, never samples.
- Figures use the phone's locale, so the developer's phone shows a decimal comma. The JSON always uses a decimal point.

### Developer export

- The "Developer export" switch is off at every app start: the flag lives in `MainUiState` and isn't saved. While it's on, "Export last recording" writes the kept JSON text on `Dispatchers.IO`.
- The status line belongs to the recording on screen. It's cleared when a new throw replaces the recording or a throw is cancelled, and an export that ends after its recording is gone shows no result.
- `FileRecordingStore` writes into `getExternalFilesDir(null)/recordings/`, which needs no permission, and touches storage only on the first save. File name: `throw-<creation time>-<first 8 characters of the ID>.json`; exporting the same recording again replaces its file.
- Recordings are left out of Android's backup: `res/xml/backup_rules.xml` (Auto Backup on Android 11 and lower, so the developer's phone) and `res/xml/data_extraction_rules.xml` (cloud backup and device transfer on Android 12+) exclude `recordings/` in the `external` domain.
- Copied recordings go to `recordings/` in the repo root, which `.gitignore` excludes: the repo is public and captures stay private.

### Edge client

- `network/ThrowApi.kt` is pure. `ThrowApi.requestBody` copies the recording's JSON text verbatim into a request with alpha 0 (`ALPHA`), the angle mapping (`LAUNCH_SCALE` 0.4, `LAUNCH_LIMITS_DEG` −5° to 20°, `BANK_SCALE` 0.5), the knots of the power mode (`PowerMode`: Enhanced, or Realistic's identity (0, 0) and (50, 50)), the tee at the origin, forward heading 0 and a 1 m release height. `ThrowApi.decode` reads an answer, ignoring unknown fields, as computed, refused (an error answer of any status) or unreadable: an answer for another throw ID or API version, or one whose `flight.samples` (`FlightSample`s) are empty, not four numbers each or out of time order. `EdgeAddress.parse` takes `host` or `host:port`, with port 8000 by default.
- `NsdEdgeFinder` (`network/EdgeFinder.kt`) browses with `NsdManager` for `_disclab._tcp` for at most 5 s and resolves the first service found to its first IPv4 address and port: with `resolveService` up to API 33, and with a service info callback from API 34. The discovery and the callback are stopped when the search ends, and a Wi-Fi multicast lock is held while it runs. `MainViewModel` searches once when it's created and on "Find PC", one search at a time, and a PC found replaces the saved address. `SearchState` goes from `Searching` to `Found`, `NotFound` or `Failed`.
- `network/Cloud.kt`: `Route` (Auto, Edge or Cloud), `CloudConfig` (the build's `BuildConfig.CLOUD_URL` and `FIREBASE_API_KEY`, from `disclab.cloudUrl` and `disclab.firebaseApiKey` in the git-ignored `local.properties`; a blank one leaves the build without a cloud), Firebase Auth's REST calls (`accounts:signUp`, and the renewal at `securetoken.googleapis.com/v1/token`, both JSON), `AuthSession` and `FileSessionStore` (`noBackupFilesDir/firebase-session.json`, so backups leave it out; a save syncs a file beside it to the disk and renames it over the old one). `Authenticator` (a `TokenSource`) signs in anonymously at the first need, renews the ID token 5 min before it expires or on request, and signs in anew only when Firebase refuses the renewal because the session has ended (400 with `INVALID_REFRESH_TOKEN`, `TOKEN_EXPIRED` or `USER_NOT_FOUND`); any other failed renewal keeps the session. A 429 or 5xx from Firebase is `SignInUnavailable`, an `IOException`, so the throw fails with "Send again". A session it can't write stays in memory.
- Sending (`MainViewModel`): each captured throw is sent as soon as its recording is built, by the route in force, as a frozen request (`FrozenThrow`: the throw ID, the body's bytes, the key-up time, the power mode and the route). The edge route needs the saved address and sends no token; the cloud route needs a cloud in the build and sends `Authorization: Bearer <ID token>`. A route without a destination sends nothing.
  - **Auto** (`Route.AUTO`): a throw goes to the edge PC while it is confirmed, else to the cloud, and in a build without a cloud to an unconfirmed edge PC (`firstRoute`). The edge attempt goes through `autoEdgeClient` (`OkHttpThrowClient.forAutoEdge()`: 1 s to connect, 3 s per call). A failed connection or a timeout there marks the PC as not answering and sends the same frozen request to the cloud once (`SendState.Computed.fellBack`); an answer of any status, a refusal or a cancellation ends the throw. The result shows the tier that computed it, and "after the edge PC didn't answer" after a fallback.
  - **The edge's status** (`MainUiState.edge`, `EdgeStatus`: Unknown, Answering or NotAnswering, with its address and time): confirmed when `GET /v1/health` answers 200 with `apiVersion` 1 and `tier` `edge` (`ThrowApi.isEdgeHealth`), and set by every edge attempt. On Auto it's checked after the search at the start and on "Find PC", when Auto is chosen and when an address is saved; never before a throw. After the PC stopped answering it's checked again every minute (`EDGE_RECHECK_MS`) while the route is Auto and the screen is started (`onScreenStarted`): first the saved address, then a search and the address it finds.
  - `SendState` goes from `Sending` to `Computed`, `Refused` or `Failed`. A new send cancels a pending one, and an answer is published only while its request is the one sent last. A computed throw's lines say when it was clipped, with its turn rate, and when the phone rested before the press only or never, and the result details show the tier ("Computed on").
  - A 401 renews the token once and repeats the request on the same route.
  - "Send again" resends the same bytes to the tier tried last, without a fallback (on the edge, to the current address), only when `SendState.Failed.canSendAgain`: after a failed connection, a timeout, a sign-in that can't reach Firebase, or a 429, 502, 503 or 504 whatever the answer's body (Cloud Run's front end answers these in plain text or HTML). A refused answer, another unreadable answer and a refused sign-in are never resent.
  - Timings: the round trip is `elapsedRealtimeNanos()` around the request, read on the main thread, and leaves out the sign-in. Release-to-result is `elapsedRealtimeNanos()` at the result minus the recording's `releaseTimeNs`, shown only for a fresh capture. The sizes are those of the request's and the answer's bodies in bytes.
  - "Send newest export" (with the developer switch on) reads the newest `.json` file in `recordings/` by modification time, checks it with `RecordingJson.decode` and sends its text verbatim like a fresh throw, without a release-to-result time. Each tap sends the file again.
- **Saves** (`saves/`, `network/ResultsApi.kt`): each fresh capture's computed answer (not a throw sent from a file, not a replay) becomes a save body (`ResultsApi.saveBody`: the throw ID, the session's ID made at each app start, `mode` `range`, the power mode and route in lower case, the phone's figures, and the answer's text verbatim as `result`). `SaveQueue` keeps it in `FileSaveStore` (`noBackupFilesDir/pending-saves/<throwId>.json`, each file synced before it replaces the old one) before sending it with `PUT /v1/results/{throwId}` to the server of the route in force (the saved edge address or the build's cloud; on Auto the edge PC while it is confirmed, else the cloud), always with the sign-in token, so the Edge route signs in too; a 401 renews once. It delivers the kept saves one at a time, the oldest first, each throw ID once per run, when the app starts, with each new save and on "Retry saves". A 200 with the server's stored answer for that throw removes the file (any other 200, such as a captive portal's page, leaves it pending); a 400, 409 or 413 marks it failed for good (kept with its reason, never resent); anything else, a failed connection, a timeout, a sign-in that can't be made or no server leaves it pending and ends the run, and the saves after it show as waiting. Without a cloud in the build nothing is saved. `MainUiState.saves` (`SaveSummary`) holds each throw's `SaveState` (Saving, Saved with the PUT's round trip, Pending, Failed) and the pending and failed counts, which the main screen and the result sheet show. `ThrowClient.send` takes the method (POST, PUT, GET) and an optional body.
- **Saved throws** (`saves/SavedThrowsScreen.kt`, `saves/SavedThrows.kt`): "Saved throws" on the main screen (`onSavedOpen`, only in a build with a cloud and not during a throw) reads `GET /v1/results?limit=20` (`ResultsApi.listUrl`, `decodeList`) by the route in force with the sign-in token (a 401 renews once), and lists the results newest first, with their times in the phone's zone (`savedWhen`) and the list's round trip. A failure shows its reason, with "Load again" after a failed connection, a timeout or a 429, 502, 503 or 504. A tap reads `GET /v1/results/{throwId}` (`decodeSaved`: the stored answer through `ThrowApi.decode`, the phone's figures and the power mode) and opens the playback with `MainUiState.playbackReadMs`, so the sheet says "From the cloud, read in … ms". A saved throw's playback sends, saves and counts nothing; Back returns to the list, and Next throw closes both and arms the capture.
- On the emulator, a cloud tier on the PC is reached as `disclab.cloudUrl=http://10.0.2.2:8001` with the local network permission granted (`adb shell pm grant sapienz.allison.disclab android.permission.ACCESS_LOCAL_NETWORK`); remove that line before publishing a test build.
- `OkHttpThrowClient` posts with a 10 s connect timeout, 30 s between reads or writes and 30 s for the whole call, so a cloud cold start (about 5 s) doesn't time out; cancelling the coroutine cancels the call. `forAutoEdge()` shares its connections with 1 s to connect and 3 s per call, for the Auto route's edge attempts and health checks.
- `settings/SettingsStore.kt` keeps the edge address as `host:port` in the DataStore file `settings` (key `edgeAddress`), and the range's settings (`RangeSettings`) beside it: `powerMode`, `speedUnit` and `route` by name, `trail`, `haptics` and `notifications` as booleans. An unreadable file, a missing key or an unknown name gives the defaults: no address, Enhanced, m/s, trail on, vibration on, the Auto route, notifications on. The settings screen's Route offers Auto, Edge PC and Cloud, Cloud only in a build with a cloud.
- `settings/SettingsScreen.kt` is the settings screen, opened by "Settings" on the main screen (`onSettingsOpen`, not during a throw) and closed by Back. Each change saves at once; a power mode applies from the next throw, because each request freezes the mode in force when it is sent (`FrozenThrow`, `SendState.Computed.mode`). km/h shows the speeds times 3.6 in the overlay and the result sheet; the wire format stays in m/s.
- The main screen's "Connection" section shows the route (on Auto, the tier it uses now and when the PC last answered), the cloud and the sign-in (`MainUiState.cloudHost` and `signedInAs`, set after every token lookup, a save's included), the address field with "Find PC", and the throw sent last with "Send again". A blank address clears the saved one. On API 37 and higher, saving an address or tapping "Find PC" asks for `ACCESS_LOCAL_NETWORK`, and a grant starts a search; a grant made in the settings is picked up on resume.
- The manifest has INTERNET, ACCESS_LOCAL_NETWORK and CHANGE_WIFI_MULTICAST_STATE (for the multicast lock) and POST_NOTIFICATIONS, and `res/xml/network_security_config.xml` permits cleartext HTTP to every host, because the address is entered at run time.

### Measured comparison

- `evaluation/` and `docs/evaluation.md` (the question, setup, protocol and results). The main screen's developer section shows "Measured comparison" while the developer export is on.
- **Compare last throw** (`onCompareLastThrow`): replays the frozen request of the last computed throw (`comparable`: a fresh capture or a recording sent with "Send newest export") through the normal client, one request at a time, in the order of `Comparison.schedule`:
  1. the first cloud request after an idle period, when "The first cloud request follows an idle period" is ticked (the box clears when a run starts);
  2. a warm-up on each tier;
  3. 10 pairs (`Comparison.PAIRS`), the edge PC first in odd pairs and the cloud first in even ones (`pairRoutes`).
- Each computed flight is checked against the run's first (`Comparison.sameFlight`: everything but the tier and the timings; `landingGapM` for the screen). The screen shows each tier's answered requests and median round trip in the sample (`RouteFigures`), the flight check and the file's path.
- A replay counts, saves, vibrates and notifies nothing, and leaves the throw on screen and the edge status alone. A run needs the export, a destination on both tiers and no other run; it disarms a ready capture, and "Stop" ends it, keeping its rows. The label (gentle, neutral, hard) names the recording.
- **Time reads** (`onTimeReads`): reads each throw saved in this app session (`SaveState.Saved`) through the PC and from the cloud, alternating which goes first as the pairs do.
- While the export is on, each attempt of a fresh capture's throw adds a row (`LIVE`; a fallback or "Send again" links to the attempt it repeats by `retryOf`), and so does each save's PUT (`SaveQueue`'s `onPut`, `SavePut`, whose round trip leaves out the sign-in).
- `EvaluationRow` and `EvaluationCsv` (pure):
  - One CSV per app session, `evaluation/evaluation-<start time UTC>.csv` in the app's external files, written one line at a time by `FileEvaluationLog` and left out of backups like `recordings/`.
  - Columns: `run`, `time` (the request's end, UTC), `label`, `throwId`, `operation` (compute, live, save, read), `route`, `tier`, `mode`, `pair`, `order`, `state` (afterIdle, warmup, warm), `attempt`, `retryOf`, `status` (ok, timeout for an `InterruptedIOException`, failed), `httpStatus`, `error` (the exception's class, the error's kind or `unreadable`), `roundTripMs` (to the failure without an answer), `releaseToResultMs`, `motionMs`, `flightMs`, `totalMs`, `requestBytes`, `responseBytes` and `sameFlight`.
  - Durations to 0.001 ms with a decimal point, and fields quoted as RFC 4180 quotes them. Never a token, sensor data or a location.
- `MainViewModel.call` sends every throw and tool request: the token only when signed, one renewal after a 401, and the round trip without the sign-in.
- `tools/evaluate.py` (plain functions: `load`, `latency`, `pairs`, `summarize`, `plot`, `sanitize`, `main`) reports the warm pairs by tier and recording and pooled, the server times, the paired differences, the payloads, the requests outside the sample, the flight check and the live throws, saves and reads. The plot uses the palette's first two categorical slots with two marker shapes and direct labels.

### Playback

- `range/Trajectory.kt` is pure: `positionAt` interpolates the disc's position linearly between the 20 ms samples by time, and holds the first sample before the release and the last one after the landing; `pathUntil` is the path flown by a time.
- `range/RangeView.kt` is pure: it maps the range's plane onto a canvas with x up and y to the left, the forward line down the middle and the area's near end on the bottom edge, at one scale in px per m. The area holds the flight, at least 20 m ahead and 5 m to each side, and a 2 m margin, and it lies below a top inset in px, which the grid still covers. The grid lines lie every 10 m.
- `range/ReleaseOverlay.kt` is pure: the texts of the playback's release overlay for a computed throw, from the string patterns and the locale: the disc's release speed in the speed unit of the settings ("19.6 m/s"), the caption with the throw's own power mode ("Release speed · Enhanced"), and whether the throw was clipped.
- `range/PlaybackScreen.kt` is a full-screen Compose Canvas: the grid with distance labels, the tee, the forward line, the disc with its trail, and the landing's marker with the result's distance. A tap on the range, Play or Replay flies the disc from the release in real time by `withFrameNanos`. The trail (`range/HeightStyle.kt`, pure) takes the color of its height on one absolute scale from the ground to 10 m, cool to warm, with separate steps for a light and a dark surface whose lightness is ordered, and a legend at the top left; its width grows from 3 dp at the release height to 7 dp at the flight's highest sample, so the release and the landing are equally narrow. The trail setting hides the trail and the legend.
- `range/ResultSheet.kt` is the sheet below the range: the flight's figures and its landing, the session's statistics of the throw's power mode, Play or Replay and Next throw. It keeps its height, so the view never rescales. After the landing a tap on its handle or a swipe up opens the details over the range (the phone's measured figures, then the simulated disc's; `range/ResultFigures.kt`, pure), and a swipe down closes them. `range/RangeStats.kt` (pure) keeps the attempts, last and best distance per power mode in memory and counts each throw ID once; `MainViewModel` counts each computed throw. Next throw (`onNextThrow`) closes the playback and arms the capture. Replay reuses the returned trajectory and sends nothing. The release overlay is a card at the top right of the range, the same before, during and after every play; its measured height is the range view's top inset, so no flight or landing label lies under it.
- `MainViewModel.onPlaybackOpen` opens it with the computed throw on screen, only while capture is off or ready; `onPlaybackClose` (Back or the system back) returns to the main screen with the capture as it was.
- `docs/diagrams/throw-flow.puml` is the sequence diagram of a throw end to end: the search, press and release, capture, send by either route with the sign-in, the computation, the result, the save and the playback.

### Recording inspection

- `tools/inspect_recording.py` is plain Python functions: `summarize`, `plot` and `main`, with `load` and `validate` imported from the backend's `disclab/recording.py`. It runs on Python 3.14.7, with matplotlib 3.11.2 pinned in `tools/requirements.txt` and installed in `tools/.venv/`, which git ignores.
- `validate` mirrors the app's strict decoder and adds the checks a reader needs: units and components, one value list per timestamp, no null sample value, increasing timestamps, samples inside the pre-roll and tail limits, the press and the release inside each stream, and every stream either recorded or listed as missing. A sensor's `resolution` and `maximumRange` may be `null`.
- Each problem prints with its location, and the exit code is 1. A recording without streams is valid but gets no plot; it and any other plot error print "no plot: …" with exit code 1.
- `tools/fixtures/mock_recording.json` is a synthetic mock, written by `tools/make_mock_recording.py`; a test keeps the two in step.

### Backend package

- `backend/disclab/` holds pure Python functions. `backend/requirements.txt` pins NumPy 2.5.5 (the version matplotlib already resolves in `tools/.venv/`), FastAPI 0.165.2, uvicorn 0.55.0, zeroconf 0.154.0 (the mDNS announcement) and ifaddr 0.2.0 (the interfaces' addresses) for the server, and httpx2 2.18.0, which FastAPI's test client (Starlette 1.10) needs; the backend shares the tools' environment.
- `recording.py` loads and validates format versions 1 and 2 with the standard library only, including version 2's calibration object: the aim's heading in [−180, 180), the grip's quaternion within 0.001 of unit length, and both taken at or before the press. Every number must be finite (a literal such as `1e400` parses as infinity) and every integer must fit in 64 bits, as the app writes them. It is the one validator: the inspection script imports it.
- `quality.py` decides whether a valid recording's motion can be analyzed; `check` returns a `Quality` with the problems, or none for a usable recording:
  - The accelerometer and the gyroscope must both be recorded.
  - A sample is clipped when a component reaches 98% of the sensor's `maximumRange`, which is a per-axis limit. A gyroscope clipped between the press and the release makes the recording unusable. An accelerometer clipped there makes a clipped throw, which stays usable (`Quality.clipped_samples`). Clipping after the release doesn't count, and a sensor without a maximum range has unknown clipping.
  - The still window is the last run of accelerometer samples before the hold's strongest motion, at least 100 ms long, in which the acceleration's magnitude stays within 1.5 m/s² of standard gravity and the angular speed stays at or below 1.0 rad/s. A phone that coasts at a steady velocity looks still to these sensors, so the window has to end before the strongest motion.
  - When the hold has no still window, the search starts at the pre-roll's first sample, so the window may lie before the press or run across it. A clipped throw without any takes its calmest window: the 100 ms run before the strongest motion whose strongest sample moves least, the latest of equals. An unclipped recording without a still window is unusable. `Quality.still_source` is `hold`, `preRoll` or `calmest`.
  - The noise is the mean and the population standard deviation per axis inside the still window.
  - The stillness limits come from the first real throw.
- `rotation.py` holds the quaternion helpers. A quaternion is (x, y, z, w) and rotates device coordinates into the orientation frame, which is the game rotation vector's: Z points up, and the horizontal heading holds for one sensor session.
- `release.py` estimates the release of a usable recording; `estimate` returns a `Release`:
  - The 100 Hz orientation is interpolated at the accelerometer's timestamps, and the specific force is rotated into the orientation frame. Gravity is removed once, as the mean specific force of the still window up to the start of the integration, or as standard gravity along the frame's Z axis for a calmest window, where the phone isn't at rest.
  - The integration uses the trapezoid rule from zero velocity. It starts 100 ms before the end of the still window (`ONSET_MARGIN_NS`) and runs past the key-up.
  - The effective release lies `alpha` of the way from the speed peak to the key-up (`alpha=1`, the key-up, is the default). The quality check covers the recording up to its key-up whatever alpha is, and nothing moves the recording's release.
  - `speed` is taken at the effective release, and `peak_speed` is the largest speed before the key-up, whatever alpha is. A clipped throw is integrated through its clipped samples as they are, and its `peak_speed` is 0.52 m (`SPEED_PER_TURN_RATE`) times `peak_turn_rad_s`, the largest angular speed between the press and the key-up. `peak_time_ms` and `effective_time_ms` are relative to the key-up.
  - `direction_deg` and `launch_angle_deg` come from the velocity averaged over the 40 ms before the effective release (`DIRECTION_WINDOW_NS`). `heading_deg` is the phone's turn about the vertical at the effective release.
  - `bank_deg` is the disc's tilt about the launch direction, against a reference orientation in which the disc lies flat. Without a reference the screen is the disc's upper face.
  - Signs: directions and headings are in degrees counter-clockwise seen from above, so a larger angle lies further left. The launch angle is positive upward. The bank is positive with the disc's right edge down, seen along the launch direction.
  - Below 0.2 m/s of horizontal speed the release has no direction, launch angle or bank.
- `synthetic.py` makes mock recordings with a known release (`Gesture`), sampled like the phone: 250 Hz motion streams and a 100 Hz rotation vector.
- `flight.py` simulates the disc from its release to its first ground contact (`simulate(Launch, disc=DRIVER) -> Flight`), in the frame of "Course, coordinates and rules", by a fixed-step RK4 at 5 ms on plain floats. Model `aero-2` (the default) adds lift and drag for the disc `driver-1` (175 g, 21.1 cm, air at 1.225 kg/m³). At the release the disc's plane holds the launch direction and is tilted about it by the bank (`disc_normal`). The angle of attack α is the angle between the velocity and that plane; the lift coefficient is 0.09 + 1.8 α and the drag coefficient 0.05 + 1.8 (α + 3°)², α in rad, for a best lift-to-drag ratio (the glide, `best_glide`) of 2.96 at 6.7°. Lift acts at right angles to the velocity toward the upper face, so a banked disc curves toward its lowered edge. With a spin (`Launch.spin_rad_s`, positive counterclockwise seen from the upper face), the pitching moment, coefficient −0.02 + 0.35 α nose-up positive, turns the disc's normal toward its right-hand side at the moment divided by I_zz × spin (`precession_rate`, I_zz 0.0014 kg·m²). The normal is part of the RK4 state, is renormalized each step, and is sampled in `Flight.normals`. Without a spin or a pitching moment the disc keeps its release attitude, as model `aero-1` did. Model `ballistic-1` (`disc=None`) has gravity (9.80665 m/s²) alone and matches the closed form to about 1e-12 m. Within a step the height follows the parabola through the step's start, start velocity and end, which gives the ground contact (also for a hop from the ground that lands inside the first step) and the highest point. The trajectory is sampled every 20 ms plus the landing, and a regular sample less than 1 ms before the landing is left out (`MIN_LANDING_GAP_S`), so rounded times never repeat. A flight takes 3–20 ms to compute, and one longer than 60 s is refused.
- `throw.py` turns a recording into a throw: `release_of(recording, alpha, knots)` validates it, needs its aim and grip, and runs one estimate with the grip as the reference, so the bank is against the grip and the direction is taken against the aim. It raises `Rejected` with a kind: `invalidRecording`, `uncalibrated`, `unusableMotion` (a clipped gyroscope, an unclipped throw that is never still, no horizontal direction) or `tooSmall`. `launch_of` places the launch at the tee and the release height, at the forward heading plus the direction against the aim, with the release's bank and spin. `disc_spin` makes the disc's spin 10 times the hand's turn about the disc's axis (`release.hand_turn_rad_s`, the gyroscope at the effective release on the grip's disc axis), kept between 30 and 100 rad/s, in the turn's direction, or clockwise for a turn below 0.5 rad/s.
- `backend/server.py` is the HTTP layer (FastAPI), documented in `docs/throw-api.md`: `POST /v1/throws` reads the body in chunks and stops once it passes 2 MB, parses it strictly (unknown fields, strings or booleans in number fields, `NaN`, `Infinity` and a body nested too deep to parse are refused, and a 400 keeps a usable throw ID), checks that the throw ID is the recording's `recordingId`, runs `release_of` and `simulate`, and answers with the release (with `clippedSamples`, `peakSpeedFrom`, `peakTurnRadS` and `stillWindow`), the 20 ms samples, the landing and the durations from `time.perf_counter_ns()`. Rejections answer 422 with their kind, as does a speed or angle that comes out non-finite (`unusableMotion`), and format errors answer 400 `badRequest`. `tier` is `edge` unless `--tier` says otherwise. The printed phone addresses are the IPv4 addresses of every network interface (`ifaddr`), without loopback and link-local (169.254.x.x) ones, or only `--host` when it is set. On each of them except loopback the server announces itself as the DNS-SD service "DiscLab on <computer name>" of the type `_disclab._tcp` with that address only, the port and a TXT record (`api`, `tier`, `path`); an announcement that can't start is reported and left out. `--save FOLDER` writes the recording of every request that passes the format checks, computed or refused, named as the app names its exports, after the timings are taken; a failed write, and a recording that JSON can't hold (a number that parsed as infinity), is only logged.
- The cloud tier (`server.py --tier cloud`, `docs/throw-api.md` "Tiers and sign-in"): every route but `GET /v1/health` (`PUBLIC_PATHS`) needs a Firebase ID token of `--firebase-project` (or `$FIREBASE_PROJECT`), checked by the `TokenCheck` middleware before any route runs, so the API description (`/docs`, `/redoc`, `/openapi.json`) needs it too; the edge tier checks nothing and keeps the description open for the phone's browser. The check calls `backend/cloud.py`'s `FirebaseVerifier` (google-auth's JWT check plus the issuer and a user, certificates kept for their max-age) on a worker thread; 401 `unauthorized` without a valid token, 503 `unavailable` when the certificates can't be fetched or read (`CertificatesUnavailable`, an `OSError`). A valid token's user ID is in the request's state (`user_id`). It announces nothing, listens on `$PORT` and logs JSON lines. `RequestLog` logs one line per request on both tiers (method, path, status, tier, ms, sizes, throw ID, timings). `requirements-cloud.txt` (google-auth 2.63.4, cryptography 51.0.1, urllib3 2.8.0, and packaging 26.4 and requests 2.34.2, which google-auth's urllib3 transport and its Cloud Run credentials import) is only needed by the cloud tier and the tests.
- Saved results (`backend/results.py`, `docs/throw-api.md` "Saved results"): `PUT /v1/results/{throwId}`, `GET /v1/results?limit=N` and `GET /v1/results/{throwId}`. The cloud tier checks the save body (`SaveBody`, strict like the throw request; `result` must be a computed answer of version 1 for the same throw, with a finite distance and flight time, in UTF-8), refuses a body over 256 000 bytes (413) or with another throw ID (400), and creates the result once per token user (`create` only when absent, then the stored SHA-256 decides: the same → 200, other → 409 `conflict`). A list holds 1–50 summaries (20 by default), the newest first; a read answers the stored text byte for byte, and another user's result is 404 `notFound`. `FirestoreResultStore` uses Firestore's REST API over google-auth's `AuthorizedHttp` (default credentials, made at the first request), documents `users/{uid}/results/{throwId}`; `MemoryResultStore` serves the tests. A store that can't be reached answers 503. The edge tier keeps no results: with `--cloud-url` (or `$DISCLAB_CLOUD_URL`) it passes the result routes on with the caller's `Authorization` header and the path as the caller encoded it, waits at most 20 s (`FORWARD_TIMEOUT_S`, below the app's 30 s), and answers 503 without a cloud address, 502 `cloudUnreachable` and 504 `cloudTimeout`. The routes log `storeMs` or `forwardMs`. `backend/Dockerfile` (python:3.14-slim, non-root) and `backend/cloudbuild.yaml` build the image.
- `infra/` (Terraform 1.17, google provider ~> 8.12): the APIs, the Artifact Registry repository `disclab` in `europe-west8` (keeps the 3 newest images), the service accounts `disclab-run` (`roles/datastore.user`) and `disclab-build` (registry writer, log writer, and object viewer on the source bucket `<project>-build-source` only), the Firestore database `(default)` in `europe-west8` with rules that refuse every client and the `body` field left out of its indexes, and the Cloud Run service `disclab-api` once `image_tag` is set (scale 0–2, 1 CPU, 512 MiB, concurrency 20, `invoker_iam_disabled` because the token check guards it, and a startup probe on `/v1/health` every second for up to 30 s). Both phases were applied on 9 Dec 2026 after the developer's approval.
- `backend/mock_throw.py` writes a calibrated mock recording (`synthetic.py`, aim heading 0) for emulator checks of the app's sending. `synthetic.clipped` gives a mock an accelerometer with a lower range limit and keeps its samples within it.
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
- `power.py` maps the phone's peak speed onto the virtual disc's release speed through knots, linearly between them and held outside them: the Enhanced knots, tuned in #62 on the aero flight, are (2, 15), (3, 19), (4.5, 22) and (6, 24) m/s, capped at 24 m/s, and a peak below 1.5 m/s is too small to be a throw. `knot_problems` checks a request's knots. Realistic Mode is the identity as knots, (0, 0) and (50, 50).
- `docs/capture-protocol.md` defines a set: 2 rounds of the 7 kinds neutral, gentle, strong, left, right, hyzer and anhyzer, in that order, in one sensor session, so 14 throws. The developer set 14 throws as the most for one session, so each label's spread comes from two throws. Neutral is also the medium power. Rounds spread every label over the session, so drift affects all labels alike.
- A gesture so gentle that no sample leaves the stillness limits has no still window before its swing: the whole hold counts as still, and the estimate integrates only its last 100 ms. Such a gesture reads far below its speed and is rejected as too small, as a 1.2 m/s mock is; a 1.4 m/s mock with a 150 ms swing reads 1.40 m/s.

### Motion processing (backend, pure functions)

- Pipeline:
  1. Validate and align the streams, then filter noise.
  2. Rotate the samples into the calibrated game frame.
  3. Remove gravity **exactly once**.
  4. Estimate release velocity over the short gesture, integrating from a still window inside the hold or the pre-roll, with bias/drift mitigation. A gesture without a still window is rejected, unless it is a clipped throw, which starts at its calmest moment.
  5. Take direction and launch angle from the motion, and bank from orientation plus the grip offset. The direction is averaged over a short window that ends at the release (40 ms).
  6. Bound the inputs, and reject invalid or too-small gestures and a clipped gyroscope. Samples at a sensor's range limit count as clipped. A throw that clips the accelerometer counts, with its power from the gyroscope; the developer chose this on 6 Dec 2026.
- The release height is fixed, and the nose angle comes later.
- Don't double-integrate position. A phone held in the hand can't measure a released disc's spin, but the hand's turn rate about the disc's axis at the release indicates it: the disc's spin comes from that rate times an estimated factor, and its direction from the rate's sign (#65).
- **Feasibility gate:** a labeled set from one phone and one technique, captured in one sensor session with the app kept open and compared with its own neutral throws, must show repeatable power and direction with the spread reported, gentle and strong throws that can be told apart, and correct responses to left/right and to opposite bank angles. The tolerances are fixed on a pilot set before a separate set is judged. The Stage 2 sets pass the power separation (2.14) and every calibrated sign at the speed peak; the power variation (0.21 against 0.20) and the direction spread (23° at the peak against 10°, from the two right throws) don't pass, so the gate stays an ongoing check in Stage 3 (v4 §3.5).
- Fallbacks, unused so far: a bounded mapping from motion features to power if the velocity is unstable, and the phone's heading at the release, from its orientation, if the integrated direction is. The report shows both directions.
- Each technique added later passes a small version of the gate before it is enabled.
- Still to characterize: the sensors' noise at rest, which needs a capture with the phone lying on a table.

### Stage 2 results

All on the developer's phone, thrown backhand with the right hand; the full tables are in #47 and #51.

- **First real throw (30 Nov 2026):** the hand isn't at rest during the hold (0.2–0.7 rad/s). Gravity came out as (+0.06, −0.08, +9.66) m/s², which confirms the frame's convention. The player released while braking: 10 ms of release timing changes the speed by about 11% and the launch angle by about 3°, but the velocity direction by under 1°, and the peak speed not at all.
- **Power:** the peak speed separates gentle (2.5–2.9 m/s), neutral (3.7–4.3 m/s) and strong (5.1–6.9 m/s, up to 76% of the accelerometer's range) within a session (`recordings/pilot1/`, 14 throws), but not reliably across sessions: the next set's neutral throws peaked about a third slower.
- **Signs:** at each throw's speed peak, every direction and bank sign of the calibrated set (`recordings/calibrated1/`, 10 throws, 9 estimated) is right, and the neutral throws lie within 4.0° of the aim and 2.1° of the grip. A hyzer is the left edge down, a negative bank. The pilot's launch angle reads +11° to +32° at the speed peak, which is unverified.
- **Calibration readings:** pointing back at the landmark reads close to 0°, and about 25° left and right of it reads about +25° and −25°. The heading drifted about 10° in 5 minutes, hence the 2.5 min prompt.
- **The key-up** comes 76–223 ms after the speed peak, when the phone moves at 0.5–4.8 m/s. By then every direction lies 13°–56° further right, 35° on average, and 5 of 7 calibrated signs are right.
- **Release moment (v4 §3.3):** the key-up stays the recorded release and ends the gesture, and validity stays tied to it: the capture is checked once, so clipping counts up to the key-up. The backend starts the flight at an effective release `t_peak + α (t_button − t_peak)`, where only direction, launch angle and bank are read; the power always uses the peak speed. The developer chose α = 0 on 6 Dec 2026, after the first range session (`recordings/range1`): at the peak both straight throws lay within 1.1° of the aim, against about 10° right at 0.25 and 20°–48° right at the key-up. The app sends α = 0 in each request (`alpha`); it is a developer setting, not a player setting.
- **Recording size and backend time:** 64 KB of JSON per recording (median of 25, at most 81 KB); validation, quality check and estimate take 3.6 ms median (6.9 ms max) on the development PC.

### Stage 3 results

All on the developer's phone, thrown backhand with the right hand, at alpha 0 and with the Enhanced knots unless noted. The sessions' recordings are `recordings/range1` (6 Dec 2026), `range2`, `hard1` and `refused` (7 Dec), and `range3` (7 Dec, batch 3).

- **Flight:** opposite banks curve opposite ways, toward the lowered edge, and flat throws turn a little right and then fade left. The developer chose the project's own model over a library (flying-discs, FrisPy) for now.
- **Spin:** the hand's turn about the disc's axis at the release was clockwise on every calibrated throw, at 1.4–9.1 rad/s, and it grew with the peak speed. Throws in the batch 2 session reached the 100 rad/s spin cap 8 times out of 14.
- **Distances:** gentle, neutral and full-power throws landed at about 40, 54 and 65 m on average, with single throws overlapping because the power varies within a label. The developer finds them right and keeps the Enhanced mode as it is.
- **Realistic Mode** flew 3.9 m and 4.8 m at the phone's own 6.3 and 6.8 m/s, as expected: at that speed the lift is about 5% of the weight. The developer kept it as a demonstration of the amplification.
- **Hard throws:** a throw that clips the accelerometer counts, and its direction comes from the integration through the clipping, read at its speed peak. Every clipped throw of the hard set had the right sign (straights 4°–5° left, rights 9°–12° right), so the developer kept this rule over the fallback of a direction drawn 10°–25° right of the aim. All six read as hyzers, at −11° to −67°.
- **Timing:** the PC computes a throw in about 15–60 ms. Its `totalMs` leaves out the upload.

### Stage 4 results

On the developer's phone, in the sessions of 9 Dec 2026 (batch 1) and 13 Dec 2026 (batch 2). The PC kept the edge throws' recordings in `recordings/cloud1`; the cloud keeps none.

- **Same throw, both tiers:** one recording sent through each route gave the same flight and angles (62.4 m, 0.3 m left); only the timings differed (25 ms of computing in the cloud, 49 ms on the PC).
- **Cold start:** the first cloud throw after hours of idling took 10.2 s at Cloud Run: 3.8 s until the server process ran, then 6.4 s until the startup probe, which checked every 10 s, found it ready. The phone's 10 s call timeout ended it, although the cloud computed the throw. The probe now checks every second, so a new instance is ready about 5.2 s after it starts, and the phone waits up to 30 s.
- **Warm times:** the phone's cloud throws took 11–29 ms in the service; its round trips weren't written down, and the measured comparison of Stage 5 records them. From the PC a warm cloud throw takes about 120 ms, 10 ms of it in the backend. Through the PC, a saved throw's read took 135–150 ms, and the first list after an hour idle 2.7 s with the cold start.
- **The cloud image:** the first builds lacked `packaging` and `requests`, which google-auth needs on Cloud Run, so every result route answered 503. CI now runs the cloud tier's tests with only the image's requirements.
- **The anonymous user:** uninstalling the app drops it and with it the saved throws; installing over the app keeps them.

### Flight physics

- One engine, with versioned models and configurable disc profiles.
- Test known launch inputs first, so sensing errors and physics errors stay separate.
- Increments, in order:
  1. **Ballistic** (Stage 3). Checked against the analytical solution, it stays as the regression baseline.
  2. **Bank-responsive** (Stage 3, #61 and #62): `aero-1`, simplified lift and drag, plus orientation-dependent curvature, for one disc profile. The developer asked (6 Dec 2026) for estimated coefficients rather than unverified published ones:
     - The lift slope of 1.8 per rad is Helmbold's low-aspect-ratio formula, 2π·AR / (2 + √(AR² + 4)), for a round plate (AR = 4/π).
     - The lift at zero angle, 0.09, sets the zero-lift angle at −3° for a lightly cambered driver.
     - The drag is 0.05 + 1.8 (α + 3°)² since #62: a thin driver's profile drag is about 0.05, and the tilted normal force of a sharp-edged plate grows its drag from the zero-lift angle at about the lift slope (1.8). The glide, the best lift-to-drag ratio, is 2.96, near a real flying disc's 3.
  3. **Turn and fade** (Stage 3, #65): `aero-2`, gyroscopic precession from an estimated pitching moment, with the spin taken from the hand's turn rate:
     - The pitching moment coefficient, −0.02 + 0.3 α (0.35 α since #62's glide), was chosen on a flat right-handed backhand at 20 m/s and 8° with −60 rad/s of spin. It turns 0.4 m right early and fades to 1.2 m left at the end, like a stable driver.
     - I_zz of 0.0014 kg·m² is about 0.7 m r² for a rim-weighted 175 g driver of 10.55 cm radius.
     - The spin is 10 times the hand's turn rate, so a typical 6 rad/s gives about 60 rad/s, a common drive spin.
     - Faster throws turn more, and at 24 m/s the disc turns 5 m right and doesn't fade back. More spin turns less.
  4. **Distance tuning** (Stage 3, #62), on the saved sets at alpha 0:
     - The phone's launch angle at the peak (median +24°, 80% within +13° to +31°) is steeper than a disc's (about 5–15°), so the disc's is 0.4 × the phone's, kept within −5° and 20° (`AngleMapping`).
     - The phone's bank against the grip (for example −46°, +26° and −71° in `range1`) is steeper than a disc's release bank (about 10–30°), and full banks fly 30–46 m, so the disc's bank is 0.5 × the phone's.
     - The Enhanced knots land `pilot1` at about 33 m gentle, 52 m neutral and 62 m strong. The proposed 90 m for strong isn't reachable with the 24 m/s cap and a glide of about 3: above 24 m/s the disc turns over and flies shorter.
     - The mapping travels in each request (`release.launchScale`, `launchLimitsDeg`, `bankScale`), like alpha and the knots, so a replay stays exact.
  5. **Wind** (Stage 5, batch 2): the regional wind's air velocity in the angle of attack, lift, drag and pitching moment, with the position advanced at the ground velocity; no wind is the calm baseline.
  6. **Disc behavior** (Stage 6). Driver, midrange and putter profiles, simplified spin and stability.
  7. **Obstacles and terrain** (Stage 6). An obstacle ends the flight and drops the disc below the contact point, with no bounce.
- Choose coefficients, the integrator and the timestep within the increment that needs them.
- Never build advanced rotational physics to compensate for weak sensor input.

### Course, coordinates and rules

- The driving range (Stage 3) is a permanent mode: free throws from a fixed tee toward a fixed forward direction on a distance grid, with no scoring, obstacles or penalties. It keeps the session's attempts, last distance and best distance in memory.
- The first course (Stage 5, batch 3) is bundled locally: ID, tee, target cylinder, par, flat ground and rectangular bounds. Courses are single-hole only. Further holes, with obstacles and then terrain height, come in Stage 6.
- Work in meters and seconds in the backend's frame: right-handed, z up, x forward (the aim, or the line from the lie to the basket) and y to the left. Angles are counter-clockwise seen from above, so positive is left, as `direction_deg` and the heading readout are. The top-down view draws x up the screen and y to the left. The flight curves toward the disc's lowered edge whatever the hand; only the hyzer/anhyzer label depends on hand and technique. GPS gives only the regional wind (Stage 5), applied with the course's +x as north and +y as west; it never enters the throw's mechanics.
- The hole is complete when the trajectory intersects the target volume. Check for crossings *between* samples, so a fast disc can't tunnel through the target. If the pilot shows that holes rarely finish, a landing within a tap-in radius also completes the hole and adds one throw.
- Initially, ground contact stops the disc.
- Score is throws plus penalties, shown relative to par.
- A landing out of bounds costs one penalty throw and a rethrow from the previous lie. This is a documented simplification, not the official rules. Keep landing position and next lie as separate values.
- One pure client-side rules function updates score and lie once per accepted throw. Persist the accepted result together with its score change, and never compute scores separately per tier.

## Delivery stages (brainstorm-v6 §2)

Work one stage at a time, or a smaller slice of one. Keep the app buildable and record what was actually verified. Each stage is one milestone with one version tag and no substages, in up to three batches that each end in one phone session of at most 14 new throws. Stage 5 builds on Stage 4's routes and saves.

| Stage | Deliverable | Acceptance |
|---|---|---|
| **0 — Skeleton** (done; emulator only) | One screen, a ViewModel and observable state on the existing project; documented build and run commands | Done |
| **1 — Capture** (done, v0.1.0) | Lifecycle-aware sensor recording, volume-key release and cancel, diagnostics, local export | Done |
| **2 — Controller feasibility** (done, v0.2.0) | Pure backend functions over exported recordings, with a plot or report; the feasibility gate on a labeled pilot and a held-out set; CameraX aim, neutral grip, the calibration in a new recording format version, a live heading readout and a timed re-aim prompt | Done |
| **3 — Driving range** (done, v0.3.0) | A REST API on the PC around the pure functions, with the release moment and the Enhanced knots sent as values; the flight engine, ballistic and then with lift, drag, bank curvature and turn and fade; the range screen with playback, height-colored trail, release-speed overlay, result sheet and session statistics; settings: Realistic Mode, km/h, trail switch and haptics | Done |
| **4 — Cloud** (done, v0.4.0) | Cloud computation on Cloud Run with a forced route setting, anonymous sign-in, results saved and read back through the cloud API, directly and through the PC, pending saves that survive restarts, Terraform and logging | Done |
| 5 — Final stage (v0.5.0) | Three batches: (1) the Auto route with one fallback per throw, the two notifications (a change of the available route, and a waiting save saved later) and the measured comparison of edge and cloud with `docs/evaluation.md`; (2) the GPS wind: coarse location, the current regional wind frozen per session, sent in each request and applied in the flight model; (3) one flat hole (55 m, par 3) with score, out of bounds, tap-in and the next lie, and a power mode for the short game | A throw falls back at most once and is never counted or saved twice, forced routes never switch, the measured comparison is documented, a windy throw flies the same on both tiers and the calm baseline is unchanged, and the hole is finished on the phone on either route |
| 6 — Refinements (optional) | A chosen few: disc profiles, a second hole with obstacles, more techniques, putting practice, a third hole with terrain, the coarse location with saved rounds, presentation extras | Each feature gets its own check first |

The completion levels are:

1. **The course's requirements covered:** Stage 5's first batch.
2. **Academic baseline:** Stage 5 with its hole. This is the complete stopping point.
3. Virtual refinements: Stage 6.
4. Later extensions such as AR, ML and coaching.

## Evaluation (measure from the first backend call)

- Replay identical recordings through both edge and cloud, from the phone: a developer tool resends a stored recording a set number of times through the forced route. Record the hardware, network, versions, trial order, cold or warm state and retries.
- The tool, its CSV and `tools/evaluate.py` are under "Measured comparison" above; `docs/evaluation.md` holds the protocol and the results.
- Measure these separately:
  - the phone's request-to-result round trip,
  - release-to-result time,
  - backend time for motion analysis, physics and the total, using local monotonic clocks.
- Never subtract unsynchronized device and server timestamps. Release-to-result is `elapsedRealtimeNanos()` at the accepted result minus the recording's `releaseTimeNs`, which is on the same clock.
- Also record payload sizes, the tier used, fallback attempts and the success rate. Report median and tail latency with sample counts, and keep persistence timing separate.
- Offloading may bring little benefit for this workload. Report that honestly, and don't inflate the physics to make the computation look expensive.
- Tests should protect deterministic behavior: transforms and calibration, release-time handling, analytical ballistics, the bank response, target crossings, scoring and OB, duplicate and stale results, and persistence retries.
- Label mock fixtures as mocks. The final demo uses real capture and offloaded computation.

## Scope guardrails

- **Baseline:**
  - MEMS sensors, 2D graphics, camera calibration, async state, REST, signal and numerical processing, local files, a key-value settings store, haptics, MVVM and unit tests
  - the driving range, bank-responsive flight, Enhanced and Realistic power modes, a release-speed overlay, a height-colored trail with replay, a result sheet, the regional wind from GPS and one flat hole
  - a cloud API and database, edge–cloud communication, authentication, container deployment with Cloud Run's automatic scaling, Terraform, logging, durable pending saves and two notifications: a change of the available route, and a save that waited on the phone being saved in the cloud later
- **Stage 6, one at a time and in this order:**
  - driver, midrange and putter profiles
  - a second hole with cylinder obstacles
  - forehand and putting, with a dominant-hand setting; each technique passes its own small gate
  - putting practice, both fixed and progressive distance, using only the putter
  - a third hole with out-of-bounds regions and terrain elevation
  - the coarse location recorded with each saved round, with its own choice for the player
  - a range target, an overlay of earlier trajectories, drawn release figures, playback that starts at a stable viewing orientation, historical statistics and an optional player profile
- **Later or optional:**
  - a first-person/3D view and object storage
  - AR with manually anchored targets
  - ML Kit, OpenCV and an on-device technique classifier
  - an asynchronous cloud LLM "throw coach", parked as a nice-to-have that never affects physics or scoring
- **Out of scope:** multiplayer, public leaderboards, account recovery, a course editor or generated courses, multi-hole rounds, automatic environment reconstruction, offline on-device simulation and microservices.
- The professor's provisional 28-entry checklist is a priority map, not a requirement list. The developer wants as many points as possible without diverging from the concept or complicating the implementation. Never add a feature just to tick a box. Whether overlapping entries earn separate credit needs the professor's confirmation. The entries, by group, each with its goal issue:
  - **Mobile:** GPS (#15), MEMS sensors (#16), 2D graphics (#17), CameraX (#18), notifications (#19), Coroutines/Flow (#20), REST (#21), other (#22).
  - **Processing:** OpenCV or image processing (#23), ML Kit (#24), on-device LLM/NN (#25), other libraries (#26), other (no issue).
  - **Storage:** local DB or files (#28), external cloud storage (#29), other (#27).
  - **Architecture and quality:** MVVM (#30), unit tests (#31), other (#32).
  - **Cloud:** Firebase (#33), authentication (#34), VM/container (#35), serverless (#36), autoscaling (#37), load balancer (#38), database (#39), Terraform (#40), other (#41).
- **Goal issues:** the issues labeled `Goal Functionality` are the developer's reference list of the requested functionality. List them with `gh issue list --label "Goal Functionality" --state all --limit 50`, or open https://github.com/HolyBarrel/MobEdgeCloud_Project/issues?q=is%3Aissue+label%3A%22Goal+Functionality%22.
  - There is one per entry of the checklist as the developer pasted it on 4 Dec 2026, which has 27 entries (no "other" under Processing), and #42 for the three-tier app.
  - Each one states what the entry means for DiscLab and its status: done, planned with its stage, candidate, optional, under consideration or not planned.
  - Each one also has the label `Planned` or `Not Planned`. A delivered entry keeps `Planned`, and its issue is closed as completed.
  - Goal issues stay open during a stage. A stage's own issues are GitHub sub-issues of the goal issues they serve, and those are the ones closed within the stage. The delivered goal issues are closed in the after-stage steps; one that a stage delivers only in part stays open.
  - Attach a sub-issue with `gh api repos/HolyBarrel/MobEdgeCloud_Project/issues/<goal>/sub_issues -X POST -F sub_issue_id=<id>`, where `<id>` is the stage issue's `id` from the API, not its number.
  - When a stage plans, delivers or drops an entry, update the goal issue's status line and label.
  - After Stage 4, #21, #28, #29, #33–#36 and #39–#41 are closed as delivered. #37 is closed as delivered too: Cloud Run's automatic scaling between 0 and 2 instances, set in Terraform. #42 is partly done: the measured comparison comes in Stage 5. #19 plans the two notifications of Stage 5.
  - Where a status differs from the lists above, the issue is newer.

## Decision history

These come from the design conversation. Don't re-propose a rejected option without new evidence.

- The idea started as an AR throwing simulator, with paper planes and stones considered. It became disc golf because a turn-based sport fits the throw-then-observe loop.
- Throwing and viewing are separate phases, because the phone can't be the controller and the viewfinder at the same time.
- Aiming uses a physical landmark, because the player can't look at a virtual target while throwing. This applies in virtual mode too.
- **Release is a physical button (volume-down), as the developer proposed.** This replaced backend automatic release detection, which was rejected as ambiguous and harder to build.
- A flat, disc-like grip was rejected because a phone can't be held like a disc. Instead the player uses a comfortable grip and the app calibrates the neutral offset.
- Spin is approximated: from the profile first, with a wrist-gyroscope contribution possibly added later. On 6 Dec 2026 the developer chose the gyroscope's indication for #65. Hyzer/anhyzer, direction and power matter more.
- The developer wanted physics that grows incrementally toward a simplified advanced model; the stage list above sequences it. The developer also leaned toward playback triggered by the viewing orientation, but the plan starts with manual playback and adds the orientation trigger as a refinement.
- Rejected for throw mechanics: GPS (it's only for weather and hole metadata), magnetometer or compass headings, and continuous ARCore tracking during the throw.
- Device identity uses an app-scoped identifier with real anonymous auth, not a hardware fingerprint. Raw sensor recording is a developer setting, off by default.
- The MVP is virtual-only, and AR is a later extension; the intro slides reportedly don't require AR. Courses are single-hole only.
- Brainstorm v3 (4 Dec 2026) added the driving range as the first usable mode, moved bank-responsive flight into Stage 3 and chose basket-relative aiming over a manually adjustable virtual heading, which is deferred. After a review the same day the developer adopted the feasibility gate before the calibration screens, an orientation-based fallback for direction, and one flat hole before further holes, obstacles, elevation, disc profiles and extra techniques.
- Brainstorm v5 (7 Dec 2026) replaced the substages with whole stages and put the cloud first, as the developer asked: Stage 4 is the cloud, Stage 5 routing and the measured comparison, Stage 6 the flat hole and Stage 7 the refinements. The measured comparison comes before the hole because it is a course requirement.
- Brainstorm v6 (14 Dec 2026), for the last week before the delivery on 18 Dec: the developer merged routing, the measured comparison and the flat hole into one final Stage 5 (v0.5.0) and brought the GPS wind forward from the refinements, so every goal still planned is in it. The batches run in the order of the cut line: Auto, the notifications and the comparison, then the wind, then the hole, which is dropped first. Energy isn't measured.
- The project was first called Discscape, then renamed to **DiscLab**.
- MVVM was chosen over MVC, MVP, MVI and full Clean Architecture, and the backend is a layered modular monolith. Use the Strategy pattern only where implementations really differ; identical edge and cloud APIs just need a configurable endpoint.

## Development workflow

As the developer described it (30 Nov 2026, updated 2 and 4 Dec 2026). The diagram is `docs/diagrams/dev-workflow.puml`.

- **Start of the project:** the developer's ideas, then brainstorming them with ChatGPT, which produces very intuitive graphical showcases of the ideas.
- **Plan the stage:** Claude turns it into issues grouped into a milestone, and groups the issues into batches that each end in one phone session.
- **The loop, once per batch of issues:**
  1. **Implement, test on the emulator, commit and push:** Claude, one issue after the other, so each issue is saved to the remote repo early.
  2. **Publish the test build:** Claude, once the batch is pushed. The phone downloads the build from the `dev-build` pre-release.
  3. **Test the batch on the physical phone:** the developer, in one session.
  4. **Fix or confirm.**
  5. **Commit, push and publish the fixes:** Claude.
- An issue stays open until the phone has confirmed it, even though its code is already committed.
- **After each stage:**
  1. **Impartial review:** at most two separate review agents with fresh context. They are read-only and bounded: one pass each and a capped list of findings. Between them they look for quick optimizations, check that the tests really verify the behaviour (negative tests included) and cross-check the intended features against the issues.
  2. **Evaluate the feedback:** Claude checks each finding against the code and creates GitHub issues only for those that are needed. The agents never write to GitHub.
  3. **Work the new issues** through the loop above.
  4. **Tag the version** once every check has passed in the app (rule 7), then close the goal issues that the stage delivered. Before the developer merges the stage's pull request, Claude posts a separate comment on it whose body is exactly `@codex review` (the developer's request of 5 Dec 2026), and checks Codex's comments like other review feedback.
  5. **Compress this file:** Claude, on its own branch as a pull request. Cut what the closed issues keep, such as per-issue verification logs, and keep what an agent needs.
  6. **Review:** Claude posts a separate comment `@codex review` on the pull request, then the developer reviews it and merges it.

## Working rules for agents

1. Inspect the actual repository first and preserve the existing configuration.
2. Implement only the requested increment. Keep UI, device capture, network orchestration and pure computation separable, without speculative frameworks.
3. Record new choices, units, conventions, limitations and run commands next to the code. Update this file when they change, and keep it to what an agent needs: the closed issues hold per-issue verification details.
4. Report what changed, what was actually verified (build, tests, device) and the smallest next step. Never claim a device test, deployment or measurement that wasn't performed.
5. The repo is **public**. Keep secrets, credentials and private sensor captures out of git. Camera calibration is transient, and raw recording or export only happens when a developer explicitly triggers it.
   - Don't commit screenshots or other images of test evidence. Write their figures into the issue comment as text; the developer attaches the image on GitHub if they want it there. `docs/screenshots/2026-11-30-throw-recording-phone.webp` predates this rule.
   - One exception, at the developer's request: `docs/images/example-recording-plot.png`, the plot of a real throw, is shown in the README.
6. Get approval before provisioning billable cloud infrastructure.
7. Mark versions with annotated git tags once an iteration delivers useful, working functionality, such as a finished stage or a completion level. Stage 0 is deliberately untagged.
   - The scheme, agreed with the developer on 2 Dec 2026: `v0.<stage>.<fix>`, so Stage 1 is `v0.1.0` and a fix release would be `v0.1.1`. Version numbers stay below 1.0.
   - `versionName` in `app/build.gradle.kts` is the tag without the `v`, and `versionCode` goes up by one with each version tag (1 for `v0.1.0`).
   - A stage is tagged at the end of its after-stage steps, on the merge commit on `main` after the developer merges the stage's pull request. Each version tag gets a GitHub release with the debug APK built from the tagged commit.
   - Confirm the tag name and target commit before pushing a tag.
   - The `dev-build` tag of the test build isn't a version tag. The publish script moves it to each new build without asking.
8. Code comments: KDoc `/** … */` on declarations and `//` on non-obvious lines, each one present-tense sentence stating what the code does, with units and time bases where they apply. No rationale, history, analogies, or references to issues, stages, plans, docs or other external things; that context goes here or in the issues. Generated template files are left as they are.
9. Work on one branch per stage, created from `main` and named `feature/stage<N>-<milestone>`: Stage 1 was `feature/stage1-capture`, and Stage 0 used `setup/stage0-wiring`. Other work gets its own short branch with a type prefix, such as `docs/claude-md-compression`. The developer merges each pull request into `main` and deletes the merged branch.
   - Implement the stage's issues on its branch one at a time. After each commit, push the branch to `origin` and check that it arrived.
   - Then update the issue. Tick only the "Done when" items that were actually verified, and comment with the commit, the changes, any deviations from the plan, what was verified (and where), and what's still open.
10. Diagrams are PlantUML sources in `docs/diagrams/*.puml`, each with an exported SVG of the same name committed beside it, which GitHub shows.
    - Diagram only the core app flows. `dev-workflow` and the sensor-to-formula diagram are the exceptions, because the developer asked for them.
    - The sensor-to-formula diagram is a plot, not PlantUML: `tools/make_sensor_diagram.py` draws `docs/diagrams/sensor-to-formula.svg` from one mock throw (`synthetic.py`, alpha 0), with each step's curves on the left and its formulas on the right, and stops when its figures at the release differ from `throw.release_of`'s. The SVG's description holds the throw's figures as text, and a rebuild with the same matplotlib gives the same file.
    - Export the SVG again whenever its source changes, with (PowerShell, from the repo root) `& "$env:JAVA_HOME\bin\java.exe" -jar "$env:USERPROFILE\plantuml.jar" -tsvg -nometadata docs\diagrams`. The PlantUML jar is in the developer's home folder, not in the repo. Graphviz isn't installed, and sequence and activity diagrams don't need it.
