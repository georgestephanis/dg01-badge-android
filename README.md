# DG01 Badge Studio (Android)

**[Try the Interactive GitHub Pages Demo →](https://georgestephanis.github.io/dg01-badge-android/)** *(live round-badge simulator with animated Pocketwatch Gears, Cyber Badge, Photo cropper, real JPEG / MJPEG AVI export, BLE protocol frame inspector, and optional Web Bluetooth live test in Chrome/Edge)*

Open-source native Android replacement companion app (Kotlin + Jetpack Compose + Material 3) for **Youjie DG01 (`CCC6865`)** and **BG02 (`LJ733`)** smart round LCD badges running stock **SuperBand / FitPro** firmware — no proprietary cloud-tethered companion app required.

> **Hardware note:** This app targets JieLi AC707N/AC7076A badges exposing the SuperBand/FitPro UART GATT service (`7e400001-…` or `6e400001-…`), such as the **DG01** (360×360) and **BG02 / LJ733_MB_V1.5** (240×240). Visually similar **E87 / E92 / L8** badges running **ZRun** firmware (`0xFD00`) use a different protocol.

## Supported Hardware

| Variant | BLE Name(s) | Panel | Media Protocol | Status |
|---|---|---|---|---|
| **BG02 (`LJ733_MB_V1.5`, FW `V35922`)** | `BG02` | 240 × 240 IPS | **JPEG (`0x02`) + MJPEG AVI (`0x01`)**, 5,000 B chunks | **Hardware-verified end-to-end** (connect, DIS, battery, storage, dial-dims, sync-time, find-me, image display) |
| **Youjie DG01 (`LJ733_MB_V1.1`)** | `DG01`, `CCC6865` | 360 × 360 IPS | `dial31` / `file34` + RU50 (ETC2) / RGB565 / BG02 media | Protocol-aligned with `DynamicDevices/lcd-badge-ble` |

## Features

- **BLE Scanner & LE Connection (`TRANSPORT_LE`):** Automatically highlights `DG01`, `BG02`, `CCC6865`, `7e40…` NUS advertisements, and manufacturer company ID `0xAA01`, with a toggle to show all nearby BLE devices.
- **Auto-detecting UART Stack:** Prefers DG01/BG02 hardware NUS (`7e400001` / `7e400002` / `7e400003`) with automatic fallback to FitPro APK NUS (`6e400001` / `6e400002` / `6e400003`).
- **Badge Dashboard:**
  - Live **Battery Service (`0x180F` / `0x2A19`)** read & notify (handles multi-octet OEM battery payloads).
  - Full **Device Information Service (`0x180A`)** decoding (Manufacturer, Model, Hardware/Firmware/Software rev, Serial, PnP ID).
  - **Dial Geometry (`cmd 32/2`) & Free Flash Storage (`cmd 32/4`)** reader — auto-detects screen resolution, max chunk size (`5000 B` on BG02), and available flash storage in KiB.
  - **Sync Time (`cmd 18/1`)** and **Find Badge (`cmd 18/11`)**.
- **Image & Animation Studio (Pure Kotlin — zero NDK):**
  - **Still Images:** Built-in **Name Badge** generator, **Photo/Image** importer (fill/fit/zoom/pan + live circular preview), **Solid Color** test generator, and **Raw `.bin`** uploader.
  - **Animations (MJPEG AVI):** Built-in looping **Cyber Animations** (*Spinning Ring*, *Pulse Halo*, *Rainbow Ring*) plus **Animated GIF** and **Video (`MP4`/`WebM`/`MOV`)** import with configurable FPS & clip length, live animated bezel preview, and automatic storage-budget JPEG compression.
  - **Encoders:** **BG02 JPEG** (≤ 38 KiB baseline JPEG + 4B BE length), **BG02 MJPEG AVI** (`RIFF`/`AVI ` `MJPG` with `idx1` index), **JieLi RU50** (ETC2 RGB8 + CRC-16/XMODEM), and raw **RGB565 LE/BE**.
  - **Fast MTU Transfers:** Uses negotiated MTU (up to 487 B/write) with optional 20-byte safe fragmentation toggle and full protocol tuning controls.
- **Live Protocol Console:** Monospace TX/RX/ACK hex trace, one-tap clipboard export, `adb logcat -s DG01Badge` mirroring, and diagnostic probes (`cmd 26` keys, `cmd 32/1`, `cmd 35/1`, `cmd 31/2` start probe).

## Architecture

```
app/src/main/java/com/dg01/badge/
├── MainActivity.kt               # Entry point & runtime BLE permission handling (API 26–36+)
├── protocol/
│   ├── GattUuids.kt              # DG01 (7e40), FitPro APK (6e40), SIG DIS/BAS, JieLi vendor UUIDs
│   └── Dg01Protocol.kt           # 0xCD / 0xDC framing, CdNotifyAssembler, cmd 18/26/31/32/34/35 parsers
├── imaging/
│   ├── AviEncoder.kt             # Pure-Kotlin RIFF/AVI MJPEG container builder with idx1 index
│   ├── AnimationProcessor.kt     # GIF, video (MediaMetadataRetriever), & procedural cyber loops
│   ├── Etc2Encoder.kt            # Pure-Kotlin Khronos ETC2 RGB8 block encoder & reference decoder
│   ├── Ru50Encoder.kt            # JieLi RU50 container + vendor CRC-16/XMODEM + RGB565 encoder
│   └── BadgeImageProcessor.kt    # Android Bitmap cropping, circular masking, JPEG & cyber badge renderer
├── ble/
│   ├── Dg01BleModels.kt          # UI/protocol state models & UploadOptions
│   └── Dg01BleManager.kt         # Serialized BluetoothGatt client & upload state machine
└── ui/
    ├── Theme.kt                  # Material 3 dark OLED/cyber color scheme
    ├── BadgeViewModel.kt         # StateFlow coordination & background image encoding
    └── Screens.kt                # Connect, Badge, Studio, and Console Compose tabs
```

## Documentation

- [`AGENTS.md`](AGENTS.md) — Guide for AI coding agents & contributors (invariants, build/test commands, debugging via `adb`, privacy rules).
- [`docs/PROTOCOL.md`](docs/PROTOCOL.md) — Wire-level DG01/BG02 BLE GATT map, `0xCD`/`0xDC` framing, and upload state machine reference.
- [`docs/RU50_FORMAT.md`](docs/RU50_FORMAT.md) — JieLi RU50 container binary layout, CRC-16/XMODEM table, and ETC2 RGB8 block packing details.

## Building & Installing

### Prerequisites
- **JDK 17 or 21** (e.g. Homebrew `openjdk@21` on macOS)
- **Android SDK** with `platforms;android-36` and `build-tools;35.0.0` (or `36.0.0`)

### Build, Test & Sideload

```bash
# Point Gradle at your local Android SDK (or create local.properties with sdk.dir=...)
export ANDROID_HOME="$HOME/Library/Android/sdk"   # Linux: $HOME/Android/Sdk

# Run protocol + RU50/ETC2 unit tests and build debug APK
./gradlew testDebugUnitTest assembleDebug

# Install onto a USB-connected Android device
"$ANDROID_HOME/platform-tools/adb" install -r app/build/outputs/apk/debug/app-debug.apk

# Watch live BLE TX/RX packet logs over USB
"$ANDROID_HOME/platform-tools/adb" logcat -s DG01Badge:I
```

## Hardware Testing Tips

1. **Disconnect SuperBand first** (or disable Bluetooth on any other phone paired with the badge) — the badge accepts only one active BLE connection at a time.
2. Connect on the **Connect** tab; the app automatically reads DIS, Battery, and `cmd 32/2` dial geometry (resolution & chunk size).
3. Verify two-way UART communication with **Find Badge** and **Sync Time** on the **Badge** tab.
4. On the **Studio** tab, test **RU50 (ETC2)** with `Dial 31` + `Upload-2` preflight first. If your firmware variant requires different handshake flags, use **Protocol & Transfer Tuning** or run **Start Probe 31/2** in the **Console** tab.

## Credits & References

- **[DynamicDevices/lcd-badge-ble](https://github.com/DynamicDevices/lcd-badge-ble)** — Reverse-engineering notes (`PROTOCOL.md`), Rust `dg01-ble` CLI, `ru50_convert.py`, and PR #4 (`yyano`, BG02 `V35922` JPEG upload profile).
- **[usokawa/web-badge-studio](https://github.com/usokawa/web-badge-studio)** — Web Bluetooth studio documenting the BG02/SuperBand transfer token (`cmd 32/3`), free storage query (`cmd 32/4`), MJPEG AVI (`0x01`) animation format, and fast MTU streaming.
- **[ElectronicCats/jieli-ble-badge-research](https://github.com/ElectronicCats/jieli-ble-badge-research)** — JieLi AC707N/BR35 hardware documentation (including `BG02 / LJ733_MB_V1.5`), RCSP/OTA tooling, and open firmware research.

## License

MIT — see [`LICENSE`](LICENSE).
