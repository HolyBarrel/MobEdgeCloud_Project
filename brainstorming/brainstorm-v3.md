# DiscLab — Incremental project brief

**Subtitle:** A Motion-Based Disc Golf Training Simulator  
**Course:** Mobile, Edge and Cloud Computing — Sapienza University of Rome  
**Version:** 3 · 4 December 2026  
**Status:** Stages 0 (skeleton) and 1 (capture) are reported implemented; remaining stages are planned. Repository and device verification are not independently performed in this revision.  
**Next implementation task:** Stage 2a — characterize the existing capture on the Huawei P20 Pro, then establish the controller calibration and motion-analysis pipeline.

This revision supersedes `brainstorm-v2.md` as the working plan. Preserve previous versions as records. It consolidates the agreed gameplay, interface and development decisions while keeping implementation incremental. Stages describe outcomes, not deadlines. Do not interpret this document as one coding task.

## 1. Concept and scope

DiscLab uses an Android phone as a motion controller for a virtual disc. The player performs a comfortable, controlled throwing gesture and releases a hardware button to indicate virtual release, while retaining the phone. An edge PC or cloud backend analyzes captured motion, simulates disc flight and returns a timed trajectory. The phone handles interaction, calibration, capture, rendering and game rules.

The intended experience is a motion-controlled disc golf training game, not a validated instrument for real-world flight prediction. Prioritize repeatable power, motion-derived direction and meaningful hyzer/anhyzer behavior. Map safe gesture intensity onto virtual disc speed rather than requiring a full-force physical throw. The virtual environment determines distances and geometry independently of the physical room.

### Completion milestones

| Milestone | Outcome |
|---|---|
| Stage 2 — Controller feasibility | Tested physical aim/grip calibration and motion estimates with reusable visual diagnostics. |
| Stage 3 — Functional simulator | Permanent combined driving range, real gestures processed on the PC, ballistic regression baseline followed by basic bank-responsive aerodynamic flight, height-encoded 2D playback and throw analysis. |
| Stage 4 — Playable game | Three distinct bundled single holes with variable elevation, simple obstacles and scoring; three disc profiles and supported throwing techniques. |
| Stage 5 — Academic baseline | Both two-tier and three-tier topologies, authentication, protected cloud results, durable pending saves, routing/fallback, tests and reproducible measurements. |
| Stage 6 — Training refinements | Independent putting practice, additional bundled holes, custom/GPS wind, orientation-triggered playback, historical statistics and potentially persistent player profiles. |
| Later | Optional 3D/AR, advanced physics, ML/coaching and infrastructure experiments. |

Stage 5 is the proposed academic stopping point, subject to confirmation of course requirements. Stage 6 adds planned technical coverage and product value without making AR a dependency. The Stage 3 driving range is a real mode, not a disposable sandbox.

## 2. Gameplay, aiming and calibration

### 2.1 Shared gameplay loop

1. Select Driving range, Disc golf or Putting (introduced incrementally).
2. Establish a physical aim reference and a neutral grip for the selected technique.
3. Inspect the virtual environment, choose a disc/technique when available and prepare a controlled throw.
4. Hold volume-down to record; release the button to indicate virtual release. Keep hold of the phone. Provide haptic release confirmation.
5. Offload analysis and simulation. Give a distinct haptic indication when the result is ready. Let the player return the phone to a viewing position.
6. Initiate playback manually in Stage 3; animate the disc on the top-down view with height-encoded trail.
7. On landing, reveal a compact result sheet. Swipe up for detailed release insights and optional developer diagnostics; swipe down to return to the field.
8. Start the next throw explicitly. In the range, reset to the fixed tee; in disc golf, use the updated lie and score; in putting, follow the practice rules. Retain the last disc and technique selection where applicable.

Allow one active throw. Use clear states: calibration, ready, recording, processing, awaiting playback, playback, result and completed. Handle cancel, interruption, invalid capture, retry and stale responses explicitly. Retry a failed simulation with the same capture rather than requiring another gesture when possible. Replaying a result must never apply its score again.

### 2.2 Basket-relative aiming — selected approach A

The physical landmark always represents the direction towards the virtual basket (or fixed forward direction in the driving range). It establishes **heading only**, not distance. A door a few meters away can represent a 10 m putt, a 35 m hole or an 85 m hole. No depth measurement or camera tracking is needed.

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

For a given throw, map the estimated physical horizontal velocity into the virtual frame so its angle relative to calibrated forward is preserved. With consistent sign conventions:

`virtual launch heading = heading from current lie to basket + physical release deviation`

The player physically aims left/right of the landmark to deliberately launch left/right of the basket. Do not snap velocity to the target, infer a desired path or apply automatic aiming assistance. A manually adjustable virtual heading offset (approach B) is deferred; only introduce it if later playtesting establishes a need.

After each accepted disc golf throw, automatically map the same physical forward reference to the direction from the new virtual lie to the basket. This is a coordinate transformation, not sensor recalibration. The player need not move around the room. Use a fixed virtual forward direction on the range, and basket-relative forward for putting. Define a safe ready/completed behavior for a coincident lie and target rather than normalizing a zero vector.

### 2.3 Two-step guided calibration

| Step | Interaction | Purpose |
|---|---|---|
| 1 — Aim | CameraX preview with center crosshair. Point at a stationary physical landmark and confirm while steady. | Establish physical horizontal forward in the session orientation frame. |
| 2 — Grip | Hold the phone securely in a natural throwing grip representing a neutral/flat disc; confirm while steady. Provide a simple visual guide. | Establish the offset mapping phone orientation to intended disc orientation for that grip. |

```text
┌────────────────────┐     ┌────────────────────┐
│ 1/2  Aim reference │     │ 2/2  Neutral grip  │
│                    │     │                    │
│  Camera preview    │     │   Flat disc guide  │
│       ──+──        │ ──> │     [ phone ]      │
│  Stationary object │     │     Hold steady    │
│                    │     │                    │
│ Confirm direction  │     │ Confirm grip       │
└────────────────────┘     └────────────────────┘
```

Track the orientation reference continuously from camera alignment through grip calibration and throw capture, or reliably restore the same frame; recalibrate if the reference is lost. Project the camera forward axis onto the horizontal plane with a documented device/camera convention; reject degenerate or unstable alignment. The camera is a transient viewfinder, not an image-recognition or AR pipeline. Close it after calibration. Do not save images.

Maintain a shared physical aim reference for the session, with separate grip offsets for backhand, forehand and putting. Calibrate a new grip on first use; reuse it when switching back within that session, if the player retains the same grip and handedness. Changing handedness or grip invalidates the corresponding offset. Establish and test the first technique in Stage 2; extend the same mechanism to the other techniques by Stage 4. Do not implement automatic technique recognition in the baseline.

Recalibrate manually when needed, after an orientation reference reset, or when drift makes the direction unreliable. Do not promise indefinite reuse or persist aim across app restarts. Grip profiles are session-only initially; across-session grip reuse is a separate optional Stage 6 experiment, not the same as a persistent player profile.

### 2.4 Capture and interaction constraints

Use volume-down press to begin recording, button-up as the authoritative virtual release. Ignore repeated key-down events; consume the hardware button only during relevant gameplay. Cancel interrupted gestures safely. Keep the phone secure and use low-to-moderate gestures in clear space; never release it. Test actual grip/button ergonomics. Haptics at release and result-ready are planned for gameplay integration (Stage 3–4), with a preference toggle.

Manual playback is the Stage 3–5 baseline. Stage 6 may detect a stable viewing orientation after the result arrives and start playback automatically, with manual fallback. Do not confuse a phone rotation during the throw with viewing readiness. Never start before release/result readiness.

## 3. Motion processing and feasibility gate

The Huawei P20 Pro is the initial demonstration device. The existing capture implementation reportedly records accelerometer, gyroscope and game rotation vector; confirm the actual sources and behavior. The device is suitable in principle for this architecture, but usable release direction is the central unresolved feasibility risk. No physical accuracy or sensor performance is claimed without measurements.

### 3.1 Device characterization and capture contract

Before tuning the estimator, inspect the actual sensor model, maximum range, resolution, sampling intervals, missing samples, saturation/clipping, stationary noise and orientation drift. Request a practical sampling rate (around 100 Hz as an initial candidate), measure the delivered rate and check the release timestamp relationship. Do not assume the phone's sensor range from a published device specification. A low acceleration range may clip vigorous motions. Use controlled gestures and inspect actual recordings.

Capture timestamped accelerometer, gyroscope, fused orientation and release events, plus calibration metadata. Normalize hardware-key and sensor clocks to a documented common basis. Record units and coordinate/rotation conventions. Prefer the available Android fused source; custom sensor fusion is deferred. A stationary preparation period supports a zero-velocity assumption. A short pre/post-release window can assist filtering without redefining release or including follow-through as pre-release motion.

### 3.2 Backend motion estimation

Develop pure numerical functions against exported recordings before connecting the live API:

1. Validate sample streams and release timing, synchronize and filter.
2. Transform measured acceleration into a common calibrated frame and remove gravity exactly once (depending on the source).
3. Estimate velocity up to release using an explicit initial-velocity assumption and bias/drift mitigation.
4. Derive horizontal launch direction and vertical launch angle from velocity. Derive disc bank from orientation and the calibrated grip, relative to launch direction; interpret hyzer/anhyzer with consistent technique/handedness conventions.
5. Derive bounded virtual release speed using a calibrated mapping from physical gesture intensity. Use the current virtual lie and a fixed height above local ground as the release position initially. Reject invalid or insufficiently informative gestures.

Do not double-integrate position for the baseline. The phone is never released; actual disc spin is not observed. Simulate spin/stability as a disc/technique parameter. Nose angle is distinct from launch angle and can follow later.

### 3.3 Evidence and acceptance

Build a small labeled pilot dataset with repeated neutral gestures, deliberate power changes, left/right gestures, opposing banks and reference drift checks. Five captures per condition is a practical pilot starting point, not a statistically established sample size. Keep exports reusable for regression checks and tier comparisons. Assess:

| Test | Desired evidence |
|---|---|
| Device quality | Sampling rate, clipping and gaps documented; stable capture and release handling. |
| Power | Gentle/moderate/strong controlled gestures yield distinguishable groups; similar gestures are repeatable. |
| Direction | Deliberate left/right changes produce correct directional response with useful repeatability. |
| Bank | Opposite intended bank orientations produce distinguishable, consistently signed responses. |
| Calibration | Camera aim and grip are usable; drift over a typical session is characterized. |
| Interaction | Release and cancellation are reliable, with comfortable grip. |

Provisional targets for pilot discussion: roughly 15–20% or lower relative variation in comparable power estimates; at least 90% correct directional/bank sign on clearly labeled opposing gestures; direction spread around 5–10° or better; heading drift preferably below 5° over five minutes. Define how each metric is calculated and set final practical thresholds after the pilot, before evaluating separate held-out captures. These values are engineering goals, not measured device capabilities. Direction accuracy needs ground truth to be claimed as such; repeatability does not establish accuracy.

**Fallback:** if velocity magnitude integration is unstable, use a documented bounded mapping from motion features to virtual power while retaining motion-derived direction. If direction is unreliable, continue controller experiments before claiming a playable gesture interface; synthetic-input simulation and UI development may proceed independently. Do not hide this failure with aim snapping. Use forgiving virtual target geometry to support playability rather than claiming regulation accuracy.

### 3.4 Stage 2 visual diagnostics

Create a lightweight visual analysis of exported recordings: estimated direction, power/speed, launch angle, bank, sample quality and validity. An offline backend diagnostic plot/report is sufficient initially; defer live phone-to-PC integration until Stage 3. Define the output so the same parameters and visual concepts can be reused in the shared Android throw-insights component rather than building disposable gameplay code. Synthetic/fixture data must be identified as such. The precise UI delivery location of the initial diagnostics is an implementation choice, not a requirement to introduce networking in Stage 2.

## 4. Simulation, training modes and course rules

### 4.1 Physics progression

Use one versioned simulation engine, configurable disc profiles and known-input tests independent of sensor estimation.

| Increment | Scope |
|---|---|
| Stage 3a — Ballistic | Gravity, initial velocity, flat ground; analytical regression checks and timed trajectory. |
| Stage 3b — Basic aerodynamic | Simplified lift/drag and bank-dependent curvature. Verify opposite bank inputs produce understandable opposite changes, power affects distance under comparable conditions and launch angle affects ascent. Use one initial disc profile. |
| Stage 4 — Disc and course behavior | Driver, midrange, putter profiles; technique/handedness-aware behavior and simplified spin/stability as needed. Terrain, target, obstacle and OB interactions. |
| Stage 6 — Refinements | Custom and GPS-based wind; more convincing speed-dependent turn/fade, optional ground interactions if justified. |

Keep ballistic regression tests after introducing aerodynamics. Choose numerical integrator, time step, coefficients and bounded input mapping during implementation. Do not overengineer rotational dynamics or make the workload artificially expensive to justify offloading. No exact real-disc accuracy claims. Use meters and seconds in one documented local Cartesian frame. Retain the existing vertical-axis convention if established (Y-up was a candidate); in the conceptual equations below, `z` denotes height, not a mandated code-axis name.

### 4.2 Driving range — permanent combined mode

The first usable simulator is an open driving range. The three capabilities are part of one mode, not separate screens or pipelines:

| Capability | Stage |
|---|---|
| Unlimited free throws from a fixed tee; distance grid and fixed forward reference | 3 |
| Optional configurable virtual landing target; report landing miss distance | 3 |
| Shared throw analysis and session statistics (attempts, last/best/average distance, applicable target error) | 3 |
| All three disc profiles; toggleable comparison of previous trajectories | 4 |
| Historical statistics | 6 |

No obstacles, OB penalties, traditional scoring or automatic movement of the tee. The target represents a **landing accuracy point**, not a basket collision that ends a hole. Changing target distance affects geometry/accuracy statistics, not the physical calibration. Associate target-dependent statistics with the target used for each throw. Use only a small in-memory session history initially. Draw older trajectories with lower visual prominence than the current throw.

### 4.3 Disc golf — three bundled single holes in Stage 4

The agreed initial playable game includes **three distinct holes, variable terrain elevation, simple collision termination and a forgiving configurable basket hit radius**. These replace the one-hole/flat-ground scope of v2. Provide independent single-hole play; full multi-hole rounds are not required. Use the same bundled course configuration format for all three; no course editor or procedural generator.

Illustrative layouts (not finalized numerical parameters):

| Hole | Example distance / par | Design intent |
|---|---|---|
| Open | 35 m / 3 | Learn power and direction; simple open fairway. |
| Curved | 60 m / 3 | Encourage a bank-responsive path around simple obstacles. |
| Technical | 85 m / 4 | Encourage placement, disc choice and multiple throws; include OB and terrain variation. |

Tune lengths, target radius, par and elevation after the P20 Pro controller pilot. Use gradual slopes and modest height differences initially. Add more bundled layouts in Stage 6 if time permits.

```text
OPEN                  CURVED                TECHNICAL
  (B)                   (B)                    (B)
   |                  ###  )                 hill /  trees
   |                  ###  )                    .
   |                      /                OB ~   .
  [T]                   [T]                    [T]

T = tee, B = basket, ### = simple obstacles, ~ = out-of-bounds.
Conceptual layouts only; exact distances, par and elevation remain provisional.
```

Course definition: ID/version, tee and basket coordinates, par, terrain height representation, rectangular outer bounds, optional OB regions, obstacle positions/radii/heights and simple visual configuration. A height function or small sampled heightmap is sufficient; choose one during Stage 4. Avoid 3D terrain meshes for the baseline.

For local ground height `h(x,y)`, detect contact when `z_disc <= h(x,y)`; the release height, obstacle bases and basket volume are relative to local terrain. Render elevation with restrained shading/contours distinct from the trajectory heat colors. Detect crossings between samples (target, ground and obstacle) so fast flight cannot simply pass through a thin object; specify event order and numerical tolerances. A disc can pass above a finite-height obstacle.

### 4.4 Collisions, scoring and difficulty

- Basket: finite 3D target cylinder with configurable, forgiving hit radius and vertical interval. Report target geometry as a gameplay simplification; choose a visible and consistent hit area after pilot tests. A horizontal proximity alone is not sufficient for a hit.
- Trees: simple vertical cylinders; other objects can be cylinders/boxes. On obstacle collision, terminate flight and initially place the disc on the ground below the collision location. No bounce, slide or rolling required.
- Ground: terminate on first terrain contact; landing and next lie remain separate fields.
- OB: use landing-based detection, one penalty and rethrow from the previous lie. Document this as a simplified rule, not official disc golf rules. Water may be represented as an OB region.
- Score: count accepted throws plus penalties, relative to par. Target hit completes the hole. One pure client-side rule implementation applies the backend event result once, persists the accepted result and score change together, and handles replay/retry without duplication.

### 4.5 Putting practice — independent Stage 6 mode

Use the putter and existing calibrated controller, target and collision model. Offer fixed-distance repetition and progressive target distance (e.g., 3/5/7/10 m as candidates). Keep the player physically stationary. Record attempts, hits, success rate and miss distance. Define progression and miss criteria when implementing; distinguish a basket hit from a landing miss. Do not require this dedicated mode for Stage 4, but support a putting gesture and putter during normal hole play by Stage 4.

## 5. User interface and visual design

### 5.1 Agreed navigation and shared components

Preserve the agreed visual hierarchy. Settings, Statistics and Developer tools are auxiliary destinations, not mandatory steps after a throw. Modes unlock as their stages are completed; do not build empty mode implementations to fill the home screen.

```mermaid
flowchart TD
  Home[DiscLab Home] --> Range[Driving range · Stage 3]
  Home --> Golf[Disc golf · Stage 4]
  Home --> Putt[Putting · Stage 6]
  Range --> Game[Shared gameplay interface]
  Golf --> Game
  Putt --> Game
  Game --> Analysis[Shared throw analysis · swipe-up bottom sheet]
  Home --> Settings[Settings]
  Home --> Stats[Statistics]
  Home --> Dev[Developer tools]
```

Shared gameplay interface = calibration, capture, simulation orchestration and visualization. Shared analysis = release parameters, trajectory and result. Modes differ through their rules, environment and mode-specific statistics, not separate recorders, calibration screens, network clients or renderers.

```text
                      DiscLab
                        Home
                         |
       ┌─────────────────┼─────────────────┐
   Driving range      Disc golf         Putting
       └─────────────────┼─────────────────┘
             Shared gameplay interface
       Calibration · Capture · Simulation · Visualization
                         |
               Shared throw analysis
          Release parameters · Trajectory · Result
       ────────────────────────────────────────────
       Settings       Statistics       Developer tools
```

This is an information architecture, not a requirement to display every box on the same screen. Throw analysis is part of gameplay, not a separate mandatory navigation destination.

### 5.2 Primary visualization — height-encoded top-down 2D

The academic baseline uses top-down 2D only. Render the backend's 3D time-stamped flight projected onto the horizontal plane. Interpolate playback by sample time. Show tee/current lie, target, distance grid or hole geometry, obstacles, bounds and landing marker. Allow a toggle between visible trail and disc-only animation; replay uses the existing returned trajectory.

Encode the third dimension using **trajectory heat color for height above local ground**, not relative height normalized to each throw and not world altitude. Use a consistent absolute scale in meters across throws, with a labeled legend. A provisional scale is 0–10+ m, cool at ground and warm at higher altitude; tune palette and cap during implementation, with sufficient contrast against course terrain. Saturated values above the cap still have their actual height in the statistics. Keep terrain contours visually distinct from the flight color encoding. A side-view plot is optional, not required; first-person 3D is deferred.

### 5.3 Agreed post-throw UX — swipe-up insights

Flight takes priority on screen. Do not cover the trajectory with diagnostics during playback. When the disc lands, show a compact bottom sheet with a drag handle, basic outcome values and the option to review details. The player swipes up for technique insights and down to return to the field. Include a tappable handle/accessible alternative. Keep replay and next-throw actions available without navigating away or mutating the score again.

```text
PLAYBACK / COLLAPSED                  SWIPE UP / EXPANDED
┌─────────────────────────┐          ┌─────────────────────────┐
│ ← Driving range      ⚙ │          │ ← Driving range      ⚙ │
│ Throw #4 · Midrange     │          │ Reduced/partly visible  │
│                         │          │ field + trajectory      │
│ 60m ─────── ◎ ──────── │          ├─────────────────────────┤
│           ● landing     │          │          ━━━            │
│ 40m ────╮───────────── │          │ Throw insights          │
│         ╰╮ warm/high    │          │                         │
│ 20m ─────╯──────────── │          │ Bank         Direction  │
│           | cool/low    │          │ 21° hyzer    12° right   │
│           ● tee         │          │ [disc tilt]  [arrow]     │
│ Height 0 ─── 5 ─── 10+m│          │ Launch       Speed      │
│ Replay     Trail toggle │          │ 14° upward   17.6 m/s    │
├─────────────────────────┤          │ [angle]      [gauge]     │
│          ━━━            │          │ Max height: 7.8 m       │
│ Distance  Miss   Time   │          │ Developer diagnostics ▾ │
│ 58.6 m    5.8m   4.2s   │          │                         │
│ ↑ Swipe up for insights │          │ Replay      Next throw  │
│          Next throw     │          └─────────────────────────┘
└─────────────────────────┘
```

Illustrative UI values and paths, not results of a simulation. Layout is a design reference, not a pixel-perfect spec. A hidden sheet during playback, collapsed sheet after landing, and expanded insight sheet are the three presentation states. Keep outcome controls available appropriately in the result phase. Manual playback is initiated before these post-flight states.

### 5.4 Shared analysis content

| Level | Content |
|---|---|
| Compact outcome | Horizontal throw distance, target miss or remaining distance when applicable, flight duration; target hit, collision/OB and score when relevant. |
| Expanded flight outcome | Maximum height above local ground, additional mode-specific results. |
| Expanded technique | Four illustrated metrics: bank/hyzer/anhyzer (tilted disc), release direction relative to aim (arrow), vertical launch angle (side-angle arrow), simulated release speed/power (gauge if a calibrated scale exists). |
| Developer diagnostics | Sensor duration/counts/frequency, gaps/clipping/noise, estimated physical speed, validity/calibration diagnostics, motion/physics timing, request RTT and payload sizes, actual execution tier, fallback attempts, throw/model/backend identifiers. |

Distinguish measured sensor data, estimated controller parameters and simulated flight outcomes. Do not present an arbitrary quality score, real-disc spin or unvalidated coaching in the baseline. Mode-specific statistics: range best/average distance and target miss, disc golf throws/penalties/par/remaining distance, putting success rate and miss distance. Advanced diagnostics are expandable within the sheet or accessible through Developer tools, not persistent screen clutter.

### 5.5 Settings, statistics and player profiles

| Setting or feature | Timing / scope |
|---|---|
| Dominant hand, haptics, trajectory trail preference | Stage 3–4; local preferences as relevant features appear |
| Edge server address and development connection settings | Stage 3; local |
| Current disc/technique, aim/grip calibration, target distance | Session state; retain between throws as appropriate |
| Force edge, force cloud, automatic routing | Stage 5; local preference |
| Wind: none/custom/real-world | Stage 6 |
| Range session statistics | Stage 3 onward |
| Cloud-backed saved result retrieval | Stage 5 |
| Historical statistics and persistent player profile | Stage 6 (profile refinement, not required for baseline) |

Use lightweight local preferences (DataStore candidate), not a full local database unless justified. An anonymous authenticated identity in Stage 5 is distinct from a user-facing player profile. Stage 6 may build personal records, preferences, throw history and trends on saved results. Full registration, account recovery, cross-device synchronization and public leaderboards are not baseline requirements. Reuse anonymous identity for a profile when appropriate. Do not promise persisted grip/aim validity merely because a player profile exists.

## 6. Architecture and data contracts

### 6.1 Android and backend

Use native Android with lightweight MVVM, observable ViewModel state and lifecycle-aware capture. Keep high-frequency raw samples outside normal UI state. Device/data services handle sensors, files and networking; pure functions handle game rules and transformations. Start with one app module and ordinary packages; preserve existing configuration. Add abstractions only when they serve a real feature.

Run the same motion-analysis and physics modules in a PC edge backend and cloud backend, with configuration-specific persistence integration. The PC must perform meaningful computation, not proxy every simulation to cloud. Use a small HTTP service and pure numerical modules.

```text
THREE-TIER                          TWO-TIER
Android phone                       Android phone
    |  throw request/result             |  throw request/result
    v                                   v
Edge PC                             Cloud backend
Motion + physics                    Motion + physics
    |  protected save/read             |  protected save/read
    v                                   v
Cloud API / Firebase                Cloud API / Firebase
```

The phone captures, renders and applies the common game rules; the backend estimates initial conditions and returns flight/events. In three-tier mode, the edge also forwards accepted records to cloud and retrieves cloud data. Without internet, a reachable edge can still simulate while saves remain pending. Fully disconnected on-device simulation is outside the baseline.

### 6.2 Versioned request/result contract

Start with REST/JSON over HTTP and include IDs/timing from the first API call. Define only the fields needed for each increment, while documenting units, coordinate conventions and clock basis. Use portable values rather than Android-specific objects.

| Record | Core contents |
|---|---|
| Throw request | Stable throw/session ID; mode, course/version and current lie or range configuration; recording/release time and aim/grip metadata; disc/technique/handedness; processing/physics version. Freeze wind/random seed if introduced. |
| Result | Same throw ID; validity and estimated release parameters; time-stamped trajectory; target/ground/obstacle events; landing and flight statistics; timings and actual execution tier. |
| Accepted saved record | Owner/session/throw identity, accepted result or sufficient summary and trajectory for replay, mode/course/version, disc/technique, target configuration, score change, relevant statistics and processing metadata. |

Save structured results and scores, not raw sensor recordings by default. Camera images are never stored for calibration. Physical aim orientation is not part of normal cloud history; it is sent only as needed for computation. Explicit developer dataset export/upload can be a later separate object-storage use case. Bound payload sizes and decide how much trajectory detail to persist based on measured storage costs and replay needs. Do not silently discard information needed for historical statistics.

### 6.3 Routing, durable persistence and ownership

Stage 3 uses a manually configured edge PC address. Stage 5a adds forced edge and forced cloud modes, then Stage 5c automatic edge preference with bounded fallback for appropriate connectivity/timeouts. Forced modes do not silently switch tiers during measurements. Avoid probing an unavailable PC on every throw; use a simple reachability/backoff policy. Invalid motion input is not a reason to repeat elsewhere.

- Use the same throw ID and frozen inputs across retries/fallback; accept one result for the active throw, ignore stale results and apply score/lie once.
- Separate simulation completion from save completion. Playback can proceed while the result is awaiting persistence.
- Store accepted result/score together in a durable local pending record before claiming it is safely queued. Preserve pending records across restart, with visible pending/saved/error state. A small file-backed queue is sufficient initially.
- Retry accepted saves without resimulating; deduplicate by owner/session/throw and reject conflicting records rather than silently overwriting. A lost acknowledgement must not cause another score update.
- Demonstrate edge-to-cloud save and retrieval, with owner checks and real network communication. Use authenticated identity, not a random device/player identifier alone. Do not embed cloud secrets in the app. Ensure edge forwarding has an authorized user context and cloud rules/service enforce ownership.
- Stage 5c planned notification: meaningful transitions between available edge (three-tier) and cloud-only (two-tier) routes. Distinguish reachability from the actual route of a completed throw; no notification on every probe. Respect notification permissions/preferences and avoid misleading availability claims.

### 6.4 Technology direction

Google Cloud and Firebase are the selected ecosystem. Cloud Run, Firebase Authentication (anonymous), Firestore and Docker are candidates for the concrete deployment; use Terraform to manage relevant infrastructure in Stage 5a. Use cloud logging for request timing and operational evidence. Confirm compatible services, permissions, costs and versions during implementation. Kotlin/Compose, coroutines/StateFlow, CameraX, an HTTP client and Python/FastAPI with numerical libraries are the working stack/direction; inspect the existing repository before adding dependencies or changing implementation. Prefer one shared backend image where practical. Do not provision billable infrastructure without approval.

## 7. Incremental delivery plan

Each row is a reviewable outcome; split further when necessary. Keep the app buildable. Stage 2 motion feasibility and Stage 3 synthetic physics work can proceed independently, but real-gesture range play requires both.

| Stage | Deliverable | Acceptance check |
|---|---|---|
| 0 — Skeleton (reported done) | Native project, ViewModel, observable state, build/run setup. | Confirm existing build and launch state when inspecting repository. |
| 1 — Capture (reported done) | Lifecycle-aware sensors, hardware release/cancel, local JSON export and diagnostics. | Confirm existing real-device capture, timestamps and interruption behavior; do not rebuild unnecessarily. |
| 2a — Characterization | Inspect P20 Pro sensor limits, sample rates, clipping, noise, drift and timestamps. | Record actual evidence from device/exports. |
| 2b — Calibration | CameraX landmark reference, neutral grip and per-technique offset mechanism; initial technique. | Demonstrate aim-to-grip transition, session reuse and manual recalibration. |
| 2c — Motion estimation | Offline pure backend functions and visual release diagnostics over exports. | Known fixtures and labeled gestures show meaningful power, direction, bank and launch estimates. |
| 2d — Feasibility gate | Pilot, power mapping, held-out repeatability and fallback decisions. | Record tolerances and pass/fail evidence. Do not claim real-gesture playability if direction fails. |
| 3a — PC simulation integration | REST API, shared contract, ballistic engine, synthetic/recorded inputs, timing logs, replay script, top-down animation. | Analytical checks and real phone receives/displays timed trajectory. |
| 3b — Driving range | Integrate real gestures, lift/drag and bank curvature, permanent range with fixed tee, distance grid, optional target, basic session stats, heat trail and manual playback; swipe-up insights. | Repeated meaningful real throws; target miss and visualization correct; replay/cancel/retry safe. |
| 4 — Disc golf gameplay | Three bundled varied-elevation holes; all three discs; backhand/forehand/putting and handedness support, reusable session grips; simple collisions, scoring, OB, next lie; haptics if not yet added; range trajectory comparison. | Complete all three holes on device; verify target/terrain/obstacle crossings, score and reset/next lie; demonstrate disc/technique switching. |
| 5a — Cloud computation | Deploy shared backend using selected stack, container/managed service, Terraform and logging; forced modes. | Identical inputs on edge/cloud, actual route and timing recorded. |
| 5b — Durable results | Anonymous auth, protected save/read, edge–cloud integration, durable pending queue, deduplicated writes. | Retrieve results/scores; interrupt save, restart and retry without loss/duplication; verify owner isolation. |
| 5c — Routing resilience | Automatic edge preference, bounded fallback, stale-response protection, meaningful tier notification. | Disconnect edge and delay responses; one accepted throw/score/saved record; actual tier visible. |
| 5d — Academic baseline | Repeatable tier comparison, targeted tests and documented demo. | Demonstrate both topologies, cloud retrieval, real gestures and measured results with limitations. |
| 6 — Training refinements | Dedicated putting, custom/GPS wind, additional bundled holes, viewing-orientation playback, historical stats and optional persistent profiles; improved disc behavior. | Implement one feature at a time with a specific acceptance check; do not block the Stage 5 demo. |

Stage 4 has deliberately expanded relative to v2. Control its risk by implementing one complete course and one shared height/collision representation first within Stage 4, then adding the two other configurations before declaring the stage complete. Three initial holes, variable terrain and all three discs remain the intended Stage 4 outcome.

## 8. Evaluation and technical checklist

### 8.1 Academic evaluation

The original brainstorm interprets `01_INTRODUCTION_27.pdf` slides 2–4 as requiring mobile sensing, edge computation connected to cloud, cloud API/storage, inter-tier communication and experimental comparison. This revision carries that interpretation forward; it does not independently revalidate the slides or grading rubric. The paper presentation is already complete and separate. Type A/Type B score ranges and the provisional technical checklist are different grading concepts. Confirm actual requirements/credit with the professor.

Collect measurement metadata from the first backend call. Replay identical recordings and frozen configurations through forced edge and forced cloud. Record hardware, network conditions, versions, trial ordering, warm/cold state, retries and failures. Use repeated trials and report sample counts, median and tail latency.

| Metric | Method |
|---|---|
| Release-to-result | Phone-side monotonic time from release to returned accepted result. |
| Request RTT | Phone-side elapsed time from request to result; distinguish setup/capture delay. |
| Backend compute | Local monotonic motion-analysis, simulation and total service durations; never subtract unsynchronized device/server timestamps. |
| Communication | Request/response sizes, actual execution tier, fallback attempts, failures/success rate. |
| Persistence | Separate save/retrieval timing and durability tests from simulation latency. |
| Controller | Separate repeatability and validity experiment; avoid unsupported real-world accuracy claims. |

Do not assume edge is faster. The workload may be small; report measured results honestly. Energy, autoscaling and bounded load experiments are optional. Tests cover coordinate/calibration transforms, release timing, analytical ballistics, bank response, course/terrain/target crossings, rules/scoring/OB, retry/stale result handling, deduplication and owner access. Device checks cover buttons/grip/camera/sensors/lifecycle. Final demo must use real captured gestures and real offloaded computation, not just fixtures.

### 8.2 Updated checklist priorities

The tracked project list uses numbers 15–42 (27 technical items plus project type). These labels are a planning interpretation, not independently verified awarded points. Reported existing status is not repository-verified. The original brainstorm's checklist grouping differs; confirm the official count, weights and overlapping credit.

| # | Item | Intended meaningful coverage | Status / stage |
|---:|---|---|---|
| 15 | GPS | Regional wind lookup | Planned 6 |
| 16 | MEMS | Accelerometer, gyro, game rotation vector | Reported done 1 |
| 17 | 2D graphics | Height-encoded top-down trajectory and course | Planned 3–4 |
| 18 | CameraX | Physical reference preview and crosshair | Planned 2 |
| 19 | Notifications | Meaningful route availability transitions | Planned 5c |
| 20 | Coroutines/Flow | Observable state and asynchronous work | Reported in use 0+ |
| 21 | REST API | Shared PC/cloud backend API | Planned 3/5a |
| 22 | Other mobile | Button control, haptic feedback | Capture reported; haptics 3–4 |
| 23 | OpenCV/image processing | Only useful reference-processing feature if justified | Parked |
| 24 | ML Kit | Possible QR edge address setup | Parked |
| 25 | On-device NN/LLM | Optional evaluated gesture classifier | Parked |
| 26 | Other processing libraries | Motion analysis/numerical simulation | Planned 2–3 |
| 27 | Other storage | Local key-value preferences (DataStore candidate) | Planned 3 |
| 28 | Local DB/files | JSON exports, durable pending records | Partially reported; 5b |
| 29 | External cloud storage | Accepted results through cloud; explicit dataset object storage if distinct category required | Planned 5b / optional separate object storage |
| 30 | MVVM | ViewModel/data separation | Reported in use 0 |
| 31 | Unit tests | Deterministic controller/physics/routing/rules tests | Reported in place 1; extend |
| 32 | Other architecture | CI (build, tests, lint) and meaningful separation | CI reported in place |
| 33 | Firebase | Authentication and storage integration | Planned 5b |
| 34 | Authentication | Anonymous authenticated identity and owner checks | Planned 5b |
| 35 | VM/container | Shared Docker backend | Planned 5a |
| 36 | Serverless | Cloud Run candidate | Planned 5a |
| 37 | Autoscaling | Managed scaling configuration and bounded load test if justified | Parked |
| 38 | Load balancer | Managed request distribution; explicit resource only if necessary | Parked |
| 39 | Database | Protected saved results/scores and deduplication | Planned 5b |
| 40 | Terraform | Infrastructure definition | Planned 5a |
| 41 | Other cloud | Cloud logging and timing evidence | Planned 5a |
| 42 | Three-tier project type | Actual PC processing plus edge–cloud communication; forced two-tier comparison | Planned 3–5d |

23 of 28 tracked entries are reported in use/implemented or planned (including project type); five are parked. This is neither a guaranteed score nor a claim all 23 are complete. Confirm separate credit for numerical processing, cloud DB vs external object storage, CI/architecture, managed container/serverless/autoscaling/load distribution, and whether autoscaling requires an experiment. Do not build artificial features only to check boxes. Cloud coaching does not count as an on-device model. Revisit parked items only after the main baseline and grading clarification.

## 9. Refinements and working rules

### 9.1 Stage 6 priorities and later extensions

- **Putting:** independent fixed/progressive putting mode using shared components and putter.
- **Weather:** no wind baseline, custom wind first, then regional weather via GPS. Freeze wind per session (or explicit new conditions) and define mapping to course axes; a weather/location failure permits no/custom wind. GPS is not used for precise aiming or course localization.
- **Presentation:** stable viewing-orientation playback with manual fallback; more bundled single holes; refined trajectory/history UX. First-person 3D is a separate optional increment after the 2D baseline.
- **Personalization:** historical performance, personal records and optional persistent player profile. Optional persisted grip offsets require validation after orientation resets; do not persist aim as if a new sensor session shares the old frame.
- **Physics:** more realistic turn/fade/stability, wind and optional deflection/ground effects only after basic behavior is reliable.
- **AR (later):** manually anchor a target and simple bounds in a local metric frame, reuse simulation. Regular AR play requires moving to the lie; AR putting stays stationary. GPS/photos may help rediscover a location but cannot restore precise anchors; start with manual re-pinning. No AR dependency of the academic baseline.
- **ML/coaching (optional):** evaluate a technique classifier with labeled/held-out captures only if useful; cloud coaching uses structured estimates asynchronously, never changes physics/scoring or claims validated real-world technique assessment.

Advanced reconstruction, full course editing, multiplayer, public leaderboards, account recovery and elaborate on-device simulation remain outside the baseline.

### 9.2 Open implementation decisions

Do not settle these through speculative design now: exact grip/device axis conventions and sensor thresholds; power mapping and numerical coefficients; concrete terrain representation and hole parameters; target radius and height interval; absolute-height palette/cap; precise trajectory persistence format; backend authentication forwarding and deployment settings; test counts and professor grading clarification. Stage 2 diagnostics may begin offline and evolve into Android UI. The first playable stage depends on evidence from the actual P20 Pro, particularly directional repeatability.

### 9.3 Working rules for implementation agents

1. Inspect the actual repository and preserve existing configuration. Treat Stages 0–1 as reported completed, verify relevant functionality, and avoid reimplementing it unnecessarily.
2. Implement only the requested increment. Keep UI, capture, networking and pure computations separable without speculative frameworks or empty packages.
3. Record decisions, units, assumptions, limitations, test fixtures and run commands alongside the project. Label mock inputs and provisional UI values.
4. Report actual verification, failures and the next small task; do not claim an unperformed device test, deployment or measurement.
5. Keep secrets/private captures out of version control. Camera preview is transient; raw export/upload is explicit. Obtain approval before provisioning billable resources.
6. Preserve the agreed mode hierarchy, shared gameplay and shared swipe-up throw analysis. Avoid building separate pipelines for each mode.

**Next implementation prompt:**

> Read `brainstorm-v3.md` and inspect the existing DiscLab Android project and Stage 1 capture/export format. Implement or verify Stage 2a only: characterize the actual Huawei P20 Pro sensor sources, ranges, sampling intervals, clipping/gaps, stationary noise and timestamp alignment; establish a small repeatable device test and document observed results or what still requires a physical-device run. Preserve the current capture workflow. Do not implement networking, full gameplay, cloud deployment or later-stage dependencies. Identify the smallest next task for guided CameraX aim calibration and neutral grip calibration (Stage 2b).
