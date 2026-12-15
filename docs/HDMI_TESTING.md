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
