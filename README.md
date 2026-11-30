# DiscLab

**A Motion-Based Disc Golf Training Simulator**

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
- [How the project is developed](docs/diagrams/dev-workflow.svg): from the first ideas to the development loop.

The PlantUML sources are beside them in [docs/diagrams](docs/diagrams).

## Status

🚧 Early development. Progress is tracked in the [milestones](https://github.com/HolyBarrel/MobEdgeCloud_Project/milestones), and the full plan is in [brainstorm-v2.md](brainstorm-v2.md).

---

University project for *Mobile, Edge and Cloud Computing*, Sapienza University of Rome.
