# TarjimPlay — Accessibility screenshot prototype (HDMI 1)

This prototype isolates the Android AccessibilityService screenshot path. It deliberately does
not start the existing PixelCopy/OCR/translation pipeline, so the test result is attributable to
`AccessibilityService.takeScreenshot()` only.

## Test on the TCL 55P755

1. Build and install this APK on the TV.
2. Connect the PS5 to **HDMI 1**, turn it on, and display a game or screen with visible content.
3. Open TarjimPlay → HDMI. This build remains locked to HDMI 1 and opens that input using TvView.
4. Press **MENU/INFO** on the remote if the control panel has disappeared.
5. Choose **إعدادات Accessibility**.
6. In Android Accessibility settings, enable **TarjimPlay HDMI screenshot test** and approve the system warning.
7. Return to TarjimPlay. The PS5 picture should still be visible through HDMI 1.
8. Open the panel with MENU/INFO and choose **اختبار التقاط الصورة**.
9. Wait for the preview in the lower-right corner.

## Interpret the result

- **A preview showing the actual PS5 picture:** Accessibility screenshot can see HDMI 1 on this TV. This is the result needed before connecting the captured Bitmap to OCR.
- **A preview that is black while PS5 is visibly showing a picture:** the API returned an image, but HDMI video is not exposed in the captured display buffer.
- **A system error code / screenshot rejected:** the TV firmware or service capability rejected the request.
- **Service missing from Accessibility settings:** the TV firmware may hide/disable third-party screenshot-capable accessibility services.

The app writes diagnostic messages to its internal TarjimPlay log and saves the latest test image as
`cache/accessibility_hdmi1_test.png` (private app cache). This prototype does not upload the screenshot.

## Important

`AccessibilityService.takeScreenshot()` requires Android 11 / API 30 or newer and the service must
be manually enabled by the user. The project minSdk remains unchanged for compatibility; the
service reports a clear error on older Android versions.

A successful non-black screenshot proves only that screen capture works. OCR and translation are
intentionally not activated in this test build.

## Result UI update (1.9.1-dev)
The test now displays the returned screenshot in a large preview and reports one of:
- screenshot failure / timeout,
- almost-black screenshot,
- non-black screenshot received (requires user confirmation of PS5 vs Google TV).
The app intentionally does not infer HDMI success from non-black pixels. Confirm with the on-screen buttons whether the preview contains the PS5 picture.
