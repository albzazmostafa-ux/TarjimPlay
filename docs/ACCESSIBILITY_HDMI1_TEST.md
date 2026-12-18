# TarjimPlay — Accessibility screenshot test (HDMI 1)

## What this test verifies

1. TvView has reported that HDMI video is available.
2. Android AccessibilityService returned a screenshot of the default display.
3. The returned frame is not black and contains enough sampled luminance variation to be considered a detailed image.

The test does **not** claim that these checks alone prove the pixels came from the PS5. Android's public screenshot API does not label the source of video pixels and some TV firmwares compose HDMI video in a hardware plane that may be absent from screenshots.

## Test on the TCL 55P755

1. Connect the PS5 to HDMI 1 and turn it on.
2. Open TarjimPlay → HDMI. Wait until the app reports that HDMI video is available and the PS5 picture is visible.
3. Enable the TarjimPlay screenshot service in Android Accessibility settings.
4. Return to TarjimPlay. Display a bright, detailed PS5 screen (a game/menu, not a blank screen).
5. Choose **اختبار التقاط الصورة** and wait for the preview.
6. Compare the preview with the PS5 picture that was visible behind the app. The preview must show the same PS5 content, not Google TV, a settings page, or a black frame.

## Result meanings

- **HDMI signal not confirmed:** TvView has not reported `onVideoAvailable`; the app will not start the screenshot test.
- **Screenshot failed / timed out:** Android did not return a screenshot. This is a capture API/service failure, not proof that HDMI itself failed.
- **Black frame:** Android returned a nearly black screenshot; HDMI pixels were not proven to be present in that capture.
- **Low-detail frame:** the screenshot is almost uniform; this is inconclusive and must not be treated as success.
- **Detailed frame — source unverified:** Android returned a detailed, non-black screenshot. Check the preview against the live PS5 image.
- **User-confirmed PS5 image:** only after the user verifies that the preview is the same PS5 content visible on the TV. This is a manual source check, not automatic HDMI recognition.

## Technical details

The frame analyzer samples a 24×14 grid and calculates mean luminance and luminance standard deviation. It is a sanity check for black and nearly-uniform frames, not an image classifier. A colourful Google TV screen can also pass the detail check; that is why the app never auto-declares PS5 success.

The screenshot is saved privately as `cache/accessibility_hdmi1_test.png`. It is not uploaded. OCR/translation remains intentionally separate from this diagnostic test.
