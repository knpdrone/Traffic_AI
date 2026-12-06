# Traffic Vision Pro

Android app for offline vehicle detection (YOLO), tracking, speed estimation, number plate reading and searchable history,
with a live speed-limit display and overspeed alerts. Built from scratch; the two original YOLO model files are reused unchanged.

- Feature status and test checklist: [docs/TESTING.md](docs/TESTING.md)
- Build the APK on GitHub: [docs/GITHUB_BUILD.md](docs/GITHUB_BUILD.md) (models are stored as 19 MB pieces in app/model_parts)
- Design notes: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)

Code layout (`app/src/main/kotlin/com/trafficvision`): `engine/` pure logic (decoder, tracker, speed, plates, records, speed-limit
parsing, zip) with unit tests in `app/src/test`; `detection/`, `anpr/`, `limit/`, `data/`, `backup/`, `alerts/` Android wrappers;
`ui/` screens (main, live, history, vehicle, settings).

Models are AGPL-3.0 (Ultralytics): check the licence terms before distributing the app.
