# Measured comparison of the edge PC and the cloud

**Question.** On this phone and this network, what changes when the same throw is computed on the PC instead of the cloud?

The comparison measures:
- the phone's round trip;
- the key-up-to-result time of live throws;
- the backend's execution time;
- the payload;
- the saves and the reads.

Energy isn't measured (see [Not measured](#not-measured)).

The results come from the batch 1 phone session of Stage 5 and are added below once it has run.

## Setup

| | |
|---|---|
| Phone | Huawei P20 Pro (`HUAWEI CLT-L29`), Android 10 |
| Network | The session's Wi-Fi, with the phone and the PC on the same network |
| Edge PC | Intel Core i7-13700H, 16 GB RAM, Windows 11 Home, Python 3.14.7, `backend/server.py` |
| Cloud | Cloud Run service `disclab-api` in Milan (`europe-west8`): 1 CPU, 512 MiB, concurrency 20, 0–2 instances |
| Backend | The same code on both tiers: the cloud runs the image of `ba9a4cb`, and the backend is unchanged since |
| App | The test build of the session, with its commit |

## Workload

One request is one throw. Its body is the recording's JSON, about 37–81 KB, with:
- the release settings;
- the power mode's knots;
- the range's launch.

The backend:
1. validates the recording;
2. estimates the release;
3. simulates the flight (model `aero-2`, RK4 steps of 5 ms);
4. answers with about 3.7 KB.

The comparison uses the range, the Enhanced mode and no wind. The physics isn't made heavier for the comparison.

## Measures

| Measure | Definition |
|---|---|
| Round trip | The phone's monotonic time (`elapsedRealtimeNanos`) from sending a request to receiving the whole answer, without the sign-in. |
| Key-up to result | For a live throw: the answer's arrival minus the recording's key-up time, on the same clock. It includes the 200 ms tail, the recording's build and any fallback. |
| Execution | The server's `motionMs`, `flightMs` and `totalMs` on its own clock. Total runs from the request's whole body to the end of the flight. The round trip minus total is the transport and other overhead. Clocks of different machines are never subtracted. |
| Payload | The request's and the answer's body bytes. The effective payload rate is 8 × total body bytes / round trip in ms, in kbit/s. It leaves out headers and TLS and includes the wait for the computation, so it isn't the link's capacity. |
| Saves and reads | Each save's PUT and each read of a saved throw, by path. |

Each request is one row, failures and repeats included. A median and a nearest-rank p95 are reported with their counts; with 10 values the p95 is the maximum.

## The tool

The main screen's developer section shows "Measured comparison" while "Developer export" is on. Rows go to one CSV file per app session, `Android/data/sapienz.allison.disclab/files/evaluation/evaluation-<start time>.csv`.

**Compare last throw** replays the frozen request of the last computed throw, a fresh capture or a recording sent with "Send newest export". The order is:
1. the first cloud request after an idle period, when "The first cloud request follows an idle period" is ticked;
2. one warm-up on each tier;
3. 10 pairs, the edge PC first in odd pairs and the cloud first in even ones.

Requests go one at a time, through the forced routes, whatever the route setting. Each answer's flight is checked against the run's first, ignoring the tier and the timings. A replay is never counted, saved, vibrated or notified, and the throw on screen stays. Before a run, the label (gentle, neutral or hard) names the recording.

**Time reads** reads each throw saved in this app session once through the PC and once from the cloud, alternating which goes first.

While the export is on, every attempt of a fresh capture's throw and every save's PUT also adds a row. A fallback or a "Send again" links to the attempt it repeats.

The file never holds a token, sensor data or a location.

## Protocol of the phone session

8 new throws, of at most 14. Keep the network fixed, and let no other request run during a run.

**Before the session**
- The cloud has had no request for at least 20 minutes, so its instance has scaled down.
- The PC's server runs without a cloud address (no `--cloud-url` and no `$DISCLAB_CLOUD_URL`). It refuses the saves, so they wait on the phone and wake nothing in the cloud.
- The route is Edge PC. Nobody opens the saved throws, or uses Cloud or Auto, before the first run.

**1. Three recordings** (3 throws, on Edge PC). For gentle, neutral and hard, one after the other:
1. Throw and choose the label.
2. For the gentle throw only, tick "The first cloud request follows an idle period".
3. Tap "Compare last throw".

The first request of the gentle run is the after-idle one. It counts as a cold start only if the cloud's log shows a new instance for it. The three runs give 30 warm requests per tier, and the three throws are the live throws of the edge route.

**2. The forced route with the PC off** (no throw). Stop the PC's server, then tap "Export last recording" and "Send newest export". The throw fails, offers "Send again" and doesn't go to the cloud.

**3. The waiting saves** (no throw). Start the PC's server with the cloud address, force-stop the app and open it again. It delivers the three waiting saves through the PC and posts the notification.

**4. Live throws on the cloud route** (3 throws, on Cloud). Their saves go straight to the cloud.

**5. Auto** (2 throws).
1. Choose Auto and wait until the app says that the edge PC answered.
2. Stop the PC's server and throw. The cloud computes the throw, and the route notification is posted.
3. Start the server with the cloud address and tap "Find PC". The notification says that the PC is back.
4. Throw once more. The PC computes the throw and passes its save on.

**6. Reads.** Tap "Time reads" to read the 8 saved throws through both paths.

**7. Before ending the session**
- Copy the `evaluation/` folder to `evaluation/` in the repo root, which git ignores. It holds one file per app session.
- Run the script (below).
- Check that each run has its 10 pairs and its flights are the same, and that the after-idle, live, save and read rows are there.

## Reproducing the tables and the plot

```
tools/.venv/Scripts/python tools/evaluate.py evaluation/*.csv
```

It prints the tables as Markdown and writes `evaluation-summary.md` and `evaluation-pairs.png` beside the first file (`--out DIR` to choose, `--no-plot` to skip the plot). The tables are:
- each tier's round trips by recording, and pooled;
- the server times;
- the paired differences;
- the payloads;
- the requests outside the sample;
- the flight check;
- the live throws, saves and reads.

`--sanitized FILE.csv` writes the rows without their throw IDs. That copy and the plot go into the repo only with the developer's approval.

## Results

Not measured yet: the batch 1 phone session fills in this section, with the tables and the plot.

## Threats to validity

Written with the results. Known in advance:
- one phone, one PC and one network;
- three recordings reused across 10 pairs each;
- the PC on the same local network as the phone, while the cloud is in Milan;
- a cold start that can't be confirmed from the phone alone;
- few live throws and saves per path.

## Not measured

Energy isn't measured. The comparison consists of short bursts of requests with the screen on, and the radio's activity dominates, so a change in the battery's percentage is too coarse to tell the tiers apart.
