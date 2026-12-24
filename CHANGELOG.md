## 1.8.5 — Low light (test build)

- **Android photo → Controls → Low light** averages four shots at one exposure to reduce grain, keeping the same colour and contrast. Moving areas stay as in the first shot.

## 1.8.4 — HDR contrast and dot cleanup (test build)

- Lift shadows more gently and keep deep blacks. Remove isolated dark dots in shadows. HDR is experimental.

## 1.8.3 — HDR speckle fix (test build)

- Blend noisy dots with their surroundings and reduce the unlifted band beside bright edges.

## 1.8.2 — HDR noise and shadows (test build)

- Reduce speckles in dark areas and lift shadows more strongly.

## 1.8.1 — HDR halo fix (test build)

- HDR keeps mid-tones from the normal shot and uses the other shots only in shadows and highlights. This addresses halos and soft text seen in 1.8.0.

## 1.8.0 — HDR (test build)

- **Android photo → Controls → HDR** takes a normal, darker and brighter shot and merges them. It lines the shots up and leaves out areas where something moved.
- If merging isn't possible, Luma saves the normal shot. Enable the original copy to keep both.
- HDR needs a full-JPEG lens with exposure control. It doesn't use flash.

## 1.7.0 — Computational Photography & Advanced Camera Controls

Luma Camera 1.7.0 brings the same on-device photo processing to **Photo & video** and **Android photo**. Choose a working lens, compare two versions of the same shot and keep the one you prefer.

### Photo styles

- Choose **Original**, **Natural**, **Enhanced** or **Document** in Settings. Natural smooths small variations, Enhanced adds edge contrast, and Document also increases overall contrast.
- Enable **Keep original too** in Photo & video, then tap **Save both** to save the pair in DCIM/Luma.
- Adjust exposure when the active camera supports it.

### Android photo controls

- Check focus support, focal length, estimated field of view and maximum JPEG dimensions under **Lens & quality**. Tap the preview to check detail on a fixed-focus camera.
- Use **Controls** for digital zoom, exposure, flash, the timer and a thirds grid. Available options vary by lens.
- Choose **Best of 3** for a preview-based capture, or request the largest supported JPEG. Luma can fall back to the original or a preview if processing or capture fails.
- Gallery photos use the physical orientation of the phone. Luma remembers controls for explicitly selected lenses.

### Device testing

On a Samsung Galaxy S20 FE 5G (SM-G781B) running Android 13, the working rear camera saved both the original and enhanced photos at **3000 × 4000 (12 MP)** in Photo & video. Other devices and lenses may provide different resolutions. Software enhancement cannot change the focus of a fixed lens.

## 1.6.0 — Camera diagnostics and advanced QR scanning

### Camera health

- Test rear cameras first, optionally include front and other inputs, and review which previews work.
- Retest individual inputs and share a camera health report for troubleshooting.

### QR scanning

- Scan dense merchant codes under uneven lighting. The scanner retries at different resolutions and requests continuous focus on supported cameras.
- Tap the center of a QR code in a photo when automatic detection fails.
- View and copy the UPI ID from supported merchant codes. Luma hides the copy option for damaged or ambiguous merchant data.
- Save a QR image without the surrounding photo. Luma checks that the saved symbol decodes to the original content.

### Payment app handoff

Choose **Save QR & open Google Pay**, then select the saved image in Google Pay’s scanner. Luma does not initiate a payment. Confirm the recipient and amount in your payment app.
