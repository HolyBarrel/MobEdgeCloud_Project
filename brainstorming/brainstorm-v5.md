# DiscLab — Incremental project brief

**Subtitle:** A Motion-Based Disc Golf Training Simulator  
**Course:** Mobile, Edge and Cloud Computing — Sapienza University of Rome  
**Version:** 5 · 7 December 2026, checked against the code at v0.3.0  
**Status:** Stages 0–3 are done; the driving range is released as v0.3.0.  
**Next:** Stage 4, the cloud.  
**Target:** the academic baseline by about 18 December 2026.

This document replaces `brainstorm-v4.md` as the plan. It covers the remaining stages. `CLAUDE.md` holds the rules of what is built and the working rules, `docs/` holds the recording format and the throw API, and v4 stays in the repo as the design record of Stages 0–3.

## 1. Where the project stands

### 1.1 What v0.3.0 does

- **Capture:** the phone (Huawei P20 Pro, Android 10) records a throw from the press of volume-down to its release: the accelerometer and the gyroscope at 250 Hz and the game rotation vector at 100 Hz, as recording format version 2 with the aim and the grip.
- **Edge PC:** `backend/server.py` (Python, FastAPI) serves `POST /v1/throws`. It takes the recording with the release, power and launch settings, and answers with the release figures, the flight as samples every 20 ms and its own durations (`docs/throw-api.md`). It keeps no data between requests.
- **Link:** the phone finds the PC over mDNS (`_disclab._tcp`), keeps its address in DataStore and sends each throw as a frozen request over plain HTTP. A request is 37–65 KB and an answer 2–7 KB. The PC computes a throw in 15–60 ms.
- **Driving range:** a top-down playback with a trail colored by height and wider at its highest point, the release-speed card, a result sheet with details, and the session's attempts and best distance per power mode.
- **Settings and feedback:** Enhanced or Realistic power, m/s or km/h, the trail, and vibrations for the recorded release and the ready result.
- **Tests:** 250 JVM tests and 245 backend tests, run by CI with lint and the debug build.

### 1.2 Changes since v4

| Area | v4 | Now |
|---|---|---|
| Effective release | α = 0.25 | α = 0, the swing's speed peak, sent in each request. The key-up stays the recorded release. |
| Flight model | Bank-responsive; turn and fade in Stage 6 | `aero-2`: lift, drag, bank curvature, and turn and fade from the hand's turn rate. The project's own model, no library. |
| Enhanced knots | (2, 8), (3, 12), (4.5, 18), (6.5, 24) | (2, 15), (3, 19), (4.5, 22), (6, 24) m/s, capped at 24 m/s. |
| Disc angles | The phone's angles | Launch 0.4 × the phone's, kept within −5° and 20°; bank 0.5 × the phone's. |
| Clipping | Any clipped sample before the key-up refuses the throw | A clipped accelerometer counts: the peak speed is 0.52 m × the peak angular speed. A clipped gyroscope still refuses. |
| Still window | Inside the hold | Also from the 500 ms before the press. A clipped throw that never rests starts at its calmest 100 ms. |
| Edge address | Typed | Found over mDNS; typing remains. |
| Server time | Not specified | The total runs from the arrival of the whole body, so it leaves out the upload. |
| Stages | 4 hole, 5a–5d cloud, 6 refinements | Whole stages only: 4 cloud, 5 routing and evaluation, 6 hole, 7 refinements. |
| Outside the stages | — | The playback's design revision (#67) and a live view of the disc's tilt and spin (#66). |

### 1.3 What the phone sessions showed

All with one phone and one technique, the right-handed backhand.

- Opposite banks curve opposite ways, and flat throws fade left at the end.
- In Enhanced mode, gentle, neutral and full-power throws land at about 40, 54 and 65 m on average. The shortest flew 25 m, because any peak from 1.5 to 2 m/s gets 15 m/s.
- In Realistic mode two throws flew 3.9 m and 4.8 m, at the phone's own 6.3 and 6.8 m/s.
- Every direction had the right sign, hard throws that clipped the accelerometer included.
- There is no ground truth, so none of this claims accuracy against real flights.

## 2. The remaining stages

**Order:** the cloud, then routing and the measured comparison, then the hole.

- Stage 4 needs only the driving range's throw API, and it covers most of the checklist's cloud entries (§8).
- The measured comparison is a course requirement, so Stage 5 comes before the hole. After Stage 5 the course's requirements are covered end to end.
- The hole is then built once, on the final routing and saving. The driving range stays the playable mode throughout.

| Stage and tag | Target dates | Goal |
|---|---|---|
| 4 — Cloud · v0.4.0 | 8–10 Dec | A throw is computed on the PC or in the cloud, the player is signed in, and results are saved and read back through both paths. |
| 5 — Routing and evaluation · v0.5.0 | 11–12 Dec | Automatic routing with a fallback, the route-change notification, and the measured comparison of edge and cloud. |
| 6 — Disc golf hole · v0.6.0 | 13–15 Dec | One flat hole played to the end with a score. This completes the academic baseline. |
| Reserve | 16–18 Dec | Fixes and repeated checks only. |
| 7 — Refinements · v0.7.0 | After the baseline | Optional; a chosen few of §9. |

**Rules for every stage:**

- One milestone and one version tag, with no substages.
- Up to three batches. Each ends in a published test build and one phone session of at most 14 newly thrown throws; replays of stored throws don't count.
- An issue stays open until the phone has confirmed it. A stage is tagged when its checks pass, not when its date arrives.
- Nothing billable is created without the developer's approval.

### Stage 4 — Cloud (v0.4.0)

**Goal:** the same throw runs on the PC or in the cloud. The player has an anonymous sign-in, and each accepted throw is saved in the cloud and read back, directly (two-tier) and through the PC (three-tier). The range, the flight model and the motion settings stay as they are.

| Batch | Builds | Phone session |
|---|---|---|
| 1 — Cloud computation and sign-in | The backend's container image, built in the cloud; the Cloud Run service, deployed by Terraform; the token check on the cloud's routes. In the app: the anonymous sign-in, the Route setting (Edge or Cloud), and the tier and timings shown with each throw. | About 6 throws, half on each route. One stored throw sent through both routes gives the same flight. A first cold start is timed. |
| 2 — Saved results | The Firestore database; the result routes, stored by the cloud and forwarded by the PC. The app saves each accepted throw, shows Saved, Pending or Error, and lists the saved throws, which replay from the cloud's copy. | Throws saved and read back on each route. A repeated save changes nothing. |
| 3 — Pending saves and operations | Pending saves kept across app restarts and retried; the cloud's request log; the setup and cleanup runbook. | The cloud made unreachable, a throw on the edge, the app restarted, the cloud back: the throw is saved once, without a new simulation. |

**Done when:**

- A real throw from the phone is computed on the PC and in the cloud, chosen by the Route setting, and the phone shows the tier and the timings.
- The phone signs in anonymously, and the cloud refuses a request without a valid token.
- An accepted throw is saved once and read back through both paths. The same save sent again changes nothing, a different result under the same throw ID is refused, and another identity can't read it.
- A save that couldn't be delivered survives an app restart and is delivered later.
- Terraform holds the infrastructure, a runbook reproduces the manual steps, and the budget alert is set.
- The range works on the edge as before.

**Not in this stage:** automatic routing, the notification, hole rules, accounts or profiles, deployment from CI, and a history beyond the newest results.

### Stage 5 — Routing and evaluation (v0.5.0)

**Goal:** the app picks its route by itself and survives a lost PC, and the edge-versus-cloud comparison is measured and written up.

| Batch | Builds | Phone session |
|---|---|---|
| 1 — Automatic route | The Auto route: the edge when it is available, else the cloud, with one fallback per throw; the notification when the available route changes. | Throws with the PC on, then stopped, then back. A forced Edge route with the PC off fails clearly and doesn't switch. |
| 2 — Measured comparison | The replay tool, its measurement file, the evaluation script and `docs/evaluation.md`. | Three throws (gentle, neutral, hard), each replayed through both routes, plus a few live throws per route. |

**Done when:**

- In Auto, a throw falls back to the cloud at most once, is never counted or saved twice, and a late answer from the abandoned route is ignored.
- A forced route never switches. A refused throw is never sent to the other tier.
- The notification appears when the available route changes, and only then.
- The comparison's table and plot exist, with sample counts, medians, tails, sizes and failures, cold starts apart, and its limits stated.

### Stage 6 — Disc golf hole (v0.6.0)

**Goal:** one flat hole, played to the end on the phone on either route, with each accepted throw saved with its score change.

| Batch | Builds | Phone session |
|---|---|---|
| 1 — Short game and the hole on screen | A power mode for approaches, tuned on the range; the hole's geometry and its rules as a tested pure function; the hole drawn with the lie, the basket and the bounds. | Throws in each power mode for their distances, then the first throws on the hole. |
| 2 — A full round | The score, out of bounds, the tap-in, the next lie and the completed hole; the saved result with its hole fields; the choice between the range and the hole. | A round finished on each route, with one deliberate throw out of bounds. |

**Done when:**

- The hole is finished on the phone, and the score, the next lie, out of bounds and the tap-in are right.
- The same landmark stands for the line from each new lie to the basket, without a new aim.
- A cancelled, refused, failed or replayed throw never changes the score or the lie.
- Each accepted throw is saved once with its score change, and the range still works.

### Stage 7 — Refinements (optional)

After the baseline, a chosen few of §9, each with its own check and phone session. Nothing in it is needed for the course.

### If time runs short

Keep, in this order: both routes with saved results (Stage 4), the measured comparison, the automatic fallback, the notification, the hole, the hole's polish. What is missing at the end is reported as missing.

## 3. Decisions for Stage 4, most important first

### 3.1 Decisions the developer took

The developer took all six on 7 Dec 2026.

| # | Decision | Options | Chosen | Needed for |
|---|---|---|---|---|
| 1 | Cloud project, billing and budget | A new project; an existing one | The developer's Google Cloud account with the course's credit, a budget of about €50. A new project used only by DiscLab is created on it. The service runs at most one instance and none when idle, so the expected cost is far below the budget. If the account belongs to an organization, a policy may forbid a public service, which batch 1's first deployment shows. | Everything |
| 2 | Region | Milan (`europe-west8`); another European region | Milan for the service, the image registry and Firestore, as the nearest to Rome. Firestore's location can't be changed afterwards. | Batch 1's deployment, batch 2's database |
| 3 | The sign-in token on the local network, for saves through the PC | (a) Plain HTTP on a private network, stated as a limit. (b) TLS on the PC with a certificate pinned in the app. (c) No saves through the PC. | (a). The token is anonymous, lasts one hour and can only create and read that player's results. Three-tier sessions run on the home network or the phone's hotspot. (b) needs a certificate made on the PC, which the app must be taught to trust, because no public authority issues one for a PC on a home network. It costs about a day and can follow the baseline as hardening. (c) leaves the edge unconnected to the cloud, which the three-tier project type needs. | Batch 2's forwarding |
| 4 | What a saved result holds | The computed answer; the answer and the raw recording | The answer (the release figures and the trajectory, 2–7 KB) with the mode, the tier and the phone's timings. Never the raw recording, the calibration or a device identifier. | Batch 2's API and data model |
| 5 | Sign-in on the phone | Firebase Auth's REST API through OkHttp; the Firebase Android SDK | The REST API: two HTTPS calls, no new dependency and no Play Services, testable on the JVM, and the build's version pins stay untouched. | Batch 1's app work |
| 6 | The cloud's address and Firebase's key in the test build | Built in from the git-ignored `local.properties`; typed in the settings | Built in. Neither is a secret, as every client app ships them. They stay out of git, and CI builds without them, with the cloud off. The debug APK on GitHub's releases then contains them; the service is bounded by one instance and the token check. | Batch 1 |

### 3.2 Defaults that apply unless the developer objects

| Topic | Default |
|---|---|
| Hosting | One Cloud Run service from `backend/Dockerfile`: no instance when idle, at most one, 1 vCPU, 512 MiB, a 30 s request limit. Open at the network level, protected by the token check. |
| Build | Cloud Build makes the image from the repo (`gcloud builds submit`) into Artifact Registry. No Docker runs on the PC. |
| Terraform | `infra/` owns the enabled APIs, the registry, the service with its runtime service account, and the Firestore database, from the first deployment. Its state stays local and out of git. |
| By hand, in the runbook | The project and its billing, adding Firebase, enabling the anonymous sign-in, and the budget alert. |
| Token check | The cloud verifies the Firebase ID token on every route but the health check and takes the owner from it. The PC checks nothing and forwards the header. |
| Compute on the edge | Needs no token, as today. |
| Result identity | `users/{uid}/results/{throwId}`, written once. The same bytes again answer 200; other bytes answer 409. |
| Route | A setting: Edge (the default) or Cloud. Neither switches by itself. Auto arrives in Stage 5. |
| Timeouts | The edge keeps today's 3 s to connect and 10 s per call. The cloud starts at 3 s and 20 s, then follows the cold start measured in batch 1. |
| Pending saves | One file per accepted throw in the app's private storage, removed when the cloud confirms it. |
| Logs | One JSON line per request in the cloud, without bodies, tokens or user IDs. The PC keeps its line per throw. |
| Tests | The store and the token check sit behind small interfaces with fakes, so CI needs no cloud. A smoke script checks the deployed service. |

### 3.3 What the developer sets up before batch 1

1. Create the Google Cloud project on the account with the course's credit.
2. Add Firebase to the project and switch on the anonymous sign-in. Note the project's web API key.
3. Create a budget of €50 that counts usage before credits, with mails at 10%, 50% and 90%. With credits applied, the cost stays at zero and no mail is sent.
4. Install the Google Cloud CLI and Terraform on the PC, and sign in with `gcloud auth login` and `gcloud auth application-default login`.
5. Give the project ID, and approve the Terraform plan before it is applied.

## 4. Stage 4 design

### 4.1 Tiers and trust

```text
 Route: Edge (three-tier)                     Route: Cloud (two-tier)

 Phone ──HTTP, local network──▶ PC            Phone ──HTTPS + token──▶ Cloud Run
   compute   POST /v1/throws  (no token)        compute   POST /v1/throws
   results   /v1/results      (token)           results   /v1/results
                PC ──HTTPS + token──▶ Cloud Run ──▶ Firestore

 Sign-in, on both routes:  Phone ──HTTPS──▶ Firebase Auth
```

- The same `backend/` code runs on both tiers, and the start options choose what a process does. The PC computes. For results it forwards the request, with the caller's `Authorization` header, to the same route in the cloud, and relays the answer.
- The PC stores no results, no tokens and no cloud credentials.
- The cloud takes the owner from the verified token, never from the body.
- The phone never talks to Firestore. Firestore's client rules deny everything, and the service reaches it with its own service account.
- The phone needs internet to sign in, on the Edge route too. Without a token it can still throw on the edge, and its saves wait as pending.
- On the Edge route the sign-in token crosses the local network in plain HTTP. This is a stated limit: three-tier sessions run on a private network, and TLS on the PC is later hardening (§9).

### 4.2 API

The API stays version 1: routes are added, and no existing field changes.

| Route | On the PC | In the cloud |
|---|---|---|
| `POST /v1/throws` | Computes, as today | Computes; needs the token |
| `PUT /v1/results/{throwId}` | Forwards | Stores the body once |
| `GET /v1/results?limit=N` | Forwards | The owner's newest N as summaries; 20 by default, at most 50 |
| `GET /v1/results/{throwId}` | Forwards | The stored body |
| `GET /v1/health` | Answers 200 | Answers 200, without a token |

- `PUT` answers 200 when the body is stored or was stored already, 409 when another body is stored under that throw ID, and 400 or 413 for a malformed or oversized body. The limit is 64 KB.
- The cloud answers 401 without a valid token, and 404 for a result that doesn't exist or belongs to someone else.
- A PC started without a cloud address answers 503 on the result routes, and 502 when the cloud can't be reached.

The save body, which the phone freezes as bytes:

```json
{
  "throwId": "3f2a9c1e-5b7d-4e0a-9c1f-2d6b8a4e7f10",
  "sessionId": "9d0e4a52-1c3b-4f6a-8e7d-5b2a1c0f9e88",
  "mode": "range",
  "powerMode": "enhanced",
  "client": {
    "appVersion": "0.4.0", "route": "edge", "roundTripMs": 41.2,
    "releaseToResultMs": 512.0, "requestBytes": 47240, "responseBytes": 6380
  },
  "result": { "…": "the answer of POST /v1/throws, unchanged" }
}
```

### 4.3 Saved results

- **Identity:** the throw ID is the recording's UUID, so the owner and the throw ID name a result. The session ID, a UUID made when the app starts, is a field.
- **Document:** the save body as one text field, its SHA-256, the server's creation time, and the summary fields the list needs: session, mode, power mode, tier, distance and flight time.
- **Why text:** Firestore can't store an array of arrays, which the trajectory is. As text, the copy read back is the body that was saved, and the app decodes it with the decoder it has.
- **Writes:** one transaction. No document: create it. The same hash: answer 200 and change nothing. Another hash: answer 409 and change nothing. The phone retries with the same bytes, so a retry always matches.
- **No updates and no deletes** through the API.
- **Trust:** the cloud checks a result's shape, size and owner, not that the throw was really thrown. That fits a training game without leaderboards.

### 4.4 The phone

- **Identity:** an anonymous Firebase account, created at the first need. The ID token lasts an hour and is renewed with the refresh token. Both live in an app-private file that is left out of backups, and neither is logged or exported. Clearing the app's data makes a new identity.
- **Route:** Edge uses the PC's found or typed address. Cloud uses the built-in address. A 401 renews the token once and repeats the request on the same route.
- **Accepting and saving:** when a fresh throw's answer is accepted, the app writes the save body to a file and then sends it by the active route. A 200 removes the file. A failed delivery leaves it pending, and it is sent again at the app's start, with the next save and on a tap. A 409 or 400 is shown as an error and not sent again.
- **Playback never waits** for a save, and a save is never a reason to simulate again.
- **Developer tools:** a throw sent from a file is saved only on request. Replays never save.
- **Screens:** the result sheet shows the tier and the save's state. The main screen's edge section becomes the connection section: the route, the PC's address, the cloud and the sign-in. "Saved throws" lists the newest results from the cloud and opens one in the playback.

### 4.5 Deployment, logs and cost

- **Image:** `backend/Dockerfile` on a slim Python 3.14 image, with the backend's requirements and the cloud's own (Google's auth and Firestore libraries). It starts `server.py` as the cloud tier, without the mDNS announcement, on the port Cloud Run gives it. The cloud-only imports load only in the cloud tier, so the PC needs nothing new.
- **Deploying:** build the image tagged with the commit, then apply Terraform with that tag. Only Terraform changes the service.
- **Runbook:** `docs/cloud-setup.md` holds the manual steps, the two commands, the smoke check and the cleanup.
- **Log line:** the route, the throw ID, the status, the tier, the durations and the sizes.
- **Cost:** the budget is the course's credit of about €50. The service, the database, the registry and the builds are expected to stay within their free allowances, far below it. The developer checks the billing page during the stage. After the course, the evidence is exported and the project's resources are removed.

## 5. Stage 5 design

### 5.1 Automatic route

- The Route setting gains Auto, which becomes the default.
- **Choice:** the edge when a PC is known and its last request or search succeeded, else the cloud.
- **Fallback:** when the edge doesn't connect or times out, the same frozen request, with its throw ID and bytes, goes to the cloud once. In Auto the edge gets 1 s to connect and 3 s per call, so a fallback costs about 3 s at most.
- **No fallback** for a refused throw (400, 413 or 422): invalid input is final on every tier.
- **Late answers** from the abandoned attempt are ignored, by the rule that only the request sent last may publish.
- **No probing per throw:** after a failure the edge counts as unavailable. The app searches for it again over mDNS at most once a minute and on "Find PC", and returns to it when it is found.
- **Saves in Auto:** through the PC when the edge computed the throw and is reachable, else directly. A pending save may take either path, because the bytes are the same.
- **Forced routes** never fall back, for throws or for saves.
- The tier shown is the one in the accepted answer.

### 5.2 Notification

One Android notification when the available route changes between the edge and cloud-only, not on every check. It has its own channel and a switch in the settings. From Android 13 the app asks for the notification permission; the developer's Android 10 needs none.

### 5.3 Measured comparison

- **Tool:** "Replay last throw" in the developer section sends the last captured recording through both forced routes, 10 times each, alternating. Replays are never saved and never counted in the statistics.
- **File:** one row per request in a CSV in the app's files: the time, the throw ID, the route, the status, the phone's round trip, the server's motion, flight and total times from the answer, both sizes, and a mark for a cloud request after an idle period.
- **Protocol:** three recordings (gentle, neutral, hard), so 30 warm requests per route, after one unrecorded warm-up each. Cold starts are measured apart: the first cloud request after 15 minutes of idling, a few times. Failures are counted, not dropped.
- **Live throws:** about six per route, for the release-to-result time.
- **Results:** ten saves and ten reads per path, timed the same way.

| Metric | How it is measured |
|---|---|
| Round trip | The phone's monotonic clock around the request, the same on both routes |
| Backend time | The server's own clock: motion analysis, flight and total, from the answer |
| Network and overhead | The round trip minus the server's total: two durations, never two clocks' timestamps |
| Release to result | Live throws only: the result's time minus the recording's key-up, on the phone's sensor clock |
| Payload | The request's and the answer's bytes |
| Reliability | Successes, failures, timeouts and fallbacks, with their counts |

- **Recorded with the runs:** the phone, the PC, the service's size and region, the network, the commit and the date.
- **Output:** `tools/evaluate.py` turns the file into a table (median, 95th percentile, range, count and failures per route and recording) and one plot. `docs/evaluation.md` holds the setup, the results and the limits.
- **Not measured:** energy, load, and accuracy against real flights.
- **No expected winner:** the PC computes in 15–60 ms and the payloads are small, so the network decides, and the write-up reports what was measured.

## 6. Stage 6 design

### 6.1 Decisions for Stage 6, most important first

These are settled on the phone when the stage starts.

1. **The short game.** Enhanced never flies shorter than about 25 m, and Realistic flies 3–6 m, so nothing lands in between today. Proposal: a third power mode, Approach, at about 2.5 × the phone's speed and tuned on the range. On the hole the player picks Drive (Enhanced), Approach or Putt (Realistic) for each throw, preselected by the distance to the basket. The alternative is no new mode and a larger tap-in radius.
2. **Length and par.** Proposal: the tee at (0, 0) and the basket at (55, 0) m, par 3, which a neutral drive of about 54 m reaches. v4's 35 m is shorter than most drives.
3. **Basket and tap-in.** Proposal: a cylinder of 0.75 m radius from 0.5 to 1.5 m above the ground. A landing within 2 m of the basket completes the hole with one more throw.
4. **Bounds.** Proposal: x from −10 to 90 m and y from −30 to 30 m. A landing outside is out of bounds.

### 6.2 Rules and where they run

- One flat hole, the one driver, the right-handed backhand.
- **The app owns the hole.** Each request carries the lie as `launch.teeM` and the heading from the lie to the basket as `launch.forwardHeadingDeg`, both of which the API takes today. The backend doesn't change and knows no course.
- **One pure function** in the app applies an accepted flight. It walks the flight's samples as segments. The first segment that enters the basket's cylinder completes the hole and ends the flight there. Otherwise the landing decides: in bounds, it is the next lie, and the tap-in applies; out of bounds, it costs one penalty throw, and the next throw starts from the previous lie.
- **Score:** throws plus penalties, shown against par.
- **Once per accepted throw:** the score and the lie change exactly once. Cancelled, refused, failed and replayed throws change nothing.
- **No new aim between throws:** the same landmark stands for the line from the new lie to the basket. Nothing snaps the flight toward the basket.
- **The round lives in memory,** like the range's statistics. An app restart ends it, as it clears the calibration. The saved results stay.
- **Saved result:** the save body gains a `hole` object with the hole's ID and version, the throw's number, the lie before and after, the penalty, the completion and the score.
- **Screens:** the range view draws the hole's area with x up the screen: the bounds, the basket, the lie and the flight. The result sheet adds the distance to the basket, the score, and out of bounds or the completed hole. The main screen chooses between the range and the hole.

## 7. As built: what the remaining stages keep

| Topic | Value |
|---|---|
| Recording | Format version 2; 500 ms before the press and 200 ms after the release; the key-up is the recorded release |
| Sensors | Accelerometer and gyroscope at 250 Hz, ±78.45 m/s² and ±34.9 rad/s; game rotation vector at 100 Hz |
| Clipping | A sample at 98% of the sensor's range is clipped. A clipped gyroscope refuses the throw; a clipped accelerometer makes a clipped throw |
| Still window | At least 100 ms within 1.5 m/s² of gravity and at or below 1.0 rad/s, in the hold or else in the pre-roll. An unclipped throw without one is refused |
| Release | Read at the speed peak (α = 0). Direction and launch angle from the velocity over the 40 ms before it; the bank against the grip |
| Too small | A peak speed below 1.5 m/s is no throw |
| Clipped throw | Peak speed = 0.52 m × the peak angular speed; direction from the integration through the clipping |
| Disc angles | Launch = 0.4 × the phone's, within −5° and 20°; bank = 0.5 × the phone's |
| Spin | 10 × the hand's turn about the disc's axis, within 30 and 100 rad/s; clockwise below 0.5 rad/s |
| Enhanced | (2, 15), (3, 19), (4.5, 22), (6, 24) m/s; 15 m/s below the first knot and 24 m/s above the last |
| Realistic | The identity: the disc flies at the phone's peak speed |
| Flight | `aero-2`, one driver of 175 g and 21.1 cm; a 5 ms step; samples every 20 ms and the landing; released at 1 m; ends at the first ground contact |
| API | Version 1; bodies up to 2 MB; refusals as 400, 413 and 422 with a kind |
| Client | A frozen request per throw; only the request sent last may publish; "Send again" only after a failed connection or a timeout |
| Frame | Right-handed, z up, x forward along the aim, y to the left; angles counter-clockwise from above; a right-handed backhand's hyzer is a negative bank |

The details are in `CLAUDE.md` ("Domain rules", "Stage 2 results", "Stage 3 results"), `docs/recording-format.md` and `docs/throw-api.md`. The remaining stages don't retune the controller or the flight unless a regression blocks them.

## 8. Checklist map

The goal issues #15–#42 track the professor's checklist. Whether overlapping entries earn separate credit is the professor's call.

| # | Entry | State |
|---:|---|---|
| 15 | GPS | Stage 7: regional weather for the wind |
| 16 | MEMS sensors | Done |
| 17 | 2D graphics | Partly done: the range. The hole's view in Stage 6 |
| 18 | CameraX | Done |
| 19 | Notifications | Stage 5: the route-change notification |
| 20 | Coroutines/Flow | Done |
| 21 | REST API | Partly done: the edge. The cloud in Stage 4 |
| 22 | Other mobile | Done: haptics |
| 23 | OpenCV or image processing | Not planned |
| 24 | ML Kit | Not planned |
| 25 | On-device LLM or NN | Not planned |
| 26 | Other processing libraries | Done: motion analysis and flight physics |
| 27 | Other storage | Done: settings in DataStore |
| 28 | Local DB or files | Partly done: recordings. Pending saves in Stage 4 |
| 29 | External cloud storage | Stage 4: saved results |
| 30 | MVVM | Done |
| 31 | Unit tests | Done, extended in every stage |
| 32 | Other architecture | Done: CI |
| 33 | Firebase | Stage 4: Auth and Firestore |
| 34 | Authentication | Stage 4: anonymous sign-in with owner checks |
| 35 | VM/container | Stage 4: the backend's container image |
| 36 | Serverless | Stage 4: Cloud Run |
| 37 | Autoscaling | Not planned |
| 38 | Load balancer | Not planned |
| 39 | Database | Stage 4: Firestore |
| 40 | Terraform | Stage 4 |
| 41 | Other cloud | Stage 4: Cloud Logging |
| 42 | Three-tier project type | Partly done: phone and PC. The cloud in Stage 4, the comparison in Stage 5 |

## 9. Stage 7 candidates and work outside the stages

**Stage 7, a chosen few, in this order of preference:**

1. Wind: custom first, then regional weather from GPS, frozen per session. Only the wind's speed is real; its bearing uses the course's forward axis as north.
2. Driver, midrange and putter profiles.
3. A second hole with cylinder obstacles, then a third with out-of-bounds regions and terrain height.
4. Forehand, putting and the left hand, each after its own small feasibility gate.
5. A range target, an overlay of earlier trajectories, playback that starts at a viewing orientation, and historical statistics.

**Outside every stage:** the playback's design revision (#67) and the live view of the disc's tilt and spin (#66).

**Later ideas, without a plan:** TLS on the edge PC, a first-person view, AR with anchored targets, an on-device technique classifier, and a coach that never affects physics or scoring.

**Out of scope:** multiplayer, leaderboards, account recovery, a course editor, multi-hole rounds and on-device simulation.

## 10. Open questions for the developer

The six decisions of §3.1 are taken, so nothing open blocks Stage 4.

1. **Stage order:** is the measured comparison before the hole right, so that the course's requirements are covered first? The plan's order applies until the developer says otherwise.
2. **Course dates:** is 18 December the delivery, or is there an earlier demo? Does the professor ask for a metric or a sample count that §5.3 lacks?
