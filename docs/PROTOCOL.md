# DG01 / BG02 SuperBand BLE Protocol Reference

This document summarizes the wire protocol implemented in [`Dg01Protocol.kt`](../app/src/main/java/com/dg01/badge/protocol/Dg01Protocol.kt) and [`Dg01BleManager.kt`](../app/src/main/java/com/dg01/badge/ble/Dg01BleManager.kt), derived from `DynamicDevices/lcd-badge-ble` and verified against live **BG02 (`LJ733_MB_V1.5`, FW `V35922`)** hardware.

## 1. Advertising & GATT Service Map

- **Advertised names:** `DG01`, `BG02`, `CCC6865` (sometimes with trailing `\x00` bytes — strip non-printable ASCII).
- **Manufacturer Specific Data:** Company ID `0xAA01` (first 6 bytes typically echo the peripheral's public BD_ADDR).
- **Single-link constraint:** The badge accepts only one active BLE connection. Disconnect any stock companion app (SuperBand/FitPro) before connecting.

### GATT Services Observed on Hardware

| Service UUID | Role | Characteristics |
|---|---|---|
| `7e400001-b5a3-f393-e0a9-e50e24dcca9d` | **DG01/BG02 NUS (Primary UART)** | `7e400002…` (TX write), `7e400003…` (RX notify, CCCD), `7e400004…` (alt notify) |
| `6e400001-b5a3-f393-e0a9-e50e24dcca9d` | FitPro APK NUS (Fallback) | `6e400002…` (TX write), `6e400003…` (RX notify) |
| `0x180A` | Device Information Service (SIG) | `2A29` Manufacturer, `2A24` Model, `2A25` Serial, `2A26` FW, `2A27` HW, `2A28` SW, `2A23` System ID, `2A50` PnP ID |
| `0x180F` | Battery Service (SIG) | `2A19` Battery Level (first byte `0..100`%; badge may append trailing `0x00` padding byte) |
| `0xAE00` | JieLi RCSP Service | `AE01` write, `AE02` notify (used for firmware OTA, not SuperBand dial upload) |
| `0x3802`, `0xAA00`, `0xFEE7`, `0x180D` | Vendor / SDK template services | Present in GATT table; unused by standard UART flow |

## 2. Binary Framing (`0xCD` & `0xDC`)

### Standard `0xCD` Frame (`getProtocol`)

For command `cmd`, sub-key `sub`, and payload `P` of length `L`:

| Offset | Size | Value |
|---|---|---|
| `0` | 1 | `0xCD` |
| `1..2` | 2 | Big-endian `u16`: `5 + L` (total packet length minus 3) |
| `3` | 1 | `cmd` |
| `4` | 1 | `0x01` (fixed key count/version) |
| `5` | 1 | `sub` (sub-key) |
| `6..7` | 2 | Big-endian `u16`: `L` |
| `8..` | `L` | Payload bytes |

- **No-value frame (`getNoValueProtocol`):** 8 bytes: `CD 00 05 <cmd> 01 <subKey> 00 00`.
- **Switch frame (`switchProtocol`):** 9 bytes: `CD 00 06 <cmd> 01 <subKey> 00 01 <val>`.
- **Multi-packet notifications:** Long `0xCD` responses may arrive split across multiple BLE notifications; `CdNotifyAssembler` buffers until `3 + u16_be(buf[1..2])` bytes are collected.

### Short `0xDC` Frame

8-byte fixed ACK/control frames: `DC 00 05 <cmd> <subKey> <t0> <t1> <t2>`. Not merged into the `0xCD` reassembler.

## 3. Core Commands

| Command | Frame | Notes |
|---|---|---|
| **Sync Time** | `cmd=18 (0x12)`, `sub=1`, 4-byte BE bitfield | `(sec & 0x3F) \| ((year-2000) << 26) \| (month << 22) \| (day << 17) \| (hour << 12) \| (min << 6)` |
| **Find Badge** | `CD 00 06 12 01 0B 00 01 01` | Flashes/alerts the badge; replies `DC 00 05 12 0B …` |
| **Query Info Key** | `getNoValueProtocol(26, key)` | Keys: `1`=profile, `10`=classic BT addr, `12`=device info, `16`=HW rev, `20`=model/MAC |
| **Dial Clock Info** | `getNoValueProtocol(32, 2)` | Reply `0xCD` payload: `screenType(1)`, `grade(1)`, `width(BE2)`, `height(BE2)`, `lenMch(1)+mch`, `lenMain(1)+main`, `config(1)` |
| **Dial Status Poll** | `getNoValueProtocol(32, 1)` | Status poll during `dial31` uploads |
| **File Status Poll** | `getNoValueProtocol(35, 1)` | Status poll during `file34` uploads |

### Chunk Size Rule (`config` byte)

From FitPro `WatchThemeTools`:
```kotlin
val chunkSize = if (((configByte ushr 1) and 1) == 1) 120 else 200
```
For example, BG02 (`LJ733`) returns `config = 0x07` → `120 B` chunks.

## 4. Watchface / Image Upload State Machine (`dial31` & `file34`)

1. **Optional Preflight (`upload-2` capture sequence):**
   Time sync → Language (`18/21=1`) → Realtime step (`21/6=1`) → Dial info (`32/2`) → DC #1 & #2 → Classic BT key (`18/10=1`) → 15× `32/3` → DC #3 → 3-fragment weather burst (`18/32`).
2. **Start Handshake:**
   - `dial31` minimal (`cmd 31/2`): `[fontPos, custom, R, G, B]` (5 bytes)
   - `dial31` extended (`cmd 31/2`): `[fontPos, custom, mid4(4), R, G, B, fileLen(BE4), 0, 0, 0, 0]` (17 bytes; capture `mid4 = 15 A2 00 08`)
   - `file34` (`cmd 34/2`): `[fileLen(BE4), byteSum(BE4)]`
   - Wait for ACK status `1000` (or `0xDC` start ACK / `0xCD 0x15/0x0C` start banner).
3. **Chunk Loop (`seq = 1, 2, …`):**
   - Payload: `[seq(BE2)] + chunkBytes + [u16_be(sum(seqBytes + chunkBytes))]` wrapped in `cmd 31/1` (or `cmd 34/1`).
   - Fragmented into 20-byte GATT writes with 3 ms spacing by default (matching FitPro `CommandPool` upload speed), or full-MTU writes when disabled.
   - Wait for ACK status `1000 + seq` (or `0xDC cmd=0 sub=seq`).
4. **Finish Handshake:**
   - `dial31` (`cmd 31/3`): 4-byte BE sum of all payload bytes (default, iOS sysdiagnose capture) or 8-byte `[len(BE4), sum(BE4)]` (legacy APK toggle).
   - `file34` (`cmd 34/3`): empty `getNoValueProtocol(34, 3)`.
   - Wait for ACK status `2` (success).

### Fatal Device Status Codes (`< 1000`)

| Code | Meaning |
|---|---|
| `1` | Check / verification failed (`ERROR_CHECK`) |
| `2` | **Success** (finish confirmed) |
| `3` | Battery too low (`ERROR_BATTERY_LOW`) |
| `4` | Device is charging (`ERROR_CHARGE_BATTERY`) |
| `5` | Out of memory (`ERROR_OUT_OF_MEMORY`) |
| `7` | Not ready / unknown error (`ERROR_UNKNOWN`) |
