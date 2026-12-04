# DiscLab — Incremental project brief

**Subtitle:** A Motion-Based Disc Golf Training Simulator  
**Course:** Mobile, Edge and Cloud Computing — Sapienza University of Rome  
**Version:** 3 · 4 December 2026, revised the same day after a review against the repository  
**Status:** Stages 0 (skeleton) and 1 (capture, v0.1.0) are done. The remaining stages are planned.  
**Next implementation task:** Stage 2a — motion estimation over exported recordings.

This revision supersedes `brainstorm-v2.md`, which is kept as a record. Stages describe outcomes, not deadlines. Do not interpret this document as one coding task.

## 1. Concept and scope

DiscLab uses an Android phone as a motion controller for a virtual disc. The player makes a comfortable, controlled throwing gesture and releases a hardware button at the moment of virtual release, without letting go of the phone. An edge PC or a cloud backend analyzes the captured motion, simulates the flight and returns a timed trajectory. The phone handles interaction, calibration, capture, rendering and game rules.

It is a motion-controlled training game, not an instrument that predicts real flights. Priorities: repeatable power, motion-derived direction and meaningful hyzer/anhyzer. Safe gesture intensity maps onto virtual disc speed, and the virtual environment sets distances independently of the room.

| Stage | Outcome |
|---|---|
| 2 — Controller feasibility | Motion estimates from real recordings pass the feasibility gate; camera aim and neutral grip calibration work. |
| 3 — Functional simulator | PC backend with ballistic, then bank-responsive flight; a driving range played with real gestures, height-colored 2D playback and a result sheet. |
| 4 — First playable | One flat bundled hole with basket, bounds, scoring and next lie. |
| 5 — Academic baseline | Two-tier and three-tier routes, authentication, protected cloud results, durable pending saves, routing with fallback, tests and reproducible measurements. |
| 6 — Refinements | One at a time: wind, disc profiles, more holes with obstacles and elevation, more techniques, putting practice, statistics. |
| Later | Optional 3D/AR, advanced physics, ML/coaching and infrastructure experiments. |

Stage 5 is the academic stopping point. It builds on Stage 3's API and results, not on Stage 4's rules, so 5a can start as soon as Stage 3 is done.

## 2. Gameplay, aiming and calibration

### 2.1 Gameplay loop

1. Select a mode: Driving range (Stage 3), Disc golf (Stage 4), later Putting.
2. Calibrate: a physical aim reference, then the neutral grip.
3. Look at the virtual environment and prepare a controlled throw.
4. Hold volume-down to record and release it at the virtual release. Keep hold of the phone. A vibration confirms the release.
5. The backend analyzes and simulates. A different vibration says the result is ready, and the player turns the phone back to look.
6. Start playback manually. The disc animates on the top-down view with a height-colored trail.
7. On landing a compact result sheet appears; swipe up for release details, down to return to the field.
8. Start the next throw explicitly: from the fixed tee on the range, from the new lie with the updated score in disc golf.

One throw is active at a time. States: calibration, ready, recording, processing, awaiting playback, playback, result and completed. Cancel, interruption, invalid capture, retry and stale responses are handled explicitly. A failed simulation is retried with the same capture. Replaying a result never applies its score again.

### 2.2 Basket-relative aiming

The physical landmark stands for the direction toward the virtual basket, or for the fixed forward direction on the range. It sets the **heading only**: the same door can stand for a 10 m putt or an 85 m hole. No depth measurement or camera tracking is needed.

```text
PHYSICAL ROOM                      VIRTUAL HOLE
     Landmark                         Basket
        ^                               ^
        |  / actual release             |  / virtual release
        | /  +20°                       | /  +20°
        |/                              |/
      Player                          Current lie

Same angular deviation; independent physical and virtual distances.
```

`virtual launch heading = heading from current lie to basket + physical release deviation`

- The player aims left or right of the landmark to launch left or right of the basket. There is no snapping to the target and no aim assistance. A manually adjustable virtual heading offset is deferred.
- After each accepted throw the same physical direction maps to the line from the new lie to the basket. This is a coordinate transformation, not a recalibration, and the player doesn't move around the room. The top-down view draws this forward line from the lie. A lie that coincides with the target gets a defined safe behavior instead of a normalized zero vector.
- **Parallax:** the landmark's distance doesn't enter the mapping, but the phone aims from in front of the face and is released up to a meter to the side. Against a landmark 3 m away that is roughly 10° or more. Use a landmark as far away as the space allows, 8 m or more where possible, and throw from the spot where the aim was taken.

### 2.3 Two-step calibration (Stage 2c)

| Step | Interaction | Purpose |
|---|---|---|
| 1 — Aim | CameraX preview with a center crosshair. Point at the landmark and confirm while steady. | The physical horizontal forward in the session's orientation frame. |
| 2 — Grip | Hold the phone in the natural throwing grip that stands for a flat disc, and confirm while steady. | The offset from phone orientation to disc orientation for that technique. |

```text
┌────────────────────┐     ┌────────────────────┐
│ 1/2  Aim reference │     │ 2/2  Neutral grip  │
│  Camera preview    │     │   Flat disc guide  │
│       ──+──        │ ──> │     [ phone ]      │
│  Stationary object │     │     Hold steady    │
│ Confirm direction  │     │ Confirm grip       │
└────────────────────┘     └────────────────────┘
```

- The camera is a transient viewfinder: no image recognition, no AR and no saved image, and it closes after the calibration. Its forward axis is projected onto the horizontal plane with a documented convention; a degenerate or unsteady alignment is rejected.
- The orientation frame is the game rotation vector's. It holds while the sensor stays registered and is lost when the app stops, so the calibration is taken again then. The aim is never kept across app restarts.
- The frame drifts, and the app cannot detect drift. Measure the drift rate on the phone, show the time since the aim was taken, and ask for a new aim after a time set from that rate.
- A live readout of the heading relative to the aim checks the calibration and measures the drift.
- One aim reference serves the session. Grip offsets are per technique and session-only, and changing the grip invalidates its offset. Stage 2 calibrates one technique; others follow in Stage 6. No automatic technique recognition.
- The calibration is stored in each recording, which takes a new recording format version.

### 2.4 Capture and feedback

Capture is done (Stage 1): volume-down starts the recording, the key-up is the authoritative release, repeats are ignored and interrupted gestures are cancelled. Use low-to-moderate gestures in clear space and never let go of the phone.

Haptics (Stage 3b): the release confirmation vibrates once the recording's 200 ms tail has ended, so the vibration is not in the samples. A different pattern marks the ready result. A setting switches both off.

Playback starts manually through Stage 5. Stage 6 may start it when the phone reaches a stable viewing orientation after the result has arrived, with the manual start as fallback.

## 3. Motion processing and feasibility gate

The Huawei P20 Pro is the demonstration device. Usable release direction is the central unresolved risk. Bank is expected to be the safest estimate, because tilt is referenced to gravity and does not drift. No accuracy is claimed without measurements.

### 3.1 Known device behavior and what remains

Measured in Stage 1:

- Accelerometer and gyroscope: 250 Hz, with ranges of ±78.45 m/s² and ±34.9 rad/s. Game rotation vector: 100 Hz. Delivery lag: 7–9 ms on average. No dropped samples.
- The key and sensor clocks differ by hours after deep sleep; recordings already hold every time on the sensor clock.
- A real throw: the phone is still for most of the hold, and the swing takes the last 350 ms. Angular velocity peaks near 10 rad/s 60 ms before the release, and acceleration near 35 m/s² 20 ms after it.

Still to characterize:

- **Clipping (2a).** The recorded throw peaked at 33% of the accelerometer's range on its strongest axis; by estimate, a swing 1.5 to 1.7 times faster reaches the limit. Samples at the range limit make the gesture invalid, with a "throw softer" message.
- **Stationary noise and bias (2a),** from the still part of each hold.
- **Heading drift over minutes (2c),** with the live heading readout.

### 3.2 Backend motion estimation

Pure numerical functions, developed against exported recordings before any live API:

1. Validate the streams and the release timing. Flag clipping. Bring the 100 Hz orientation onto the accelerometer's timestamps, and filter.
2. Rotate the acceleration into the orientation frame and remove gravity exactly once.
3. Find a still window inside the hold and integrate from zero velocity to the release, with bias and drift mitigation. A gesture without a still window is rejected.
4. Direction: the horizontal velocity direction, averaged over a short window that ends at the release (30–50 ms is the candidate; the pilot fixes it). Launch angle: from the velocity. Bank: from the orientation and the grip offset, relative to the launch direction, with signs defined per technique and handedness.
5. Virtual release speed: a bounded mapping from gesture intensity. Release position: the current lie at a fixed height. Gestures that are invalid or too small are rejected.

The release timing matters. In the one real throw analyzed so far, 10 ms of button timing changed the speed by about 11% and the launch angle by about 3°, but the velocity direction by under 1°. The averaging window steadies the direction without moving the release, and the peak speed before the release does not depend on the timing. Samples after the release may help filtering but never redefine it.

No double integration of position. The phone is never released, so disc spin is not observed; spin and stability are disc and technique parameters. Nose angle is separate from launch angle and comes later.

### 3.3 Feasibility gate (Stage 2b)

The pilot needs no camera calibration. All captures of a set are taken in one sensor session, with the app kept open, in the current export format, and each estimate is compared with the neutral throws of the same set. A set holds neutral repeats, gentle, moderate and strong gestures, deliberate left and right gestures, and opposite banks. Five captures per condition is the pilot's starting point, not a statistically established size. Labels live in file or folder names.

| Test | Evidence |
|---|---|
| Power | Gentle, moderate and strong gestures form distinguishable groups; equal gestures repeat. |
| Direction | Deliberate left and right gestures give the correct sign with useful repeatability. |
| Bank | Opposite banks give distinguishable, consistently signed values. |
| Validity | Clipped, too-small and never-still gestures are rejected. |

Provisional targets: power variation of 15–20% or less between equal gestures; at least 90% correct sign on opposing direction and bank gestures; a direction spread of 5–10° or better; heading drift below 5° in five minutes (measured in 2c). Define how each metric is calculated, fix the thresholds after the pilot, then evaluate a separate held-out set. Repeatability is not accuracy: accuracy needs ground truth and is not claimed.

Fallbacks:

- **Power:** if the integrated speed is unstable, a documented bounded mapping from motion features to virtual power.
- **Direction:** if the integrated direction is unstable, the phone's heading at the release, taken from its orientation, which needs no integration. The gate compares both methods on the same captures.
- If neither direction method repeats, controller experiments continue and no playable gesture interface is claimed; synthetic-input simulation and UI work can proceed. Aim snapping never hides the failure.
- **More techniques:** each technique added later passes a small version of this gate before it is enabled.

### 3.4 Diagnostics

An offline plot or report per recording: direction, speed, launch angle, bank, sample quality and validity. The same parameters feed the result sheet in the app later. Fixture data is labeled as such.

## 4. Simulation, modes and rules

### 4.1 Physics progression

One versioned engine with configurable disc profiles, tested on known inputs independently of the sensor estimation.

| Increment | Scope |
|---|---|
| Stage 3a — Ballistic | Gravity, initial velocity and flat ground, checked against the analytical solution. It stays as the regression baseline. |
| Stage 3b — Basic aerodynamic | Simplified lift and drag with bank-dependent curvature, for one disc profile. Opposite banks curve in opposite directions, power changes the distance and launch angle changes the ascent. |
| Stage 6 | Wind; driver, midrange and putter profiles; speed-dependent turn and fade; obstacle and terrain contact. |

Ballistic flights are short (about 18 m at 20 m/s, 10° and a 1 m release height), so distances and the power mapping are tuned on 3b. Choose the integrator, the time step and the coefficients in the increment that needs them. No elaborate rotational dynamics, no artificially expensive workload and no real-disc accuracy claims. Meters and seconds in one documented local Cartesian frame; Y-up is the candidate.

### 4.2 Driving range (Stage 3b, a permanent mode)

Unlimited free throws from a fixed tee toward a fixed forward direction, on a distance grid. Session statistics stay in memory: attempts, last distance and best distance. No obstacles, penalties, scoring or tee movement.

Stage 6 adds a configurable landing target with its miss distance, a faint overlay of earlier trajectories, and historical statistics.

### 4.3 Disc golf (Stage 4): one flat hole

The first hole is open and flat, about 35 m with par 3; its length, par and target size are tuned after the controller pilot. Courses are independent single holes in one bundled format: ID and version, tee, basket cylinder, par and rectangular bounds. The format later gains OB regions, obstacles and a terrain height function, of which flat ground is the constant case. No course editor, generator or multi-hole rounds.

The app owns the course data: it draws the hole, applies the rules and sends the geometry that the simulation needs in each request. The backend keeps no course data, so the edge and the cloud cannot disagree.

Stage 6 adds, in order, a curved hole of about 60 m with cylinder obstacles, and a technical hole of about 85 m and par 4 with OB regions and terrain elevation.

### 4.4 Rules

- **Basket:** a 3D cylinder with a forgiving radius and a vertical interval. A hit completes the hole. If the pilot shows that holes rarely finish, a landing within a tap-in radius also completes the hole and adds one throw.
- **Ground:** the flight ends at the first ground contact. Landing position and next lie are separate fields.
- **Crossings:** target and ground events are detected between samples, so a fast disc cannot pass through; the event order and tolerances are specified.
- **OB:** a landing outside the bounds costs one penalty throw and a rethrow from the previous lie. This is a documented simplification, not the official rules.
- **Score:** accepted throws plus penalties, relative to par. One pure client-side function applies each backend result once and persists the accepted result with its score change; replay and retry never score twice.
- **Stage 6:** obstacles are vertical cylinders that end the flight and drop the disc below the contact point, with no bounce; a disc can pass above one. Terrain contact is `z <= h(x, y)`.

### 4.5 Putting practice (Stage 6)

A separate mode with the putter and the shared controller: fixed and progressive distances (3/5/7/10 m as candidates), a stationary player, and attempts, hits and miss distance. It needs the putting technique to pass its own gate first.

## 5. User interface

### 5.1 Navigation

```mermaid
flowchart TD
  Home[DiscLab Home] --> Range[Driving range · Stage 3]
  Home --> Golf[Disc golf · Stage 4]
  Home --> Putt[Putting · Stage 6]
  Range --> Game[Shared gameplay interface]
  Golf --> Game
  Putt --> Game
  Game --> Sheet[Result sheet · swipe up]
  Home --> Settings[Settings · Stage 3]
  Home --> Dev[Developer tools]
  Home --> Stats[Statistics · Stage 6]
```

The modes share one gameplay interface (calibration, capture, simulation and visualization) and one result sheet. They differ in rules, environment and statistics, not in recorders, calibration screens, network clients or renderers. The home screen lists only the modes that exist. Developer tools hold the Stage 1 capture diagnostics, the export and the recording replay.

### 5.2 Top-down view

2D only through the academic baseline. The backend's timed 3D flight is projected onto the horizontal plane, and playback interpolates by sample time. The view shows the tee or current lie, the forward line, the grid or the hole, the basket, the bounds and the landing marker. The trail can be hidden, and a replay reuses the returned trajectory.

The trail's color encodes **height above the ground** on one absolute scale in meters with a labeled legend, the same for every throw. The provisional scale is 0–10+ m, cool at the ground and warm high up; heights above the cap keep their real value in the statistics. A side view is optional, and first-person 3D is deferred.

### 5.3 Result sheet

The flight has the screen during playback. When the disc lands, a compact bottom sheet appears; the player swipes up for details and down to return to the field. The handle is also tappable. Replay and next throw stay reachable and never change the score.

```text
PLAYBACK / COLLAPSED                 SWIPE UP / EXPANDED
┌─────────────────────────┐          ┌─────────────────────────┐
│ ← Driving range         │          │ ← Driving range         │
│ 60m ─────────────────── │          │ field + trajectory      │
│           ● landing     │          ├─────────────────────────┤
│ 40m ────╮────────────── │          │           ━━━           │
│         ╰╮ warm/high    │          │ Bank        21° hyzer   │
│ 20m ─────╯───────────── │          │ Direction   12° right   │
│           ● tee         │          │ Launch      14° up      │
│ Height 0 ── 5 ── 10+ m  │          │ Speed       17.6 m/s    │
│ Replay     Trail toggle │          │ Max height  7.8 m       │
├─────────────────────────┤          │ Developer diagnostics ▾ │
│           ━━━           │          │ Replay      Next throw  │
│ Distance 58.6 m · 4.2 s │          └─────────────────────────┘
│ ↑ Swipe up · Next throw │
└─────────────────────────┘
```

Illustrative values, not simulation results; a design reference, not a pixel-perfect spec.

| Level | Content |
|---|---|
| Compact | Throw distance and flight time; in disc golf also the remaining distance, basket hit, OB and score. |
| Expanded | Maximum height, and the release as numbers: bank (hyzer or anhyzer), direction relative to the aim, launch angle and release speed. |
| Developer diagnostics | Sample counts and rates, gaps and clipping, validity, estimated physical speed, motion and physics timings, request round trip, payload sizes, the tier that computed the throw, fallback attempts, and throw, model and backend identifiers. |

Measured sensor data, estimated release parameters and simulated outcomes are labeled as such. No quality score, spin value or coaching. Stage 6 may add drawn figures for the four release values: a tilted disc, a direction arrow, a launch-angle arrow and a speed gauge.

### 5.4 Settings and state

| Item | Scope |
|---|---|
| Edge PC address | Stage 3a; local preference |
| Haptics switch, trail preference | Stage 3b; local preferences |
| Force edge, force cloud, automatic routing | Stage 5; local preference |
| Wind, dominant hand | Stage 6; local preferences |
| Aim and grip calibration, range statistics, current lie and score | Session state, not saved |
| Saved results read back from the cloud | Stage 5b |
| Historical statistics, optional player profile | Stage 6 |

Local preferences use a key-value store (DataStore is the candidate), not a database. The anonymous authenticated identity of Stage 5 is not a user-facing profile. Registration, account recovery, cross-device sync and leaderboards are outside the baseline.

## 6. Architecture and data contracts

### 6.1 Android and backend

Native Android with lightweight MVVM, observable ViewModel state and lifecycle-aware capture. Raw samples stay out of UI state. Device and data services handle sensors, files and networking; pure functions hold the game rules and transforms. One app module with ordinary packages, and abstractions only when a real feature needs them.

The same motion-analysis and physics modules run on the PC and in the cloud, as a small HTTP service around pure numerical modules. The PC does real computation; it never proxies simulations to the cloud.

```text
THREE-TIER                          TWO-TIER
Android phone                       Android phone
    |  throw request/result             |  throw request/result
    v                                   v
Edge PC                             Cloud backend
Motion + physics                    Motion + physics
    |  protected save/read              |  protected save/read
    v                                   v
Cloud API / Firebase                Cloud API / Firebase
```

In three-tier mode the edge also forwards accepted records to the cloud and reads them back. Without internet a reachable edge still simulates, and the saves stay pending on the phone. On-device simulation is outside the baseline.

### 6.2 Versioned request/result contract

REST/JSON over HTTP, with IDs and timings from the first call. Each increment defines only the fields it needs, with documented units, coordinate conventions and clock basis, and no Android-specific types.

| Record | Core contents |
|---|---|
| Throw request | Stable throw and session ID; the recording with its release time and calibration; the mode, the lie and the range or hole geometry; disc and technique. Wind is frozen into the request once it exists. |
| Result | The same throw ID; validity and estimated release parameters; the timed trajectory; target and ground events; landing and flight statistics; timings, versions and the tier that computed it. |
| Saved record | Owner, session and throw identity; the accepted result, or a summary that is enough to replay it; mode, course and version, disc and technique; the score change; processing metadata. |

Structured results and scores are saved, not raw recordings, and camera images never. The physical aim orientation is sent only for the computation and is not saved. Decide how much trajectory detail to persist from measured sizes, without dropping what historical statistics need, and decide on request compression from measured payload sizes.

### 6.3 Routing, persistence and ownership

- **Modes:** Stage 3 uses a manually configured edge address. Stage 5a adds forced edge and forced cloud, and Stage 5c adds automatic edge preference with a bounded fallback. Forced modes never switch tiers silently. An unavailable PC is not probed on every throw. Invalid motion input is never re-run elsewhere.
- **One result:** the same throw ID and frozen inputs across retries and fallback; one accepted result per throw; stale results are ignored; score and lie are applied once.
- **Saves:** simulation completion is separate from save completion, so playback goes on while a save is pending. The accepted result and its score change go into a durable local pending record first; a small file-backed queue is enough. Pending records survive a restart and show pending, saved or error. Saves are retried without re-simulating.
- **One save path:** every save and read goes through the cloud API, called by the phone in two-tier mode and by the edge PC in three-tier mode, with the player's sign-in passed on. The phone never writes to the database directly, and no cloud secret is built into the app.
- **Ownership:** an anonymous but authenticated identity, checked server-side. Writes are deduplicated on owner, session and throw, and a conflicting record is rejected, not overwritten. A lost acknowledgement never causes a second score update. The phone needs internet to sign in and to refresh its sign-in, also when its throws go through the PC.
- **Notification (Stage 5c):** posted when the available route changes between the edge and cloud-only, not on every reachability check. The tier that computed each throw is reported with its result. The notification permission and preference are respected.

### 6.4 Technology and network

Google Cloud with Firebase is the selected ecosystem. Cloud Run, Firebase Authentication (anonymous), Firestore and Docker are the candidates; Terraform describes the infrastructure from Stage 5a, and cloud logging carries the request timings. Kotlin/Compose, coroutines/StateFlow, CameraX, an HTTP client and Python/FastAPI with numerical libraries are the working direction. One shared backend image where practical. Nothing billable is provisioned without approval.

The edge PC is reached over plain HTTP on the local network. The app needs a cleartext exception for it, because Android blocks cleartext HTTP by default from API 28, and the PC's firewall must allow the port. A network that isolates its clients, as campus Wi-Fi often does, needs a phone hotspot or a private router for the demo.

## 7. Incremental delivery plan

Each row is a reviewable outcome and can be split further. The app stays buildable. Stages 2a–2b and the synthetic physics of 3a can proceed independently; real-gesture range play needs both.

| Stage | Deliverable | Acceptance check |
|---|---|---|
| 0 — Skeleton (done) | Project, ViewModel, observable state, build and run setup. | Done. |
| 1 — Capture (done, v0.1.0) | Lifecycle-aware sensors, hardware release and cancel, JSON export, diagnostics. | Done. |
| 2a — Motion estimation | Offline pure backend functions over exported recordings, with a plot or report; clipping and noise characterized. | Fixtures with known answers pass; real recordings give plausible speed, direction, launch angle and bank. |
| 2b — Feasibility gate | A labeled pilot in one sensor session, measured against neutral throws; the direction method and power mapping chosen; thresholds fixed; a held-out set. | Tolerances and pass/fail evidence are recorded. No real-gesture playability is claimed if direction fails. |
| 2c — Calibration | CameraX aim, neutral grip for the first technique, the calibration stored in a new recording format version, a live heading readout and a timed re-aim prompt. | Aim, grip and throw in one session; deliberate throws left and right of the landmark get the right sign; drift over five minutes is measured. |
| 3a — PC simulation | REST API and contract, ballistic engine, the phone sending a stored recording, timing logs, top-down animation and the edge address setting. | Analytical checks pass; the phone shows the trajectory that the PC returned. |
| 3b — Driving range | In slices: (1) real gestures on the range with ballistic flight, a plain trail and manual playback; (2) lift, drag and bank curvature; (3) the height-colored trail, replay and the result sheet; (4) haptics and their setting. | Repeated real throws behave meaningfully; replay, cancel and retry are safe. |
| 4 — First playable | One flat hole: basket, ground, bounds and OB, score, next lie, and forward remapped per lie. | The hole is finished on the device; crossings, score and the OB rethrow are verified; cancel, error or retry cannot corrupt the active throw. |
| 5a — Cloud computation | The shared backend image deployed with Terraform and logging; forced edge and forced cloud; recording replay through either route. | Identical inputs on both routes; route and timings recorded. |
| 5b — Durable results | Anonymous auth, protected save and read through the cloud API, edge forwarding, a durable pending queue and deduplicated writes. | Results are read back; an interrupted save survives a restart and retries without loss or duplication; owner isolation is verified. |
| 5c — Routing resilience | Automatic edge preference, bounded fallback, stale-response protection and the route-change notification. | With the edge disconnected and responses delayed: one accepted throw, one score and one saved record; the tier is visible. |
| 5d — Academic baseline | A repeatable tier comparison, targeted tests and a documented demo. | Both topologies, cloud retrieval, real gestures and measured results with their limitations. |
| 6 — Refinements | See §9.1. | One feature at a time, each with its own check. |

## 8. Evaluation and checklist

### 8.1 Evaluation

The course requirements are carried forward as v1 interpreted the intro slides: mobile sensing, edge computation connected to the cloud, a cloud API with storage, communication between tiers and an experimental comparison. They are not independently verified. The project type (A three-tier, B two-tier) and the technical checklist are separate grading concepts; confirm requirements and credit with the professor.

Measure from the first backend call. A developer tool on the phone resends a stored recording a set number of times through the forced edge and the forced cloud route, so both routes get identical inputs from the same device. Record the hardware, network, versions, trial order, cold or warm state, retries and failures. Report sample counts, median and tail latency.

| Metric | Method |
|---|---|
| Release-to-result | Phone-side monotonic time from the release to the accepted result; the fixed tail and the encoding time are reported separately. |
| Request round trip | Phone-side elapsed time from request to result. |
| Backend compute | Local monotonic durations of the motion analysis, the simulation and the total. Unsynchronized device and server timestamps are never subtracted. |
| Communication | Request and response sizes, the tier used, fallback attempts and the success rate. |
| Persistence | Save and read timing and durability, separate from simulation latency. |
| Controller | Repeatability and validity from the feasibility gate; no real-world accuracy claims. |

The edge is not assumed to be faster; the workload may be small, and the results are reported as measured. Energy, autoscaling and load experiments are optional. Tests cover transforms and calibration, release timing, analytical ballistics, bank response, target and ground crossings, scoring and OB, retries and stale results, deduplication and owner access. The final demo uses real gestures and real offloaded computation.

### 8.2 Checklist map

The goal issues #15–#42 track 27 checklist items and the project type. The labels are a planning view, not awarded points.

| # | Item | Coverage | Status / stage |
|---:|---|---|---|
| 15 | GPS | Regional wind lookup | Planned 6 |
| 16 | MEMS | Accelerometer, gyroscope, game rotation vector | Done 1 |
| 17 | 2D graphics | Height-colored top-down trajectory, range and hole | Planned 3–4 |
| 18 | CameraX | Aim preview with a crosshair | Planned 2c |
| 19 | Notifications | Route-change notification | Planned 5c |
| 20 | Coroutines/Flow | Observable state and asynchronous work | In use since 0 |
| 21 | REST API | Shared PC and cloud backend API | Planned 3a, 5a |
| 22 | Other mobile | Hardware release button (done); haptics | Haptics planned 3b |
| 23 | OpenCV/image processing | Aim-reference processing, only if useful | Parked |
| 24 | ML Kit | Possible QR setup of the edge address | Parked |
| 25 | On-device NN/LLM | Optional evaluated gesture classifier | Parked |
| 26 | Other processing libraries | Motion analysis and numerical simulation | Planned 2a–3 |
| 27 | Other storage | Local key-value preferences | Planned 3 |
| 28 | Local DB/files | JSON exports (done); durable pending records | Partly done; 5b |
| 29 | External cloud storage | Accepted results in the cloud; object storage only if a separate store is required | Planned 5b |
| 30 | MVVM | ViewModel and data separation | In use since 0 |
| 31 | Unit tests | Capture tests (done); controller, physics, rules and routing tests | Done 1; extended per stage |
| 32 | Other architecture | CI with build, tests and lint | Done 1 |
| 33 | Firebase | Authentication and storage | Planned 5b |
| 34 | Authentication | Anonymous authenticated identity and owner checks | Planned 5b |
| 35 | VM/container | Shared Docker backend image | Planned 5a |
| 36 | Serverless | Cloud Run candidate | Planned 5a |
| 37 | Autoscaling | Scaling limits and a bounded load test, if justified | Parked |
| 38 | Load balancer | Managed request distribution | Parked |
| 39 | Database | Protected results and scores, deduplicated | Planned 5b |
| 40 | Terraform | Infrastructure definition | Planned 5a |
| 41 | Other cloud | Cloud logging and timing evidence | Planned 5a |
| 42 | Three-tier project type | PC computation, edge–cloud communication, two-tier comparison | Planned 3–5d |

23 of the 28 are done or planned, and five are parked. Open with the professor: separate credit for numerical processing, for a cloud database versus object storage, for CI, and for managed container, serverless, scaling and load distribution. No feature is built only to fill an entry, and cloud coaching would not count as an on-device model. Parked items are revisited after the baseline and the grading clarification.

## 9. Refinements and working rules

### 9.1 Stage 6 order and later extensions

One feature at a time, each with its own acceptance check, and none blocking the Stage 5 demo:

1. **Wind:** custom wind, then regional weather through GPS, frozen per session. The virtual course has no compass heading, so the real wind's speed is used as it is and its bearing is applied with the course's forward axis as north. A failed location or weather lookup falls back to no wind or custom wind. GPS never aims a throw or locates a course.
2. **Disc profiles:** driver, midrange and putter.
3. **Second hole:** curved, with cylinder obstacles.
4. **More techniques:** forehand and putting, with a dominant-hand setting; each passes its own small gate.
5. **Putting practice.**
6. **Third hole:** OB regions and terrain elevation, drawn with shading or contours that stay distinct from the trail colors.
7. **Presentation:** the range target and trajectory overlay, drawn release figures, orientation-triggered playback, historical statistics and an optional persistent profile. Persisted grip offsets would need validation after an orientation reset; the aim is never persisted.

Later and optional: first-person 3D; AR with a manually anchored target; a technique classifier evaluated on held-out captures; asynchronous cloud coaching that never changes physics or scoring; object storage for an explicit developer dataset. Course editing, multiplayer, public leaderboards, account recovery and on-device simulation stay outside the baseline.

### 9.2 Open implementation decisions

Settle these in the stage that needs them: the device and grip axis conventions; the direction window and method; where the release moment lies between the swing's speed peak and the button release, which the pilot set shows 30–200 ms apart, settled in Stage 3 by how the flight feels; the power mapping and physics coefficients; the target radius, height interval and tap-in radius; the height palette and cap; the persisted trajectory detail; how the edge passes on the sign-in; deployment settings; the professor's grading clarifications.

### 9.3 Working rules for implementation agents

1. Inspect the repository and preserve its configuration. Stages 0–1 exist; do not rebuild them.
2. Implement only the requested increment. Keep UI, capture, networking and pure computation separable, without speculative frameworks or empty packages.
3. Record decisions, units, assumptions, limitations, fixtures and run commands with the project. Label mock inputs and provisional values.
4. Report what was verified, what failed and the next small task. Never claim an unperformed device test, deployment or measurement.
5. Keep secrets and private captures out of version control. The camera preview is transient, and raw export is explicit. Get approval before provisioning billable resources.
6. Keep the shared gameplay interface and the shared result sheet; no separate pipeline per mode.

**Next implementation prompt:**

> Read `brainstorming/brainstorm-v3.md` §3 and the Stage 1 recording format. Implement Stage 2a only: pure backend functions that validate an exported recording, flag clipping, estimate the release speed, direction, launch angle and bank, and plot or report them per recording. Report the stationary noise and any clipping seen in the real exports. Do not add networking, calibration screens or gameplay. Name the smallest next task for the Stage 2b pilot.
