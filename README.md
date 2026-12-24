<p align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_camera.png" width="76" height="76" alt="">
</p>

<h1 align="center">Luma Camera</h1>

<p align="center">
  <strong>Recover what works. Enhance what's possible.</strong><br>
  Find a working camera on your Android phone and open it again next time.
</p>

<p align="center">
  <strong>v1.8.6</strong> · Android 10+ · Works offline
</p>

<p align="center">
  <a href="#take-your-first-photo">Quick start</a> ·
  <a href="#photo-styles-in-photo--video">Photo styles</a> ·
  <a href="CHANGELOG.md">Changelog</a> ·
  <a href="#camera-health">Camera health</a> ·
  <a href="#review-and-save-captures">Gallery</a> ·
  <a href="#use-luma-with-other-apps">App integration</a> ·
  <a href="#scan-a-qr-code">QR scanning</a> ·
  <a href="#troubleshooting">Troubleshooting</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="#testing">Testing</a>
</p>

After water damage, the camera app on a Samsung Galaxy S20 FE 5G stopped opening. It reported “Camera failed,” yet a website could still open the rear camera and produce a clear image.

That observation led to Luma. It lets you choose which camera to open first and remember that choice. On the original phone, **Camera 2 · Back** worked even though the front camera remained unavailable.

Luma can only use cameras the phone makes available. It cannot repair hardware or change which camera another app opens.

On that Samsung Galaxy S20 FE 5G (Android 13), Samsung Gallery showed **3000 × 4000 (12 MP)** for both the original and enhanced image saved from a single Photo & video capture. Available sizes depend on the lens and camera driver.

## Take your first photo

Download the [v1.8.6 APK](https://github.com/amitrockks/LumaCamera/releases/download/v1.8.6/Luma-Camera-v1.8.6.apk) or [build from source](#build-from-source) and open **Luma Camera**. Close other apps or browser tabs that may be using the camera.

1. Tap **Open camera** to try the camera shown on the home screen. If you don’t know which one works, tap **Find working camera**. Allow camera access when prompted.
2. Point the camera at a page of printed text. Press the shutter, then tap **Save to gallery**.
3. Check that the saved photo is readable in your phone’s gallery. In Luma, open the working camera and tap the bookmark on the preview. A yellow bookmark means Luma will try that camera first.
4. Reopen Luma and tap **Open camera** to confirm the choice. The camera stays off until you start it.

The home screen search tries rear cameras only. To try a specific lens, tap the camera name. To widen the search, turn on **Include front & other cameras** in that menu, then tap **Find working camera**.

## Camera health

Tap the pulse icon on the home screen or open **Settings → Camera health**. Point at a well-lit scene, move the phone slightly and tap **Test rear cameras**. Enable **Include front & other inputs** first to test all exposed inputs. Starting a test closes the current preview. Stop the test or close the panel at any time.

Luma opens each Photo & video input separately, samples brightness and frame movement, and tries to decode a temporary photo. **Working** means those checks passed. A very dark or still scene can trigger a warning. Check the lighting and tap **Retest** before drawing conclusions. **Preview only** means full capture fell back to a preview image. No test images are saved.

The Android photo section lists specifications reported by Camera2, including maximum JPEG size, sensor orientation, autofocus, digital zoom and flash where available. These are separate from the tested WebView inputs. A listed capability does not guarantee that a lens works.

### Automatic recovery

An explicit bookmark takes priority over the last successful rear input. After two failures within ten minutes, automatic searches temporarily prefer another rear input if one is available. Manual selections and **Retest** remain available. Use **Clear automatic camera history** to clear recent failures and the last automatic choice without removing a bookmark.

If an automatic rear preview ends unexpectedly, Luma can try another rear input once. It avoids switching during capture, recording, external photo requests and manual selection.

### Export a report

Tap **Save report** and choose a destination in Android’s file picker. The text report includes the phone model, Android version, test time, camera numbers, observations and reported specifications. It excludes images, opaque WebView IDs and serial numbers. Review the file before sharing it.

## Photo styles in Photo & video

Open **Settings → Photo style**. Original is the default. Natural, Enhanced and Document use the same offline JPEG processor as Android photo. Luma asks for the largest still size available. A preview fallback stays at preview resolution. Tap a gallery thumbnail to check its style, dimensions and preview status.

Enable **Keep original too** to compare two versions from one shutter press. The session gallery opens on the processed image. Tap **Save both** to keep the pair in DCIM/Luma. **Save & share** acts on the selected image only. If processing fails, the original remains available. Save before leaving the app.

With a live photo preview, Settings also shows exposure compensation when the current camera reports a usable range. Exposure applies to the active stream. Photo style and original-copy preferences persist. Video, QR scans and photos requested by another app bypass enhancement.

## Review and save captures

In **Photo & video**, tap a mode or swipe across the live preview to move between **Photo**, **Video** and **Scan**. Turn off **Settings → Review after capture** if you want to take several shots in a row.

> [!IMPORTANT]
> The session gallery holds captures in memory. Save the ones you want to keep before leaving Luma. Saved files go to `DCIM/Luma`.

- Tap the thumbnail to open the session gallery. The yellow count shows how many items still need saving. A yellow dot marks each unsaved item.
- Swipe across a photo or select a thumbnail to browse. Tap the expand icon to inspect a photo, then tap the image to zoom and drag to pan.
- Tap **Save to gallery** for one item or **Save all** for the remaining items. If a save stops, check your available storage and retry. Luma skips items saved earlier in the session.
- Removing a capture from the session frees space. Any copy saved to your phone stays there.

## Record and share a video

Select **Video** and open the camera. Sound starts enabled on a fresh installation. Updates preserve your previous preference. If you see **Sound off**, tap it before recording and allow microphone access when asked. The timer shows whether sound was requested for the current clip.

On devices with H.264 recording support, Luma records AAC audio through Android and combines it with video from the selected camera. It builds a seekable MP4 before preview, save or share. Temporary audio stays private and is discarded after processing. Older WebViews may use a different recording format. Check any warning in the review screen.

If permission was denied, tap **Open app settings → Permissions → Microphone**. Also check the phone’s microphone privacy switch. **Record silently this time** applies to a single recording.

To check compatibility, record ten seconds while counting aloud. Play the last few seconds in the session gallery, then use **Save & share** and check the duration and sound in the receiving app.

## Use Luma with other apps

**Start in Luma.** In Photo & video, take a photo or record a clip. Open the thumbnail and tap **Save & share**. Pick a destination in the Android share sheet. The file stays in DCIM/Luma even if you cancel sharing. Tap **Share** to send a saved item again without creating a duplicate. In Android photo, share the saved file from your phone’s gallery.

**Start in a compatible app.** When an app asks Luma for a picture, enable a camera or choose a different one. Take a picture, check the image and the requesting package, then confirm or tap **Retake**. The X on the viewfinder cancels the request. Both camera modes support this flow.

| Request | What confirmation does |
| --- | --- |
| IMAGE_CAPTURE with a writable content URI | **Use photo** writes a JPEG to the app’s destination. Luma adds no gallery copy. |
| IMAGE_CAPTURE without an output | **Send thumbnail** returns a small bitmap, up to 256 pixels on its longest edge. |
| GET_CONTENT for a compatible image type | **Save & return** saves a JPEG to DCIM/Luma and returns its URI with read access. |

[Android 11 and later](https://developer.android.com/about/versions/11/behavior-changes-11#media-capture) restrict generic camera requests for modern callers. A caller can explicitly target Luma. Some image pickers may also offer Luma for GET_CONTENT. An app with its own live camera, a system photo picker or an identity check decides what it accepts. Luma cannot inject a feed into it.

### Try a request on your phone

Install Luma Camera, then install the optional **Luma Request Test** app built with `bash test/requester/build.sh`. The helper has a separate package and test key. It requests no camera, storage or network permissions.

1. Tap **Request photo** in the helper. In Luma, enable a camera and take a picture. Confirm only if the package is `app.luma.requesttest`. Check that the photo appears in the helper. It deletes its temporary JPEG after loading.
2. Repeat with **Retake** and try cancelling via X. A cancelled request should return no image.
3. Try **Request thumbnail** and **Request gallery copy**. Only the gallery test should add a photo to DCIM/Luma. Repeat using Android photo mode.
4. Uninstall the helper after testing. It is separate from the main app.

For Java callers, use the [example activity](test/requester/TestActivity.java) with an Activity Result launcher or startActivityForResult. For a full image, supply a writable `content://` URI, ClipData and a write grant. Without an output the result is a thumbnail. Luma rejects file paths and ungranted destinations. WebView requests accept JPEG transfers up to 32 MiB. Open Lens & quality in Android photo for full JPEG or enhanced preview.resolution.

## Scan a QR code

Tap **Scan** beside **Video** to read a QR code with the current camera. Center the entire code inside the yellow guide. Luma pauses when it finds a result. Use **Scan again** or tap the shutter to resume.

- **Screenshots and photos** — Tap **From image** (the image button at the top of the Scan screen) and select a picture in the Android file picker. If the full photo fails, tap the center of the QR code in the preview to scan that area at higher detail.
- **Android photo mode** — Tap **Scan QR** to scan directly from the native preview. Choose **Stop scan** to return to photos.
- **Payment QR codes** — Tap **Save QR & open Google Pay** if available. In Google Pay, open the scanner and select the newest image in **DCIM/Luma**. For other apps choose **Save QR image** and import it from the app’s scanner if supported. Luma opens Google Pay normally without sending it a payment request or image.
- **Bank and merchant formats** — Luma recognizes UPI links and checks the field lengths and CRC of EMV-style merchant codes. When a supported merchant code contains one unambiguous UPI ID, Luma displays it below the merchant name. Tap **Copy UPI ID** to copy just the address. A checksum cannot authenticate a merchant. Other encoded data can be inspected without constructing a payment link. Check the recipient and amount in your payment app. Check earlier transaction status before retrying.
- **Privacy** — Saving is optional. Luma exports only the QR symbol, verifies it decodes to the same content, and omits the surrounding scene. Gallery images may sync to your backup service. Delete the image when finished.
- **Links** — Check the address before opening a website.

To try the scanner without opening a website or payment app, display the [sample QR code](test/fixtures/plain.png) on another screen. It should read **Luma QR test 2048**.

## Lens details and photo quality

Open **Android photo → Back 2** or choose another working lens. **Lens & quality** shows hardware details. **Controls** changes the photo mode, digital zoom, exposure, still flash, timer, grid and optional original copy. Tap the live photo preview to estimate local edge contrast. A blank surface can score poorly even in focus.

- **Preview** is the recovery default. **Best of 3** compares preview frames and applies a light filter.
- **Original** requests the largest reported JPEG. **Natural**, **Enhanced** and **Document** process one native JPEG with increasing edge contrast. Document also boosts overall contrast. This cannot refocus a fixed lens.
- **Low light** takes four full JPEG shots and averages them to reduce grain. Hold still until it saves. Moving areas come from the first shot.
- Select **Also save original** to compare the camera JPEG and processed image in DCIM/Luma. Processed images retain selected EXIF fields. If processing exceeds the memory budget or fails, Luma tries to save the original. If still capture fails, it tries the preview. Check the save message for the actual output.
- The shutter uses physical orientation for gallery photos. Hold the phone upright or sideways before shooting. A flat phone keeps the last detected angle.
- Explicit lens choices remember controls separately. Automatic searches, external requests and QR startup use recovery defaults. Flash requires a supported full JPEG mode. Digital zoom crops the scene and may reduce detail. Exposure settings depend on the camera.

## Choosing a camera

| Mode | When to use it | What it saves |
| --- | --- | --- |
| **Photo & video** | Start here. Uses [WebView camera access](app/src/main/assets/media.js), the same approach a website uses. | Photos and videos. Use the mic button to toggle sound. |
| **Android photo** | Try this if a camera is missing or the first mode cannot start a preview. Uses [Android’s Camera2 API](app/src/main/java/app/luma/pocket/DirectCamera.java) directly. | A preview, full JPEG or enhanced preview in DCIM/Luma. |

With no saved preference, **Open camera** looks for the rear camera labeled **Camera 2** first, then tries the default rear input. Camera numbers vary across phones and can differ between modes.

In **Android photo**, a label like **Back 3 via 0** means Luma requests sensor 3 through camera group 0. Android decides which [individual cameras](https://developer.android.com/media/camera/camera2/multi-camera) are available. Tap **Change** to try another input, or **Remember** and then **Back** to keep your selection.

## Troubleshooting

| Symptom | What to try |
| --- | --- |
| The search stops on a black or frozen image | Select another camera manually. The search detects incoming frames but cannot judge image quality. |
| The preview looks good, but the saved photo is black | Enable **Settings → Use preview for photos** and retake the shot. Resolution will match the preview. |
| Camera names are missing | Allow camera access, start a preview, then reopen the chooser and tap **Refresh list**. |
| The wrong camera opens next time | Turn off the preview, open **Settings → Forget saved camera**, then choose another input. |
| Video recording fails | Try **1×** zoom and **Auto** quality. Save and remove earlier clips if the session gallery is near its 160 MB limit. |
| A QR code is hard to read | Leave a clear border around the code, reduce glare, or try **From image** with a sharper picture. |

## Privacy and permissions

Luma requests camera access for capture and microphone access only when recording with sound enabled. The [manifest](app/src/main/AndroidManifest.xml) declares no internet or broad storage permissions.

The [QR decoder](app/src/main/java/app/luma/pocket/QrCode.java) runs on the phone. Luma keeps no scan history. QR images are saved only on request. Copying a result puts it on the system clipboard. Only web links can open through the link button. Luma never submits a UPI payment intent.

The app loads its interface from bundled files. [Gallery.java](app/src/main/java/app/luma/pocket/Gallery.java) publishes completed saves through Android MediaStore. Your phone’s gallery or backup service may sync saved files according to your settings.

## Build from source

The app installs as **Luma Camera** (`app.luma.pocket.beta`). Version 1.8.6 uses a new signing key. If you have 1.7.0 or earlier installed, uninstall it first.

### Android Studio

Open the directory containing [settings.gradle](settings.gradle). Use JDK 17, Gradle 8.9, and Android SDK Platform 35. This repository uses [Android Gradle Plugin 8.7.3](https://developer.android.com/build/releases/agp-8-7-0-release-notes) and does not include a Gradle wrapper. Select a local Gradle installation, sync the project, and run the `app` configuration on a physical phone.

### Standalone APK

The [build script](build.sh) runs on macOS or Linux with JDK 17 or 21, Android SDK Platform 35, Build Tools 35.0.0, and `zip`. Run it from the repository root. The example uses Android Studio’s default macOS SDK location.

```bash
export ANDROID_SDK_ROOT="$HOME/Library/Android/sdk"
bash build.sh
```

The script signs the APK, verifies alignment and signature, and writes `build/Luma-Camera-1.8.6.apk`. On first use, it creates a signing key at `~/.android/luma-local.p12`. Keep the key private and backed up. Updating an existing installation requires the same signing key.

## Testing

Run the camera selection, media saving, native routing, and QR decoding tests with Node.js 20+ and JDK 17+.

```bash
bash test/run.sh
```

The optional [interface test](test/ui.cjs) uses Playwright and Chromium with simulated camera streams. It exercises diagnostics, report content, recovery, search, camera selection, bookmarks, swipes, timers, simulated microphone denial and retry, MP4 indexing, gallery saves, interrupted saves, sharing and external photo requests. It also passes an image from a simulated preview through the Java QR decoder. Run `bash test/ui.sh` with both installed. Set `CHROME_BIN` to use an existing Chromium executable.

**Testing on a phone?** Include the model, Android version, Luma version, mode, and exact camera label in your report. Record three results separately — whether the preview moved, whether the saved file was readable, and whether the same camera worked after relaunch. A description is enough. Please leave out personal photos and device identifiers.

## Credits

The [ZXing Core 3.5.4](app/src/main/assets/ZXing-NOTICE.txt) library is bundled under the [Apache License 2.0](app/src/main/assets/ZXing-LICENSE.txt).

Luma uses [DM Sans](app/src/main/assets/OFL.txt), distributed under the SIL Open Font License 1.1.
