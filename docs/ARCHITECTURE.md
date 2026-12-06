# Traffic Vision Pro: Architecture and Implementation Plan

Status: all phases implemented in code; see [TESTING.md](TESTING.md) for exactly what is tested and what still needs a device.
The previous APK ("AI Traffic Vision") was used as a reference only. No code or data is carried over,
except the two ONNX model files, which are copied byte-for-byte.

## Stack
Kotlin 1.9, Android Views + Material 3, ViewBinding, Navigation (bottom bar), Room (SQLite),
CameraX, ONNX Runtime Android, ML Kit on-device text recognition (bundled, offline), coroutines.
minSdk 27, targetSdk/compileSdk 34. App ID `com.trafficvision.app` (installs beside the old app).

## Reference findings (from the old APK)
| Item | Finding |
|---|---|
| Models | `yolo26s_coco` (COCO, 80 classes, 4+80 outputs) and `yolo11s_uvh26` (6 classes: car, auto, two_wheeler, bus, truck, lcv; 4+6 outputs). Both Ultralytics, dynamic input, **no built-in NMS**, so the app must decode and run NMS itself. |
| App classes | car, auto, two_wheeler, bus, truck, lcv, bicycle (COCO classes are mapped onto these) |
| Old input sizes / thresholds | COCO: long side 800, conf 0.30, crossIoU 0.70. UVH-26: 640 square, conf 0.35, crossIoU 0.85 |
| Tracker | Custom IoU/gated tracker with velocity, class-score voting, confirmation, coasting |
| Old screens | Home (model switch, live, video, history, self-test), Detect (CameraX or MP4 frames), History (list + CSV) |
| Missing in old app | Speed, location, plates, internet |
| License note | Both models are **AGPL-3.0** (Ultralytics). Check obligations before distributing the app. |

## Package layout (`com.trafficvision`)
- `detection/` ONNX session, letterbox, YOLO decoders (COCO and UVH-26), class-aware NMS, model switch
- `tracking/` multi-object tracker (re-implemented from the old behaviour), track state, class voting
- `speed/` calibration (two lines + real distance), per-track speed estimate, smoothing
- `anpr/` plate locator, crop, ML Kit OCR, text normalization, regex validation, multi-frame voting
- `limit/` location provider, OSM Overpass client, tile cache, manual override
- `data/` Room entities/DAOs, capture storage (vehicle + plate photos), repository
- `alerts/` overspeed rule, overlay state, sound/vibration
- `backup/` local zip backup/restore, optional cloud backup via Storage Access Framework (e.g. Google Drive)
- `ui/main` home with live speed limit, `ui/live` camera/video detection, `ui/history` search list,
  `ui/vehicle` per-plate detail, `ui/settings`
- `core/` settings store, dispatchers, small utilities

## Key design decisions
1. **Pipeline per frame**: decode, NMS, track, then per confirmed track: speed update, plate attempt, save/update.
2. **No duplicates**: one `detections` row per track. Plate reads update that row (best-confidence vote
   over several frames). A re-acquired track with the same plate within a time window merges into the earlier row.
3. **Speed**: estimated from the tracked box's ground-contact point crossing two calibrated lines (known real distance).
   It is an estimate (camera angle and tracking error), not legal-grade evidence. This will be stated in the UI.
4. **Speed limit**: OSM `maxspeed` near the device GPS position when online, cached per map tile for offline use,
   manual override always available. Source and freshness are shown beside the number ("OSM", "cached", "manual").
   Where OSM has no data it shows "--" rather than guessing.
5. **Plates**: vehicle crop, plate locate, plate crop, ML Kit OCR, normalize and validate (India format by default,
   configurable). Unreadable plates are saved as "unread" with the photo and never block detection.
   A dedicated plate detector model is the planned accuracy upgrade if ML Kit alone is not good enough.
6. **Offline first**: detection, tracking, speed, ANPR, history and overspeed work with no network.
   Online adds only the speed-limit lookup and optional backup.
7. **Cloud backup**: zip of the database and photos written to a location the user picks (Drive, etc.)
   through the system file picker, so no accounts or API keys are needed.
8. **Database** (Room, v1): `detections(id, session_id, track_id, ts, vehicle_type, plate, plate_conf,
   speed_kmh, limit_kmh, overspeed, lat, lon, vehicle_image, plate_image, source, model)`,
   indexed on `plate` and `ts`. A vehicle's history is every row with the same plate.

## What changed from the first plan
- Room/KSP, Navigation, Material and coroutines were dropped: plain SQLite, plain Activities and framework widgets mean fewer
  third-party dependencies to go wrong in a build that could not be run before delivery.
- Plate reading uses ML Kit OCR directly on the lower part of each vehicle crop; the OCR line box becomes the saved plate photo.
  A dedicated plate-detector model is the upgrade path if accuracy on your footage is not good enough.
- Cloud backup is the backup zip saved through the system file picker (choose Google Drive or any provider).
- Importing data from the old app was not built.
