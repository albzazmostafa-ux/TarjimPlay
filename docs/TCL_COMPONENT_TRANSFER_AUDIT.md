# TCL component transfer audit — TarjimPlay 1.9.4

Date: 2026-12-20

## Scope
Compared the clean `TarjimPlay_HDMI1_LOCKED.zip` project with
`TarjimPlay_Shizuku_Prototype_1.9.4_VerifiedResult_Source.zip`, then inspected
the uploaded TCL TV application package at the DEX/string level.

## Confirmed in TarjimPlay 1.9.4 already
- `TvInputManager` enumerates Android TV inputs.
- `TvInputInfo.TYPE_HDMI` and `isPassthroughInput()` filter HDMI passthrough inputs.
- `TvView` and `TvContract.buildChannelUriForPassthroughInput()` tune the selected input.
- Shizuku UserService runs `/system/bin/screencap -p` as shell and validates the PNG.
- MediaProjection performs a separate one-frame display capture diagnostic.

## Observed in the TCL APK
DEX string/class references include:
- `android.media.tv.TvInputManager`
- `android.media.tv.TvView`
- `android.hardware.hdmi.HdmiDeviceInfo`
- `android.hardware.hdmi.HdmiControlManager`
- TCL internal classes/method names such as `TvViewApi`,
  `getHdmiDeviceInfoByPort`, `getCurrentHdmiDeviceInfo`, and
  `tcl.os.storage.TStorageManager`.

This is a static DEX/string inspection, not a full decompilation or proof that
every referenced method is callable by third-party apps.

## Transfer decision
1. The public Android TV input/tuning approach is already present in TarjimPlay;
   copying a second implementation would add no capability.
2. TCL's port-resolution helpers appear to belong to TCL's own TV middleware.
   They may depend on hidden APIs, privileged permissions, or system signing.
   They are not copied into TarjimPlay.
3. `TStorageManager` is a TCL-specific storage API reference. It is not
   necessary for HDMI frame capture and is not copied.
4. Shizuku `screencap` and MediaProjection are retained as diagnostics only.
   Neither is evidence of HDMI-video-plane access.

## First safe source change
The prior TarjimPlay code sorted HDMI inputs alphabetically and selected
`inputs[0]` as HDMI 1. Alphabetical order does not prove physical port number.
This build now selects HDMI 1 only when the Android TV input label explicitly
contains `HDMI 1` (allowing spaces, underscores, or hyphens). If the label is
ambiguous or unavailable, it refuses to guess and logs the discovered labels
and IDs.

## Required device test
On the TCL TV with PS5 connected to HDMI 1:
- Open TarjimPlay HDMI mode.
- Check Diagnostics for `HDMI input discovered` lines.
- Confirm the chosen label is actually HDMI 1.
- If it cannot identify HDMI 1, export the diagnostic log; do not infer that
  HDMI 1 was selected just because the app says it is locked to port 1.

## Build status
Source patch only. No APK build was performed in this environment.
