# Barcode scanning: device findings and design notes

Working notes for the Check Paint scanner. Everything here was measured on the project's test
device, a **Motorola Edge 20 Pro** (`pstar`, Android 13). Anything device-specific is called out as
such -- the code itself is written to adapt, not to assume this hardware.

## The camera map on this device

`dumpsys media.camera` reports 7 cameras, but `CameraManager.getCameraIdList()` returns only `[0, 1]`.

| ID | Lens | Focal | Closest focus | In `getCameraIdList()`? |
|----|------|-------|---------------|-------------------------|
| 0 | Main wide, f/1.9 | 5.88 mm | 10.0 dioptre → **10 cm** | yes |
| 1 | Front | 3.75 mm | fixed | yes |
| 2 | **Ultrawide / macro**, f/2.2, 118° | 1.69 mm | 35.7 dioptre → **2.8 cm** | **no** |
| 3 | Telephoto, f/3.4 | 11.78 mm | 1.8 dioptre → 55 cm | **no** |
| 4, 5, 6 | Logical multi-camera groups over `[2,0,3]` / `[0,2]` | — | — | **no** |

### These are not "system cameras"

An early conclusion that cameras 2-6 were gated behind `android.permission.SYSTEM_CAMERA` was
**wrong**, and it matters because it changes what is possible. In AOSP a system camera is one whose
`REQUEST_AVAILABLE_CAPABILITIES` contains `SYSTEM_CAMERA`; none of these seven does -- all report
`BACKWARD_COMPATIBLE`. They are simply omitted from the public camera list.

That distinction is the whole game:

- **CameraX cannot reach them.** It builds its camera list from `getCameraIdList()` and offers no
  supported way to inject an ID.
- **Camera2 can.** Passing the raw ID to `CameraManager.openCamera("2", ...)` works from an ordinary,
  Play-Store-installable app. No root, no `privapp-permissions.xml`, no OS modification.

Verified end to end:

```
Camera 2: OPEN SUCCEEDED, configuring session
Camera 2: SESSION CONFIGURED
Camera 2: FRAME RECEIVED 2560x1440 -- LENS IS USABLE
```

For the record, had the `SYSTEM_CAMERA` route actually been required it would not have been viable:
the permission XML alone does nothing unless the APK also sits in `/system/priv-app` on a read-only
AVB-verified partition, which means an unlocked bootloader, a wiped device, broken Play Integrity,
and no way to distribute the result.

### Cameras 0 and 2 cannot be open at once

Despite not listing each other under "Conflicting devices", opening camera 2 while camera 0 is open
fails:

```
CamDev@3.2-impl: open: cannot open camera 2!
Camera3-Device: Camera 2: initialize: Could not open camera session: Too many users (-87)
```

Releasing a camera is also asynchronous, so switching lenses legitimately needs a moment where the
old one is still closing. This is why `Camera2ScannerPreview` retries the open several times before
giving up, and why a failure must not permanently disable the macro lens.

## How the scanner picks a lens

`resolveScannerLenses` ranks every back-facing lens by closest focus distance across three sources:

1. cameras CameraX can enumerate,
2. their physical sub-cameras (API 28+),
3. IDs absent from `getCameraIdList()`, probed 0..15 by reading characteristics only.

A hidden candidate must be back-facing, `BACKWARD_COMPATIBLE` (which screens out depth-only and
genuinely restricted cameras), not a logical multi-camera, and must report a usable minimum focus
distance. Whether it can actually be *opened* is unknowable without trying, so it is treated as a
preference with a fallback.

The winner drives the backend: a hidden lens gets the Camera2 path, anything else gets CameraX. A
device with no macro module therefore behaves exactly as it did before any of this work.

## Two traps worth remembering

**`TextureView` already applies the sensor orientation.** Adding the sensor rotation on top of it --
as every classic Camera2 sample does -- rotates the preview 90° too far. What `TextureView` does
*not* respect is the aspect ratio; it stretches the buffer to the view bounds. So the preview
transform only needs to undo that stretch and centre-crop. Frames from the `ImageReader` are a
separate matter: those are raw sensor-oriented buffers and *do* need the rotation before ML Kit sees
them. Getting this backwards is why decoding once worked while the preview looked wrong.

**Analysis resolution is the highest-leverage decoder setting.** CameraX defaults `ImageAnalysis` to
roughly VGA. An EAN-13 is 95 modules wide and ML Kit wants ~3 px/module, so a 3 cm barcode filling a
fifth of a 640 px frame gives ~1.3 px/module and cannot be read at any focus. The scanner targets
~2560 px on the long side (~5 px/module) but deliberately ranks candidate sizes by *nearness* to that
pixel count rather than "next size up" -- this sensor jumps from 1.6 MP straight to 8 MP in 4:3, and
a fallback rule silently handed the decoder full-sensor frames for no decoding benefit.

## Confirmation rule, and why single-frame acceptance was removed

A decode is accepted only after the **same value is read twice** within a time window (1.5 s
normally, 4 s just after a tap). The two reads need not be on consecutive frames: a small barcode on
a curved surface -- a Vallejo 17 ml bottle, say -- decodes perhaps one frame in three, and requiring
consecutive hits meant the count reset constantly and scanning appeared to hang.

Accepting a single frame after a tap was tried and **reverted**. Testing immediately produced:

```
Accepted barcode 8429551709507             <- the actual label
Accepted barcode 6566531709507 (tap-forced) <- misread, same last 7 digits
```

Both values pass the EAN-13 check digit, so nothing downstream would have caught it and a wrong code
would have gone silently into stock. A tap now triggers focus and widens the confirmation window; it
does not lower the bar for acceptance.

## Focus assist

Continuous autofocus gets first refusal. The assist only intervenes when `CONTROL_AF_STATE` reports
**settled without a lock** -- read via a `CaptureCallback` on Camera2, and via
`Camera2Interop.setSessionCaptureCallback` on the CameraX path.

This gating matters for feel, not just efficiency: stepping `LENS_FOCUS_DISTANCE` causes focus
breathing, which on a 1.7 mm macro lens reads as the preview pulsing in and out. An earlier version
swept blind on a 1.8 s cycle whenever nothing decoded, so it pulsed constantly even when the image
was already sharp. If autofocus state is never reported, `UNKNOWN` still counts toward the trigger,
so the close-range rescue survives on devices that do not report it.

## Diagnosing on a new device

```
adb logcat -s ScannerCamera
```

Open the Check Paint screen and read the lens enumeration. In debug builds the chosen lens is also
shown as a chip on the preview (e.g. `cam 2 (cam2) · 1,7mm · min 2,8cm`).

Useful lines: `Hidden lens (not in getCameraIdList)`, `Scanner lens:`, `Camera2 session:`,
`Bound CameraX to`, `Focus assist engaging`, `Accepted barcode`.

Raw hardware truth, independent of the app:

```
adb shell dumpsys media.camera
```

Look at `Number of camera devices` vs `Number of normal camera devices`, and each camera's
`android.lens.info.minimumFocusDistance` (dioptres; cm = 100 / value).

## Build environment gotcha

The project lives under OneDrive, which repeatedly dehydrated or locked files under `app/build`
mid-build (`not a regular file`, `AccessDeniedException`, `Unable to delete directory`). Exclude
`build/` from OneDrive sync; otherwise the fix is `cmd /c "rmdir /s /q app\build"` and rebuild.
