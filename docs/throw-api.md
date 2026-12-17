# Throw API, version 1

The phone posts one captured throw, and the server answers with the release of the virtual disc,
its flight and the server's own durations. The server is `backend/server.py`; it computes each
throw from the request alone and keeps no data between requests.

Start it on the PC from the repo root:

```
tools/.venv/Scripts/python backend/server.py
```

It listens on every network interface at port 8000 (`--host` and `--port` change them) and prints
the addresses the phone can use, such as `192.168.5.200:8000`. The PC's firewall must let the port
and mDNS in; Windows asks the first time, and allowing Python on private networks covers both.

While it runs, the server announces itself over mDNS on the interface of each printed address, as
the DNS-SD service `DiscLab on <computer name>` of the type `_disclab._tcp`, with that address,
the port and the TXT record `api=1`, `tier=edge` and `path=/v1/throws`. `--no-announce` turns the
announcement off.

Each throw logs one line: its distance, flight time and sideways landing, its direction against the
aim, bank against the grip and launch angle, the peak speed and when it came before the key-up, the
disc's speed, the peak turn rate, the number of clipped samples and where the phone rested, the
server's durations and the sizes. With `--save FOLDER` the server also writes the
recording of every request that passes the format checks, computed or refused, into `FOLDER`,
named as the app names its exports. Recordings are private: keep them under `recordings/`, which git
ignores. Opening `http://<address>/openapi.json` in the phone's browser
shows the API's description, which checks that the phone reaches the PC.

## Tiers and sign-in

The same server runs on two tiers, named by `tier` in each answer:

- **Edge** (the default, `--tier edge`): the PC on the local network, as above. It needs no token.
- **Cloud** (`--tier cloud`): Cloud Run, from the image of `backend/Dockerfile` (see
  `docs/cloud-setup.md`). It announces nothing, listens on `$PORT`, and writes its log as JSON lines
  for Cloud Logging. Every route except `GET /v1/health` needs the header
  `Authorization: Bearer <ID token>`, where the ID token is a Firebase Auth ID token of the project
  named by `--firebase-project` or `$FIREBASE_PROJECT`; on the cloud tier that includes the API's
  description (`/docs`, `/redoc`, `/openapi.json`), which the edge tier serves openly. The app gets
  the token by an anonymous sign-in.
  The token's signature, expiry, audience (the project) and issuer
  (`https://securetoken.google.com/<project>`) are checked; the signing certificates are fetched
  from Google and kept for as long as their answer allows.

`GET /v1/health` answers on both tiers, without a token:

```json
{ "apiVersion": 1, "status": "ok", "tier": "cloud" }
```

Each request logs one line once its answer is sent: the method, the path, the status, the tier, the
time from the request's arrival to the answer's end in ms, the request's and the answer's body sizes
in bytes, and the throw ID and the backend's timings when the route computed a throw. On the cloud
tier the line is JSON with these fields beside `severity` and `message`.

The app searches for the announcement when it starts and on "Find PC", saves the address of the
first server found, and sends each captured throw there with the values of the example below:
alpha 0, the effective release at the swing's speed peak, the tuned angle mapping and the Enhanced
knots. The address can also be entered by hand; an Android emulator, whose network carries no mDNS from the
PC, reaches the PC at `10.0.2.2:8000`.

## Request

`POST /v1/throws`, with a UTF-8 JSON body of at most 2 000 000 bytes. A body without a `Content-Length`, sent in chunks, is read only until it passes that limit.

```json
{
  "throwId": "3f2a9c1e-5b7d-4e0a-9c1f-2d6b8a4e7f10",
  "recording": { "formatVersion": 2, "recordingId": "3f2a9c1e-5b7d-4e0a-9c1f-2d6b8a4e7f10", "...": "..." },
  "release": { "alpha": 0.0, "launchScale": 0.4, "launchLimitsDeg": [-5.0, 20.0], "bankScale": 0.5 },
  "power": { "knots": [[2.0, 15.0], [3.0, 19.0], [4.5, 22.0], [6.0, 24.0]] },
  "launch": { "teeM": [0.0, 0.0], "forwardHeadingDeg": 0.0, "releaseHeightM": 1.0 },
  "wind": { "speedMps": 4.2, "fromDeg": 315.0 }
}
```

| Field | Type | Meaning |
|---|---|---|
| `throwId` | string | The recording's `recordingId`, 1 to 100 characters. |
| `recording` | object | The captured throw in format version 2 (`docs/recording-format.md`), with both calibration steps. |
| `release.alpha` | number in [0, 1] | Where the effective release lies: 0 is the swing's speed peak and 1 the key-up. |
| `release.launchScale` | number in [0, 2] | The disc's launch angle as a fraction of the phone's. |
| `release.launchLimitsDeg` | [lowest, highest] | The limits of the disc's launch angle in degrees, in order within [−45, 45]. |
| `release.bankScale` | number in [0, 2] | The disc's bank as a fraction of the phone's bank against the grip. |
| `power.knots` | array of [peak, virtual] | The pairs that map the phone's peak speed onto the disc's release speed, both in m/s. At least two pairs, with increasing peak speeds and virtual speeds that never decrease and are at most 100 m/s. |
| `launch.teeM` | [x, y] | Where the disc is released, in m: the tee, or the round's lie on a hole. |
| `launch.forwardHeadingDeg` | number | The heading that the aim stands for, in degrees: 0 on the range, and from the lie to the basket on a hole. |
| `launch.releaseHeightM` | number in [0, 10] | The disc's height above the ground at the release, in m. |
| `wind` | object, optional | A steady wind. Without it, or with `null`, the air is calm. |
| `wind.speedMps` | number in [0, 50] | The wind's speed in m/s. |
| `wind.fromDeg` | number in [0, 360] | The direction the wind comes from, in degrees clockwise from north; 360 counts as 0. |
| `wind.measuredMps` | number in [0, 50], optional | The speed that was measured, in m/s, when the player raised it to `speedMps`. It doesn't change the flight. |

Unknown fields are refused, and a number must be a JSON number: a string or a boolean in its place is
refused. `NaN` and `Infinity` are not JSON numbers and are refused anywhere in the body, the
recording included; a number too large to be finite, such as `1e400`, and an integer that doesn't
fit in 64 bits make the recording invalid.

## Answer

Status 200, with a JSON body. The trajectory is shortened to three samples and the landing here:

```json
{
  "apiVersion": 1,
  "throwId": "3f2a9c1e-5b7d-4e0a-9c1f-2d6b8a4e7f10",
  "tier": "edge",
  "release": {
    "alpha": 0.0,
    "peakSpeedMps": 4.370,
    "effectiveSpeedMps": 4.370,
    "virtualSpeedMps": 21.740,
    "directionVsAimDeg": 8.0,
    "launchAngleDeg": 14.0,
    "bankVsGripDeg": -21.5,
    "peakTimeMs": -80.0,
    "effectiveTimeMs": -80.0,
    "discLaunchAngleDeg": 5.6,
    "discBankDeg": -10.75,
    "handTurnRadS": -6.2,
    "spinRadS": -62.0,
    "clippedSamples": 0,
    "peakSpeedFrom": "velocity",
    "peakTurnRadS": 8.4,
    "stillWindow": "hold"
  },
  "flight": {
    "model": "aero-2",
    "launchHeadingDeg": 8.0,
    "sampleIntervalMs": 20,
    "samples": [[0.0, 0.0, 0.0, 1.0], [0.02, 0.336, 0.047, 1.083], [0.04, 0.672, 0.094, 1.161], [1.0557, 17.732, 2.492, 0.0]],
    "landingM": [17.732, 2.492],
    "distanceM": 17.906,
    "flightTimeS": 1.0557,
    "maxHeightM": 1.912
  },
  "timings": { "motionMs": 3.73, "flightMs": 0.80, "totalMs": 5.72 }
}
```

| Field | Meaning |
|---|---|
| `tier` | Where the throw was computed: `edge` for the PC. |
| `release.alpha` | The alpha of the request. |
| `release.peakSpeedMps` | The phone's largest speed before the key-up, in m/s. For a clipped throw it is 0.52 m times `peakTurnRadS`. |
| `release.effectiveSpeedMps` | The phone's speed at the effective release, in m/s. |
| `release.virtualSpeedMps` | The disc's release speed, the peak speed mapped through the knots, in m/s. |
| `release.directionVsAimDeg` | The throw's horizontal direction against the aim, in degrees in [−180, 180), positive to the left. |
| `release.launchAngleDeg` | The angle of the throw above the horizontal, in degrees. |
| `release.bankVsGripDeg` | The disc's tilt about the launch direction against the grip, in degrees, positive with the right edge down. |
| `release.peakTimeMs`, `release.effectiveTimeMs` | When the speed peaked and when the effective release lies, in ms relative to the recording's `releaseTimeNs` (the key-up), at most 0. |
| `release.handTurnRadS` | The phone's turn rate about the disc's axis at the effective release, in rad/s, positive counterclockwise seen from the disc's upper face; a right-handed backhand turns clockwise. |
| `release.discLaunchAngleDeg`, `release.discBankDeg` | The disc's launch angle and bank in degrees, mapped from the phone's by the request's scales and limits; the flight starts with them. |
| `release.spinRadS` | The disc's spin in rad/s: 10 times the hand's turn, kept between 30 and 100 rad/s, in the turn's direction, or clockwise for a turn below 0.5 rad/s. |
| `release.clippedSamples` | The number of accelerometer samples at the sensor's range limit between the press and the key-up. A throw with any is a clipped throw. |
| `release.peakSpeedFrom` | Where `peakSpeedMps` comes from: `velocity`, the integrated motion, or `turnRate` for a clipped throw. |
| `release.peakTurnRadS` | The phone's largest angular speed between the press and the key-up, in rad/s. |
| `release.stillWindow` | Where the phone rested before the swing: `hold`, between the press and the swing; `preRoll`, before the press only; or `calmest`, for a clipped throw that never rested, its calmest 100 ms. |
| `flight.model` | The name and version of the flight model. |
| `flight.launchHeadingDeg` | `forwardHeadingDeg` plus `directionVsAimDeg`, in degrees in [−180, 180). |
| `flight.samples` | The trajectory: `[t, x, y, z]` every `sampleIntervalMs` from the release, then the landing, which is at least 1 ms after the sample before it; a regular sample closer to the landing is left out. `t` is in s from the release, rounded to 0.1 ms, and the positions in m, rounded to 1 mm. |
| `flight.landingM` | Where the disc first touches the ground, [x, y] in m. |
| `flight.distanceM`, `flight.flightTimeS`, `flight.maxHeightM` | The horizontal distance from the release point to the landing, the time to it, and the largest height. |
| `flight.wind` | The request's wind, `speedMps` and `fromDeg`, and `measuredMps` when it was sent; left out without one. |
| `flight.calm` | Only in a wind above 0 m/s: the same throw without the wind. `distanceM` and `landingM` are its distance and landing, and `pathM` its path over the ground, `[x, y]` in m at the times of its samples, rounded to 1 mm. |
| `timings` | The server's durations in ms, from its own monotonic clock: the motion analysis, the flight (with the second one of a windy throw), and the total from the arrival of the request's whole body to the end of the flight, which leaves out the upload's network time. |

## Frame and conventions

- Positions are in m in the course's frame: right-handed, with z up and the ground at z = 0. The
  release point is the tee at the release height.
- Headings are in degrees counter-clockwise seen from above, measured from the x axis, so a larger
  heading lies further to the left. The flight leaves the tee at `forwardHeadingDeg` plus the
  throw's direction against the aim. On the driving range the tee is the origin and the forward
  heading 0, so x points forward and y to the left.
- For the wind, x stands for north and y for west, whatever the forward heading. A wind of speed s
  from the bearing b moves the air at (−s cos b, s sin b, 0): a north wind blows toward −x and an
  east wind toward +y. It is the same everywhere and all through the flight, without gusts.
- `flight.model` `aero-2` adds lift, drag and the disc's precession to gravity (9.80665 m/s²) for one disc, `driver-1`:
  175 g and 21.1 cm across, in air of 1.225 kg/m³. The disc keeps its attitude from the release:
  its plane holds the launch direction and is tilted about it by the bank. Lift, drag and the
  pitching moment follow the disc's velocity through the air, its velocity over the ground minus
  the wind's, while its position follows the velocity over the ground. So a headwind also lifts the
  disc, and a light one can carry a slow throw farther, while a tailwind lets it drop sooner. At an
  angle of attack α in rad, the angle between that velocity and the disc's plane, the lift coefficient is
  0.09 + 1.8 α and the drag coefficient 0.05 + 1.8 (α + 3°)², for a best lift-to-drag ratio of
  2.96 at 6.7°. Lift acts at right angles to the
  velocity through the air toward the disc's upper face, so a banked disc curves toward its lowered edge. The disc's
  pitching moment, nose-up positive with the coefficient −0.02 + 0.35 α, turns its axis by
  gyroscopic precession at the moment divided by its spin's angular momentum (moment of inertia
  0.0014 kg·m²). For a clockwise spin, a nose-down moment at high speed lowers the right edge (the
  turn) and a nose-up moment at low speed the left edge (the fade). The coefficients are estimates,
  not measurements of a golf disc. `ballistic-1`, gravity alone, remains in the code as the tests'
  baseline.
- The server's times come from its own clock. They are never compared with the phone's clocks.

## Hard throws

A throw that drives the accelerometer to its range limit between the press and the key-up is a
clipped throw, and it counts:

- Its peak speed comes from the gyroscope, which has room left: 0.52 m times the largest angular
  speed of the hold. The factor is fitted on unclipped throws, whose peak speed it matches within
  about 0.6 m/s.
- Its direction, launch angle and bank come from the motion integrated through the clipped samples
  as they are. The clipped samples under-report the acceleration, so these angles are less certain
  than an unclipped throw's.
- When the phone never rests before such a throw, the integration starts at the calmest 100 ms
  before the swing, with standard gravity along the vertical in place of the measured one.

For every throw, a phone that doesn't rest during the hold may have rested in the 500 ms before the
press, and that rest is used. An unclipped throw without any rest is refused.

## Saved results

The cloud keeps each accepted throw's result once per player; the PC passes these routes on to the
cloud (started with `--cloud-url`) with the caller's token and keeps nothing. Every route needs the
token, and the owner is always the token's user.

| Route | Answer |
|---|---|
| `PUT /v1/results/{throwId}` | Stores the save body below. 200 `{"apiVersion": 1, "throwId": …, "stored": true, "createdAt": …}` when it is stored or was stored already with the same bytes; 409 `conflict` when other bytes are stored under the throw ID; 400 `badRequest` for a malformed body or a `throwId` that isn't the path's; 413 above 256 000 bytes. |
| `GET /v1/results?limit=N` | `{"apiVersion": 1, "results": [...]}`, the owner's newest N results (1 to 50, 20 without a limit), the newest first, each as `throwId`, `sessionId`, `mode`, `powerMode`, `tier`, `distanceM`, `flightTimeS` and `createdAt` (UTC, ISO 8601). A throw on a hole also has `hole` with its `roundId`, `throwNumber`, `strokes`, `par` and `completed`, as its save body holds them. 400 for another limit. |
| `GET /v1/results/{throwId}` | The save body exactly as it was stored; 404 `notFound` for a result that doesn't exist or belongs to another player. |

The save body, which the phone freezes as bytes and sends again unchanged until it is stored:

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

- `mode` is `range`, or `hole` for a throw in a round on a hole; `powerMode` is `enhanced`, `realistic` or `approach`; `client.route` is `edge` or `cloud`,
  the route that computed the throw; `releaseToResultMs` may be null. The times are in ms on the
  phone's monotonic clock and the sizes in bytes.
- `result` must be a computed answer of API version 1 for the same `throwId`, with a `tier` and the
  flight's `distanceM` and `flightTimeS` as finite numbers. The body must be UTF-8. Nothing checks that the throw was really thrown.
- Each result route logs `storeMs`, the time of its Firestore requests, and on the PC `forwardMs`, the
  time until the cloud's answer.

A throw on a hole also holds what it did there, as the phone's rules scored it. The `hole` object is
required with `mode` `hole` and refused without it:

```json
"hole": {
  "roundId": "c1f4…", "holeId": "flat-55", "holeVersion": 1, "throwNumber": 2,
  "lieBeforeM": [41.2, -3.5], "lieAfterM": [55.0, 0.0], "penalty": false, "tapIn": false,
  "hitTimeS": 1.32, "completed": true, "strokes": 2, "par": 3
}
```

- The lies are [x, y] in m in the course's frame. After a throw out of bounds the lie stays the same,
  and after the throw that completes the hole it is the basket.
- `hitTimeS` is when the disc hit the basket, in s after the release, or null.
- `strokes` are the round's after the throw: one per throw, one more for each `penalty` and one for a
  `tapIn`. `par` is the hole's.
- The server checks the shape only: it doesn't know the holes or their rules.

## Errors

An error answer has the throw ID when the request had a usable one, and the error's kind and
reason:

```json
{
  "apiVersion": 1,
  "throwId": "3f2a9c1e-5b7d-4e0a-9c1f-2d6b8a4e7f10",
  "error": { "kind": "tooSmall", "reason": "the peak speed of 1.40 m/s is below 1.5 m/s" }
}
```

| Status | Kind | Meaning |
|---|---|---|
| 401 | `unauthorized` | Cloud tier only: the request has no Bearer token, or the token is malformed, expired, signed by another key, or issued for another project. |
| 503 | `unavailable` | Cloud tier only: the token can't be checked, because Google's signing certificates can't be fetched or read. |
| 409 | `conflict` | Saved results: other bytes are stored under this throw ID. |
| 404 | `notFound` | Saved results: no result of this player is stored under this throw ID. |
| 503 | `unavailable` | Saved results: Firestore can't be reached, or the PC has no cloud address. |
| 502 | `cloudUnreachable` | Saved results on the PC: the cloud can't be reached. |
| 504 | `cloudTimeout` | Saved results on the PC: the cloud didn't answer within 20 s. |
| 400 | `badRequest` | The body breaks this format: not JSON, a missing or unknown field, a value out of range, unusable knots, or a throw ID that isn't the recording's `recordingId`. |
| 413 | `badRequest` | The body is larger than 2 000 000 bytes. |
| 422 | `invalidRecording` | The recording breaks its format. |
| 422 | `uncalibrated` | The recording has no aim or no grip. |
| 422 | `unusableMotion` | The motion can't be analyzed: a motion stream is missing, the gyroscope is clipped before the key-up, the phone is never still before the swing of an unclipped throw, the release has no horizontal direction, or the motion gives a speed or an angle that is not finite. |
| 422 | `tooSmall` | The phone's peak speed is below 1.5 m/s. |

The same request always gets the same answer, so a request with a 4xx answer is not sent again,
except a 401, which is sent once more with a renewed token. Only a failed connection, a timeout, or
an answer with the status 429, 502, 503 or 504 is worth another try, with the same request. Cloud
Run's front end can answer with these statuses and a body that isn't this API's error.
