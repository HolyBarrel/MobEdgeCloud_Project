# Throw recording format, version 2

A recording is one captured throw: the press and release of volume-down, and the motion sensor
samples around them. The app builds it in `capture/RecordingBuilder.kt`, the Kotlin types are in
`capture/ThrowRecording.kt`, and `RecordingJson` turns it into JSON and back.

A cancelled throw has no recording.

## Files

The developer export writes one recording per file, as UTF-8 JSON on a single line. The file is
named `throw-<creation time>-<first 8 characters of the ID>.json`, for example
`throw-20261130T182555222Z-86240645.json`. The creation time is `createdAtUtc` without its
punctuation.

## Example

Shortened to two samples per stream:

```json
{
  "formatVersion": 2,
  "recordingId": "3f2a9c1e-5b7d-4e0a-9c1f-2d6b8a4e7f10",
  "createdAtUtc": "2026-11-30T10:15:30.123Z",
  "app": { "versionName": "0.1.0", "versionCode": 1 },
  "device": { "manufacturer": "HUAWEI", "model": "CLT-L29", "androidRelease": "10", "sdkInt": 29 },
  "timeBase": {
    "clock": "android.os.SystemClock.elapsedRealtimeNanos",
    "unit": "ns",
    "keyClock": "android.os.SystemClock.uptimeMillis",
    "keyClockOffsetNs": 90000123456
  },
  "pressTimeNs": 143094828123456,
  "releaseTimeNs": 143096228123456,
  "preRollNs": 500000000,
  "tailNs": 200000000,
  "streams": [
    {
      "stream": "accelerometer",
      "unit": "m/s^2",
      "components": ["x", "y", "z"],
      "sensor": {
        "type": "android.sensor.accelerometer",
        "name": "accelerometer-icm20690",
        "vendor": "invensense",
        "version": 1,
        "resolution": 0.0023956299,
        "maximumRange": 78.4532,
        "minDelayUs": 2500,
        "requestedPeriodUs": 5000
      },
      "droppedSamples": 0,
      "timestampsNs": [143094328500000, 143094332500000],
      "values": [[0.12, 9.78, 0.31], [0.14, 9.77, 0.3]]
    },
    {
      "stream": "game_rotation_vector",
      "unit": "unitless",
      "components": ["x", "y", "z", "w"],
      "sensor": { "...": "as above" },
      "droppedSamples": 0,
      "timestampsNs": [143094330000000, 143094340000000],
      "values": [[0.01, -0.02, 0.7, 0.71], [0.01, -0.02, 0.7, 0.71]]
    }
  ],
  "missingStreams": ["gyroscope"],
  "calibration": {
    "aim": { "headingDeg": 91.6, "elevationDeg": -4.7, "takenAtNs": 143021884120000 },
    "grip": { "x": 0.61, "y": -0.12, "z": 0.05, "w": 0.78, "takenAtNs": 143031205530000 }
  }
}
```

The sensor numbers in the example are illustrative, not measured.

## Fields

Every field is required. A reader rejects a recording with a missing field, an unknown field or
another `formatVersion`. The app writes version 2; the PC tools also read version 1, which is the
same except that its `calibration` is always `null`.

| Field | Type | Meaning |
|---|---|---|
| `formatVersion` | integer | `2` for this document. |
| `recordingId` | string | A random UUID. Later stages reuse it as the throw ID. |
| `createdAtUtc` | string | Wall-clock time when the recording was built, ISO 8601 in UTC. Metadata only: never use it for timing. |
| `app` | object | `versionName` (string) and `versionCode` (integer) of the app. |
| `device` | object | `manufacturer`, `model`, `androidRelease` (strings) and `sdkInt` (integer). No device identifiers. |
| `timeBase` | object | The clocks, see "Time base". |
| `pressTimeNs` | integer | When volume-down went down. |
| `releaseTimeNs` | integer | When volume-down came up. This is the release of the throw. |
| `preRollNs` | integer | The longest span kept before the press: 500 ms. |
| `tailNs` | integer | The longest span kept after the release: 200 ms. |
| `streams` | array | One entry per sensor the device has, see "Streams". |
| `missingStreams` | array of strings | The `stream` names the device has no sensor for. |
| `calibration` | object | The calibration in effect at the press, see "Calibration". |

## Calibration

The calibration is taken in the same sensor session as the throw, so its angles share the
recording's world frame (see "The quaternion"). Leaving the app restarts the session and clears
the calibration.

| Field | Type | Meaning |
|---|---|---|
| `aim` | object or null | The aim reference, or `null` when no aim was taken. |
| `aim.headingDeg` | number | Heading of the back camera's axis (device −z) in degrees in [−180, 180), counter-clockwise seen from above and measured from the world frame's x axis. The throw's direction against the aim is its horizontal direction in the same convention minus this heading, so positive is to the left. |
| `aim.elevationDeg` | number | Angle of the camera axis above the horizontal, in degrees. |
| `aim.takenAtNs` | integer | When the aim was taken, on the recording's clock. |
| `grip` | object or null | The neutral grip, or `null` when no grip was taken. |
| `grip.x`, `grip.y`, `grip.z`, `grip.w` | numbers | The phone's orientation while held in the throwing grip with the disc flat, as a unit quaternion in the order and convention of `game_rotation_vector`. The disc's up axis in device axes is the world z axis turned back by this rotation. |
| `grip.takenAtNs` | integer | When the grip was taken, on the recording's clock. |

A recording made without a calibration has `"calibration": { "aim": null, "grip": null }`.

A reader rejects an aim heading outside [−180, 180), a grip quaternion whose length differs from 1
by more than 0.001, and an aim or a grip taken after the press.

## Time base

- Every time in a recording is an integer number of **nanoseconds on Android's
  `SystemClock.elapsedRealtimeNanos()` clock**: time since boot, including deep sleep. This is the
  clock of `SensorEvent.timestamp`.
- The values are large, about 1.4 × 10¹⁴ after 40 hours of uptime. Read them as 64-bit integers,
  not as floating-point numbers. Python's `json` module does this by default.
- Key events are stamped on another clock, `SystemClock.uptimeMillis()`: milliseconds since boot,
  not counting deep sleep. The app converts them:

  ```
  keyClockOffsetNs = elapsedRealtimeNanos() − uptimeMillis() × 1 000 000    (read when the press is handled)
  pressTimeNs      = pressKeyTimeMs   × 1 000 000 + keyClockOffsetNs
  releaseTimeNs    = releaseKeyTimeMs × 1 000 000 + keyClockOffsetNs
  ```

- One offset serves both key times, because the phone can't enter deep sleep while a throw is
  held: the screen is on.
- Key times have 1 ms resolution, and reading the two clocks adds up to 1 ms more, so
  `pressTimeNs` and `releaseTimeNs` are within about 1 ms of the true key times.
- `keyClockOffsetNs` is recorded so the original key times can be recovered. It equals the time
  the phone has spent in deep sleep since boot.

## Press, release, pre-roll and tail

- **The release is `releaseTimeNs`, and nothing else.** It comes from the key-up event alone. The
  samples never move it.
- A sample belongs to one of three parts, by its timestamp `t`:

  | Part | Condition | Use |
  |---|---|---|
  | Pre-roll | `t < pressTimeNs` | Motion before the press. May help filtering. |
  | Hold | `pressTimeNs ≤ t ≤ releaseTimeNs` | The throw. |
  | Tail | `t > releaseTimeNs` | Follow-through after the release. May help filtering, and is never pre-release motion. |

- The app keeps samples with `pressTimeNs − preRollNs ≤ t ≤ releaseTimeNs + tailNs`.
- In a complete recording, every stream starts at or before the press and ends at or after the
  release, so it covers the whole hold. A stream that starts after the press has lost the start
  of the hold: the app shows
  "Press and release inside every stream: NO", and `tools/inspect_recording.py` reports the
  stream as a problem.
- `preRollNs` and `tailNs` are upper limits. A stream can cover less, for example when the app
  was paused right after the release, or when a throw starts within half a second of the screen
  opening. Use the timestamps to see what a stream covers.

## Streams

Each entry of `streams`:

| Field | Type | Meaning |
|---|---|---|
| `stream` | string | `accelerometer`, `gyroscope` or `game_rotation_vector`. |
| `unit` | string | Unit of the values, see below. |
| `components` | array of strings | Names of the values of one sample, in order. |
| `sensor` | object | The Android sensor: `type`, `name`, `vendor` (strings), `version` (integer), `resolution` and `maximumRange` (numbers in the stream's unit, or `null` when the sensor reports a value that isn't finite), `minDelayUs` (integer, the shortest sampling period the sensor supports) and `requestedPeriodUs` (integer, the period the app asked for). |
| `droppedSamples` | integer | Samples lost because the app's buffer was full. Expected to be 0. |
| `timestampsNs` | array of integers | One timestamp per sample, oldest first. |
| `values` | array of arrays | One array per sample, in the order of `components`. Same length as `timestampsNs`. |

- A value is `null` when the sensor delivered something that isn't a finite number. A recording
  with a `null` value should be rejected by analysis.
- The streams are sampled independently. They have different rates and their timestamps don't
  line up. On the Huawei P20 Pro the accelerometer and gyroscope deliver 250 Hz and the game
  rotation vector 100 Hz.
- The actual rate is whatever the timestamps show; `requestedPeriodUs` is only what was asked.

### Units and axes

All three streams use **Android's device axes**, fixed to the phone in its natural (portrait)
orientation, right-handed:

- **x** points to the right edge of the screen,
- **y** points to the top edge of the screen,
- **z** points out of the screen, toward the viewer.

| Stream | Android sensor | Unit | Components | Meaning |
|---|---|---|---|---|
| `accelerometer` | `TYPE_ACCELEROMETER` | m/s² | x, y, z | Acceleration **including gravity**. A phone lying still, screen up, reads about (0, 0, +9.81). Gravity has not been removed. |
| `gyroscope` | `TYPE_GYROSCOPE` | rad/s | x, y, z | Angular rate around each axis. Positive is counter-clockwise when looking from the positive end of the axis toward the origin. |
| `game_rotation_vector` | `TYPE_GAME_ROTATION_VECTOR` | unitless | x, y, z, w | Orientation as a unit quaternion, see below. |

### The quaternion

- The order is **x, y, z, w**: the vector part first and the scalar part last. For a rotation by
  angle θ around the unit axis (ax, ay, az): x = ax·sin(θ/2), y = ay·sin(θ/2), z = az·sin(θ/2),
  w = cos(θ/2).
- It gives the phone's orientation relative to a **world frame** whose **z axis points up**
  (against gravity) and whose x and y axes are horizontal.
- The heading of the world frame (where its y axis points) is arbitrary. It doesn't use the
  compass, it stays the same during a sensor session, and it drifts slowly around z. Only
  rotations relative to a reference pose taken in the same session are meaningful.
- It rotates device axes into the world frame: `v_world = q · v_device · q⁻¹`. This is the
  rotation that Android's `SensorManager.getRotationMatrixFromVector` builds from the same four
  numbers.
