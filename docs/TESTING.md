# Testing and feature status

Honest status of every requested feature. "Code written" means the source exists in this project. "Tested here" means
it was executed in the development sandbox (a JVM, not a phone). Nothing has been run on an Android device, and the
GitHub build has not been run yet.

| # | Feature | Code written | Tested here | Still needs |
|---|---|---|---|---|
| 1 | YOLO vehicle detection (both original models, unchanged files) | Yes | Output decoding, letterbox and NMS checked against raw tensors from the real models and an independent numpy decode (15 and 12 detections, all matched) | On-device run of the ONNX Runtime call and image pre-processing (use the **self-test** button) |
| 2 | Tracking with stable ids (port of the original tracker) | Yes | Stable ids through a 3-frame dropout, correct counts, confirmation rules, lost-track reporting, class voting | Real traffic video |
| 3 | Speed in km/h (two calibrated lines + known distance) | Yes | Math within 2% for 20/50/90 km/h at 3/5/10/25 fps, both directions, once-only, independent vehicles | Calibration on a real road; accuracy depends on camera angle and your distance measurement |
| 4 | Live speed limit (GPS, OpenStreetMap, saved offline cache, manual override) | Yes | Tag parsing (km/h, mph, junk), nearest-road choice, no guessing when the nearest road has no limit, cache keys, query text, cache SQL | GPS, internet lookup, how complete OpenStreetMap is in your area |
| 5 | Automatic plate reading (ML Kit OCR, offline) | Yes | Plate normalisation, OCR-confusion fixes, Indian format validation, BH series, voting across frames | OCR accuracy on real footage. There is no separate plate-detector model: OCR runs on the lower 70% of each vehicle crop, so distant or small plates may not be read |
| 6 | History: search by plate, per-vehicle detail, photos, type, speed, time, location | Yes | All SQL (search, partial plate, vehicle type, overspeed filter, ordering, per-plate list) against real SQLite | The screens themselves on a phone |
| 7 | Overspeed alerts (red box, banner, sound, vibration) | Yes | Compiles; the rule is limit + tolerance compared with measured speed | Not unit-tested; check on a device with a calibrated camera |
| 8 | Database, duplicate prevention, backup and restore | Yes | One row per track, merge of a re-found vehicle by plate inside the time window, no merge outside it or for different plates, zip round trip, zip-slip blocked, SQL | Backup and restore through the system file picker on a phone |
| 9 | Offline + online | Yes | By design: detection, tracking, speed, OCR, history use no network. Only the limit lookup uses the internet | Airplane-mode test on a device |

## Run the automated tests
They run automatically in GitHub Actions before the APK is built (see the "Unit tests" step; a report is attached to the run).
With Android Studio: open the project and run `gradle :app:testDebugUnitTest`.

## Device test checklist (about 20 minutes)
1. Install the APK. Open it, allow location. The main screen shows the speed-limit sign; with internet and GPS it should fill in within seconds. Tap **Set manual limit** to confirm the sign changes.
2. Tap **Run self-test**. Expect "OK" and a vehicle count for the sample image.
3. Tap **Start live camera detection** and point at traffic. Check boxes follow vehicles and ids stay stable.
4. Tap **Calibrate speed**, drag the two lines onto two marks you have measured, enter the distance, Save. Drive or film a vehicle across: its label should show km/h.
5. Set a manual limit below that speed: a red box, a banner, a tone and a vibration should appear, and the record is marked overspeed.
6. Open **History**: search part of a plate, open a vehicle, check photos, speed, time and location. Repeat the same vehicle: the detection count rises and no duplicate row appears.
7. History > **Backup**, save a zip (choose Google Drive for cloud). **Clear**, then **Restore** the zip: records and photos return.
8. Switch on airplane mode and repeat 3 to 6: everything except the first lookup of a new location still works.
