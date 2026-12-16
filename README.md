<p align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_camera.png" width="76" height="76" alt="">
</p>

<h1 align="center">Luma Camera</h1>

<p align="center">
  Find a working camera on your Android phone and open it again next time.
</p>

<p align="center">
  <strong>v1.1 beta</strong> · Android 10+ · Works offline
</p>

<p align="center">
  <a href="#take-your-first-photo">Quick start</a> ·
  <a href="#troubleshooting">Troubleshooting</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="#testing">Testing</a>
</p>

After water damage, the camera app on a Samsung Galaxy S20 FE 5G stopped opening. It reported “Camera failed,” yet a website could still open the rear camera and produce a clear image.

That observation led to Luma. It lets you choose which camera to open first and remember that choice. On the original phone, **Camera 2 · Back** worked even though the front camera remained unavailable.

Luma can only use cameras the phone makes available. It cannot repair hardware or change which camera another app opens.

## Take your first photo

Install the [Android build](#build-from-source) and open **Luma Beta**. Close other apps or browser tabs that may be using the camera.

1. Tap **Choose camera → Find working camera** and grant camera access. The search starts with rear cameras. To widen it, turn on **Include front & other cameras** before starting the search.
2. Point the camera at something easy to check, such as a page of printed text. Press the shutter, then tap **Save to gallery**.
3. Open the photo in your phone’s gallery and check that the text is readable.
4. In Luma, tap the camera name and select **Remember current camera**. Reopen the app, tap **Enable camera**, and take a second photo to confirm the choice still works.

> [!IMPORTANT]
> In **Photo & video**, captures stay in memory until you tap **Save to gallery**. Save anything you want to keep before leaving the app. Saved files go to `DCIM/Luma`.

## Choosing a camera

| Mode | When to use it | What it saves |
| --- | --- | --- |
| **Photo & video** | Start here. Uses [WebView camera access](app/src/main/assets/media.js), the same approach a website uses. | Photos and videos. Sound is off by default. |
| **Android photo** | Try this if a camera is missing or the first mode cannot start a preview. Uses [Android’s Camera2 API](app/src/main/java/app/luma/pocket/DirectCamera.java) directly. | A JPEG from the portrait preview, saved directly to the gallery. |

With no saved preference, **Enable camera** looks for the rear camera labeled **Camera 2** first, then tries the default rear input. Camera numbers vary across phones and can differ between modes.

In **Android photo**, a label like **Back 3 via 0** means Luma requests sensor 3 through camera group 0. Android decides which [individual cameras](https://developer.android.com/media/camera/camera2/multi-camera) are available. Tap **Change** to try another input, or **Remember** and then **Back** to keep your selection.

## Troubleshooting

| Symptom | What to try |
| --- | --- |
| The search stops on a black or frozen image | Select another camera manually. The search detects incoming frames but cannot judge image quality. |
| The preview looks good, but the saved photo is black | Enable **Settings → Use preview for photos** and retake the shot. Resolution will match the preview. |
| Camera names are missing | Allow camera access, start a preview, then reopen the chooser and tap **Refresh list**. |
| The wrong camera opens next time | Turn off the preview, open **Settings → Forget saved camera**, then choose another input. |
| Video recording fails | Try **1×** zoom and **Auto** quality. Save and remove earlier clips if the session gallery is near its 160 MB limit. |

## Privacy and permissions

Luma requests camera access for capture and microphone access only when recording with sound enabled. The [manifest](app/src/main/AndroidManifest.xml) declares no internet or broad storage permissions.

The app loads its interface from bundled files. [Gallery.java](app/src/main/java/app/luma/pocket/Gallery.java) publishes completed saves through Android MediaStore. Your phone’s gallery or backup service may sync saved files according to your settings.

## Build from source

The app installs as **Luma Beta** (`app.luma.pocket.beta`). It can coexist with the original Luma Camera app.

### Android Studio

Open the directory containing [settings.gradle](settings.gradle). Use JDK 17, Gradle 8.9, and Android SDK Platform 35. This repository uses [Android Gradle Plugin 8.7.3](https://developer.android.com/build/releases/agp-8-7-0-release-notes) and does not include a Gradle wrapper. Select a local Gradle installation, sync the project, and run the `app` configuration on a physical phone.

### Standalone APK

The [build script](build.sh) runs on macOS or Linux with JDK 17 or 21, Android SDK Platform 35, Build Tools 35.0.0, and `zip`. Run it from the repository root. The example uses Android Studio’s default macOS SDK location.

```bash
export ANDROID_SDK_ROOT="$HOME/Library/Android/sdk"
bash build.sh
```

The script signs the APK, verifies alignment and signature, and writes `build/Luma-Camera-1.1-beta.apk`. On first use, it creates a signing key at `~/.android/luma-local.p12`. Keep the key private and backed up. Updating an existing installation requires the same signing key.

## Testing

Run the camera selection, media saving, and native routing tests with Node.js 20+ and JDK 17+.

```bash
bash test/run.sh
```

The optional [interface test](test/ui.cjs) uses Playwright and Chromium with simulated camera streams. Run `node test/ui.cjs` with both installed. Set `CHROME_BIN` to use an existing Chromium executable.

**Testing on a phone?** Include the model, Android version, Luma version, mode, and exact camera label in your report. Record three results separately — whether the preview moved, whether the saved file was readable, and whether the same camera worked after relaunch. A description is enough. Please leave out personal photos and device identifiers.

## Credits

Luma uses [DM Sans](app/src/main/assets/OFL.txt), distributed under the SIL Open Font License 1.1.
