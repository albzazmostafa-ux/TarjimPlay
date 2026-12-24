# MediaProjection HDMI diagnostic

This patch adds a one-frame MediaProjection test to the locked HDMI 1 build.

## On the TCL 55P755

1. Install this diagnostic APK/source build.
2. Connect and turn on the PS5 on HDMI 1. Leave a bright, moving game/menu visible.
3. Open TarjimPlay > HDMI.
4. Open the status panel (MENU/INFO if hidden) and choose **اختبار MediaProjection**.
5. Accept Android's screen-capture consent prompt.
6. Wait up to 8 seconds, then open Diagnostics and inspect the `MediaProjectionTest` log lines.
7. Look in Pictures/TarjimPlay for the saved PNG.

## Interpret the result

- `NON-BLACK frame captured`: Android returned visible pixels. Open the PNG to confirm it actually contains PS5 video, not just TarjimPlay UI.
- `effectively BLACK`: MediaProjection ran, but the sampled frame was black. This is consistent with HDMI video being excluded by the TV firmware / hardware video plane.
- `timeout`: the virtual display did not deliver a frame in time.
- `setup failed`: inspect the exception in Diagnostics.

This is a diagnostic experiment, not a guarantee that HDMI can be captured. It captures one frame only and does not change the existing PixelCopy/OCR path. The existing PixelCopy diagnostic remains enabled separately.
