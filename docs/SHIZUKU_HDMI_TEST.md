# Shizuku HDMI one-frame diagnostic

This prototype adds a separate Shizuku UserService test beside the existing MediaProjection test.
It does not remove or replace MediaProjection, PixelCopy, OCR, or the existing HDMI flow.

## On the TCL TV

1. Keep the existing Shizuku app and its running service as they are.
2. Install/build this TarjimPlay prototype.
3. Connect the PS5 to HDMI 1 and show a bright game/menu screen.
4. Open TarjimPlay > HDMI and choose **اختبار Shizuku**.
5. The first run asks Shizuku to grant permission to TarjimPlay. Approve it.
6. The app starts a short-lived Shizuku UserService and runs one `screencap -p` command.
7. Inspect `Pictures/TarjimPlay/shizuku_hdmi_*.png` and the Diagnostics log.

## Interpret the result

- `OK` means the shell command returned a PNG file. It does **not** prove that the PNG contains PS5 video.
- A black PNG means the system screencap path ran but the HDMI video plane may be excluded by the TV firmware / hardware overlay / protected video path.
- `ERROR` means inspect the command exit code and stderr in Diagnostics.
- `Shizuku غير متصل` means the Shizuku service is not currently available to the app.

## Important limitations

Shizuku grants the app the shell (ADB) identity through a UserService; it does not grant root.
ADB/shell permissions vary by Android version and TV firmware. The test captures the default display
once; it does not bypass HDCP or protected HDMI video. It does not stream frames continuously.

The Shizuku API dependency is 13.1.5. The official API guide recommends UserService for executing
code with shell identity; the older `newProcess` API is deprecated.


## Verified result report (1.9.4)

The test now reports separate verified stages: Shizuku permission/service connection, `screencap` exit status, PNG signature, PNG dimensions, Android bitmap decoding, file size, and a sampled brightness estimate. A successful result means only that a valid screenshot was captured from the Android display. Brightness is a heuristic and cannot identify the HDMI source. TarjimPlay must never claim "PS5/HDMI capture succeeded" solely because a PNG was created or contains non-black pixels. The user must visually inspect the saved image to confirm PS5 content. Any failed stage is reported as failure with its stage and technical details.
