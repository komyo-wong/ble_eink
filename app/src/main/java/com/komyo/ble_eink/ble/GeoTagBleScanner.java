package com.komyo.ble_eink.ble;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 扫描广播名以 {@link #NAME_PREFIX} 开头的 GeoTag BLE 设备。
 * BLE scanner for devices whose advertised name starts with {@link #NAME_PREFIX}.
 */
@SuppressLint("MissingPermission")
public final class GeoTagBleScanner {

    private static final String TAG = "GeoTagBleScanner";
    /** 设备名前缀 Device name prefix filter */
    public static final String NAME_PREFIX = "GeoTag";

    /** 扫描结果项 Scan result item */
    public static final class DeviceItem {
        public final BluetoothDevice device;
        public final String name;
        public final String address;
        public final int rssi;

        public DeviceItem(BluetoothDevice device, String name, int rssi) {
            this.device = device;
            this.name = name != null ? name : "";
            this.address = device.getAddress();
            this.rssi = rssi;
        }

        @Override
        public String toString() {
            return name + "  (" + address + ")  RSSI " + rssi;
        }
    }

    public interface Listener {
        void onDevicesUpdated(List<DeviceItem> devices);

        void onScanFailed(String message);
    }

    private final BluetoothAdapter adapter;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, DeviceItem> found = new LinkedHashMap<>();

    private Listener listener;
    private BluetoothLeScanner scanner;
    private boolean scanning;

    public GeoTagBleScanner(BluetoothAdapter adapter) {
        this.adapter = adapter;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public boolean isScanning() {
        return scanning;
    }

    public void start(long durationMs) {
        if (adapter == null || !adapter.isEnabled()) {
            notifyFail("请先打开蓝牙");
            return;
        }
        stop();
        found.clear();
        notifyUpdate();

        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            notifyFail("无法获取 BLE Scanner");
            return;
        }

        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        try {
            scanner.startScan(null, settings, scanCallback);
            scanning = true;
            mainHandler.postDelayed(this::stop, Math.max(1000L, durationMs));
        } catch (SecurityException e) {
            scanning = false;
            notifyFail("缺少蓝牙权限: " + e.getMessage());
        } catch (Exception e) {
            scanning = false;
            notifyFail("启动扫描失败: " + e.getMessage());
        }
    }

    public void stop() {
        mainHandler.removeCallbacksAndMessages(null);
        if (!scanning) {
            return;
        }
        scanning = false;
        try {
            if (scanner != null) {
                scanner.stopScan(scanCallback);
            }
        } catch (Exception e) {
            Log.w(TAG, "stopScan", e);
        }
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice device = result.getDevice();
            String name = result.getScanRecord() != null
                    ? result.getScanRecord().getDeviceName()
                    : null;
            if (name == null || name.isEmpty()) {
                try {
                    name = device.getName();
                } catch (SecurityException ignored) {
                    name = null;
                }
            }
            if (name == null || !name.regionMatches(true, 0, NAME_PREFIX, 0, NAME_PREFIX.length())) {
                return;
            }
            String key = device.getAddress();
            found.put(key, new DeviceItem(device, name, result.getRssi()));
            notifyUpdate();
        }

        @Override
        public void onScanFailed(int errorCode) {
            scanning = false;
            notifyFail("扫描失败 code=" + errorCode);
        }
    };

    private void notifyUpdate() {
        Listener l = listener;
        if (l == null) {
            return;
        }
        List<DeviceItem> copy = new ArrayList<>(found.values());
        mainHandler.post(() -> l.onDevicesUpdated(copy));
    }

    private void notifyFail(String msg) {
        Listener l = listener;
        if (l != null) {
            mainHandler.post(() -> l.onScanFailed(msg));
        }
    }
}
