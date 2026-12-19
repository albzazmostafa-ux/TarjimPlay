# TarjimPlay 1.9.1 — ADB HDMI probe

This is a read-only diagnostic build for the TCL TV. It does not change the existing HDMI OCR path and does not attempt to call hidden/private TCL APIs.

## 1. Build

Push this project to GitHub and run **Build APK** (`workflow_dispatch`) or push to `main`. Download the `TarjimPlay-debug` artifact. The APK is signed with the project's existing debug key, so it should update the previous debug build without clearing app data.

## 2. Run the on-TV probe

Install and open TarjimPlay. The diagnostic activity can be launched directly over ADB:

```bash
adb shell am start -n com.tarjimplay.app/.ui.AdbProbeActivity
```

The screen lists Android TV inputs, HDMI type, passthrough flag, connection state, input ID, service component, and the exported/permission fields that Android exposes. It also attempts a read-only package query for `com.tcl.tvinput`.

## 3. Collect system-side evidence

With the PS5 powered on and connected to HDMI 1, run these commands on the computer:

```bash
adb shell dumpsys tv_input > tv_input.txt
adb shell dumpsys package com.tcl.tvinput > tcl_tvinput_package.txt
adb logcat -d -s HdmiActivity AdbProbe TarjimPlay > tarjimplay_probe_log.txt
```

If the TV uses wireless debugging, pair/connect using the address and pairing/connect ports displayed by the TV's Developer options. Do not assume port 5555 on Android 12.

Send the three text files plus a photo of the on-TV probe screen. The copied report from **نسخ التقرير** is also useful.

## What this test can establish

- Whether Android's public TV Input Framework lists HDMI 1 and reports it connected.
- Which service component Android associates with each HDMI passthrough input.
- Whether the TCL package and service metadata are visible to an ordinary app.
- What the system `dumpsys` reports about TV inputs and service state.

This probe cannot grant signature/system permissions, invoke hidden service methods, or bypass protected HDMI/HDCP video. A listed/exported service is not automatically callable; its declared permission and platform enforcement still apply.


## Capture-path test build 1.9.2-capture3

The HDMI screen now exposes three independent public Android PixelCopy probes (select one per app launch):

1. `TVVIEW_REGION`: copies only the visible TvView rectangle from the Activity window.
2. `SURFACE_VIEW`: searches TvView's public view hierarchy for a SurfaceView and requests PixelCopy directly from it. If no SurfaceView exists, the path reports unavailable; it does not guess or access hidden TCL APIs.
3. `WINDOW`: copies the composed Activity window (the previous implementation).

A frame is sent to OCR only when PixelCopy succeeds and sampled luma is not effectively black. A PixelCopy SUCCESS result alone is not counted as a usable capture. Each path logs `REAL FRAME`, `BLACK`, `source unavailable`, or a PixelCopy error under `HdmiFrameTapper`. Choose a path, wait at least 10 seconds, then export logs. Reopen the HDMI screen before trying another path because each run starts a single OCR pipeline.

ADB diagnostics (run from a computer connected to the TV):

```sh
adb logcat -c
# Open TarjimPlay on the TV, enter HDMI mode, select one path, and wait 10 seconds.
adb logcat -d -s HdmiActivity HdmiFrameTapper Pipeline
adb exec-out screencap -p > tv-screenshot.png
adb shell dumpsys tv_input
```

`adb screencap` is a diagnostic snapshot, not an in-app continuous OCR source. No public third-party Android API can make ADB shell capture a protected HDMI/HDCP surface. These probes do not bypass HDCP or call private TCL services.
