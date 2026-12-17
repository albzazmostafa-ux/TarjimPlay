# TarjimPlay 1.9 — HDMI integration notes

## Implementation

- The HDMI screen uses Android TV's public TV Input Framework: `TvInputManager` enumerates manufacturer-provided HDMI passthrough inputs and `TvView.tune()` displays the selected input inside TarjimPlay.
- Input IDs are sorted and presented as HDMI 1, HDMI 2, etc., matching the reference GameTranslator Android TV implementation supplied with this project.
- The last selected port is stored in `AppSettings` under `hdmi_port`.
- The screen reports whether an input is disconnected, whether video is available, or whether the input failed.
- This is HDMI passthrough playback inside TarjimPlay. It is not a privileged command to change the TV's global Home/source selection outside the app.

## Test required on the TCL 55P755

1. Install the built APK on the TCL Google TV.
2. Turn on the PS5 and leave it connected to HDMI 1.
3. Open TarjimPlay → HDMI (or Settings → Open and select HDMI input).
4. Confirm that HDMI 1 is shown as connected and that PS5 video appears behind the status panel.
5. Confirm the callback changes to `تم عرض إشارة HDMI`.
6. Press Back and confirm TarjimPlay returns normally.

If the TV lists no HDMI inputs, or reports the input connected but never supplies video, capture `ALL_ERRORS.txt` and the TarjimPlay diagnostic log. This device-specific behavior cannot be proven by compiling on a different machine.

## Focus style

Buttons use a dark idle background. The currently focused D-pad item uses a bright cyan fill (`#00D9FF`) with a white outline and dark text. Subtitle-color swatches retain their sample colors and use a cyan focus outline.


## Frame-capture diagnostics patch

The diagnostic build now samples a small grid of pixels after each successful `PixelCopy(window)` request. Near-black captures are discarded before OCR and logged as `PixelCopy succeeded but frame is effectively black`; this distinguishes a successful API callback from an actually readable HDMI picture. Non-black captures continue to the existing OCR → translation → subtitle/TTS pipeline.

Interpretation on the TCL 55P755:
- `HDMI frame captured ... meanLuma=...` means a non-black frame reached the app and was submitted to OCR.
- `frame is effectively black` while PS5 is visibly playing means the TV firmware is not exposing the HDMI video surface to window PixelCopy; changing OCR or translation code cannot fix that capture restriction.
- Non-black frames but no `تم التعرف على النص` means the capture works, and the next investigation is OCR region/language/text contrast. The bundled ML Kit recognizer is Latin-script, so this build is intended for English/Latin game text translated into Arabic.
- `PixelCopy(window) result=...` indicates the platform rejected the copy request itself.

This is diagnostic instrumentation, not proof of compatibility. The patched source has not been built or tested on the TCL; Android SDK/Gradle and a real TV+PS5 test are required.
