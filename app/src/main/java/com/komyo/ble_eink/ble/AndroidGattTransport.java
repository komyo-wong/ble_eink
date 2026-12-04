package com.komyo.ble_eink.ble;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.komyo.ble_eink.eink.GeoTagEink;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Android GATT 同步封装：串行读写，供 {@link GeoTagEink.EinkHostClient} 调用。
 * Synchronous Android GATT wrapper: one op at a time for {@link GeoTagEink.EinkHostClient}.
 *
 * <p>客户也可自行实现 {@link GeoTagEink.GattTransport}（Nordic SDK / 自有 BLE 栈）。
 * Customers may implement {@link GeoTagEink.GattTransport} with their own BLE stack.
 */
@SuppressLint("MissingPermission")
public final class AndroidGattTransport implements GeoTagEink.GattTransport {

    private static final String TAG = "AndroidGattTransport";
    private static final long OP_TIMEOUT_MS = 12_000L;

    /** 连接状态回调 Connection lifecycle callbacks */
    public interface ConnectionListener {
        /** 链路已连接 Link connected */
        void onConnected();

        /** 断开 Disconnected */
        void onDisconnected(String reason);

        /** 服务发现完成，可读写特征 Services ready for R/W */
        void onServicesReady();

        void onError(String message);
    }

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object gattLock = new Object();

    private BluetoothGatt gatt;
    private ConnectionListener listener;
    private volatile boolean servicesReady;
    private volatile int negotiatedMtu = 23;

    private CountDownLatch connectLatch;
    private CountDownLatch mtuLatch;
    private CountDownLatch writeLatch;
    private CountDownLatch readLatch;
    private final AtomicInteger lastStatus = new AtomicInteger(-1);
    private final AtomicReference<byte[]> lastReadValue = new AtomicReference<>();

    public AndroidGattTransport(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public void setConnectionListener(ConnectionListener listener) {
        this.listener = listener;
    }

    /** 是否已连接且服务就绪 Connected and services discovered */
    public boolean isConnected() {
        return gatt != null && servicesReady;
    }

    /** 发起 GATT 连接 Start GATT connection */
    public void connect(BluetoothDevice device) {
        disconnect();
        servicesReady = false;
        connectLatch = new CountDownLatch(1);
        gatt = device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE);
        if (gatt == null) {
            notifyError("connectGatt 返回 null");
        }
    }

    public boolean awaitConnected(long timeoutMs) throws InterruptedException {
        CountDownLatch latch = connectLatch;
        return latch != null && latch.await(timeoutMs, TimeUnit.MILLISECONDS) && servicesReady;
    }

    public void disconnect() {
        servicesReady = false;
        BluetoothGatt g;
        synchronized (gattLock) {
            g = gatt;
            gatt = null;
        }
        if (g != null) {
            try {
                g.disconnect();
            } catch (Exception ignored) {
            }
            try {
                g.close();
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void requestMtu(int mtu) throws Exception {
        BluetoothGatt g = requireGatt();
        if (negotiatedMtu >= mtu) {
            return;
        }
        mtuLatch = new CountDownLatch(1);
        boolean ok;
        synchronized (gattLock) {
            ok = g.requestMtu(mtu);
        }
        if (!ok) {
            throw new IllegalStateException("requestMtu 失败");
        }
        if (!mtuLatch.await(OP_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException("requestMtu 超时");
        }
    }

    public int getNegotiatedMtu() {
        return negotiatedMtu;
    }

    /**
     * 按已协商 MTU 计算 DATA payload 上限（ATT 开销 3B + offset 2B）。
     * Suggested DATA payload from negotiated MTU (ATT overhead 3 + offset 2).
     */
    public int suggestedPayload() {
        // ATT Write Request: MTU - 3; then minus 2B offset
        int max = Math.max(1, negotiatedMtu - 3 - 2);
        return Math.min(GeoTagEink.PAYLOAD_MAX, max);
    }

    @Override
    public void write(String uuid, byte[] value) throws Exception {
        BluetoothGatt g = requireGatt();
        BluetoothGattCharacteristic ch = findCharacteristic(uuid);
        if (ch == null) {
            throw new IllegalStateException("找不到特征 " + shortUuid(uuid));
        }

        writeLatch = new CountDownLatch(1);
        lastStatus.set(-1);

        boolean ok;
        synchronized (gattLock) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                int code = g.writeCharacteristic(
                        ch, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                ok = code == BluetoothStatusCodes.SUCCESS;
            } else {
                ch.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                ch.setValue(value);
                ok = g.writeCharacteristic(ch);
            }
        }
        if (!ok) {
            throw new IllegalStateException("write 提交失败 " + shortUuid(uuid));
        }
        if (!writeLatch.await(OP_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException("write 超时 " + shortUuid(uuid));
        }
        int st = lastStatus.get();
        if (st != BluetoothGatt.GATT_SUCCESS) {
            throw new IllegalStateException("write 失败 status=" + st + " " + shortUuid(uuid));
        }
    }

    @Override
    public byte[] read(String uuid) throws Exception {
        BluetoothGatt g = requireGatt();
        BluetoothGattCharacteristic ch = findCharacteristic(uuid);
        if (ch == null) {
            throw new IllegalStateException("找不到特征 " + shortUuid(uuid));
        }

        readLatch = new CountDownLatch(1);
        lastStatus.set(-1);
        lastReadValue.set(null);

        boolean ok;
        synchronized (gattLock) {
            ok = g.readCharacteristic(ch);
        }
        if (!ok) {
            throw new IllegalStateException("read 提交失败 " + shortUuid(uuid));
        }
        if (!readLatch.await(OP_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException("read 超时 " + shortUuid(uuid));
        }
        int st = lastStatus.get();
        if (st != BluetoothGatt.GATT_SUCCESS) {
            throw new IllegalStateException("read 失败 status=" + st + " " + shortUuid(uuid));
        }
        byte[] v = lastReadValue.get();
        return v != null ? v : new byte[0];
    }

    private BluetoothGatt requireGatt() {
        BluetoothGatt g = gatt;
        if (g == null || !servicesReady) {
            throw new IllegalStateException("GATT 未就绪");
        }
        return g;
    }

    private BluetoothGattCharacteristic findCharacteristic(String uuidStr) {
        BluetoothGatt g = gatt;
        if (g == null) {
            return null;
        }
        UUID uuid = UUID.fromString(uuidStr);
        for (BluetoothGattService svc : g.getServices()) {
            BluetoothGattCharacteristic ch = svc.getCharacteristic(uuid);
            if (ch != null) {
                return ch;
            }
        }
        return null;
    }

    private final BluetoothGattCallback callback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                Log.i(TAG, "connected, discoverServices");
                notifyConnected();
                g.discoverServices();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                Log.i(TAG, "disconnected status=" + status);
                servicesReady = false;
                CountDownLatch cl = connectLatch;
                if (cl != null) {
                    cl.countDown();
                }
                notifyDisconnected("断开 status=" + status);
                try {
                    g.close();
                } catch (Exception ignored) {
                }
                if (gatt == g) {
                    gatt = null;
                }
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                notifyError("服务发现失败 status=" + status);
                CountDownLatch cl = connectLatch;
                if (cl != null) {
                    cl.countDown();
                }
                return;
            }
            servicesReady = true;
            // 尽早抬 MTU，便于 DATA 用满 125B
            try {
                g.requestMtu(128);
            } catch (Exception e) {
                Log.w(TAG, "requestMtu after discover", e);
            }
            CountDownLatch cl = connectLatch;
            if (cl != null) {
                cl.countDown();
            }
            notifyServicesReady();
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                negotiatedMtu = mtu;
                Log.i(TAG, "MTU=" + mtu);
            }
            CountDownLatch latch = mtuLatch;
            if (latch != null) {
                latch.countDown();
            }
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g,
                                          BluetoothGattCharacteristic characteristic,
                                          int status) {
            lastStatus.set(status);
            CountDownLatch latch = writeLatch;
            if (latch != null) {
                latch.countDown();
            }
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt g,
                                         BluetoothGattCharacteristic characteristic,
                                         int status) {
            // API < 33
            lastStatus.set(status);
            if (status == BluetoothGatt.GATT_SUCCESS) {
                byte[] v = characteristic.getValue();
                lastReadValue.set(v != null ? v.clone() : new byte[0]);
            }
            CountDownLatch latch = readLatch;
            if (latch != null) {
                latch.countDown();
            }
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt g,
                                         BluetoothGattCharacteristic characteristic,
                                         byte[] value,
                                         int status) {
            lastStatus.set(status);
            if (status == BluetoothGatt.GATT_SUCCESS) {
                lastReadValue.set(value != null ? value.clone() : new byte[0]);
            }
            CountDownLatch latch = readLatch;
            if (latch != null) {
                latch.countDown();
            }
        }
    };

    private void notifyConnected() {
        ConnectionListener l = listener;
        if (l != null) {
            mainHandler.post(l::onConnected);
        }
    }

    private void notifyDisconnected(String reason) {
        ConnectionListener l = listener;
        if (l != null) {
            mainHandler.post(() -> l.onDisconnected(reason));
        }
    }

    private void notifyServicesReady() {
        ConnectionListener l = listener;
        if (l != null) {
            mainHandler.post(l::onServicesReady);
        }
    }

    private void notifyError(String message) {
        ConnectionListener l = listener;
        if (l != null) {
            mainHandler.post(() -> l.onError(message));
        }
    }

    private static String shortUuid(String uuid) {
        if (uuid == null || uuid.length() < 8) {
            return String.valueOf(uuid);
        }
        return "0x" + uuid.substring(4, 8).toUpperCase(Locale.US);
    }
}
