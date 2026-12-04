/**
 * GeoTag QYEG0270 墨水屏 — 上位机传屏示例（单文件，可直接拷贝）
 * GeoTag QYEG0270 e-ink — host upload sample (single file, copy-paste ready)
 *
 * <p>面板 Panel：176×264，BWR 双平面 1bpp，整帧 Frame = 11616B
 * <p>流程 Flow：Unlock → BEGIN → DATA → COMMIT → wait status 0x13
 *
 * <p>用法 Usage：实现 {@link GattTransport}（Android / iOS / Web / PC BLE），
 * 然后调用 unlock + uploadAndWaitRefresh。无需引入 SDK。
 * Implement {@link GattTransport} with your BLE stack, then call unlock + upload.
 *
 * <pre>
 * GATT：
 *   0xFF30 Unlock   write 6B PIN / read 01=ok
 *   0xFF70 Service
 *     0xFF71 Session write 4B CMD / read 1B status
 *     0xFF72 Data    write offset_u16_le + payload (≤123)
 * </pre>
 */
public final class GeoTagEinkHostExample {

    public static final String UUID_UNLOCK = "0000ff30-0000-1000-8000-00805f9b34fb";
    public static final String UUID_SESSION = "0000ff71-0000-1000-8000-00805f9b34fb";
    public static final String UUID_DATA = "0000ff72-0000-1000-8000-00805f9b34fb";

    public static final int WIDTH = 176;
    public static final int HEIGHT = 264;
    public static final int FRAME_LEN = 11616;
    public static final int PLANE_LEN = FRAME_LEN / 2;
    public static final int ROW_BYTES = WIDTH / 8;
    public static final int PAYLOAD_MAX = 123;

    public static final int PIX_BLACK = 0;
    public static final int PIX_WHITE = 1;
    public static final int PIX_RED = 2;

    public static final int CMD_BEGIN = 0x01;
    public static final int CMD_COMMIT = 0x02;

    public static final int ST_BEGIN_OK = 0x11;
    public static final int ST_COMMIT_OK = 0x12;
    public static final int ST_REFRESH_OK = 0x13;
    public static final int ST_ERROR = 0xFF;

    private GeoTagEinkHostExample() {
    }

    /** 由各端 BLE 栈实现 / Implement with your platform BLE stack */
    public interface GattTransport {
        void write(String uuid, byte[] value) throws Exception;

        byte[] read(String uuid) throws Exception;

        default void requestMtu(int mtu) throws Exception {
        }
    }

    @FunctionalInterface
    public interface PixelSource {
        /** @return 0黑 1白 2红 / 0 black 1 white 2 red */
        int get(int x, int y);
    }

    /**
     * 编码：行优先、高位在左、水平镜像。
     * Encode: row-major, MSB left, horizontal mirror.
     * 黑白平面 1=非黑；红平面 1=红。
     */
    public static byte[] encodeFrame(PixelSource src) {
        byte[] out = new byte[FRAME_LEN];
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int color = src.get(WIDTH - 1 - x, y);
                if (color < 0 || color > PIX_RED) {
                    color = PIX_WHITE;
                }
                int index = y * ROW_BYTES + (x >> 3);
                int mask = 0x80 >> (x & 7);
                if (color != PIX_BLACK) {
                    out[index] = (byte) (out[index] | mask);
                }
                if (color == PIX_RED) {
                    out[PLANE_LEN + index] = (byte) (out[PLANE_LEN + index] | mask);
                }
            }
        }
        return out;
    }

    /** 三色竖条测试图 / Three-color bars test pattern */
    public static byte[] makeThreeColorBars() {
        final int band = WIDTH / 3;
        return encodeFrame((x, y) -> {
            if (x < band) {
                return PIX_BLACK;
            }
            if (x < band * 2) {
                return PIX_WHITE;
            }
            return PIX_RED;
        });
    }

    public static final class Client {
        private final GattTransport gatt;
        private final int chunk;

        public Client(GattTransport gatt) {
            this(gatt, PAYLOAD_MAX);
        }

        public Client(GattTransport gatt, int chunk) {
            this.gatt = gatt;
            this.chunk = Math.max(1, Math.min(chunk, PAYLOAD_MAX));
        }

        /** PIN 6 位数字；读回 0x01 成功 / 6-digit PIN; readback 0x01 = OK */
        public void unlock(String pin6) throws Exception {
            if (pin6 == null || pin6.length() != 6) {
                throw new IllegalArgumentException("PIN must be 6 digits");
            }
            gatt.write(UUID_UNLOCK, pin6.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            byte[] st = gatt.read(UUID_UNLOCK);
            if (st == null || st.length < 1 || (st[0] & 0xFF) != 0x01) {
                throw new IllegalStateException("unlock failed");
            }
        }

        public void uploadAndWaitRefresh(byte[] frame) throws Exception {
            if (frame == null || frame.length != FRAME_LEN) {
                throw new IllegalArgumentException("frame must be " + FRAME_LEN + " bytes");
            }
            try {
                gatt.requestMtu(128);
            } catch (Exception ignored) {
            }

            writeSession(CMD_BEGIN, FRAME_LEN);
            pollStatus(ST_BEGIN_OK, 15_000L);

            int off = 0;
            while (off < FRAME_LEN) {
                int n = Math.min(chunk, FRAME_LEN - off);
                writeData(off, frame, off, n);
                off += n;
            }

            writeSession(CMD_COMMIT, 0);
            try {
                pollStatus(ST_COMMIT_OK, 3_000L);
            } catch (Exception ignored) {
            }
            pollStatus(ST_REFRESH_OK, 60_000L);
        }

        private void writeSession(int cmd, int length) throws Exception {
            gatt.write(UUID_SESSION, new byte[]{
                    (byte) cmd, 0x00,
                    (byte) (length & 0xFF),
                    (byte) ((length >> 8) & 0xFF)
            });
        }

        private void writeData(int frameOffset, byte[] src, int srcOff, int len) throws Exception {
            byte[] pkt = new byte[2 + len];
            pkt[0] = (byte) (frameOffset & 0xFF);
            pkt[1] = (byte) ((frameOffset >> 8) & 0xFF);
            System.arraycopy(src, srcOff, pkt, 2, len);
            gatt.write(UUID_DATA, pkt);
        }

        private void pollStatus(int expect, long timeoutMs) throws Exception {
            long deadline = System.currentTimeMillis() + timeoutMs;
            int last = -1;
            while (System.currentTimeMillis() < deadline) {
                byte[] raw = gatt.read(UUID_SESSION);
                last = (raw != null && raw.length > 0) ? (raw[0] & 0xFF) : -1;
                if (last == expect) {
                    return;
                }
                if (last == ST_ERROR) {
                    throw new IllegalStateException("device status=0xFF");
                }
                Thread.sleep(120L);
            }
            throw new IllegalStateException(String.format(
                    "timeout waiting 0x%02X, last=0x%02X", expect, last));
        }
    }

    /**
     * 示意：接上真实 GattTransport 后取消注释即可传屏。
     * Demo: wire a real GattTransport, then uncomment upload.
     */
    public static void main(String[] args) throws Exception {
        byte[] frame = makeThreeColorBars();
        GattTransport gatt = new GattTransport() {
            @Override
            public void write(String uuid, byte[] value) {
                System.out.println("WRITE " + uuid.substring(4, 8) + " len=" + value.length);
            }

            @Override
            public byte[] read(String uuid) {
                if (UUID_UNLOCK.equalsIgnoreCase(uuid)) {
                    return new byte[]{0x01};
                }
                return new byte[]{(byte) ST_BEGIN_OK};
            }
        };
        Client client = new Client(gatt);
        client.unlock("686868");
        // client.uploadAndWaitRefresh(frame);
        System.out.println("frame ready: " + frame.length + " bytes");
    }
}
