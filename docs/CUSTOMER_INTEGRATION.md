# GeoTag QYEG0270 E-ink — Integration Guide

Bilingual guide for integrating the GeoTag e-ink tag into your own application.

中英对照：如何在自有应用中对接 GeoTag 墨水屏。

---

## 1. Package Contents / 交付内容

| Item | Description |
|------|-------------|
| This Android project | Full demo source (scan / unlock / edit / upload) |
| `release/*.apk` | Signed demo APK — install and try on a phone |
| `samples/GeoTagEinkHostExample.java` | Copy-paste host sample (encode + upload sequence) |
| This document | Protocol & integration notes |

---

## 2. Quick Start (Demo App) / 快速体验 Demo

1. Install the signed APK from `release/` (or build with Android Studio).
2. Grant Bluetooth permission → tap **Scan GeoTag**.
3. Connect a device → **Unlock** (default PIN `686868`) → edit / upload.
4. Switch language with the **中/EN** button on the top-right.

安装 `release/` 下签名包，允许蓝牙权限后扫描连接；右上角 **中/EN** 可切换界面语言。

Default PIN / 默认解锁码：`686868`

---

## 3. Panel & Protocol / 面板与协议

| | |
|--|--|
| Panel | QYEG0270 Hor |
| Resolution | 176 × 264 |
| Colors | Black / White / Red |
| Frame size | **11616** bytes (dual 1bpp planes: BW 5808 + Red 5808) |
| Mirror | Horizontal on encode (`x → WIDTH-1-x`) |

### GATT

| UUID (short) | Role |
|--------------|------|
| `0xFF30` | Unlock — write 6 ASCII digits, read `0x01` = OK |
| `0xFF70` | E-ink service |
| `0xFF71` | Session — write 4-byte CMD, read 1-byte status |
| `0xFF72` | Data — write `offset_u16_le + payload` (payload ≤ 123) |

### Sequence / 时序

```
Unlock → BEGIN(11616) → DATA (offsets 0, contiguous) → COMMIT → wait status 0x13
```

Recommend MTU ≥ 128. After COMMIT the firmware refreshes automatically.

建议协商 MTU ≥ 128。COMMIT 后固件自动刷屏，轮询状态 `0x13` 即可。

---

## 4. Integrate into Your App / 接入自有应用

Prefer copying `samples/GeoTagEinkHostExample.java` and implementing `GattTransport` with your BLE stack:

建议直接拷贝示例文件，用自有 BLE 栈实现 `GattTransport`：

- **Android** — `BluetoothGatt` (see `AndroidGattTransport` in this project)
- **iOS** — CoreBluetooth
- **Web** — Web Bluetooth (browser / HTTPS limits; often unavailable on iOS Safari)
- **Other** — any GATT client

Minimal calls:

```java
Client client = new Client(yourGattTransport);
client.unlock("686868");
client.uploadAndWaitRefresh(GeoTagEinkHostExample.makeThreeColorBars());
```

Acceptance test / 验收：upload three-color bars — left black, center white, right red (if mirrored wrong, check horizontal flip in encoder).

---

## 5. Build Signed APK / 自行编译签名包

```bash
# Windows (Android Studio JBR)
gradlew.bat assembleRelease
```

Output: `app/build/outputs/apk/release/app-release.apk`

To sign locally / 本地签名：

1. Put your `.jks` under `keystore/`
2. Copy `keystore/keystore.properties.example` → `keystore/keystore.properties` and fill passwords
3. Do **not** commit `*.jks` or `keystore.properties`

Prebuilt trial APK (if provided) may be under `release/` or GitHub **Releases**.  
预编译试用包如有提供，见 `release/` 或 GitHub Releases。

Do **not** reuse a demo keystore for production store listing.  
演示签名请勿用于正式上架。
