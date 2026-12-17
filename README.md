<p align="center"><img src="docs/images/disclab-icon.svg" width="160" alt="The DiscLab icon: a driver disc in flight"></p>

# DiscLab

**A Motion-Based Disc Golf Training Simulator**

[![CI](https://github.com/HolyBarrel/MobEdgeCloud_Project/actions/workflows/ci.yml/badge.svg)](https://github.com/HolyBarrel/MobEdgeCloud_Project/actions/workflows/ci.yml)

Your phone is the disc. Aim at a real landmark, hold volume-down, throw without letting go of the phone, and let go of the button at the moment the disc would leave your hand. DiscLab works out the throw from the phone's motion, simulates the disc's flight and plays it back on a driving range or a 55 m hole.

A university project for *Mobile, Edge and Cloud Computing* at Sapienza University of Rome. The [latest release](https://github.com/HolyBarrel/MobEdgeCloud_Project/releases/latest), v1.0.0, is the delivered version.

```mermaid
flowchart LR
    phone["📱 Android phone<br/>motion controller<br/>capture · playback · score"]
    edge["💻 Edge PC<br/>motion analysis<br/>flight physics"]
    lb["🚪 HTTPS load balancer"]
    cloud["☁️ Google Cloud<br/>the same engine on Cloud Run<br/>sign-in · saved throws"]

    phone -->|"recorded throw"| edge
    edge -->|"trajectory"| phone
    edge -->|"saves · reads"| lb
    phone -.->|"two-tier, or the fallback"| lb
    lb --> cloud
```

**Three tiers.** The phone records each throw and sends it to the **edge PC** on the same Wi-Fi, which computes the flight and answers. When the PC doesn't answer, the **cloud** computes the same throw with the same engine (the dotted arrows). Every throw is saved in the cloud, and each call to the cloud passes the **load balancer** with the player's anonymous sign-in.

## How a throw works

<p align="center"><img src="docs/images/how-a-throw-works.svg" width="900" alt="Four steps: aim at a landmark and show your grip; hold volume-down, throw and let go at the release; the PC or the cloud turns the motion into a flight; the phone plays the flight from above and scores it"></p>

1. **Aim and grip.** The camera takes a landmark, such as a tree or a door, as the direction to the basket. Then you show the app how you hold the phone.
2. **Throw.** Hold volume-down, swing, and let go of the button at the release. The phone records its accelerometer, gyroscope and orientation.
3. **Compute.** The PC or the cloud estimates the release from the motion and simulates the flight: lift, drag, turn and fade, and the wind.
4. **Watch.** The phone flies the disc from above, colored by its height, with the release speed and the distance. On the hole it also scores the throw.

What the phone measures during a capture, and what DiscLab works out from it:

<p align="center"><img src="docs/images/what-a-capture-measures.svg" width="800" alt="The disc in the middle. On the left, the three sensors: the accelerometer and the gyroscope, 250 times a second, and the rotation vector, 100 times a second. On the right, volume-down's press and release, the camera aim and the grip. On the disc, in purple, what DiscLab works out: the speed and direction, the launch angle, the bank and the spin."></p>

## What you can do

| Feature | What it does |
|---|---|
| 🎯 **Driving range** | Throw freely on a distance grid and see your last and best distance. *Enhanced* mode turns your arm's speed into a full drive, and *Realistic* mode flies at the phone's own speed. |
| ⛳ **A hole** | Play 55 m at par 3, with out of bounds and a tap-in circle. The app suggests a drive, an approach or a putt, maps the round, and replays it throw by throw. |
| 🔀 **Edge or cloud** | *Auto*, the default, uses the PC while it answers and the cloud otherwise, with at most one fallback per throw. *Edge PC* and *Cloud* never switch. |
| 💾 **Saved throws** | Each throw is saved once in the cloud, also when the PC computed it. Without a connection, the save waits on the phone. Any throw or round plays again. |
| 🌬️ **Local wind** | The current wind where you are, from Open-Meteo, found by GPS first. On a calm day you can raise it to 5 or 10 m/s. |
| 🔔 **Notifications** | The PC is lost or back, saves that waited are in the cloud, and the hole is finished. |
| 🔑 **No account** | The app signs in anonymously by itself. The cloud answers only signed-in calls, and your throws are yours alone. |

## Get started

### 1. Install

- You need Android 8.0 or newer, with an accelerometer, a gyroscope and a camera.
- On the phone, download `disclab-v1.0.0-debug.apk` from the [latest release](https://github.com/HolyBarrel/MobEdgeCloud_Project/releases/latest) and open it. Allow installs from your browser when Android asks.
- The app asks for each permission only when it needs it:
  - the camera, to aim;
  - the location, for the wind;
  - notifications;
  - from Android 17, nearby devices, to reach the PC.

### 2. Calibrate and throw

1. **Play → Calibrate.** Put the crosshair on a landmark far away and confirm. Then hold the phone as you'll throw it and confirm again. Volume-down confirms too.
2. **Arm capture.** Hold volume-down, throw while holding on to the phone, and let go of the button at the release.
3. **Play flight** shows the throw.

The phone's sense of direction drifts, so the app asks you to aim again after 2.5 minutes.

### 3. Choose where throws are computed

**In the cloud,** there's nothing to set up, because the app knows the cloud's address. Choose *Cloud* in Settings → Route, or keep *Auto* with no PC running. The phone needs internet.

**On your PC, the edge:**

1. Set up Python 3.14 once, from the repo's root:

   ```
   python -m venv tools/.venv
   tools/.venv/Scripts/python -m pip install -r tools/requirements.txt -r backend/requirements.txt
   ```

2. Start the server. It listens on port 8000 and prints the addresses that the phone can use:

   ```
   tools/.venv/Scripts/python backend/server.py
   ```

3. Keep the phone on the same Wi-Fi. The app finds the PC by itself, and **Find PC** in Settings searches again.

Good to know:

- **Other systems:** on Linux or macOS, use `tools/.venv/bin/python`.
- **The firewall:** Windows asks to let Python through the first time. Allow it on private networks.
- **The network:** it must let its devices reach each other. Many public and university networks don't, but a phone's hotspot does.
- **A trusted network:** the phone talks to the PC over plain HTTP.
- **Saves:** with `--cloud-url` and the cloud's address, the server also passes the saves on to the cloud. Without it, they wait on the phone until it reaches the cloud itself.

### A five-minute demo

1. Start the server and throw on *Auto*. The result says "Computed on the edge".
2. Stop the server and throw again. The same throw goes to the cloud, and a notification says that the PC is lost.
3. Start the server again. Within a minute the app finds it and says that it's back.
4. Turn on **Local wind** on Play, raise it if the day is calm, and throw. The flight is drawn beside the one without wind.
5. Choose **Hole** and play it out. The map shows the round, and **Play round** replays it.
6. Open **Saved throws** and replay a throw or the round from the cloud.

## Results

The PC answers about twice as fast as the cloud, but the player barely notices. The figures were measured from the phone on the developer's Wi-Fi, with the same recordings sent to both tiers in turns. [docs/evaluation.md](docs/evaluation.md) has the method and every figure.

| | Edge PC | Cloud |
|---|---|---|
| A warm throw's round trip (median of 30) | 65 ms | 151 ms |
| The first request after an idle period | | 5.8 s, a cold start |

- **Both tiers computed the same flight.** The cloud's extra 86 ms (median) went on the way there and back.
- **The player barely notices:** the phone spends 300–400 ms finishing the recording before any request leaves.
- **Sizes:** a throw sends 48–62 KB and receives 5–6 KB.
- **The load balancer** adds about 5 ms.

## Diagrams

- [The architecture](docs/diagrams/architecture.svg): the three tiers as a UML deployment diagram, with the path of one throw and the cloud's services.
- [How the parts talk to each other](docs/diagrams/communication.png): who calls whom, through the load balancer and with the sign-in, and the main flows step by step. Its source is the page [communication.html](docs/diagrams/communication.html).
- [Capturing one throw](docs/diagrams/capture-flow.svg): from arming capture, through the press, the release and the tail, to the finished recording.
- [One throw, end to end](docs/diagrams/throw-flow.svg): from the press, through the capture and the computation on the edge PC or in the cloud, to the result, its save and its top-down playback.
- [How the project is developed](docs/diagrams/dev-workflow.svg): from the first ideas, through the development loop, to the review after each stage.
- [From the sensor samples to the flight](docs/diagrams/sensor-to-formula.svg): one mock throw followed through the backend's steps, with each step's formulas beside its curves: the three sensor streams, gravity, the velocity and its peak, the direction, the launch angle, the bank and the spin, the power knots and the flight.

The PlantUML sources of the architecture, the two flows and the workflow are beside them in [docs/diagrams](docs/diagrams). The sensor diagram is drawn by [tools/make_sensor_diagram.py](tools/make_sensor_diagram.py).

### An example recording

One recorded throw, plotted on the PC by [tools/inspect_recording.py](tools/inspect_recording.py):

![Accelerometer, gyroscope and orientation of one throw around the release](docs/images/example-recording-plot.png)

- The player holds volume-down through the throw (the shaded span) and lets go at the release.
- The swing takes the last 350 ms before the release. The rotation peaks just before it and stops at it.
- The time axis is in ms relative to the release. The recording also keeps 500 ms before the press and 200 ms after the release.

## The repository

| Folder | What's in it |
|---|---|
| [`app/`](app) | The Android app: Kotlin, Jetpack Compose and MVVM |
| [`backend/`](backend) | The Python engine (`disclab/`), the throw API (`server.py`), its Docker image and its tests |
| [`infra/`](infra) | Terraform for Google Cloud: Cloud Run, Firestore, the load balancer and their accounts |
| [`tools/`](tools) | The PC's tools: recording inspection, the comparison's summary, the sensor diagram and the test build |
| [`docs/`](docs) | The API, the recording format, the cloud's setup, the evaluation and the diagrams |
| [`brainstorming/`](brainstorming) | The plans, version by version |

The documents:

- [Throw API](docs/throw-api.md): the requests and answers, the saved results, the tiers and the sign-in.
- [Recording format](docs/recording-format.md): the fields, units, clocks and axes of a recorded throw.
- [Cloud setup](docs/cloud-setup.md): deploying with Terraform and Cloud Build, the load balancer, logs, cost and cleanup.
- [Evaluation](docs/evaluation.md): the measured comparison of edge and cloud.
- [Capture protocol](docs/capture-protocol.md): how a labeled set of test throws is recorded.
- [CLAUDE.md](CLAUDE.md): the project's full technical notes, kept for coding agents.

## Build and test

Open the project in Android Studio, or use Gradle and Python from the repo's root:

| Command | What it does |
|---|---|
| `./gradlew assembleDebug` | Builds the debug APK |
| `./gradlew test lint` | Runs the app's JVM unit tests and lint |
| `tools/.venv/Scripts/python -m pip install -r backend/requirements-cloud.txt` | Adds what the cloud tier's tests need, once |
| `tools/.venv/Scripts/python -m unittest discover -s backend` | Runs the backend's tests |

- **The cloud's address** in a build comes from `disclab.cloudUrl` and `disclab.firebaseApiKey` in the git-ignored `local.properties`. Without them, the app works with the PC only.
- **CI:** [GitHub Actions](.github/workflows/ci.yml) runs the tests and lint and builds the APK on every push and pull request.

## Known limits

- **Two devices:** the app was tested on one phone, a Huawei P20 Pro with Android 10, and on the Android 17 emulator. Android 8 and 9 and phones without a gyroscope are untested.
- **One technique:** a right-handed backhand. The aim and the grip are calibrated anew in each session.
- **Plain HTTP to the PC:** saves through it carry the sign-in token unencrypted on the local network.
- **Estimated physics:** the flight model's coefficients are worked out from first principles, not measured on real discs.
- **One flat hole** without obstacles, and GPS gives only the wind.
- **The sign-in belongs to the installed app:** uninstalling it loses the saved throws. Installing a newer build over it keeps them.
- **The load balancer's name:** its address is an `sslip.io` name, which some networks' DNS doesn't know, a mobile operator's for one. Setting the phone's Private DNS to `dns.google`, and the PC's DNS server to 8.8.8.8, fixes it.
- **The developer's cloud:** it runs in the developer's Google Cloud project, and its address and keys aren't in the repository.

## History

| Version | Stage | What it added |
|---|---|---|
| [v0.1.0](https://github.com/HolyBarrel/MobEdgeCloud_Project/releases/tag/v0.1.0) | Capture | The sensor recording and the volume-key release |
| [v0.2.0](https://github.com/HolyBarrel/MobEdgeCloud_Project/releases/tag/v0.2.0) | Controller feasibility | The motion analysis, and the aim and grip calibration with the camera |
| [v0.3.0](https://github.com/HolyBarrel/MobEdgeCloud_Project/releases/tag/v0.3.0) | Driving range | The throw API on the PC, the flight model and the playback; v0.3.1 added the icon |
| [v0.4.0](https://github.com/HolyBarrel/MobEdgeCloud_Project/releases/tag/v0.4.0) | Cloud | Cloud Run, the anonymous sign-in and the saved throws |
| [v0.5.0](https://github.com/HolyBarrel/MobEdgeCloud_Project/releases/tag/v0.5.0) | Final stage | The Auto route, the notifications, the measured comparison, the local wind, the hole and the load balancer |
| [v1.0.0](https://github.com/HolyBarrel/MobEdgeCloud_Project/releases/tag/v1.0.0) | Delivered | The same build as v0.5.0 |

Each stage was planned in [brainstorming/](brainstorming), the latest plan being [brainstorm-v6.md](brainstorming/brainstorm-v6.md), and tracked as a [milestone](https://github.com/HolyBarrel/MobEdgeCloud_Project/milestones).
