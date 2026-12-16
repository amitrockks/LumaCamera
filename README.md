# Luma Camera 1.1 beta

This Android 10+ test build installs as **Luma Beta** (app.luma.pocket.beta). It keeps the original Luma Camera app and its settings separate. Its own preferences start empty. Both apps save to DCIM/Luma. Close any other app using the camera before you test.

## First photo

1. Tap **Enable camera** and grant camera access. The default still prefers the browser label **Camera 2 · Back**. If that label is unavailable the app requests the default rear input. Some phones reveal camera names only after the first preview.
2. Tap the name at the top or **Choose camera** to see the list. Tap an individual camera to use it. A failed switch from a live preview triggers an attempt to return to the previous input.
3. Press the shutter, tap **Save to gallery**, and open the file in your phone's Gallery. If the file looks black even though the preview looked good, try **Settings → Use preview for photos**.
4. Open the chooser again and tap **Remember current camera**. Close Luma Beta, reopen it, enable the camera and try a second photo. **Forget saved camera** resets the first choice.

## Find a usable input

- **Find working camera** searches for a live preview. It starts with rear cameras. Turn on **Include front & other cameras** before searching to allow the front, external, or unidentified inputs as well. This switch resets when the menu reopens. Manually selecting or remembering a front camera allows that specific camera to open.
- **Photo & video** uses System WebView. It lists each addressable video input, even when names are missing. It also offers rear and front direction requests. Labels and the currently accessible list can change. Select **Refresh list** after connecting an external camera.
- **Android photo** asks the Android Camera2 service for its list without opening the cameras. It shows public camera IDs plus any individual sensors that Android reports within a group. For example, “Back 3 via 0” requests a stream from sensor 3 through camera group 0. Android IDs and WebView numbering can differ. One lens may have several routes. Hardware or the manufacturer can prevent a listed route from delivering images.
- Android photo mode saves a JPEG directly from the preview in portrait. Use **Change** to try another camera, or **Remember** followed by **Back** to use it next time you enable photos. Video always uses the first mode.
- A live preview may be black or frozen on a damaged phone. Check the actual saved file. If needed, pick another camera manually. This app cannot repair a failed sensor or change the camera used inside other apps.

## Media and privacy

- Camera and optional microphone are the only requested permissions. There is no internet permission, account or analytics SDK. The Android WebView loads bundled HTML and fonts using a local HTTPS base origin. The app blocks network access.
- Start recording with **Video**. Sound is off initially. Enable the microphone only if you want audio. The session gallery in Photo & video holds about 160 MB in memory. Save your captures before leaving and remove older session items to free space.
- Gallery.java writes pending MediaStore items and publishes completed writes. Your system gallery may back up saved files according to device settings.
- Only the remembered input and preferences persist in app storage. The preview and photo statuses are per session. Numbers and names come from the device and are not portable across models. A physical camera may be omitted by the manufacturer.

## Build

Install JDK 17 or 21, zip, Android SDK Platform 35 and Build Tools 35.0.0. With Android Studio's standard macOS SDK path, run the following from this directory.

```sh
export ANDROID_SDK_ROOT="$HOME/Library/Android/sdk"
bash build.sh
```

On Linux set ANDROID_SDK_ROOT to your Android SDK folder. The script creates a local keystore under ~/.android on first use, verifies signing and alignment, then outputs build/Luma-Camera-1.1-beta.apk. Keep your private key for future builds. A different signing key cannot update this beta in place. No keys or passwords are bundled.

The Android Studio project uses Android Gradle plugin 8.7.3, Gradle 8.9 and JDK 17. No Gradle wrapper or SDK binaries are included. The bundled DM Sans license is in app/src/main/assets/OFL.txt.

## Verification

Run `bash test/run.sh` with Node 20+ and JDK 17+ for the camera and save tests and the Java routing test. For the optional integration test, install Playwright with Chromium and run `node test/ui.cjs`. CHROME_BIN can point to a local Chromium executable. SHOTS can point to an existing directory for test screenshots. The test intercepts the local page, supplies simulated live streams, and checks failed switches, opt-in search, camera preferences, the native bridge, photo and video saves, and compact layouts. No physical phone is required for these tests. They do not verify hardware or Android MediaStore behavior on a particular phone.

Android documentation on [logical and physical cameras](https://developer.android.com/media/camera/camera2/multi-camera) and [physical stream selection](https://developer.android.com/reference/android/hardware/camera2/params/OutputConfiguration#setPhysicalCameraId(java.lang.String)) describes the platform features used by Android photo mode.
