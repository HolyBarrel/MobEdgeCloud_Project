# Measured comparison of the edge PC and the cloud

**Question.** On this phone and this network, what changes when the same throw is computed on the PC instead of the cloud?

The comparison measures:
- the phone's round trip;
- the key-up-to-result time of live throws;
- the backend's execution time;
- the payload;
- the saves and the reads.

Energy isn't measured (see [Not measured](#not-measured)).

**Answer.** The PC answered a throw in 65 ms and the cloud in 151 ms (medians of 30 each). The cloud was slower in every pair, by 86 ms (median). Both tiers computed the same flight in about the same time; the cloud's extra time is spent on the way there and back. After an idle period, the cloud's first answer took 5.8 s, because a new instance had to start.

## Setup

| | |
|---|---|
| Phone | Huawei P20 Pro (`HUAWEI CLT-L29`), Android 10 |
| Date | 15 Dec 2026, 16:57–17:18 |
| Network | One home Wi-Fi network for the phone and the PC, with the PC on Wi-Fi too (Intel AX211) |
| Edge PC | Intel Core i7-13700H, 16 GB RAM, Windows 11 Home, Python 3.14.7, `backend/server.py` |
| Cloud | Cloud Run service `disclab-api` in Milan (`europe-west8`): 1 CPU, 512 MiB, concurrency 20, 0–2 instances, called at its own address. The load balancer came a day later and adds about 5 ms |
| Backend | The same code on both tiers: the cloud runs the image of `ba9a4cb`, and the backend is unchanged since |
| App | The test build of `dad60a1` |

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

Requests go one at a time, through the forced routes, whatever the route setting. Each answer's flight is checked against the run's first, ignoring the tier and the timings. Every other number must agree within 10⁻⁹; in this session the check still demanded exact equality (see [Flights](#flights)). A replay is never counted, saved, vibrated or notified, and the throw on screen stays. Before a run, the label (gentle, neutral or hard) names the recording.

**Time reads** reads each throw saved in this app session once through the PC and once from the cloud, alternating which goes first.

While the export is on, every attempt of a fresh capture's throw and every save's PUT also adds a row. A fallback or a "Send again" links to the attempt it repeats.

The file never holds a token, sensor data or a location.

## Protocol of the phone session

8 new throws, of at most 14. Keep the network fixed, and let no other request run during a run.

The session followed this protocol with one deviation. The gentle run was started before the after-idle box was ticked, and was then repeated with it. So the first run's cloud warm-up was the first cloud request after idle, and the second run's after-idle request was warm. The repeat is left out of the sample and reported separately.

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
- Copy the files in the phone's `evaluation/` folder to a subfolder of `recordings/` in the repo root, which git ignores. There is one file per app session.
- Run the script (below).
- Check that each run has its 10 pairs and its flights are the same, and that the after-idle, live, save and read rows are there.

## Reproducing the tables and the plot

```
tools/.venv/Scripts/python tools/evaluate.py recordings/evaluation1/*.csv --leave-out evaluation-20261215T155415516Z.csv:2
```

It prints the tables as Markdown and writes `evaluation-summary.md` and `evaluation-pairs.png` beside the first file (`--out DIR` to choose, `--no-plot` to skip the plot). `--leave-out FILE:RUN` takes a run out of the sample and gives it a table of its own. The tables are:
- each tier's round trips by recording, and pooled;
- the server times;
- the paired differences;
- the payloads;
- the requests outside the sample;
- the flight check;
- the live throws, saves and reads.

`--sanitized FILE.csv` writes the rows without their throw IDs. That copy and the plot go into the repo only with the developer's approval.

## Results

Each table gives the successful requests' round trips in ms. No replay failed or timed out.

### Round trips

![Round trips of the 30 pairs in ms, one column per pair: the PC's points lie between 50 and 111 ms, and the cloud's above them between 111 and 400 ms, with the highest in the hard run.](images/evaluation-pairs.png)

| Tier | Recording | Requests | Median | p95 | Min | Max |
|---|---|---|---|---|---|---|
| Edge PC | gentle | 10 | 65.7 | 82.3 | 58.6 | 82.3 |
| Edge PC | neutral | 10 | 62.2 | 88.6 | 56.1 | 88.6 |
| Edge PC | hard | 10 | 68.6 | 111.2 | 50.5 | 111.2 |
| Edge PC | **pooled** | 30 | **65.0** | 88.6 | 50.5 | 111.2 |
| Cloud | gentle | 10 | 134.4 | 165.5 | 110.6 | 165.5 |
| Cloud | neutral | 10 | 143.5 | 156.5 | 124.8 | 156.5 |
| Cloud | hard | 10 | 231.5 | 399.7 | 158.6 | 399.7 |
| Cloud | **pooled** | 30 | **151.0** | 299.1 | 110.6 | 399.7 |

**Pairs.** The cloud was slower in all 30 pairs, by 85.9 ms (median), from 49.5 to 330.8 ms.

**The repeated gentle run,** left out of the tables above, shows the same: the PC took 58.5 ms and the cloud 165.2 ms (medians of 10).

### Execution

The server's times are medians in ms. The rest is the round trip minus the total: the transport, the encoding and the phone's own overhead.

| Tier | Motion | Flight | Total | Rest |
|---|---|---|---|---|
| Edge PC | 8.0 | 24.4 | 35.2 | 30.7 |
| Cloud | 5.9 | 36.5 | 43.0 | 107.0 |

### Payload

A throw sends 48–62 KB and receives 5–6 KB; a run moves about 667 KB per tier. The effective payload rate is 7.6 Mbit/s on the PC's path and 3.1 Mbit/s on the cloud's (medians).

### After idle

The first cloud request after the idle period took **5766 ms**. It was a cold start, which Cloud Run's log shows (UTC):

| Time | Event |
|---|---|
| 14 Dec, 22:31:57 | The last request before it, about 17 hours earlier |
| 15 Dec, 15:58:27.99 | The request reaches Cloud Run |
| 15:58:28.01 | "Starting new instance" |
| 15:58:32.44 | The server process runs |
| 15:58:33.19 | The startup probe succeeds |
| 15:58:33.37 | The throw is computed |

Cloud Run spent 5.2 s on this request, nearly all of it starting the instance. The other 0.6 s was the way there and back.

### Live throws

| Throw | Route | Round trip | Key-up to result |
|---|---|---|---|
| 1 | Edge PC | 173 | 546 |
| 2 | Edge PC | 88 | 449 |
| 3 | Edge PC | 103 | 405 |
| 4 | Cloud | 389 | 798 |
| 5 | Cloud | 157 | 460 |
| 6 | Cloud | 133 | 425 |
| 7 | Auto, the PC's server stopped | 1035 (the PC, timed out), then 153 (the cloud) | 1486 |
| 8 | Auto, the PC's server back | 101 (the PC) | 403 |

Before a request leaves, the phone spends about 300–400 ms on the 200 ms tail and on building the recording. Throw 4's 389 ms was the first direct request to the cloud after the app's restart, so it includes setting up the connection.

**Fallback.** On Auto, a lost PC costs one throw about a second, the connection's time limit. After that, the app sends to the cloud directly until the PC answers again.

### Saves and reads

| Operation | Straight to the cloud | Through the PC |
|---|---|---|
| Save (first PUT) | 107, 125, 142, 159 | 219 |
| Read (15 each) | median 71.5, p95 95.1 | median 152.1, p95 257.5 |

- **Waiting saves.** For the first three throws, the PC's server ran without a cloud address. It refused the first throw's save with 503 three times, and the other two waited behind it. After the app restarted, the PC passed each of the three on to the cloud once.
- **Duplicates.** The cloud creates a result only when it has none with that throw ID, and accepts a repeat only with the same bytes.
- **A save passed on by the PC,** with the throw ID redacted:

```
phone  PUT /v1/results/throw-8 to the PC: 200 in 218.8 ms
PC     PUT /v1/results/throw-8 200 in 187.0 ms, request 7836 B, answer 118 B   (most of it the cloud's answer)
```

### Flights

Both tiers computed the same flight. The app's check in this session demanded exact equality, and it flagged 33 of 89 replays. The same comparison on 12 earlier recordings, sent to both tiers, shows why: every sample of the flight was identical, and no number differed by more than 2.1 × 10⁻¹⁴. These are rounding differences in the last digits of a double between the PC's Windows and the cloud's Linux. The check now allows 10⁻⁹.

## Discussion

- **The PC wins on this network,** and the network decides it. The computation takes about the same time on both tiers (35 and 43 ms). The way to the cloud and back adds about 76 ms.
- **The player barely notices.** The PC's 86 ms are small beside the 300–400 ms that the phone spends before any request leaves.
- **The cloud's weak spots are the cold start and the network.** A cold start took 5.8 s. Warm round trips reached 400 ms in the hard run, although Cloud Run itself took at most 63 ms for any of its requests; the rest was the way there and back.
- **The cloud needs no PC nearby.** With Auto, the app uses the faster tier when it's there and the cloud when it isn't, at the cost of about a second on the throw that finds the PC gone.
- **Reads and saves are faster straight to the cloud,** because the PC only passes them on.

## Threats to validity

- One phone, one PC and one home network, with the phone and the PC on the same Wi-Fi.
- Three recordings, each replayed 10 times, so the pairs aren't independent throws.
- The replays reuse an open connection; a first request needs longer.
- One observation after idle.
- Few live throws, and one save through the PC.
- The network's load wasn't controlled. It made the hard run's cloud round trips vary most.
- The gentle run was repeated; the repeat is left out of the sample.

## Not measured

Energy isn't measured. The comparison consists of short bursts of requests with the screen on, and the radio's activity dominates, so a change in the battery's percentage is too coarse to tell the tiers apart.
