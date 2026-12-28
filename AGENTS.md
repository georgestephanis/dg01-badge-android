# AGENTS.md — Guide for AI Coding Agents

This file documents the architecture, build/test workflow, protocol invariants, and safety/privacy guardrails for **DG01 Badge Studio** (`com.dg01.badge`).

## 1. Project Overview & Tech Stack

- **Target hardware:** Youjie **DG01** (`CCC6865`, 360×360) and **BG02** (`LJ733_MB_V1.5`, 240×240) JieLi AC707N/AC7076A BLE LCD badges running stock **SuperBand / FitPro** firmware.
- **Stack:** Native Android, Kotlin `2.1.20`, Jetpack Compose + Material 3, Coroutines/Flows, Gradle `8.13`, AGP `8.10.1`, `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`.
- **No NDK / native `.so` dependencies:** ETC2 RGB8 compression and RU50 container packaging are implemented in pure Kotlin (`Etc2Encoder.kt`, `Ru50Encoder.kt`). Keep the build pure Kotlin/JVM unless a native library is strictly necessary.

## 2. Repository Map

| Path | Responsibility |
|---|---|
| `app/src/main/java/com/dg01/badge/protocol/GattUuids.kt` | UUID constants for DG01 NUS (`7e40…`), FitPro APK NUS (`6e40…`), SIG DIS (`0x180A`), Battery (`0x180F`), and JieLi vendor services (`0x3802`, `0xAA00`, `0xAE00`). |
| `app/src/main/java/com/dg01/badge/protocol/Dg01Protocol.kt` | Pure JVM wire encoders/decoders (`0xCD` / `0xDC`), `CdNotifyAssembler`, `PreflightUpload2`, `parseDialClockInfo`, `dial31` & `file34` framing. **Must stay Android-free** so fast JUnit tests run on the JVM without Robolectric. |
| `app/src/main/java/com/dg01/badge/imaging/AviEncoder.kt` | Pure-Kotlin RIFF/AVI `MJPG` container builder with `idx1` index. **Must stay Android-free.** |
| `app/src/main/java/com/dg01/badge/imaging/AnimationProcessor.kt` | Procedural cyber loop generator, GIF (`Movie`) & video (`MediaMetadataRetriever`) frame extraction, and storage-budgeted MJPEG AVI encoding. |
| `app/src/main/java/com/dg01/badge/imaging/Etc2Encoder.kt` | Khronos-compliant ETC2 RGB8 (Individual + Differential modes) block encoder + reference decoder for round-trip PSNR testing. **Must stay Android-free.** |
| `app/src/main/java/com/dg01/badge/imaging/Ru50Encoder.kt` | JieLi RU50 container builder, vendor CRC-16/XMODEM table, and RGB565 LE/BE encoders. **Must stay Android-free.** |
| `app/src/main/java/com/dg01/badge/imaging/BadgeImageProcessor.kt` | Android `Bitmap` loading, circular crop/pan/zoom, built-in cyber name badge renderer, and encoding dispatch. |
| `app/src/main/java/com/dg01/badge/ble/Dg01BleModels.kt` | Data classes and enums for scan results, DIS/battery snapshot, `UploadOptions`, `UploadProgress`, and `ProtocolLogEntry`. |
| `app/src/main/java/com/dg01/badge/ble/Dg01BleManager.kt` | Android `BluetoothLeScanner` + `BluetoothGatt` client, coroutine mutex serialization, notify channel, and upload state machine. |
| `app/src/main/java/com/dg01/badge/ui/` | Compose Material 3 theme (`Theme.kt`), `BadgeViewModel.kt`, and 4-tab UI (`Screens.kt`). |
| `app/src/test/java/com/dg01/badge/` | JVM unit tests for protocol wire parity (`Dg01ProtocolTest.kt`) and RU50/ETC2/CRC16 parity (`Ru50Etc2EncoderTest.kt`). |
| `docs/PROTOCOL.md` | Wire protocol specification and ACK/error reference. |
| `docs/RU50_FORMAT.md` | Binary specification of the RU50 container and ETC2 payload. |

## 3. Build, Test, and On-Device Verification Commands

```bash
# Always run JVM unit tests + debug APK build after code changes:
./gradlew testDebugUnitTest assembleDebug

# Install onto a connected Android device via ADB:
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.dg01.badge/.MainActivity

# Stream live BLE protocol TX/RX logs from the app:
adb logcat -s DG01Badge:I
```

- Set `JAVA_HOME` to JDK 17 or 21 if your system default Java is newer/unconfigured.
- Never commit `local.properties` (it is gitignored and holds machine-specific `sdk.dir`).

## 4. Critical Protocol & Hardware Invariants (Do Not Break!)

1. **Dual-mode `TRANSPORT_LE` is mandatory:** JieLi AC707N/AC7076A badges are Bluetooth Classic + LE dual-mode. Always pass `BluetoothDevice.TRANSPORT_LE` to `connectGatt(...)`; omitting it causes connection failures or Classic BR/EDR fallback on Android.
2. **Serialize all `BluetoothGatt` operations:** Android silently drops overlapping GATT reads, writes, descriptor writes, or MTU requests. All GATT calls in `Dg01BleManager` must go through `gattOpMutex` with a single-flight `CompletableDeferred` + timeout.
3. **API 33+ vs API 26–32 GATT compatibility:** Keep both the `TIRAMISU` (API 33+) and legacy `BluetoothGattCallback` / `writeCharacteristic` / `writeDescriptor` paths intact.
4. **Never hardcode 360×360 or 200-byte chunks:** Different hardware variants share the `7e40…` protocol — e.g., DG01 is `360×360` while BG02 (`LJ733_MB_V1.5`) is `240×240` with `config = 0x07` (`(config >> 1) & 1 == 1` → **120-byte chunks**). Always query `cmd 32/2` (`buildGetDialClockInfo()`) after connecting and let `DialClockInfo` drive defaults.
5. **DG01 vs APK UART UUIDs:** Hardware exposes `7e400001/02/03`, while stock FitPro APKs reference `6e400001/02/03`. Always probe `7e40…` first and fall back to `6e40…`.
6. **RU50 reserved zero region starts at `0x50`, NOT `0x14`:** In upstream `ru50_convert.py`, `HEADER_RESERVED_OFF = 0x14` is a uint32-pointer offset (`0x14 * 4 = 0x50`) mistakenly treated as a byte offset, which zeros out `0x14..0x4F` (wiping width, height, flags, CRCs, and payload length). Our `Ru50Encoder.kt` preserves `0x00..0x4F` and keeps `0x50..0x44F` (`0x400` bytes) zeroed before `PAYLOAD_OFFSET = 0x450`. Do not reintroduce that bug.
7. **ETC2 pixel order & Differential bounds:** ETC2 4×4 blocks use **column-major** pixel indexing (`p = x * 4 + y`), **big-endian** 64-bit words, and in Differential mode `base + delta` **must** stay within `[0, 31]` for R, G, and B (overflowing triggers ETC2 T/H/Planar decoding).
8. **BG02 (`LJ733_MB_V1.5` / `V35922`) uses JPEG & MJPEG AVI — NOT RU50:** On `V35922`, send `[fileLen BE 4] + rawBytes` where `rawBytes` is a baseline JPEG (`≤ 38 KiB`, `mediaType = 0x02`) or an MJPEG AVI (`mediaType = 0x01`), preceded by `cmd 32/3` dynamic stream token query, `5000`-byte chunks (`maxStreamChunkSize` from `cmd 32/2` bytes `30..31`) with **32-bit** BE chunk checksums, `0xDC` notify ACKs back to the badge for each `0xCD` status packet, and a 4-byte BE sum-only finish frame (`cmd 31/3`).
9. **Edge-to-edge UI insets (Android 15+/17):** Keep `Modifier.statusBarsPadding()` on top headers so titles do not collide with the system status bar.

## 5. Security, Secrets & Privacy Rules

- **Never commit** personal device identifiers (Bluetooth MAC addresses from live scans, ADB device serial numbers, user emails/handles), signing keystores (`*.jks`, `*.keystore`), `local.properties`, or API tokens.
- Keep `Dg01ProtocolTest.kt` and `Ru50Etc2EncoderTest.kt` using synthetic or upstream-public test vectors only.
- Do not add network permissions (`INTERNET`) or analytics/telemetry SDKs — this app is strictly local, offline, and privacy-first.
