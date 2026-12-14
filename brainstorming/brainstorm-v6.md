# DiscLab — Incremental project brief

*A Motion-Based Disc Golf Training Simulator*  
Mobile, Edge and Cloud Computing · Sapienza University of Rome  
Version 6 · Monday 14 December 2026 · Delivery Friday 18 December

This replaces [v5](brainstorm-v5.md) for the final week. Stages 0–4 are complete. **Stage 5 has one milestone, one branch and one release, v0.5.0.** It combines routing, evaluation and the flat hole, and brings regional wind forward. Stage 6 is optional. `CLAUDE.md` follows these stage numbers.

## 1. Where the project stands

### 1.1 What v0.4.0 does

Checked against `main` at `65edeeb`, following the 13 December release at `a14ec71`. The phone results below come from the Stage 4 notes.

- The Huawei P20 Pro on Android 10 captures motion against a camera aim and neutral grip. Hold volume-down, make a controlled gesture and release the button while keeping hold of the phone. The range replays a height-colored path and shows the release and landing figures.
- The player forces Edge PC or Cloud. The phone finds the PC by mDNS or accepts its address. Both tiers run the same Python engine. Cloud Build packages it for Cloud Run in Milan, with Terraform setting 0–2 instances. Cloud Logging records request timings.
- Anonymous Firebase sign-in protects cloud computation and each player's Firestore results. Edge computation works without a token. The PC forwards authenticated result writes and reads to the cloud. The phone queues failed saves across restarts and can replay the newest 20 results from their stored answers.

### 1.2 What the measurements establish

One recording flew 62.4 m and landed 0.3 m left on both tiers. Computation took about 49 ms on the PC and 25 ms in cloud. The roughly 120 ms warm cloud round trip was **from the PC**. The first cold request exceeded the old 10 s phone limit. The current client allows 30 s and the startup probe runs every second. A later list read after idle took 2.7 s. These observations motivate the phone comparison in §5.3. Keep them out of its sample.

## 2. The remaining stages

Use one branch and a few large issues, worked in order. Keep the existing PR and developer merge process, with a short review focused on regressions, missing evidence and release blockers. Every batch ends with a published `dev-build` APK and one P20 Pro session. Each session allows **14 new throws at most**, including failed attempts. Stored replays cost no throws. Record checks on the issues and leave unverified work open.

### Batch timeline

```text
1  Auto · notifications · comparison ───► publish ─► phone ●
                                                      │
2  GPS wind ◄───────────────────────────────────────────┘
   └─ check both tiers and calm mode ───► publish ─► phone ●
                                                      │
3  Compact hole if time permits ◄──────────────────────┘
   └─ range remains playable ───────────► publish ─► phone ●
                                                      │
                          release review ◄────────────┘
                               └─ v0.5.0 ─► Friday hand-in
```

The developer will schedule the sessions separately. The batches run in the order of the cut line, so the one that may be dropped, the hole, comes last. Reserve submission time before starting it.

| Batch | Deliverable and phone check | New throw allowance |
|---|---|---|
| 1 · #42, #19 | Publish Auto, both notifications and the replay tool. Measure first. Stop and restore the PC, check forced failure and Auto recovery, and deliver a queued save after restart. Export and inspect the timing rows before ending the session. Produce the comparison and plot before expanding gameplay. | 4 live per forced route including the three inputs, 4 for failure/recovery, 2 spare |
| 2 · #15 | Bring wind to the permanent range. Verify a real fix on both routes, denial and offline fallback, frozen replays and calm compatibility. Capture the demo evidence. | 2 per route with wind, 2 calm, up to 8 spare |
| 3 · #17 | Reuse the range canvas for a compact hole, played with the frozen wind. Check Approach, finish a round per route, include an out-of-bounds landing and replay the recorded score. If time only allows a view, identify it as a preview. | 2 approaches, up to 5 per round, 2 spare |

**Cut line.** Keep both existing routes and saves, the measured comparison, Auto, both notifications and GPS wind. Drop design polish first. If a day slips, keep only the hole work that fits after the wind and the hand-in time. Prefer a simple playable hole. If scoring and saves cannot be verified together, keep a working range with wind and cut the unfinished hole. A useful, tested basket-and-bounds preview may remain, with #17 reported as partial. Skip batch 3 entirely if needed. This changes v5's priority because the developer wants the remaining checklist coverage protected and accepts the range as the main demo.

An external load balancer in front of Cloud Run (#94), added by the developer on 14 Dec 2026, is optional: it needs no phone session, costs about 0.60 USD a day while it exists, and comes after the batches or alongside them.

Release the last verified Stage 5 scope. Record missing features and leave unverified issues open. A date alone cannot justify a tag.

## 3. Decisions for Stage 5

The developer chose the four goals, exactly two notifications, the range as the fallback demo, and a submission with a tagged repository, APK, short report and demo. The acceptance checks below are the proposed implementation plan. Reuse the existing libraries and cloud stack. No additional infrastructure, AR or ML.

## 4. What Stage 4 keeps

| Path | Compute | Save and read |
|---|---|---|
| Edge PC · three tiers | Phone → local PC | Phone → PC → Cloud Run → Firestore |
| Cloud · two tiers | Phone → Cloud Run | Phone → Cloud Run → Firestore |

Keep [API v1](../docs/throw-api.md), the existing identity, owner checks, Firestore layout, deployment and [runbook](../docs/cloud-setup.md). Use a private LAN or hotspot because the edge link carries result tokens over HTTP. Keep the cloud configuration in the local build settings. Install over the existing app to preserve its anonymous identity. Stay within the USD 50 course credit and get approval before any billable action.

Two additions need server work. Batch 2 extends **throw input and physics** for wind. A scored hole in batch 3 extends **save validation** for hole results; a preview needs no server change. Both schemas reject unknown fields today. Deploy compatible servers before enabling each new phone payload, using the existing image workflow. Verify old range requests, pending saves and history on each revision. No database migration or new service.

## 5. Stage 5 design

### 5.1 Automatic route

Adopt v5's edge-first policy. Default new installs to Auto and preserve explicit forced choices. When entering Auto, try the known PC's public `GET /v1/health` or discover it via mDNS. Require API v1 and tier `edge`, and remember the success. An edge attempt that fails marks the PC unavailable, which costs at most the 1 s connect limit after a change of network, so the app doesn't watch the network itself. After a failure, retry discovery and health at most once a minute while foregrounded, or on **Find PC**. A failed discovery alone cannot overrule a working manually entered address. No check before each throw.

```text
Auto ready ── PC confirmed? ── no ────────────────────┐
                     │ yes                            ▼
                     ▼                            Cloud once
                 Edge attempt                         │
                     ├─ connection lost / timeout ────┘
                     ├─ valid answer ────────────────► accept once
                     └─ refusal ─────────────────────► stop
Cloud answer ── valid → accept once   ·   failed/refused → stop
```

- Freeze the ID, bytes, session and launch settings before sending. Give **only Auto's edge computation** 1 s to connect and 3 s total. On transport failure or timeout, abandon that attempt, mark the PC unavailable and send the same bytes to cloud once. A cloud-first throw ends there. If neither tier is usable, show a recoverable error.
- A 400, 413 or 422 ends the throw. No tier switch on an HTTP error, unreadable answer or cancellation. Keep one same-route token renewal on 401. Keep existing manual retry rules for transient failures. Retry the last attempted tier with the same bytes and no fresh fallback allowance.
- Only the active attempt for the current throw can publish. Ignore a late PC answer even when its ID matches. Only acceptance updates the lie, score, statistics and save queue. Show and save the actual computing tier. Record Auto and attempted routes separately for diagnostics.
- In Auto, send saves through the computing PC when still available, otherwise directly. Pending bytes and reads may use the currently available path. Forced routes never switch. A save retry never simulates again.

### 5.2 Exactly two notifications

Use one settings switch and two Android channels. Ask for [notification permission](https://developer.android.com/develop/ui/compose/notifications/notification-permission) when enabled on Android 13+. On denial or mute keep in-app status. No background polling.

| Event | Send once | Stay silent |
|---|---|---|
| Route changed | In Auto, after the initial state, when a confirmed edge becomes unavailable and cloud succeeds, or when a usable edge returns from cloud-only. | Startup, forced settings, repeated checks, refusal, unknown connectivity or both offline. Never announce cloud-only on a failed PC check alone. |
| Waiting save delivered | A previously deferred save, including one restored after restart, gets a valid 200 with matching ID and stored confirmation. Group a recovered queue into one count per drain. | Ordinary immediate save, initial file creation, still pending, malformed response, permanent error, replay or duplicate acknowledgement. |

Track which IDs actually waited. Every fresh save is written locally first, so file creation alone would make every success look like recovery.

### 5.3 Measured comparison

**On this phone and network, what changes when the same throw moves from the PC to cloud?** Use forced routes for timing. Test Auto failures separately.

1. Add **Compare last throw** to the developer tools. Use the actual frozen request of the latest accepted capture. The cloud history stores answers and cannot supply raw sensor input. Use the range, Enhanced power and no wind. Pause competing requests, let saves finish, warm the token and keep the network fixed.
2. Before warming cloud, try one first request after a long idle. Avoid health checks and result traffic that could warm it first. Confirm a new instance in logs or label it “after idle, cold unconfirmed”. Keep cold observations separate. Do not spend the session waiting for scale-down.
3. Take gentle, neutral and hard throws within the live allowance. Run each comparison before replacing the latest capture. Warm each route once outside the sample. Send ten pairs per recording, sequentially, alternating which tier goes first. This gives **30 scheduled warm requests per tier**. Check equal launch and path data, allowing for tier and timing fields. Keep disagreements visible. Replays bypass scoring, saves, notifications, haptics and statistics.
4. Record live key-up to result separately. Use accepted live saves and retrieve those IDs through both paths. Time initial writes and reads separately. Repeating a PUT measures duplicate handling, so drop v5's ten fresh writes per path to fit the phone limit.
5. Export a private CSV with one row per attempt, including failures. Record run, recording label, pair/order, route and returned tier, operation, status, retries, warm/idle flag, durations and body bytes. A retry is a linked attempt. Never silently replace a failure. Exclude credentials and sensor data.

**What goes in `docs/evaluation.md`.** Give the question, hardware, Android version, network, PC specs, Milan service size, revisions, date, workload and reproduction steps. Add `tools/evaluate.py` to produce a table by tier and recording, a pooled table and one paired latency plot. Show attempted/successful counts, timeouts, failures, median, nearest-rank p95 and range. Use individual values for tiny samples. A ten-observation p95 is the maximum.

| Measure | Definition |
|---|---|
| Phone latency | Monotonic time from sending the request to receiving the full answer. Separately report live key-up to accepted result, including the 200 ms tail and any fallback. |
| Execution | Report `motionMs`, `flightMs` and `totalMs`. Total starts after upload and ends before response encoding. Round trip minus total includes transport and other overhead. Never subtract clocks on different machines. |
| Bandwidth demand | Report upload and download body bytes separately, total per throw and total per run. Give effective payload rate in kbit/s as eight times total body bytes divided by elapsed milliseconds. Explain that this excludes headers and TLS and includes waiting for compute. Link capacity remains unknown. |
| Storage and reliability | Separate first PUT, GET and recovery times by path. Show accepted outcomes, fallbacks and duplicate prevention. Include a redacted edge-forwarding and cloud-storage trace. |

Discuss the paired differences, cold delay, one device/network, repeated use of three inputs and any failure bias. Report whichever route wins, including a tie. **Leave energy unmeasured.** Short bursts, screen use and radio activity make a battery percentage change too coarse for this comparison.

## 6. The flat hole and regional wind

### 6.1 Hole recommendations for batch 3

Keep the implementation short by reusing the range screen, with one bundled **55 m, par 3** hole. A neutral Enhanced drive averaged about 54 m. The shortest Enhanced throw observed was 25 m, while two Realistic throws went about 4–5 m. Fill the gap with Approach using the existing power knots. Start at 2.5 times phone speed capped at 15 m/s. Check the gap on range recordings before the session. This mapping is a starting estimate.

Offer Drive (Enhanced) beyond 25 m, Approach over 6 through 25 m and Putt (Realistic) within 6 m. Preselect by remaining distance and let the player override before capture. Keep one driver, right-handed backhand and the existing range modes.

```text
             +y left           x forward ↑
           y = +30 m           y = −30 m
 x = 90 m  ┌───────────────────────────┐
           │        35 m beyond        │
 x = 55 m  │             ◎             │  Basket at (55, 0)
           │             │             │  Radius 0.75 m
           │             │ 55 m        │  Height 0.5–1.5 m
           │             │             │  Tap-in within 2 m
 x =  0 m  │             ●             │  Tee at (0, 0)
 x = −10 m └───────────────────────────┘
                  60 m wide · schematic
```

### 6.2 Rules, saves and screens

- The app sends the current lie in `launch.teeM` and the angle from +x to the basket in `launch.forwardHeadingDeg`, positive left. The same landmark represents that line after every throw. Keep the motion offset. The backend simulates freely to ground.
- Apply one pure rule on acceptance. Add one stroke. Check each segment for the earliest intersection with the closed basket cylinder and end playback there. Otherwise use the landing. The rectangle's edges are in bounds. Outside costs one more stroke and restores the previous lie. Inside and within 2 m completes the hole with **one extra tap-in stroke**. Otherwise the landing becomes the next lie. No extra capture or save for a tap-in.
- Freeze the score change with the accepted answer. Extend Android's `ResultsApi` and the strict `SaveBody` in [results.py](../backend/results.py) to accept hole mode, Approach and a hole summary with round ID, hole/version, throw number, lies before/after, penalty, tap-in, hit time, completion and running score. Keep the original result verbatim. Saved playback uses the recorded stop time and score. The server validates the shape and remains course-agnostic.
- **Home** offers Range or Play hole. **Hole** reuses the range canvas with bounds, tee, basket, current lie, remaining meters, suggested power and score. **Result** reuses the sheet with distance, penalty or tap-in, strokes against par and Next throw or Finish. A restart ends the in-memory round. Cancelled, failed, refused and replayed throws change nothing.
- Check segment crossings, exact boundaries, tap-in versus direct hit, out-of-bounds rethrow, duplicate acceptance and historical replay. Take only legibility fixes from #67 if the score or basket is obscured. Leave #66 and the remaining redesign out of the demo.

### 6.3 Wind for batch 2

**Estimate · one focused day**, roughly half for the phone, a quarter for the model and API, a quarter for deployment and checks. Reserve this time even if the hole is cut. The wind is a regional estimate at 10 m above ground. Describe the actual location source in the report without claiming a satellite fix.

1. Offer **Local wind** before the first throw of a range session or new round. Explain that approximate coordinates go to the weather provider. Request only foreground [coarse location](https://developer.android.com/develop/sensors-and-location/location/permissions). Use Android's location service and the existing HTTP client. No fine permission, background tracking or compass calibration.
2. Use a recent coarse fix, at most 15 minutes old, or request one. Round its coordinates to 0.01° (about 1 km): Open-Meteo's finest models over Italy have a grid of about 1–2 km, and a coarse fix is only good to about 1–3 km. Make one HTTPS request to the [Open-Meteo forecast API](https://open-meteo.com/en/docs), which needs no key and covers any coordinates:
   `https://api.open-meteo.com/v1/forecast?latitude=41.90&longitude=12.50&current=wind_speed_10m,wind_direction_10m&wind_speed_unit=ms`
   It answers with `current.wind_speed_10m` in m/s and `current.wind_direction_10m` in degrees clockwise from north, the direction the wind comes **from** (0° north, 90° east), at 10 m above the ground, with the model's `current.time`. Gusts (`wind_gusts_10m`) aren't fetched, because the flight uses one steady wind. The location comes from the phone, never from an IP lookup. Credit Open-Meteo in the view and report. Use its [free non-commercial service](https://open-meteo.com/en/pricing). Allow five seconds total for fix and fetch after permission. On refusal, missing fix, timeout, invalid data or no network, display **No wind** and allow play. Ignore late responses.
3. Freeze the choice, including no wind, until a new session. Show speed, **from** bearing and an arrow pointing downwind. Send only the wind with throws. Keep coordinates out of DiscLab requests, logs and saves.
4. Add optional `wind.speedMps` and `wind.fromDeg` to API v1. Require finite nonnegative speed and a clockwise meteorological source bearing in [0°, 360°), normalizing 360° to 0°. Absence means calm. **Course +x is north, +y is west, +z is up.** A north wind moves toward −x and an east wind toward +y. For speed s and source bearing b, the air velocity is (−s cos b, +s sin b, 0). Keep this frame fixed when the lie changes.
5. At every integration step use disc velocity minus air velocity for angle of attack, lift, drag and pitching moment. Advance position with ground velocity. Preserve gravity, release estimates and the calm baseline. Check omitted versus zero wind, both cardinal examples, a changed heading and equal windy flights on both tiers.
6. Echo the frozen wind in the computed answer so existing result storage retains it. Saved playback uses that answer. Recomputing a recording reuses the original request including wind. Never fetch today's weather for a replay. Keep the main comparison calm and versioned. After deployment replay a calm pair on the final engine to check compatibility, separate from the timed sample.

## 7. As built, keep these conventions

| Area | Rule |
|---|---|
| Capture | Format 2, 500 ms pre-roll, 200 ms tail. Key-up marks release. Motion is estimated at peak speed, α = 0. |
| Motion | Keep the 1.5 m/s threshold, existing clipping and stillness rules, angle scaling, power curves and estimated spin. No controller retuning this week. |
| Flight | Right-handed metric frame, release height 1 m, `aero-2` with 5 ms integration and 20 ms samples plus landing. Keep the ballistic test baseline. |
| Identity | Recording ID equals throw ID. Freeze the save bytes once. Same owner, ID and bytes return 200. Conflicting bytes return 409. Never change a pending body. |

[Recording format](../docs/recording-format.md) and [throw API](../docs/throw-api.md) hold the details. Preserve the 2,000,000-byte throw and 256,000-byte save limits.

## 8. Checklist map

The starting count is 20 delivered, four planned, the load balancer optional, and three out. The table shows the **target** after v0.5.0. Close only goals confirmed on the phone. Full delivery would make 24 of 28, 25 with the optional load balancer, or one fewer if the hole is cut and #17 remains partial.

| Goal | Entry | Target state | Delivery |
|---:|---|---|---|
| #15 | GPS / approximate location for wind | Done if phone-verified | Batch 2 |
| #16 | MEMS | Done | Earlier |
| #17 | 2D range and hole | Done if phone-verified | Batch 3 |
| #18 | CameraX | Done | Earlier |
| #19 | Two notifications | Done if phone-verified | Batch 1 |
| #20 | Coroutines / Flow | Done | Earlier |
| #21 | REST | Done | Stage 4 |
| #22 | Haptics | Done | Earlier |
| #23 | Image processing | Out | — |
| #24 | ML Kit | Out | — |
| #25 | On-device model | Out | — |
| #26 | Motion and physics | Done | Earlier |
| #27 | DataStore | Done | Earlier |
| #28 | Recordings and pending saves | Done | Stage 4 |
| #29 | Cloud result storage | Done | Stage 4 |
| #30 | MVVM | Done | Earlier |
| #31 | Unit tests | Done | Earlier, extend each batch |
| #32 | CI | Done | Earlier |
| #33 | Firebase | Done | Stage 4 |
| #34 | Authentication | Done | Stage 4 |
| #35 | Container | Done | Stage 4 |
| #36 | Serverless | Done | Stage 4 |
| #37 | Autoscaling | Configured, delivered | Stage 4 |
| #38 | Load balancer | If time: an external load balancer in front of Cloud Run, in Terraform, with the developer's approval (#94) | Optional, no phone session |
| #39 | Firestore | Done | Stage 4 |
| #40 | Terraform | Done | Stage 4 |
| #41 | Logging | Done | Stage 4 |
| #42 | Three tiers, Auto and comparison | Done after Auto check and measured report | Batch 1 |

## 9. Friday delivery and optional Stage 6

### 9.1 Demo and submission

**Proposed five-minute demo**

1. Show the two paths and the range. Calibrate to a landmark, throw in Auto with the PC available, and show the edge result and timings.
2. Open that saved throw through the PC and replay it. Show the matching cloud log or prepared trace for the forwarded request.
3. Stop the PC, show the single cloud fallback and route change, then restore it. Use a recorded recovery example for the waiting-save notification if needed.
4. Show the paired timing plot, sizes and failures. Explain the largest observed delay and the limits of the sample. Show frozen wind on the range and the score if the hole shipped.
5. If the PC fails, force Cloud and show the recorded three-tier trace. If internet fails, force Edge, show Pending and use local evidence for cloud recovery. If both fail, play a short local screen recording and open the exported evaluation. Cloud history itself needs a connection.

**Release.** Check CI, JVM/backend tests, lint, cloud smoke results, device evidence and version 0.5.0 (next version code 6). Follow the repository's PR review and developer merge. Confirm the target merge commit on `main`, annotate `v0.5.0` and attach the cloud-configured debug APK built from that commit. Verify the download. Keep the submission independent of a moving `dev-build` link.

**Planned hand-in**

- README with release link, prerequisites, setup for phone, PC and cloud, permissions, private LAN assumption, route selection, quick demo, tests, reproduction commands and known limits.
- Short report with course objectives, architecture and trust boundaries, sensor-to-flight model, routing and persistence, experimental protocol, results, threats to validity, costs, conclusion and references. Link `docs/evaluation.md`, the analysis script and sanitized measurements.
- Tagged repository, installable APK, short report PDF and demo. Keep a short local video as a demo backup. Keep tokens, identity files, Terraform state, raw recordings and test screenshots out of the public repo. Retain private demo evidence separately.

### 9.2 Five risks to Friday

| Risk | Mitigation |
|---|---|
| Comparison is lost to retries, cold starts or missing data | Check one CSV pair before the full run. Export in batch 1, keep failure rows and label idle requests separately. |
| Late answers or queue retries double-count a throw | Test abandoned attempts, one score change and matching stored acknowledgements before publishing. |
| The hole cannot be finished in the session | Pilot Approach on existing recordings, use the 2 m tap-in and reserve the last throws for completion. |
| A strict validator rejects new saves or wind | Deploy the additive schema first, smoke-test old and new bodies, and keep a compatible calm build ready. |
| Location, deployment or review consumes Friday | Protect the wind budget before the hole. Prepare the report and offline demo alongside the evidence. Leave room for submission. |

### 9.3 Optional Stage 6

Consider coarse location on saved rounds only here, with a separate user choice. Other candidates are disc profiles, more holes and obstacles, extra techniques, putting practice and playback refinements. Choose a few only after submission. Keep #66 and #67 as independent design work.

## 10. Developer decisions

1. **Submission.** Prepare the tagged repo, APK, short report and demo. Cover latency, compute time and payload measurements.
2. **Scope under pressure.** Keep GPS wind and prioritize verified checklist coverage. The range can carry the demo. Include a compact scored hole if it fits. Report the actual state of #17.
3. **Timing.** The developer will plan the exact days separately. Keep the batch order, session limits and Friday delivery. Reserve submission time before assigning phone sessions.
