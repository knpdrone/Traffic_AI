# Build the APK on GitHub (no Android Studio needed)

You receive 5 files, each under 25 MB:
- `TrafficVisionPro-code.zip` (the project, under 1 MB)
- `yolo26s_coco.onnx.part1` and `.part2`, `yolo11s_uvh26.onnx.part1` and `.part2` (the two original YOLO models, split in halves)

## 1. Prepare the folder
1. Unzip `TrafficVisionPro-code.zip`.
2. Copy the 4 `.part` files into the folder `TrafficVisionPro/app/model_parts/`.

## 2. Create the repository
1. On github.com click **+ > New repository**, name it `TrafficVisionPro`, choose Private, do not add a README, click **Create repository**.

## 3. Upload (choose one way)
**A. GitHub Desktop (easiest, keeps hidden folders):** File > Add local repository > pick the `TrafficVisionPro` folder > Commit to main > Publish repository (Private).

**B. GitHub website:** on the new empty repo click **uploading an existing file**, drag the CONTENTS of the `TrafficVisionPro` folder (including `app`, `gradle`, `docs`, `.github`) into the page, wait for all files to finish, click **Commit changes**.
Then check that the repo shows `.github/workflows/build-apk.yml`. If the `.github` folder is missing (some browsers skip hidden folders), click **Add file > Create new file**, type `.github/workflows/build-apk.yml` as the name, paste the workflow text from `build-apk.yml` in this download, and commit.

## 4. Build
1. Open the **Actions** tab (enable workflows if asked), choose **Build APK**, click **Run workflow**.
2. Wait 5 to 15 minutes. The APK is built first, then unit tests run (they cannot block the APK).

## 5. Download and install
Open the finished run, under **Artifacts** download `TrafficVisionPro-debug-apk`, unzip it, copy `app-debug.apk` to your phone and install it (allow "install unknown apps").
Another artifact, `build-logs`, holds the full logs.

## If the build fails
Open the failed run > **build** > the red step, and send me the last 30 to 40 lines. A message about "model pieces missing" or "corrupt" means one of the 4 `.part` files was not uploaded into `app/model_parts/`.
