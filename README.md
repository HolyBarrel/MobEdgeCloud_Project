<p align="center"><img src="docs/images/disclab-icon.svg" width="160" alt="The DiscLab icon: a driver disc in flight"></p>

# DiscLab

**A Motion-Based Disc Golf Training Simulator**

[![CI](https://github.com/HolyBarrel/MobEdgeCloud_Project/actions/workflows/ci.yml/badge.svg)](https://github.com/HolyBarrel/MobEdgeCloud_Project/actions/workflows/ci.yml)

Your phone is the disc. Aim at a real landmark, hold volume-down, throw without letting go of the phone, and let go of the button at the moment the disc would leave your hand. DiscLab analyzes the motion, simulates the flight and plays it back on a virtual hole.

## Envisioned architecture

```mermaid
flowchart LR
    phone["📱 Android phone<br/>motion controller<br/>capture · playback · score"]
    edge["💻 Edge PC<br/>motion analysis<br/>flight physics"]
    cloud["☁️ Cloud<br/>same engine<br/>auth · saved throws"]

    phone -->|"recorded throw"| edge
    edge -->|"trajectory"| phone
    edge -->|"save result"| cloud
    phone -.->|"two-tier or fallback"| cloud
    cloud -.->|"trajectory"| phone
```

Solid arrows are the three-tier path. Dotted arrows are the two-tier path, which is also the automatic fallback when the edge PC can't be reached.

## Diagrams

- [Capturing one throw](docs/diagrams/capture-flow.svg): from arming capture, through the press, the release and the tail, to the finished recording.
- [One throw, end to end](docs/diagrams/throw-flow.svg): from the press, through the capture and the computation on the edge PC or in the cloud, to the result, its save and its top-down playback.
- [How the project is developed](docs/diagrams/dev-workflow.svg): from the first ideas, through the development loop, to the review after each stage.
- [From the sensor samples to the flight](docs/diagrams/sensor-to-formula.svg): one mock throw followed through the backend's steps, with each step's formulas beside its curves: the three sensor streams, gravity, the velocity and its peak, the direction, the launch angle, the bank and the spin, the power knots and the flight.

The PlantUML sources of the first three are beside them in [docs/diagrams](docs/diagrams). The last one is drawn by [tools/make_sensor_diagram.py](tools/make_sensor_diagram.py).

## Example recording

One recorded throw, plotted on the PC by [tools/inspect_recording.py](tools/inspect_recording.py):

![Accelerometer, gyroscope and orientation of one throw around the release](docs/images/example-recording-plot.png)

- The player holds volume-down through the throw (the shaded span) and lets go at the release.
- The swing takes the last 350 ms before the release. The rotation peaks just before it and stops at it.
- The time axis is in ms relative to the release. The recording also keeps 500 ms before the press and 200 ms after the release.

The format of a recording is documented in [docs/recording-format.md](docs/recording-format.md).

## CI/CD

[GitHub Actions](.github/workflows/ci.yml) runs the unit tests, lint and the debug build on every push and pull request, plus the Python tests of the recording tools. Each run offers the debug APK as a download.

## Status

The app is playable on the driving range, with throws computed on the edge PC or in Google Cloud and saved in the cloud; the [latest release](https://github.com/HolyBarrel/MobEdgeCloud_Project/releases/latest) has the APK. The final stage adds automatic routing, the measured comparison of edge and cloud, the regional wind and a flat hole. Progress is tracked in the [milestones](https://github.com/HolyBarrel/MobEdgeCloud_Project/milestones), and the full plan is in [brainstorm-v6.md](brainstorming/brainstorm-v6.md). Earlier versions are [brainstorm-v5.md](brainstorming/brainstorm-v5.md), [brainstorm-v4.md](brainstorming/brainstorm-v4.md), [brainstorm-v3.md](brainstorming/brainstorm-v3.md) and [brainstorm-v2.md](brainstorming/brainstorm-v2.md).

---

University project for *Mobile, Edge and Cloud Computing*, Sapienza University of Rome.
