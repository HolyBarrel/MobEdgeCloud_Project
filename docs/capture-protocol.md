# Capture protocol for a labeled set

A labeled set is the input of the feasibility gate. It is 14 throws from one sensor session: 2 rounds of 7 kinds of throw. The backend compares the throws of a set with each other, so no camera calibration is needed.

## Before the first throw

- Stand on a fixed spot in clear space, with a landmark straight ahead that is as far away as the space allows. Pick two more marks, about 30° to the left and to the right of it.
- The landmark and the marks are targets for the eye only. Nothing is aimed or confirmed in the app; a calibrated set (below) uses the app's aim step.
- Use one technique, one hand and one grip for the whole set, and note them.
- Open DiscLab, switch on "Developer export" and arm capture.
- Keep DiscLab open until the last export of the set. Leaving the app or switching the screen off restarts the sensors, and the directions of the throws can then no longer be compared. If that happens, start the set again.

## One throw

1. Hold the phone in the throwing grip and press volume-down.
2. Keep still for about a second.
3. Swing, and let go of the button where the disc would leave the hand. Never let go of the phone.
4. Tap "Export last recording".

A throw that went wrong is not exported: throw it again, then export. A cancelled throw makes no recording, so it is simply repeated.

## The seven kinds of throw

| Label | Throw |
|---|---|
| `neutral` | The normal throw: at the landmark, with the disc flat, at medium power. |
| `gentle` | Like neutral, but clearly softer. |
| `strong` | Like neutral, but clearly harder and still controlled. |
| `left` | Like neutral, but at the left mark. |
| `right` | Like neutral, but at the right mark. |
| `hyzer` | Like neutral, but with the disc's far edge, the one opposite the hand, tilted down by 20–30°. |
| `anhyzer` | Like neutral, but with the disc's far edge tilted up by 20–30°. |

## The order

Throw 2 rounds. In each round, throw each kind once in the table's order: neutral, gentle, strong, left, right, hyzer, anhyzer.

Every label is then spread over the whole session, so a slow drift of the orientation frame affects all labels alike. The session ends with exactly 14 exported files, in this order.

Two rounds are the least that give each label a spread. More rounds give steadier figures; pass their number to the label helper with `--rounds`.

## After the last throw

1. Copy the 14 files of the session from the phone's `Android/data/sapienz.allison.disclab/files/recordings/` into a new folder `recordings/<set>/` in the repo. The file names start with the capture time, so older exports are easy to leave out.
2. Sort them into label folders: `tools/.venv/Scripts/python backend/label_set.py recordings/<set>`. It moves nothing unless it finds exactly 14 recordings.
3. Report the set and judge it: `tools/.venv/Scripts/python backend/report.py recordings/<set> --gate`.

## Pilot set and held-out set

The pilot set fixes how the gate's metrics are calculated and what their limits are. The held-out set is a second set from another session. It is analyzed only after the limits are committed in `backend/disclab/gate.py`.

The pilot set of 4 Dec 2026 is `recordings/pilot1/`. The calibrated set of the same evening, `recordings/calibrated1/`, serves as its held-out check for direction and bank; it has no gentle or strong throws, so it doesn't check the power.

`backend/report.py <set> --alpha A` estimates each throw at the effective release A of the way from its swing's speed peak (0) to the key-up (1), and writes `report-alpha-A.json` and `.png`. `--at-peak` is `--alpha 0` and writes `report-peak.json` and `report-peak.png`. Each recording is still checked up to its key-up, and the recording's release stays the key-up.

## A calibrated set

A calibrated set measures each throw against the app's calibration instead of against the set's neutral throws. It is 10 throws: 2 rounds of neutral, left, right, hyzer and anhyzer, in that order.

1. Tap **Calibrate**: aim at the landmark and press volume-down, then take the throwing grip with the disc flat and press volume-down.
2. Switch on "Developer export", arm capture, and throw the 10 throws, exporting each one. When the app asks to aim again, tap **Aim again**, which keeps the grip, and aim from the same spot.
3. Copy the files into `recordings/<set>/` and sort them: `tools/.venv/Scripts/python backend/label_set.py recordings/<set> --labels neutral,left,right,hyzer,anhyzer`.
4. Report the set: `tools/.venv/Scripts/python backend/report.py recordings/<set> --gate`. The columns `dir/aim` and `bank/grip` hold each throw's direction against the aim and bank against the grip, and the gate's candidate lines give their sign fractions.

## A hard set

A hard set shows how throws that clip the accelerometer are read. It is 6 calibrated throws at full power from one calibration: 2 rounds of straight (at the landmark), left and right (at the two marks), in that order.

1. Start the server with `--save recordings/<set>`, which keeps every recording it receives, and calibrate in the app.
2. Arm capture and throw the 6 throws. Each one is sent to the server and saved there; nothing is exported by hand. A throw that went wrong is thrown again, and its file is deleted from the folder afterwards.
3. Sort the files: `tools/.venv/Scripts/python backend/label_set.py recordings/<set> --labels straight,left,right`.
4. Report the set at the speed peak: `tools/.venv/Scripts/python backend/report.py recordings/<set> --at-peak`. Each clipped throw is marked, with its direction against the aim in the column `dir/aim`.

## A capture at rest

One capture with the phone lying on a table, with volume-down held for about three seconds, gives the sensors' own noise. Keep it outside the sets, directly in `recordings/`.
