# Permanent requirement: diagnostic log export

Every TarjimPlay build and variant must include a user-accessible way to export a copy of the diagnostic/error log as a UTF-8 `.txt` file. Do not remove this feature when changing capture methods (MediaProjection, Shizuku, Accessibility, HDMI) or rebuilding a clean variant.

The Diagnostics screen must provide a clearly labeled **Download error log** action. Use Android's document picker (ACTION_CREATE_DOCUMENT) so the user chooses where to save the report; do not require broad storage permissions. Include app version, device model, Android version/API, ABI list, and the full persisted application log. Record export success/failure in AppLog. Never upload or transmit logs automatically; export must be initiated by the user.
