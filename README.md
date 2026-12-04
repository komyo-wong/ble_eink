# GeoTag E-ink Demo (QYEG0270)

Android demo for GeoTag BLE e-ink tags: scan → unlock → edit (draw / image / templates) → upload.

GeoTag 蓝牙墨水屏 Android 演示工程：扫描 → 解锁 → 编辑（手绘 / 图片 / 模板）→ 传屏。

## For Customers / 客户使用

1. **Install demo** — install the signed APK in [`release/`](release/).
2. **Language** — tap **中/EN** in the app to switch Chinese / English.
3. **Integrate your app** — see [`docs/CUSTOMER_INTEGRATION.md`](docs/CUSTOMER_INTEGRATION.md) and copy [`samples/GeoTagEinkHostExample.java`](samples/GeoTagEinkHostExample.java).

## Requirements / 环境

- Android Studio (AGP 9.x) / JDK 11+
- Phone with BLE, Android 9+ (API 28+)
- GeoTag device with QYEG0270 panel firmware

## Build / 编译

```bash
gradlew.bat assembleRelease
```

Signed APK: `app/build/outputs/apk/release/app-release.apk`

## Project Layout / 目录

| Path | Role |
|------|------|
| `app/` | Demo application |
| `samples/` | Standalone host sample for integrators |
| `docs/` | Integration guide |
| `release/` | Optional prebuilt APK (or use GitHub Releases) |
| `keystore/` | Local signing only — `*.jks` / passwords are gitignored |
