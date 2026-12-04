---
name: geotag-eink
description: >-
  Integrate GeoTag ZA25GM2D / QYEG0270 BWR e-ink over BLE GATT (unlock, encode
  176x264 dual-plane frame, BEGIN/DATA/COMMIT upload). Use when building apps
  that scan GeoTag devices, drive 0xFF70 e-ink service, or encode black/white/red
  frames for this panel.
---

# GeoTag QYEG0270 E-ink BLE Integration

## When to use

Customer or demo app needs to talk to GeoTag e-ink tags named `GeoTag*`.

## Hard facts

- Panel: **QYEG0270**, **176×264**, BWR (no yellow)
- Frame: **11616** bytes = BW plane 5808 + red plane 5808 (1bpp each)
- Encode: row-major, MSB=left, **horizontal mirror** (`WIDTH-1-x`)
- Logical pixels: `0` black, `1` white, `2` red
- Flow: **Unlock → BEGIN → DATA (contiguous offsets) → COMMIT → wait status 0x13**
- PIN: `686868`
- UUIDs: unlock `ff30`, service `ff70`, session `ff71`, data `ff72`

## Prefer SDK classes in this repo

Use existing types instead of reinventing:

- `com.komyo.ble_eink.eink.GeoTagEink` — encode + `EinkHostClient`
- `com.komyo.ble_eink.ble.AndroidGattTransport` — reference GATT
- `com.komyo.ble_eink.ble.GeoTagBleScanner` — scan `GeoTag` prefix

Inject `GeoTagEink.GattTransport` if the host already has a BLE stack.

## Do / Don't

- **Do** request MTU ≥ 128; DATA payload ≤ 123 (2B offset + payload)
- **Do** keep DATA `offset` strictly contiguous from 0
- **Do** poll SESSION status; treat `0xFF` as error
- **Don't** use old 200×300 / 15000B / BWRY 2bpp encoder
- **Don't** assume COMMIT requires a separate REFRESH (firmware auto-refreshes)

## Minimal sequence

```text
write FF30 PIN(6 ASCII digits) → read FF30 == 01
write FF71 BEGIN + lengthLE(11616)
poll FF71 until 0x11
loop write FF72 offsetLE + chunk
write FF71 COMMIT
poll FF71 until 0x13 (allow missing 0x12)
```

## Docs

See `docs/CUSTOMER_INTEGRATION.md` for customer packaging (SDK vs Skill).
