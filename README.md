<div align="center">

# Camera 2.0

**An Open-Source Flagship Computational Camera & Cinema Colorist Studio for Android**

[![License: MIT](https://img.shields.io/badge/License-MIT-F59E0B?style=flat-square)](LICENSE)
[![Android MinSDK](https://img.shields.io/badge/Min%20SDK-26%20(Android%208.0)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://developer.android.com/about/versions/oreo)
[![Target SDK](https://img.shields.io/badge/Target%20SDK-36-3DDC84?style=flat-square&logo=android&logoColor=white)](https://developer.android.com/sdk)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3.20-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-BOM%202025.02.00-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![OpenGL ES 3.0](https://img.shields.io/badge/OpenGL%20ES-3.0%203D%20LUT-5586A4?style=flat-square&logo=opengl&logoColor=white)](https://www.khronos.org/opengles/)
[![Camera2 API](https://img.shields.io/badge/Hardware-Android%20Camera2%20API-FF9800?style=flat-square)](https://developer.android.com/training/camera2)

Built from the ground up with **Android Camera2**, **OpenGL ES 3.0** (`GL_TEXTURE_3D` LUTs & unified live/offline shaders), **multi-frame computational burst fusion**, and a tactile **Jetpack Compose** flagship UI.

</div>

---

## Screenshots

*Captured live on Redmi Note 11 Pro (`2201116TG` / `viva`) running Android 13 / HyperOS.*

<table>
  <tr>
    <td align="center" width="20%">
      <img src="docs/screenshots/viewfinder-auto-plus.jpg" width="180" alt="AUTO+ Viewfinder" />
      <br />
      <sub><b>AUTO+ Viewfinder</b><br/>Live RGB+Luma histogram, 5 lenses (<code>0.6x</code>–<code>Front</code>), IMU leveler</sub>
    </td>
    <td align="center" width="20%">
      <img src="docs/screenshots/pro-manual-dial.jpg" width="180" alt="Pro Rotary Dial" />
      <br />
      <sub><b>PRO Manual Dials</b><br/>Tactile rotary ISO/Shutter/MF/WB/EV control & crosshair</sub>
    </td>
    <td align="center" width="20%">
      <img src="docs/screenshots/colorist-presets.jpg" width="180" alt="Colorist Presets" />
      <br />
      <sub><b>Colorist & Presets</b><br/>14 film/cinema looks, Tune sliders & 3D LUT Colorist</sub>
    </td>
    <td align="center" width="20%">
      <img src="docs/screenshots/cinema-video-deck.jpg" width="180" alt="Cinema Video Deck" />
      <br />
      <sub><b>Cinema Video & Deck</b><br/><code>24p</code>/<code>1080p</code>/<code>4K</code>, 180° shutter rule, Audio VU dB meter</sub>
    </td>
    <td align="center" width="20%">
      <img src="docs/screenshots/hardware-diagnostics.jpg" width="180" alt="Sensor Hardware Diagnostics" />
      <br />
      <sub><b>Sensor Diagnostics</b><br/>Live HAL capability probe & physical camera ID inspection</sub>
    </td>
  </tr>
</table>

---

## Highlights

Camera 2.0 delivers **100% WYSIWYG parity** between the live viewfinder, Cinema Video recordings, and full-resolution photo exports by executing the exact same GLSL ES 3.00 fragment pipeline (`GlslShaders.SHARED_FRAGMENT_BODY`) across:

1. **Live Viewfinder (`ProCameraGLRenderer`)** — Real-time `SurfaceTexture` OES rendering with `64x48` FBO histogram readback.
2. **Cinema Video Encoder (`VideoRecorderBridge`)** — Secondary EGL window surface feeding `MediaRecorder` H.264/AAC directly with live filters, 3D LUTs, Log profile, and color wheels baked in at `24p` / `30p` / `60p` (`1080p` / `4K`).
3. **Full-Resolution Photo Exporter (`FullResOffscreenRenderer`)** — EGL14 pbuffer offscreen rendering (with seamless overlapping tiling for large sensors & a pure-Kotlin `CpuFallbackProcessor` for headless environments).

---

## Core Capabilities

### 8 Capture Modes (`CaptureMode`)
| Mode | Badge | Pipeline Behavior |
| :--- | :--- | :--- |
| **AUTO+** | `AI+` | 3-frame computational HDR burst alignment & ghost-rejecting fusion |
| **PRO** | `M` | Full manual Camera2 control: ISO, Shutter Speed, Kelvin WB (`2300K–8500K` + Tint), EV, Manual Focus, Flash |
| **VIDEO** | `CINE` | Cinema H.264/AAC recording, 180-degree shutter rule, `2.39:1` / `1.85:1` guides, Log profile, live `AudioRecord` dB VU meter |
| **NIGHT** | `NGT` | 6-frame handheld burst alignment and temporal shadow denoising |
| **LONG EXP** | `ND` | Configurable 4–10 frame **Light Trails** & **Silk ND** computational stacking |
| **PORTRAIT** | `PRT` | Adjustable optical bokeh simulation (`0%–100%`) |
| **AEB** | `HDR3` | 3-frame exposure bracketing (`±1 EV`, `±2 EV`, `±3 EV`) + Mertens-style exposure fusion |
| **RAW** | `DNG` | Simultaneous graded JPEG (`96%` EXIF) + 16-bit Bayer `DNG` capture (`DngCreator`) via `RAW_SENSOR` |

### Colorist Studio & Real-Time OpenGL ES 3.0 Engine
- **14 Built-in Grading Presets (`FilterCatalog`)**:
  - *Pro Neutral*: **Magic HDR+**, **Pure Pro**, **Hasselblad HN**
  - *Film*: **Portra 400**, **Velvia 50**, **Golden Hour**, **Matte 1978**, **Gold 200**, **Classic Chrome**
  - *Cinema*: **CineTeal**, **Anamorphic 2.39**
  - *Night & Mono*: **Leica Mono**, **Cyber Night**, **Tokyo 800T**
- **Adobe `.cube` 3D LUT Loader (`CubeLutParser`)**:
  - Supports external `.cube` files (`LUT_3D_SIZE` `2..65`, `DOMAIN_MIN`/`DOMAIN_MAX`) uploaded straight to GPU `GL_TEXTURE_3D` (plus trilinear interpolation in CPU fallback).
  - Includes 3 procedural cinema LUTs out of the box: **Kodak 2383 Print**, **ARRI LogC -> 709**, and **Neo-Noir Teal/Amber**.
- **Precision Color Grading & Optical Effects**:
  - **5-Band Tone Curve** (Black, Shadow, Mid, Highlight, White) & **3-Way Color Wheels** (Lift, Gamma, Gain RGB).
  - **14 Real-Time Tuners**: Edge-aware bilateral denoise, halo-damped multi-scale local contrast (`Magic Enhance` + `Clarity`), dark-channel-safe dehaze, shadow-protected chroma/luma recovery, luminance-gated unsharp sharpening, smart skin-protecting vibrance, warmth/tint, matte fade / black point, Log compression curve, film grain, warm halation, anamorphic streak flare, and vignette.
- **Custom Recipes & Memory Banks (`ProPresetStorage`)**: Save/apply unlimited `UserFilmRecipe` profiles and 3 instant `C1` / `C2` / `C3` hardware + color camera banks.

### Flagship Pro Viewfinder Tools & Non-Destructive Gallery
- **Monitoring Overlays**: Live **RGB+L / Parade / IRE Zone Histogram** with highlight & shadow clipping indicators, **Focus Peaking** (`Cyan` / `Amber` / `Red`), **Zebra** exposure stripes, **False Color** IRE exposure map, and **A/B Split View**.
- **Precision Optics & Mechanics**: Tactile rotary parameter dials (`ProRotaryDial`), **Split AE/AF** independent metering reticles, **A → B Focus Pull** rack focus automation, **Intervalometer** (`OFF / 2S / 5S / 10S / 30S` × `5 / 10 / 20 / ∞` shots), **MFSR Super-Resolution Zoom**, **2-Axis IMU Horizon Leveler** (`SensorOrientationManager`), composition grids (`3x3`, `Phi`, `1:1`, `+`), volume shutter, and selfie screen flash.
- **Gallery Studio (`GalleryStudioScreen`)**: Re-open any `DCIM/Camera 2.0` photo to re-grade presets, curves, wheels, and LUTs with **Undo / Redo**, native share, and MediaStore deletion.

---

## Multi-Lens & Hardware Compatibility

- **Automatic Lens Discovery (`CameraDeviceEnumerator`)**: Discovers and classifies `ULTRA_WIDE` (`0.6x`), `WIDE` (`1x`), lossless in-sensor `2x` crop, `TELEPHOTO`, `MACRO`, `FRONT`, and `EXTERNAL` cameras with focal-length deduplication.
- **Dedicated Xiaomi & MediaTek Tuning (`XiaomiCameraProfile`)**:
  - Protects `COLOR_CORRECTION_MODE` during AWB on MediaTek HALs (preventing pink/magenta matrix resets), enables `CONTROL_AE_ANTIBANDING_MODE_AUTO`, `TONEMAP_MODE_HIGH_QUALITY`, `SHADING_MODE`, `HOT_PIXEL_MODE`, `CONTROL_SCENE_MODE_DISABLED`, and pixel-binned `12MP` (`4000x3000`) / optional high-resolution `108MP` capture selection.

### Verified Device Profile: Redmi Note 11 Pro (`2201116TG` / `viva`)
| Camera ID | Sensor Role | Optics / Eq. Focal | HAL Level | Raw DNG | Handling in Camera 2.0 |
| :---: | :--- | :--- | :--- | :---: | :--- |
| **`0`** | Main Wide (`s5khm2sd` 108MP binned 12MP) | `6.04mm` · `25mm eq` · `f/1.9` | `FULL` | Yes | Discovered as `1x` + virtual `2x` crop |
| **`1`** | Front (`hi1634q` 16MP binned) | `3.50mm` · `26mm eq` | `FULL` | Yes | Discovered as `Front` + screen flash |
| **`2`** | Ultra-Wide (`ov8856` 8MP) | `1.65mm` · `14mm eq` | `FULL` | Yes | Probed & discovered as `0.6x` |
| **`3`** | Macro (`gc02m1` 2MP) | `2.02mm` · `25mm eq` | `LIMITED` | Yes | Probed & discovered as `Macro` |
| **`4`** | Depth Helper (`ov02b1b` 2MP) | `2.00mm` · Fixed | `LIMITED` | — | Automatically filtered out |

---

## Architecture Overview

```mermaid
flowchart LR
    UI["Jetpack Compose UI<br/>CameraScreen · ProFlagshipPanels<br/>ColoristPanel · GalleryStudioScreen"] --> VM["CameraViewModel<br/>CameraUiState · ProPresetStorage"]
    VM --> CAM["Camera2 Hardware Layer<br/>Camera2Controller · CameraDeviceEnumerator<br/>XiaomiCameraProfile · CoordinateMapper<br/>AudioLevelMeter · SensorOrientationManager"]
    CAM -->|SurfaceTexture OES| GL["OpenGL ES 3.0 Viewfinder<br/>ProCameraGLRenderer · GlShaderProgram<br/>GlslShaders · CubeLutParser (GL_TEXTURE_3D)"]
    GL -->|Live EGL Secondary Surface| REC["Cinema Video<br/>VideoRecorderBridge (H.264/AAC)"]
    CAM -->|Burst / RAW / Single Frames| COMP["Computational & Export Pipeline<br/>MultiFrameProcessor (BurstFusionEngine)<br/>FullResOffscreenRenderer · MediaStoreSaver"]
    GL -.->|64x48 FBO Readback| VM
    COMP -->|JPEG + EXIF + DNG| MS["MediaStore (DCIM/Camera 2.0)"]
```

### Package Structure
```text
app/src/
├── main/
│   ├── AndroidManifest.xml
│   └── java/com/camera20/pro/
│       ├── MainActivity.kt
│       ├── domain/model/          # ProSettings, CaptureModels, CameraCapabilities, FilterPreset
│       ├── camera/                # Camera2Controller, CameraDeviceEnumerator, XiaomiCameraProfile,
│       │                          # CoordinateMapper, SensorOrientationManager, AudioLevelMeter
│       ├── graphics/              # GlslShaders, GlShaderProgram, ProCameraGLRenderer, ProCameraGLSurfaceView,
│       │                          # CubeLutParser, FullResOffscreenRenderer, MultiFrameProcessor,
│       │                          # VideoRecorderBridge, MediaStoreSaver
│       └── ui/
│           ├── state/             # CameraViewModel, CameraUiState, ProPresetStorage
│           ├── screens/           # Camera20App, CameraScreen, GalleryStudioScreen
│           ├── components/        # ProFlagshipPanels, ColoristPanel, FilterAndTuneBar, ProRotaryDial,
│           │                      # HistogramView, ViewfinderOverlays, ThumbnailLoader
│           └── theme/             # Material 3 dark cinema theme
└── test/java/com/camera20/pro/
    ├── camera/CoordinateMapperAndFormatterTest.kt
    ├── graphics/ComputationalGraphicsTest.kt
    └── ui/CameraUiPolicyAndDialTest.kt
```

---

## Tech Stack & Requirements

| Component | Version / Spec |
| :--- | :--- |
| **Language** | Kotlin (`org.jetbrains.kotlin.plugin.compose` `2.3.20`) |
| **UI Framework** | Jetpack Compose (BOM `2025.02.00`), Material 3, Material Icons Extended |
| **Build System** | Gradle `9.5.0`, Android Gradle Plugin `9.3.1`, Java 17 |
| **Android SDK** | `minSdk = 26` (Android 8.0 Oreo), `compileSdk = 36`, `targetSdk = 36` |
| **Camera & Graphics** | Android Camera2 API, OpenGL ES 3.0 (`GL_TEXTURE_3D`), `MediaRecorder`, `DngCreator`, `ExifInterface` |
| **Testing** | JUnit 4 (`4.13.2`), `kotlinx-coroutines-test` (`1.9.0`) |

### Runtime Permissions
- `CAMERA` — Camera2 sensor access and live viewfinder streaming
- `RECORD_AUDIO` — Cinema Video microphone capture and live `AudioLevelMeter` dB monitoring
- `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` (or `READ_EXTERNAL_STORAGE` ≤ API 32, `WRITE_EXTERNAL_STORAGE` ≤ API 28) — `DCIM/Camera 2.0` gallery access

---

## Getting Started

### Prerequisites
- **JDK 17+** (tested with OpenJDK 21 targeting Java 17 bytecode)
- **Android SDK** with Platform API 36 installed
- A physical Android device with Camera2 (`FULL` or `LEVEL_3` recommended for full manual exposure & `RAW_SENSOR` DNG support)

### Build, Test & Install
```bash
git clone https://github.com/canmertdogan/Camera-2.git
cd Camera-2

# Run all 37 JVM unit tests
./gradlew testDebugUnitTest --console=plain

# Build debug APK
./gradlew assembleDebug --console=plain

# Install onto connected ADB device
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Verification Suite
All pure-Kotlin math, burst alignment, AEB exposure fusion, 3D `.cube` LUT parsing, telemetry formatting, coordinate mapping, mode transition policies, and rotary dial kinematics are covered by **37 JVM unit tests**:
- [`CoordinateMapperAndFormatterTest.kt`](app/src/test/java/com/camera20/pro/camera/CoordinateMapperAndFormatterTest.kt) — 14 tests
- [`ComputationalGraphicsTest.kt`](app/src/test/java/com/camera20/pro/graphics/ComputationalGraphicsTest.kt) — 16 tests
- [`CameraUiPolicyAndDialTest.kt`](app/src/test/java/com/camera20/pro/ui/CameraUiPolicyAndDialTest.kt) — 7 tests

---

## Contributing

Contributions, device-specific Camera2 HAL profiles, `.cube` LUT presets, and shader optimizations are welcome!

1. Fork the repository and create a feature branch (`git checkout -b feature/device-profile`).
2. Keep shared OpenGL ES 3.00 shaders compliant on strict mobile GPUs (e.g., ARM Mali — avoid reserved GLSL keywords like `active`) and mirror tone changes in `CpuFallbackProcessor`.
3. Verify changes with `./gradlew assembleDebug testDebugUnitTest`.
4. Open a Pull Request describing your changes and tested device hardware.

---

## License

Released under the [MIT License](LICENSE).
