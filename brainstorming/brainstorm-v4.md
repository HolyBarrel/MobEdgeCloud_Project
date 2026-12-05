# DiscLab — Incremental project brief

**Subtitle:** A Motion-Based Disc Golf Training Simulator  
**Course:** Mobile, Edge and Cloud Computing — Sapienza University of Rome  
**Version:** 4 · 5 December 2026  
**Status:** Stages 0–2 are implemented; Stage 2 (controller feasibility, v0.2.0) has promising real-gesture results but release timing still needs validation. Stages 3–6 are planned.  
**Next implementation task:** Stage 3, batch 1 — the PC REST API with the hybrid release and the power curve, the ballistic baseline, the phone sending its last throw, and top-down playback.

This revision supersedes `brainstorm-v3.md`, which is kept as a record. It retains that revision’s streamlined scope, records the reported Stage 2 implementation and evidence, and settles two Stage 3 design decisions: hybrid release timing and two power modes (with a visible release-speed overlay). Stages describe outcomes, not deadlines. Do not interpret this document as one coding task. Implementation status and measurements were checked against the repository and the recorded sets on 5 December 2026; they are pilot results, not accuracy measurements.

## 1. Concept and scope

DiscLab uses an Android phone as a motion controller for a virtual disc. The player makes a comfortable, controlled throwing gesture and releases a hardware button to complete the throw, without letting go of the phone. The backend estimates the effective release between the swing’s speed peak and the button release. An edge PC or a cloud backend analyzes the captured motion, simulates the flight and returns a timed trajectory. The phone handles interaction, calibration, capture, rendering and game rules.

It is a motion-controlled training game, not an instrument that predicts real flights. Priorities: repeatable power, motion-derived direction and meaningful hyzer/anhyzer. Enhanced Mode maps safe gesture intensity onto virtual disc speed; optional Realistic Mode uses the estimated peak phone speed without amplification. Both share the same controller and physics. The virtual environment sets distances independently of the room.

| Stage | Outcome |
|---|---|
| 2 — Controller feasibility (implemented) | Camera aim, neutral grip, recording v2 and offline motion estimation work. Real backhand tests support peak-based direction, bank and power; the final hybrid release needs Stage 3 validation. |
| 3 — Driving range | One stage in three batches: PC backend with ballistic, then bank-responsive flight; hybrid release, Enhanced/Realistic power modes, a driving range played with real gestures, height-colored 2D playback, a release-speed overlay and a result sheet. |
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
4. Hold volume-down to record and release it to complete the gesture. Keep hold of the phone. A vibration confirms the button release after the recording tail. The backend estimates the effective release (§3.3).
5. The backend analyzes and simulates. A different vibration says the result is ready, and the player turns the phone back to look.
6. Start playback manually. The disc animates on the top-down view with a height-colored trail and a visible virtual release-speed overlay. The selected power mode is frozen for the throw.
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

### 2.3 Two-step calibration (Stage 2c, implemented)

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
- The frame drifts, and the app cannot detect drift independently. On the demonstration phone, the reported drift is about 10° in five minutes. The app asks for a new aim after 2.5 minutes; the interval is a practical mitigation, not a guarantee of heading accuracy.
- A live readout of heading relative to the aim checks calibration and helps measure drift. Volume-down or an on-screen tap confirms either calibration step.
- One aim reference serves the session. Grip offsets are per technique and session-only, and changing the grip invalidates its offset. Stage 2 calibrates one technique; others follow in Stage 6. No automatic technique recognition.
- Recording format v2 stores the calibration in effect when volume-down is pressed. Re-aiming later does not change an existing recording.

### 2.4 Capture and feedback

Capture is done (Stage 1): volume-down starts the recording, key-up is the authoritative interaction release and end-of-gesture event, repeats are ignored and interrupted gestures are cancelled. The original button timestamp remains unchanged; the effective simulated release is estimated separately by the backend (§3.3). Use low-to-moderate gestures in clear space and never let go of the phone.

Haptics (Stage 3, batch 3): the release confirmation vibrates once the recording's 200 ms tail has ended, so the vibration is not in the samples. A different pattern marks the ready result. A setting switches both off.

Playback starts manually through Stage 5. Stage 6 may start it when the phone reaches a stable viewing orientation after the result has arrived, with the manual start as fallback.

## 3. Motion processing and feasibility gate

The Huawei P20 Pro is the demonstration device. Stage 2 (v0.2.0, 5 December 2026) implemented the calibration and offline numerical pipeline. The evidence supports moving into Stage 3, with the effective release moment and virtual flight tuning as explicit validation tasks. No real-disc accuracy is claimed.

### 3.1 Device behavior and Stage 2 evidence

Measured in Stage 1:

- Accelerometer and gyroscope: 250 Hz, with ranges of ±78.45 m/s² and ±34.9 rad/s. Game rotation vector: 100 Hz. Delivery lag: 7–9 ms on average. No dropped samples in the reported measurements.
- The key and sensor clocks differ by hours after deep sleep; recordings hold every time on the sensor clock.
- A real throw: the phone is still for most of the hold, and the swing takes the last 350 ms. Angular velocity peaks near 10 rad/s 60 ms before button release, and acceleration near 35 m/s² 20 ms after it. The strongest accelerometer axis reached about 33% of its range in that recording; the strongest pilot throw reached 76%, so very strong gestures come close to clipping.

Implemented in Stage 2:

- CameraX aim and neutral grip calibration, live relative heading readout, timed re-aim prompt (2.5 minutes), and recording format v2 with the calibration frozen at press.
- Pure Python validation, clipping checks, pre-swing still-window detection and stationary-noise checks, world-frame rotation, gravity removal and velocity integration. Reports per labeled set and a feasibility pass/fail gate. No HTTP API yet.
- Estimates of button-release speed, peak speed, direction, launch angle and bank. Synthetic gestures with known answers were recovered within 0.2% and 0.1° in the reported tests.
- The initial power mapping is linear, mapping 2–7 m/s peak phone speed to 8–24 m/s virtual speed; it rejects a peak below 1.5 m/s as too small and holds 1.5–2 m/s at 8 m/s. Stage 3's first batch replaces it with §3.4.
- `backend/report.py --at-peak` moved a recording's release to its speed peak in a copy, checked only after the original passed the quality check. Stage 3's first batch (#56) replaced the copy with `release.estimate(alpha=…)`, which reads the original capture's estimate at the effective time; `--at-peak` is now `--alpha 0`.

Reported real-gesture evidence (right-hand backhand, one phone):

| Measurement | Observed result |
|---|---|
| Gentle peak speed | 2.5–2.9 m/s |
| Neutral peak speed | 3.7–4.3 m/s |
| Strong peak speed | 5.1–6.9 m/s |
| Direction at peak | Neutral within 4° of aim; left +26°, right −10° and −42° |
| Bank at peak | Hyzer −48° and −24°; anhyzer +41° and +33° |
| Direction/bank signs at peak | All correct in the reported calibrated set |
| Button timing | 76–223 ms after peak speed |
| Direction change from peak to button | 13–56° rightward; 35° average |
| Signs at button release | 5 of 7 correct |
| Launch angle | +11° to +32°; unverified |
| Aim calibration | Near 0° at the landmark; about +25° left and −25° right |
| Heading drift | About 10° in five minutes |
| Neutral peak speed, calibrated session | 2.5–2.9 m/s, against 3.7–4.3 m/s in the pilot session the same evening |
| Bank against the pilot's neutral throws | Hyzer clear; anhyzer −18° and +11° at peak, not distinguishable |
| Recording size and backend time | 64 KB of JSON (median of 25; at most 81 KB); validation, quality check and estimate 3.6 ms median, 6.9 ms max on the development PC |

Two consequences. Power separates within a session, but the neutral throws of the calibrated session were about a third slower than the pilot's, so the release-speed overlay (§5.2) is the player's main feedback on power. And the bank is judged against the grip calibration, which is what gameplay uses: against the neutral throws the pilot's anhyzers were unclear, against the grip every calibrated bank sign is right.

These are pilot observations, not ground-truth accuracy measurements. They do not establish that the original button-time estimator, the eventual hybrid estimator, all repeatability thresholds or a separate held-out set have passed. Forehand, left-handed throws, putting and other phones remain unvalidated. Keep captures at no more than 14 throws per capture session; test on the phone by sideloading a test APK.

### 3.2 Backend motion estimation

Keep the pure numerical functions independently testable and reusable by the PC and cloud service:

1. Validate streams and timestamps, check clipping, find a still window inside the hold and characterize stationary noise. Reject clipped, never-still or invalid gestures with actionable feedback.
2. Align orientation to accelerometer timestamps, rotate acceleration into the fixed orientation frame and remove gravity exactly once. No low-pass filter is implemented; the estimates use the raw samples, and a filter is added only if a comparison shows that it helps.
3. Integrate from the still window’s zero-velocity assumption with bias and drift mitigation. Retain the velocity and orientation history up to button release, including the peak speed and its time. No double integration of position.
4. Determine the effective release time (§3.3). Derive horizontal direction and launch angle from the velocity, and bank from the orientation and grip offset relative to the launch direction. Use documented signs for the technique and hand. A short directional averaging window (40 ms in the code, `DIRECTION_WINDOW_NS`) may improve stability; validate it around the chosen effective moment without including unrelated follow-through.
5. Set virtual release speed from peak phone speed and the chosen power mode (§3.4), and release position from the current lie and fixed release height. Pass one coherent set of initial conditions to the physics engine.

Do not treat the phone’s speed at button-up as power. The phone never leaves the hand; disc spin is not measured. Nose angle is distinct from vertical launch angle and remains deferred. Launch-angle clamping or other tuning is not established yet; inspect recorded and simulated results before choosing it.

### 3.3 Decision 1 — Hybrid effective release (Stage 3)

**Agreed:** keep button release as the explicit player interaction, but estimate the simulated physical release between peak speed and button-up. The button completes the capture; it does not have to coincide with the state used to initialize the virtual disc. This addresses the observed braking and rightward rotation after peak speed, without aim snapping.

```text
Phone speed
  ^                 peak
  |                  ●
  |               /     \         braking / follow-through
  |             /         \____ ● button-up
  |___________/____________________________> time
                     |<---------->|  76–223 ms (observed)
                     |    ^       |
                     | effective  |
                   alpha=0      alpha=1

                Gesture ends at button-up.
                Direction, launch and bank use the effective time.
                Power uses peak speed, independently of alpha.
```

Conceptual curve, not a recorded trace.

`t_effective = t_peak + alpha * (t_button - t_peak)`, with `0 <= alpha <= 1`.

| alpha | Configuration | Use |
|---:|---|---|
| 0.00 | Peak only | Strongest observed baseline |
| 0.25 | Early hybrid | Starting default for live play |
| 0.50 | Midpoint hybrid | Dropped after the offline comparison |
| 1.00 | Button only | Original baseline |

The hybrid policy is selected; its exact alpha is not yet fixed. Start comparisons with an early hybrid candidate, and use the same recorded throws for all values before live playtesting. Keep alpha a developer-tunable parameter, not a normal gameplay setting. Select and document a default using direction/bank repeatability, plausible launch angles and actual flight feel. Compare against both endpoints; do not assume any intermediate value improves the estimates.

**Offline comparison (5 December 2026).** The same recordings, each checked for quality up to its key-up and then moved to `t_peak + alpha (t_button − t_peak)` in a copy, as `report.py --at-peak` does; the still window was the same in all 46 moved copies of the usable recordings, so the integration matches the original:

| alpha | Pilot, vs. neutral: direction sign, spread | Calibrated, vs. aim and grip: signs right | Calibrated neutral vs. aim | Launch angle, pilot / calibrated |
|---:|---|---|---|---|
| 0.00 | 1.00, 23° | 7 of 7 | +0.8°, +4.0° | +11…+32° / +10…+43° |
| 0.25 | 1.00, 27° | 7 of 7 | −1.4°, −2.2° | +12…+39° / +19…+39° |
| 0.50 | 0.75, 30° | 7 of 7 | −4.5°, −9.3° | +13…+43° / +26…+40° |
| 0.75 | 0.75, 35° | 7 of 7 | −8.0°, −21.5° | +14…+49° / +24…+42° |
| 1.00 | 1.00, 40° | 5 of 7 | −12.0°, −36.2° | +15…+61° / +21…+53° |

Power is the same at every alpha (variation 0.21, separation 2.14 in the pilot). alpha = 0 and 0.25 keep every sign and the neutral throws within 4° of the aim; from 0.5 the neutral throws drift right past 5° and the launch angles grow, at 0.5 and 0.75 the pilot loses a direction sign, and at 1.0 two calibrated signs are wrong. Live play therefore starts at alpha = 0.25 with alpha = 0 as the reference, and Stage 3's second batch chooses between the two by flight feel; 0.5 and above are no longer candidates. Two throws per label are few, so the choice is rechecked on new captures. Stage 3's first batch adds `--alpha` to `backend/report.py` on the new estimate below, so the table can be regenerated.

**Validity stays tied to the key-up.** The capture is validated and quality-checked once, as recorded: clipping is judged from the press to the key-up, and the still window and the integration come from that check. Only direction, launch angle and bank are then read from the velocity and orientation history at the effective time; the release timestamp is never moved to make a second, shorter capture that could hide clipping between the effective release and the key-up. A regression test rejects a capture with a clipped sample in that interval at alpha = 0 and at 0.25. Use the peak within the valid pre-button swing. Evaluate all three directional/orientation parameters at the same effective moment (interpolating or using a documented local window). Do not interpolate the peak and button angles themselves. Post-button samples may assist filtering but cannot move the effective release beyond the button. Retain both timestamps, effective timestamp and the timing configuration in diagnostics and processing metadata. Replays and retries use the same chosen configuration.

```mermaid
flowchart TD
  B[Button-up: complete gesture] --> V[Validate and estimate velocity history]
  V --> P[Peak phone speed and peak time]
  P --> H[Hybrid effective time: peak to button]
  H --> A[Direction, bank, launch angle]
  P --> M[Selected power mapping]
  A --> F[Shared flight engine]
  M --> F
  F --> R[Timed trajectory and result]
```

### 3.4 Decision 2 — Enhanced and Realistic power modes (Stage 3)

Both modes use the same validated peak phone speed, hybrid direction/bank/launch estimate and physics engine. Only the initial virtual release-speed magnitude differs. Enhanced is the default for comfortable indoor play. Realistic is an optional unamplified speed setting, not a claim that the phone measures an actual disc release or that the flight model is scientifically accurate.

| Mode | Mapping |
|---|---|
| Enhanced Mode (default) | Continuous, bounded piecewise-linear amplification |
| Realistic Mode | `v_disc = estimated peak phone speed` (no amplification) |

Agreed initial Enhanced mapping:

| Estimated peak phone speed | Virtual release speed |
|---|---|
| Below 2 m/s | Held at 8 m/s down to 1.5 m/s; below 1.5 m/s the gesture is rejected as too small (the current `power.py` rule) |
| 2–3 m/s | 8–12 m/s |
| 3–4.5 m/s | 12–18 m/s |
| 4.5–6.5 m/s | 18–24 m/s |
| Above 6.5 m/s | Cap at 24 m/s |

Use continuous linear interpolation between the knots `(2,8)`, `(3,12)`, `(4.5,18)`, `(6.5,24)` in m/s. The first two segments have the same slope (4); the upper segment has slope 3. Keep the knots configurable for developer tuning, not separate discrete power bands. Stage 3's first batch puts these knots into `backend/disclab/power.py` in place of the linear map, so the provisional mapping never reaches gameplay; Realistic Mode is the same function with the identity as its preset. All gestures must still pass sensor quality and motion validity checks in either mode. A clipped gesture is invalid even if the speed cap would hide its magnitude.

```text
Virtual disc speed (m/s)
24 |                          ●──────── Enhanced cap
   |                     ____/
18 |                ●___/
   |             __/
12 |          ●_/
 8 |     ●___/
   |
 0 |________________________________________________
      2      3      4.5     6.5     Peak phone speed
                                   (m/s; schematic)
```

The diagram shows Enhanced Mode schematically. Realistic Mode is the straight line through the origin with slope 1. Its flights are a few meters long (about 3–6 m ballistic at 5–7 m/s), so it shows what the amplification does rather than being a separate way to play. The knot table and identity equation define the exact mappings.

| Example peak speed | Enhanced | Realistic |
|---:|---:|---:|
| 2.5 m/s | 10 m/s | 2.5 m/s |
| 4.0 m/s | 16 m/s | 4.0 m/s |
| 5.0 m/s | 19.5 m/s | 5.0 m/s |
| 6.5 m/s | 24 m/s | 6.5 m/s |
| 7.0 m/s | 24 m/s | 7.0 m/s |

The initial 8–24 m/s range is intended to give useful virtual distances without requiring a forceful physical swing. Tune it against the aerodynamic driving range, not ballistic distances alone. Do not raise the ceiling merely to encourage stronger gestures. Keep one shared mapping across disc types; disc-specific flight behavior belongs to the physics model. Revisit the low end in Stage 6 for gentle putting.

The player selects the mode in Settings; persist it locally. Freeze the selection with each throw: the request carries the mode's knots and alpha as values, so the backend stays stateless, the edge and the cloud cannot disagree, and replaying a frozen request is exact. Report the applied configuration. Switching modes must not change an existing replay or mix performance comparisons without labeling the mode. Display virtual release speed in the top-down view (§5.2) and physical speed, amplification factor and mode in the expanded insights (§5.3).

### 3.5 Feasibility gate and Stage 3 validation

The Stage 2 pilot provides evidence for power and peak-time direction/bank. Keep the gate as an ongoing validation check rather than claiming that a hybrid policy has already passed it.

| Test | Evidence or next check |
|---|---|
| Power | Gentle, moderate and strong groups separate in the pilot. Verify repeatability and controllable Enhanced distances. |
| Direction | Peak-time signs are encouraging; compare candidate alpha values on the same recordings, then new gestures. |
| Bank | Opposing banks are distinguishable at peak; recheck at the selected effective time and verify opposing curvature in Stage 3's second batch. |
| Launch | Inspect the unverified positive angles; tune only if evidence and flight behavior warrant it. |
| Validity | Reject clipping, too-small and never-still gestures; retain diagnostics. |
| Calibration | Re-aim after the current 2.5-minute interval and after reference loss; measure residual drift. |
| Power modes | Same capture and configuration except power mode: identical direction, bank and launch, correct speed mapping and stable replay. |

Gate status on the Stage 2 sets: power separation (2.14) and every calibrated sign up to alpha = 0.75 pass; power variation (0.21 against 0.20) just fails; the direction spread is 23° at the peak against a 10° limit, driven by the two right throws (−8° and −41° in the pilot, −10° and −42° in the calibrated set), and fails at every alpha. Two throws per label cannot tell whether the spread comes from the gesture or the estimate, so Stage 3's live throws recheck it.

Original provisional targets: power variation of 15–20% or less between equal gestures, at least 90% correct sign on opposing direction and bank gestures, direction spread of 5–10° or better. The original drift target of below 5° in five minutes was not met in the reported measurement; the timed re-aim prompt mitigates it. Define each metric, tune on pilot recordings and check a separate set before declaring success. Keep labels and configuration with the evidence. Repeatability is not accuracy.

For Enhanced Mode, gentle/moderate/strong gestures should feel distinct; stronger valid gestures should generally increase distance in controlled comparisons (fixed angles and disc, within the intended flight regime), without requiring unsafe effort. Check mapping continuity, cap, validity and the 1:1 Realistic identity independently of physics. Tune actual flight behavior on the phone.

Fallbacks: retain the peak-only baseline for comparison if hybrid direction is unreliable. If integrated direction remains unstable, evaluate the phone-heading alternative against the same captures. If neither direction method repeats, continue controller experiments; synthetic-input simulation and UI work can proceed, but no playable gesture interface is claimed. Never conceal a failure with aim snapping. Each additional technique and handedness needs a small feasibility gate before it is enabled.

### 3.6 Diagnostics

Stage 2 provides offline reports per recording and labeled set. Preserve sample quality, validity, direction, bank, launch angle, peak and button speed, timing difference and feasibility checks. Stage 3 adds the candidate/selected effective release, alpha, mode, physical peak speed, mapped virtual speed and amplification. These feed the reusable result sheet and developer tools. Fixture data is labeled as such.

## 4. Simulation, modes and rules

### 4.1 Physics progression

One versioned engine with configurable disc profiles, tested on known inputs independently of the sensor estimation.

| Increment | Scope |
|---|---|
| Stage 3, batch 1 — Ballistic | Gravity, initial velocity and flat ground, checked against the analytical solution. It stays as the regression baseline. |
| Stage 3, batch 2 — Basic aerodynamic | Simplified lift and drag with bank-dependent curvature, for one disc profile. Opposite banks curve in opposite directions, power changes the distance and launch angle changes the ascent. |
| Stage 6 | Wind; driver, midrange and putter profiles; speed-dependent turn and fade; obstacle and terrain contact. |

Ballistic flights are short (about 18 m at 20 m/s, 10° and a 1 m release height), so distances and the Enhanced mapping are tuned in the second batch. The engine consumes the initial speed selected in §3.4, not the raw button-release speed. Both power modes use the same equations. Choose the integrator, the time step and the coefficients in the increment that needs them. No elaborate rotational dynamics, no artificially expensive workload and no real-disc accuracy claims. Meters and seconds in the backend's existing frame: right-handed, z up, x forward along the aim (or the line from the lie to the basket) and y to the left. Angles are counter-clockwise seen from above, so positive is left, as `direction_deg` and the heading readout already are; no Y-up frame or second sign convention is introduced. The top-down view draws x up the screen and y to the left.

The first batch builds the fixed-step integrator with the aerodynamic forces set to zero and tests it against the closed-form solution, so the second batch only adds forces. The trajectory is returned at fixed 20 ms samples, independent of the integration step: a 5 s flight is about 250 samples, under 10 KB of JSON. In the simplified model the lift tilts with the disc, so a flight curves toward the lowered edge whatever the hand; only the hyzer/anhyzer label depends on hand and technique (for a right-hand backhand, hyzer is a negative bank).

### 4.2 Driving range (Stage 3, a permanent mode)

Unlimited free throws from a fixed tee toward a fixed forward direction, on a distance grid. Session statistics stay in memory: attempts, last distance and best distance. Keep results labeled by power mode and avoid mixing best-distance comparisons across modes without identifying the mode. No obstacles, penalties, scoring or tee movement.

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
- **Stage 6:** obstacles are vertical cylinders that end the flight and drop the disc below the contact point, with no bounce; a disc can pass above one. Terrain contact compares the disc’s vertical coordinate with ground height at its horizontal position, using the documented coordinate convention.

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

**Release-speed overlay (Stage 3, batch 2):** display the virtual disc’s initial release speed prominently in the top-down view from playback-ready through playback and after landing. It is a fixed value for the throw, not instantaneous flight speed. Label it “Release speed” and indicate Enhanced or Realistic Mode. Default display in m/s, with an optional km/h display setting (`km/h = m/s × 3.6`). Physics and data contracts remain in SI units. The overlay stays visible without expanding the result sheet and shows the original result on replay.

### 5.3 Result sheet

The flight has the screen during playback. When the disc lands, a compact bottom sheet appears; the player swipes up for details and down to return to the field. The handle is also tappable. Replay and next throw stay reachable and never change the score.

```text
PLAYBACK / COLLAPSED                 SWIPE UP / EXPANDED
┌────────────────────────────┐       ┌────────────────────────────┐
│ ← Driving range    Enhanced │       │ ← Driving range    Enhanced │
│ 60m ───────────┌──────────┐ │       │ field + height-colored path│
│       ● landing│ RELEASE  │ │       │ Release speed    19.5 m/s  │
│ 40m ──╮────────│ 19.5 m/s │ │       ├────────────────────────────┤
│       ╰╮ warm  └──────────┘ │       │            ━━━             │
│ 20m ───╯────────────────── │       │ Bank          21° hyzer    │
│          ● tee             │       │ Direction     12° right    │
│ Height 0 ── 5 ── 10+ m     │       │ Launch        14° up       │
│ Replay       Trail toggle  │       │ Phone peak     5.0 m/s     │
├────────────────────────────┤       │ Virtual speed 19.5 m/s     │
│            ━━━             │       │ Amplification  3.9×        │
│ Distance 58.6 m · 4.2 s    │       │ Max height     7.8 m       │
│ ↑ Swipe up · Next throw    │       │ Developer diagnostics ▾    │
└────────────────────────────┘       │ Replay        Next throw   │
                                     └────────────────────────────┘
```

Illustrative values, not simulation results; a design reference, not a pixel-perfect spec.

| Level | Content |
|---|---|
| Compact | Throw distance and flight time; in disc golf also the remaining distance, basket hit, OB and score. |
| Expanded | Maximum height, bank (hyzer or anhyzer), direction relative to aim, launch angle, estimated physical peak speed, virtual release speed, selected power mode and amplification factor (1× for Realistic). |
| Developer diagnostics | Sample counts and rates, gaps and clipping, validity, peak/button/effective timestamps, button-time speed, alpha and mapping configuration, motion and physics timings, request round trip, payload sizes, the tier that computed the throw, fallback attempts, and throw, model and backend identifiers. |

Measured sensor data, estimated release parameters and simulated outcomes are labeled as such. No quality score, spin value or coaching. Stage 6 may add drawn figures for the four release values: a tilted disc, a direction arrow, a launch-angle arrow and a speed gauge.

### 5.4 Settings and state

| Item | Scope |
|---|---|
| Edge PC address | Stage 3, batch 1; local preference, the first DataStore entry |
| Haptics switch, trail preference | Stage 3, batch 3; local preferences |
| Throw power mode (Enhanced default / Realistic), release-speed display unit (m/s default / km/h) | Stage 3, batch 3; local preferences |
| Hybrid alpha and mapping knots | Stage 3; developer configuration, not normal player settings |
| Force edge, force cloud, automatic routing | Stage 5; local preference |
| Wind, dominant hand | Stage 6; local preferences |
| Aim and grip calibration, range statistics, current lie and score | Session state, not saved |
| Saved results read back from the cloud | Stage 5b |
| Historical statistics, optional player profile | Stage 6 |

```text
Settings / Gameplay
  Throw power mode
    (●) Enhanced Mode — amplified, controlled gestures
    ( ) Realistic Mode — unamplified estimated phone speed
  Release-speed display: [m/s] [km/h]
  Haptic feedback        [on/off]
  Height-colored trail   [on/off]
```

Local preferences use DataStore Preferences, introduced with the edge address in Stage 3's first batch, not a database. The anonymous authenticated identity of Stage 5 is not a user-facing profile. Registration, account recovery, cross-device sync and leaderboards are outside the baseline.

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
| Throw request | Throw ID (the recording's `recordingId`, a UUID already documented as the throw ID) and session ID; recording v2 with original button-release timestamp and calibration; gameplay mode, lie and range/hole geometry; disc and technique; selected power mode and the release and mapping configuration as values (alpha and the knots). Wind is frozen into the request once it exists. |
| Result | The same throw ID; validity; estimated release parameters including peak phone speed, virtual release speed, power mode, amplification, peak/button/effective timestamps and applied configuration; timed trajectory; target and ground events; landing and flight statistics; timings, versions and actual execution tier. |
| Saved record | Owner, session and throw identity; accepted result, or summary sufficient for replay; gameplay and power mode, course/version, disc and technique; physical peak speed, virtual release speed and applied release/mapping configuration; score change; processing metadata. |

Stage 3's first request needs only the throw ID, the recording, alpha, the knots and the launch geometry (lie, forward heading and release height); disc, technique, hole geometry and wind join when their stage needs them. The recording stays format v2: its `releaseTimeNs` remains the key-up, and the effective release lives in the result.

Structured results and scores are saved, not raw recordings, and camera images never. The physical aim orientation is sent only for the computation and is not saved. Decide how much trajectory detail to persist from measured sizes, without dropping what historical statistics need, and decide on request compression from measured payload sizes (a recording is about 64 KB of JSON).

### 6.3 Routing, persistence and ownership

- **Modes:** Stage 3 uses a manually configured edge address. Stage 5a adds forced edge and forced cloud, and Stage 5c adds automatic edge preference with a bounded fallback. Forced modes never switch tiers silently. An unavailable PC is not probed on every throw. Invalid motion input is never re-run elsewhere.
- **One result:** the same throw ID and frozen inputs across retries and fallback; one accepted result per throw; stale results are ignored; score and lie are applied once.
- **Saves:** simulation completion is separate from save completion, so playback goes on while a save is pending. The accepted result and its score change go into a durable local pending record first; a small file-backed queue is enough. Pending records survive a restart and show pending, saved or error. Saves are retried without re-simulating.
- **One save path:** every save and read goes through the cloud API, called by the phone in two-tier mode and by the edge PC in three-tier mode, with the player's sign-in passed on. The phone never writes to the database directly, and no cloud secret is built into the app.
- **Ownership:** an anonymous but authenticated identity, checked server-side. Writes are deduplicated on owner, session and throw, and a conflicting record is rejected, not overwritten. A lost acknowledgement never causes a second score update. The phone needs internet to sign in and to refresh its sign-in, also when its throws go through the PC.
- **Notification (Stage 5c):** posted when the available route changes between the edge and cloud-only, not on every reachability check. The tier that computed each throw is reported with its result. The notification permission and preference are respected.

### 6.4 Technology and network

Google Cloud with Firebase is the selected ecosystem. Cloud Run, Firebase Authentication (anonymous), Firestore and Docker are the candidates; Terraform describes the infrastructure from Stage 5a, and cloud logging carries the request timings. Kotlin/Compose, coroutines/StateFlow, CameraX, an HTTP client and Python/FastAPI with numerical libraries are the working direction. One shared backend image where practical. Nothing billable is provisioned without approval.

The edge PC is reached over plain HTTP on the local network. The app needs the INTERNET permission, which its manifest doesn't have yet, and a network security config that permits cleartext HTTP, because Android blocks it by default from API 28 and the edge address is entered at run time, so it can't be listed in advance. The PC's firewall must allow the port. One HTTP client with bounded timeouts (OkHttp is the candidate; kotlinx.serialization is already in the app). A network that isolates its clients, as campus Wi-Fi often does, needs a phone hotspot or a private router for the demo.

## 7. Incremental delivery plan

Each row is a reviewable outcome and can be split further. The app stays buildable. Stage 2 is implemented and its remaining tuning feeds into Stage 3. Stage 3 is one milestone with one version tag, delivered in three batches that each end in one phone session. Its ballistic physics can proceed independently of final hybrid and power tuning; real-gesture range play must validate both. Deliver in small slices observable on the phone, using test APK sideloads.

| Stage | Deliverable | Acceptance check |
|---|---|---|
| 0 — Skeleton (done) | Project, ViewModel, observable state, build and run setup. | Done. |
| 1 — Capture (done, v0.1.0) | Lifecycle-aware sensors, hardware release and cancel, JSON export, diagnostics. | Done. |
| 2a — Motion estimation (implemented) | Pure backend validation, quality checks, motion estimates and offline reports. | Reported synthetic tests within 0.2% and 0.1°; real estimates available. |
| 2b — Feasibility gate (implemented; tuning open) | Labeled real throws, reports and pass/fail checks. | Power separates; peak-time directions/banks are promising. Button timing fails some signs; hybrid and held-out validation continue in Stage 3. |
| 2c — Calibration (implemented) | CameraX aim, neutral grip, recording v2, heading readout and timed re-aim. | Reported heading checks agree with intended signs; about 10° drift in five minutes, mitigated by re-aim at 2.5 minutes. |
| 3 — Driving range (next) | One stage in three batches, each ending in one phone session: (1) a REST API on the PC around the existing pure functions, with the hybrid release (alpha = 0.25) and the Enhanced knots; the integrator with zero aerodynamic forces as the ballistic engine; the edge address in DataStore; the app sends its last captured throw, a real gesture, and shows the numbers, then the top-down playback; timing logs. (2) Lift, drag and bank curvature, the release-speed overlay, distance tuning of the knots, and the live choice between alpha = 0 and 0.25. (3) The range screen: grid, height-colored trail, replay, result sheet and session statistics; then settings (Realistic Mode, km/h, trail switch) and haptics. | Batch 1: analytical checks pass, and a real throw on the phone returns a timed trajectory that plays on the top-down view, with round trip and backend times shown. Stage: repeatable meaningful throws, opposite banks curving opposite ways, comparable release configurations, both speed modes verified, safe replay/cancel/retry and a visible result on the phone. |
| 4 — First playable | One flat hole: basket, ground, bounds and OB, score, next lie, and forward remapped per lie. | The hole is finished on the device; crossings, score and the OB rethrow are verified; cancel, error or retry cannot corrupt the active throw. |
| 5a — Cloud computation | The shared backend image deployed with Terraform and logging; forced edge and forced cloud; recording replay through either route. | Identical inputs on both routes; route and timings recorded. |
| 5b — Durable results | Anonymous auth, protected save and read through the cloud API, edge forwarding, a durable pending queue and deduplicated writes. | Results are read back; an interrupted save survives a restart and retries without loss or duplication; owner isolation is verified. |
| 5c — Routing resilience | Automatic edge preference, bounded fallback, stale-response protection and the route-change notification. | With the edge disconnected and responses delayed: one accepted throw, one score and one saved record; the tier is visible. |
| 5d — Academic baseline | A repeatable tier comparison, targeted tests and a documented demo. | Both topologies, cloud retrieval, real gestures and measured results with their limitations. |
| 6 — Refinements | See §9.1. | One feature at a time, each with its own check. |

## 8. Evaluation and checklist

### 8.1 Evaluation

The course requirements are carried forward as v1 interpreted the intro slides: mobile sensing, edge computation connected to the cloud, a cloud API with storage, communication between tiers and an experimental comparison. They are not independently verified. The project type (A three-tier, B two-tier) and the technical checklist are separate grading concepts; confirm requirements and credit with the professor.

Measure from the first backend call. A developer tool on the phone resends a stored recording a set number of times through the forced edge and the forced cloud route, so both routes get identical inputs from the same device, including power mode, alpha and mapping configuration. Record the hardware, network, versions, trial order, cold or warm state, retries and failures. Report sample counts, median and tail latency.

| Metric | Method |
|---|---|
| Release-to-result | Phone-side monotonic time from button-up (interaction release), not the retrospectively inferred effective release, to accepted result: `elapsedRealtimeNanos()` at the result minus the recording's `releaseTimeNs`, which is on the same clock. Report the fixed tail and encoding separately. |
| Request round trip | Phone-side elapsed time from request to result. |
| Backend compute | Local monotonic durations of the motion analysis, the simulation and the total. Unsynchronized device and server timestamps are never subtracted. |
| Communication | Request and response sizes, the tier used, fallback attempts and the success rate. |
| Persistence | Save and read timing and durability, separate from simulation latency. |
| Controller | Repeatability and validity from the feasibility gate; no real-world accuracy claims. |

The edge is not assumed to be faster. Stage 2 sets the expectation: about 4 ms of motion analysis per throw and a 64 KB request, so the network will likely dominate the comparison. The results are reported as measured. Energy, autoscaling and load experiments are optional. Tests cover transforms and calibration, hybrid release timing and coherent extraction, Enhanced knot continuity/cap and Realistic identity, analytical ballistics, bank response, target and ground crossings, scoring and OB, retries and stale results, deduplication and owner access. The final demo uses real gestures and real offloaded computation.

### 8.2 Checklist map

The goal issues #15–#42 track 27 checklist items and the project type. The labels are a planning view, not awarded points.

| # | Item | Coverage | Status / stage |
|---:|---|---|---|
| 15 | GPS | Regional wind lookup | Planned 6 |
| 16 | MEMS | Accelerometer, gyroscope, game rotation vector | Done 1 |
| 17 | 2D graphics | Height-colored top-down trajectory, release-speed overlay, range and hole | Planned 3–4 |
| 18 | CameraX | Aim preview with a crosshair | Done 2c |
| 19 | Notifications | Route-change notification | Planned 5c |
| 20 | Coroutines/Flow | Observable state and asynchronous work | In use since 0 |
| 21 | REST API | Shared PC and cloud backend API | Planned 3, 5a |
| 22 | Other mobile | Hardware release button (done); haptics | Haptics planned 3 |
| 23 | OpenCV/image processing | Aim-reference processing, only if useful | Parked |
| 24 | ML Kit | Possible QR setup of the edge address: the PC shows a QR code of its URL, scanned through the existing CameraX preview; cheap once Stage 3's address setting exists | Parked |
| 25 | On-device NN/LLM | Optional evaluated gesture classifier | Parked |
| 26 | Other processing libraries | Motion analysis and numerical simulation | Motion analysis implemented 2a; simulation planned 3 |
| 27 | Other storage | Local key-value preferences (DataStore) | Planned 3: edge address, then settings |
| 28 | Local DB/files | JSON exports (done); durable pending records | Partly done; 5b |
| 29 | External cloud storage | Accepted results in the cloud; object storage only if a separate store is required | Planned 5b |
| 30 | MVVM | ViewModel and data separation | In use since 0 |
| 31 | Unit tests | Capture and reported synthetic motion tests; physics, rules and routing tests | Done 1–2; extended per stage |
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
5. **Putting practice:** validate the putting technique and revisit the lower speed range and minimum valid motion for short putts.
6. **Third hole:** OB regions and terrain elevation, drawn with shading or contours that stay distinct from the trail colors.
7. **Presentation:** the range target and trajectory overlay, drawn release figures, orientation-triggered playback, historical statistics and an optional persistent profile. Persisted grip offsets would need validation after an orientation reset; the aim is never persisted.

Later and optional: first-person 3D; AR with a manually anchored target; a technique classifier evaluated on held-out captures; asynchronous cloud coaching that never changes physics or scoring; object storage for an explicit developer dataset. Course editing, multiplayer, public leaderboards, account recovery and on-device simulation stay outside the baseline.

### 9.2 Open implementation decisions

The hybrid release policy and the two power modes are settled (§3.3–3.4). Still open: the final alpha between 0 and 0.25 and whether the 40 ms directional window suits it; validation of launch angles and any clamp; final Enhanced knots/cap (below 2 m/s: the current 1.5 m/s rule until putting needs a change); aerodynamic coefficients and time step; additional grip/hand validation; target radius, height interval and tap-in radius; height palette and cap; persisted trajectory detail; how the edge passes on the sign-in; deployment settings; professor’s grading clarifications. The reported pilot does not establish a final hybrid parameter or physical accuracy.

### 9.3 Working rules for implementation agents

1. Inspect the repository and preserve its configuration. Stages 0–2 exist; do not rebuild them. Preserve recording v2 and the original button-release timestamp. Verify implementation against the reported status.
2. Implement only the requested increment. Keep UI, capture, networking and pure computation separable, without speculative frameworks or empty packages.
3. Record decisions, units, assumptions, limitations, fixtures and run commands with the project. Label mock inputs and provisional values.
4. Report what was verified, what failed and the next small task. Never claim an unperformed device test, deployment or measurement.
5. Keep secrets and private captures out of version control. The camera preview is transient, and raw export is explicit. Get approval before provisioning billable resources.
6. Keep the shared gameplay interface and the shared result sheet; no separate pipeline per gameplay or power mode.
7. Deliver small slices that can be inspected on the phone. Use sideloaded test APKs and no more than 14 throws per capture session. Freeze configurations when comparing recordings; preserve the original capture.

**Next implementation prompt:**

> Read `brainstorming/brainstorm-v4.md` §3.3, §3.4, §4.1, §5.2, §6.2 and §6.4 and inspect the existing Stage 2 backend and recording v2. Implement Stage 3's first batch only, as small, testable issues: an estimate that validates the original capture up to its key-up and reads direction, launch angle and bank at the effective time for alpha (with `report.py --alpha` and a test that a capture clipped between the effective release and the key-up is rejected at alpha = 0 and 0.25), and the Enhanced knots in place of the linear power map; the integrator with zero aerodynamic forces, checked against the closed-form solution; a versioned REST API on the PC that takes the recording, alpha and the knots as values and returns the release estimates, a 20 ms trajectory and its timings; the edge address in DataStore, the INTERNET permission and cleartext config, and the app sending its last captured throw; the numeric result, then timed top-down playback in the z-up frame. Keep the recording v2 key-up as the recorded release. Do not finalize alpha or aerodynamic coefficients, build the full driving range, or add cloud infrastructure. Report tests, phone verification, limitations and the smallest next task for the second batch.
