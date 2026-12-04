package com.komyo.ble_eink.eink;

import java.nio.charset.StandardCharsets;

/**
 * GeoTag ZA25GM2D / QYEG0270 墨水屏 — 帧编码与 GATT 传屏协议核心。
 * GeoTag ZA25GM2D / QYEG0270 e-ink — frame encoding + GATT upload protocol core.
 *
 * <p>面板 Panel：QYEG0270 Hor，176×264，黑白红 BWR。
 * 帧格式 Frame：双平面 1bpp，共 11616 字节 / 11616 bytes total
 * （前 5808 黑白平面 BW plane，后 5808 红平面 red plane）。
 *
 * <p>对接流程 Integration flow：
 * Unlock(0xFF30) → BEGIN → DATA chunks → COMMIT → wait status 0x13。
 */
public final class GeoTagEink {

    /** 解锁特征 Unlock characteristic（产线服务 Factory service 0xFF10） */
    public static final String UUID_UNLOCK = "0000ff30-0000-1000-8000-00805f9b34fb";
    /** 墨水屏主服务 E-ink primary service */
    public static final String UUID_EINK_SVC = "0000ff70-0000-1000-8000-00805f9b34fb";
    /** 会话特征：写命令 / 读状态 Session: write CMD / read status */
    public static final String UUID_SESSION = "0000ff71-0000-1000-8000-00805f9b34fb";
    /** 数据特征：只写图像分片 Data: write-only image chunks */
    public static final String UUID_DATA = "0000ff72-0000-1000-8000-00805f9b34fb";
    /** 产线服务 Factory service（解锁特征挂在其下 / hosts unlock char） */
    public static final String UUID_FACTORY_SVC = "0000ff10-0000-1000-8000-00805f9b34fb";

    /** 屏宽 Screen width (px) */
    public static final int WIDTH = 176;
    /** 屏高 Screen height (px) */
    public static final int HEIGHT = 264;
    /** 整帧字节数 Full frame size in bytes */
    public static final int FRAME_LEN = 11616;
    /** 单平面字节数 One plane size (= FRAME_LEN/2) */
    public static final int PLANE_LEN = FRAME_LEN / 2;
    /** 每行字节数 Row stride (= WIDTH/8) */
    public static final int ROW_BYTES = WIDTH / 8;
    /** DATA 包最大 payload（不含 2B offset）Max DATA payload without 2B offset */
    public static final int PAYLOAD_MAX = 123;

    /** 逻辑像素 Logical pixel：0 黑 Black / 1 白 White / 2 红 Red */
    public static final int PIX_BLACK = 0;
    public static final int PIX_WHITE = 1;
    public static final int PIX_RED = 2;

    /** 会话命令 Session commands */
    public static final int CMD_BEGIN = 0x01;
    public static final int CMD_COMMIT = 0x02;
    public static final int CMD_ABORT = 0x03;
    public static final int CMD_REFRESH = 0x04;

    /** 设备状态 Device status（读 SESSION 首字节） */
    public static final int ST_IDLE = 0x00;
    public static final int ST_BUSY = 0x01;
    public static final int ST_BEGIN_OK = 0x11;
    public static final int ST_COMMIT_OK = 0x12;
    public static final int ST_REFRESH_OK = 0x13;
    public static final int ST_ERROR = 0xFF;

    /** 默认解锁码 Default unlock PIN */
    public static final String PIN_DEFAULT = "686868";

    private GeoTagEink() {
    }

    /**
     * BLE GATT 最小读写抽象，由 App / SDK 注入真实实现。
     * Minimal GATT read/write abstraction; inject a real BLE stack implementation.
     */
    public interface GattTransport {
        /** 写特征 Write characteristic（建议 Write With Response） */
        void write(String uuid, byte[] value) throws Exception;

        /** 读特征 Read characteristic（SESSION 至少返回 1B status） */
        byte[] read(String uuid) throws Exception;

        /** 可选：协商 MTU≥128，保证 DATA 包可达 125B。Optional MTU≥128. */
        default void requestMtu(int mtu) throws Exception {
        }
    }

    @FunctionalInterface
    public interface PixelSource {
        /**
         * @return 0黑Black / 1白White / 2红Red
         */
        int get(int x, int y);
    }

    /** 传屏进度回调 Upload progress callback */
    public interface ProgressListener {
        void onProgress(String message);
    }

    /**
     * 将逻辑像素编码为下发帧。
     * Encode logical pixels into the wire frame.
     *
     * <p>QYEG0270：行优先 row-major，高位在左 MSB=left；
     * 水平镜像 horizontal mirror（取 sample at WIDTH-1-x）。
     * 黑白平面 BW plane：1=白（非黑）non-black；红平面 red plane：1=红 red。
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

    /**
     * 图片适配屏幕方式 / Image fit mode for the 176×264 panel.
     */
    public enum ScaleMode {
        /** 铺满：等比放大后居中裁切，无白边 / Cover: scale+center-crop, no letterbox */
        COVER,
        /** 拉伸：强制拉满，可能变形 / Stretch: force fill, may distort */
        STRETCH
    }

    /** 默认铺满量化 / Quantize with COVER fit */
    public static int[] quantizeBitmap(android.graphics.Bitmap src) {
        return quantizeBitmap(src, ScaleMode.COVER);
    }

    /**
     * 缩放到 176×264 后量化为黑/白/红逻辑像素。
     * Fit to 176×264 then quantize to B/W/R logical pixels.
     *
     * <p>针对浅灰纸底+水印：估纸色、相对变黑才落墨、轻模糊压水印、去孤立点。
     * Tuned for off-white paper + watermarks: paper estimate, relative ink gap,
     * light blur, despeckle.
     */
    public static int[] quantizeBitmap(android.graphics.Bitmap src, ScaleMode mode) {
        int[] out = new int[WIDTH * HEIGHT];
        java.util.Arrays.fill(out, PIX_WHITE);
        if (src == null || src.isRecycled() || src.getWidth() <= 0 || src.getHeight() <= 0) {
            return out;
        }

        android.graphics.Bitmap fitted = fitToScreen(src, mode);
        int n = WIDTH * HEIGHT;
        int[] argb = new int[n];
        fitted.getPixels(argb, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
        if (fitted != src) {
            fitted.recycle();
        }

        int[] luma = new int[n];
        boolean[] isRed = new boolean[n];
        int[] hist = new int[256];
        int sampleCount = 0;
        for (int i = 0; i < n; i++) {
            int c = argb[i];
            int a = (c >>> 24) & 0xFF;
            int r = (c >> 16) & 0xFF;
            int g = (c >> 8) & 0xFF;
            int b = c & 0xFF;
            if (a < 255) {
                float af = a / 255f;
                r = Math.round(r * af + 255f * (1f - af));
                g = Math.round(g * af + 255f * (1f - af));
                b = Math.round(b * af + 255f * (1f - af));
            }
            // 印章：明显偏红
            isRed[i] = r >= 130 && r >= g + 35 && r >= b + 35;
            int y = (r * 30 + g * 59 + b * 11) / 100;
            if (y < 0) {
                y = 0;
            } else if (y > 255) {
                y = 255;
            }
            luma[i] = y;
            if (!isRed[i]) {
                hist[y]++;
                sampleCount++;
            }
        }

        // 轻模糊：压掉「千库网」等浅色水印细线，粗笔画仍在
        luma = boxBlur3(luma);

        // 纸色 ≈ 亮度直方图高端众数；比纸色暗够多才算墨
        int paper = estimatePaperLuma(hist, sampleCount);
        int inkGap = Math.max(38, Math.min(70, paper / 4)); // 纸越亮，要求落差越大
        int thr = paper - inkGap;
        // 与 Otsu 取偏白的一侧，避免水印/纸纹进黑
        int otsu = otsuThreshold(hist, sampleCount);
        thr = Math.min(thr, Math.min(200, otsu + 18));
        if (thr < 80) {
            thr = 80;
        }

        for (int i = 0; i < n; i++) {
            if (isRed[i]) {
                out[i] = PIX_RED;
            } else if (luma[i] <= thr) {
                out[i] = PIX_BLACK;
            } else {
                out[i] = PIX_WHITE;
            }
        }

        despeckle(out, 3);
        return out;
    }

    /** 3×3 均值模糊亮度图 */
    private static int[] boxBlur3(int[] src) {
        int[] dst = new int[src.length];
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int sum = 0;
                int cnt = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    int ny = y + dy;
                    if (ny < 0 || ny >= HEIGHT) {
                        continue;
                    }
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx;
                        if (nx < 0 || nx >= WIDTH) {
                            continue;
                        }
                        sum += src[ny * WIDTH + nx];
                        cnt++;
                    }
                }
                dst[y * WIDTH + x] = sum / cnt;
            }
        }
        return dst;
    }

    /** 取亮度直方图较高分位作为纸色（背景） */
    private static int estimatePaperLuma(int[] hist, int total) {
        if (total <= 0) {
            return 240;
        }
        // 85% 分位：大多数纸底落在这里
        int need = (int) (total * 0.85);
        int acc = 0;
        for (int i = 0; i < 256; i++) {
            acc += hist[i];
            if (acc >= need) {
                return Math.max(i, 180);
            }
        }
        return 240;
    }

    /** Otsu 自动阈值；样本不足时退回 145 */
    private static int otsuThreshold(int[] hist, int total) {
        if (total <= 0) {
            return 145;
        }
        long sum = 0;
        for (int i = 0; i < 256; i++) {
            sum += (long) i * hist[i];
        }
        long sumB = 0;
        int wB = 0;
        double maxVar = -1;
        int threshold = 145;
        for (int t = 0; t < 256; t++) {
            wB += hist[t];
            if (wB == 0) {
                continue;
            }
            int wF = total - wB;
            if (wF == 0) {
                break;
            }
            sumB += (long) t * hist[t];
            double mB = sumB / (double) wB;
            double mF = (sum - sumB) / (double) wF;
            double diff = mB - mF;
            double var = (double) wB * (double) wF * diff * diff;
            if (var > maxVar) {
                maxVar = var;
                threshold = t;
            }
        }
        return threshold;
    }

    /**
     * 去掉孤立黑/红点：同类邻居少于 minNeighbors 则改为白。
     * 跑两遍，清掉水印残点。
     */
    private static void despeckle(int[] pixels, int minNeighbors) {
        for (int pass = 0; pass < 2; pass++) {
            int[] copy = pixels.clone();
            for (int y = 0; y < HEIGHT; y++) {
                for (int x = 0; x < WIDTH; x++) {
                    int i = y * WIDTH + x;
                    int c = copy[i];
                    if (c == PIX_WHITE) {
                        continue;
                    }
                    int same = 0;
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            if (dx == 0 && dy == 0) {
                                continue;
                            }
                            int nx = x + dx;
                            int ny = y + dy;
                            if (nx < 0 || ny < 0 || nx >= WIDTH || ny >= HEIGHT) {
                                continue;
                            }
                            if (copy[ny * WIDTH + nx] == c) {
                                same++;
                            }
                        }
                    }
                    if (same < minNeighbors) {
                        pixels[i] = PIX_WHITE;
                    }
                }
            }
        }
    }

    private static android.graphics.Bitmap fitToScreen(
            android.graphics.Bitmap src, ScaleMode mode) {
        if (mode == ScaleMode.STRETCH) {
            return android.graphics.Bitmap.createScaledBitmap(src, WIDTH, HEIGHT, true);
        }
        return scaleCenterCrop(src, WIDTH, HEIGHT);
    }

    /** cover：短边铺满，多余居中裁切 */
    private static android.graphics.Bitmap scaleCenterCrop(
            android.graphics.Bitmap src, int dstW, int dstH) {
        float scale = Math.max(dstW / (float) src.getWidth(), dstH / (float) src.getHeight());
        int sw = Math.max(dstW, Math.round(src.getWidth() * scale));
        int sh = Math.max(dstH, Math.round(src.getHeight() * scale));
        android.graphics.Bitmap scaled = android.graphics.Bitmap.createScaledBitmap(src, sw, sh, true);
        int left = Math.max(0, (sw - dstW) / 2);
        int top = Math.max(0, (sh - dstH) / 2);
        if (left + dstW > sw) {
            left = 0;
        }
        if (top + dstH > sh) {
            top = 0;
        }
        android.graphics.Bitmap cropped =
                android.graphics.Bitmap.createBitmap(scaled, left, top, dstW, dstH);
        if (scaled != src && scaled != cropped) {
            scaled.recycle();
        }
        return cropped;
    }

    /**
     * 干净模板/矢量绘制位图 → 逻辑像素（近红/近黑/白）。
     * Clean template bitmap → logical pixels (near-red / near-black / white).
     */
    public static int[] pixelsFromCleanBitmap(android.graphics.Bitmap bmp) {
        if (bmp == null || bmp.getWidth() != WIDTH || bmp.getHeight() != HEIGHT) {
            throw new IllegalArgumentException("模板图须为 " + WIDTH + "x" + HEIGHT);
        }
        int[] out = new int[WIDTH * HEIGHT];
        int[] argb = new int[out.length];
        bmp.getPixels(argb, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
        for (int i = 0; i < out.length; i++) {
            int c = argb[i];
            int a = (c >>> 24) & 0xFF;
            if (a < 16) {
                out[i] = PIX_WHITE;
                continue;
            }
            int r = (c >> 16) & 0xFF;
            int g = (c >> 8) & 0xFF;
            int b = c & 0xFF;
            if (r >= 160 && r >= g + 40 && r >= b + 40) {
                out[i] = PIX_RED;
            } else {
                int luma = (r * 30 + g * 59 + b * 11) / 100;
                out[i] = luma < 140 ? PIX_BLACK : PIX_WHITE;
            }
        }
        return out;
    }

    /**
     * 黑/白/红三色竖条测试帧（核对方向与红平面）。
     * B/W/R vertical bars test frame (orientation + red plane check).
     */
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

    /** 整屏纯色 Solid fill frame */
    public static byte[] makeSolid(int color) {
        final int c = color == PIX_BLACK || color == PIX_RED ? color : PIX_WHITE;
        return encodeFrame((x, y) -> c);
    }

    /**
     * 从 176×264 逻辑像素数组编码（索引 index = y*WIDTH+x）。
     * Encode a WIDTH×HEIGHT logical pixel array.
     */
    public static byte[] encodePixels(int[] pixels) {
        if (pixels == null || pixels.length != WIDTH * HEIGHT) {
            throw new IllegalArgumentException("像素数组须为 " + (WIDTH * HEIGHT));
        }
        return encodeFrame((x, y) -> pixels[y * WIDTH + x]);
    }

    /**
     * 上位机传屏客户端：解锁 + 分片上传 + 等待刷屏完成。
     * Host upload client: unlock + chunked transfer + wait for refresh done.
     */
    public static final class EinkHostClient {
        private final GattTransport gatt;
        private final int chunk;
        private ProgressListener progress;

        public EinkHostClient(GattTransport gatt) {
            this(gatt, PAYLOAD_MAX);
        }

        /**
         * @param chunk DATA 每包 payload 长度；建议 ≤ suggestedPayload(MTU)
         *              DATA payload per packet; prefer ≤ MTU-derived max
         */
        public EinkHostClient(GattTransport gatt, int chunk) {
            this.gatt = gatt;
            this.chunk = Math.max(1, Math.min(chunk, PAYLOAD_MAX));
        }

        public void setProgressListener(ProgressListener progress) {
            this.progress = progress;
        }

        private void log(String msg) {
            if (progress != null) {
                progress.onProgress(msg);
            }
        }

        /**
         * 写 6 位数字解锁码到 0xFF30，读回 0x01 表示成功。
         * Write 6-digit PIN to 0xFF30; readback 0x01 means unlocked.
         */
        public void unlock(String pin6) throws Exception {
            if (pin6 == null || pin6.length() != 6 || !pin6.chars().allMatch(Character::isDigit)) {
                throw new IllegalArgumentException("解锁密码须为 6 位数字");
            }
            gatt.write(UUID_UNLOCK, pin6.getBytes(StandardCharsets.US_ASCII));
            byte[] st = gatt.read(UUID_UNLOCK);
            if (st == null || st.length < 1 || (st[0] & 0xFF) != 0x01) {
                throw new IllegalStateException("解锁失败，读 0xFF30 非 01");
            }
            log("已解锁");
        }

        /**
         * 上传一帧并等待刷屏完成（status=0x13）。
         * Upload one frame and wait until refresh completes (status=0x13).
         *
         * <p>时序 Sequence：BEGIN(len) → DATA(offset+payload, 连续) → COMMIT → poll 0x13。
         * COMMIT 后固件自动刷屏；一般不必再写 CMD_REFRESH。
         * Firmware auto-refreshes after COMMIT; CMD_REFRESH usually unnecessary.
         */
        public void uploadAndWaitRefresh(byte[] frame) throws Exception {
            if (frame == null || frame.length != FRAME_LEN) {
                throw new IllegalArgumentException("帧长必须为 " + FRAME_LEN);
            }

            try {
                gatt.requestMtu(128);
            } catch (Exception ignored) {
            }

            log("BEGIN…");
            writeSession(CMD_BEGIN, FRAME_LEN);
            pollStatus(ST_BEGIN_OK, 15_000L);
            log("BEGIN OK (0x11)");

            log("DATA " + FRAME_LEN + "B…");
            int off = 0;
            int pkt = 0;
            long t0 = System.currentTimeMillis();
            while (off < FRAME_LEN) {
                int n = Math.min(chunk, FRAME_LEN - off);
                writeData(off, frame, off, n);
                off += n;
                pkt++;
                if (pkt == 1 || pkt % 20 == 0 || off >= FRAME_LEN) {
                    log("DATA " + off + "/" + FRAME_LEN);
                }
            }
            log("DATA 完成 " + (System.currentTimeMillis() - t0) + "ms");

            log("COMMIT…");
            writeSession(CMD_COMMIT, 0);
            try {
                pollStatus(ST_COMMIT_OK, 3_000L);
                log("COMMIT OK (0x12)");
            } catch (Exception e) {
                log("未读到 0x12，继续等刷屏…");
            }

            log("等待刷屏 0x13…");
            pollStatus(ST_REFRESH_OK, 60_000L);
            log("刷屏完成");
        }

        /** 中止当前传屏会话 Abort the current transfer session */
        public void abort() throws Exception {
            writeSession(CMD_ABORT, 0);
        }

        /** SESSION 4B：cmd, 0x00, lengthLE16 */
        private void writeSession(int cmd, int length) throws Exception {
            byte[] payload = new byte[]{
                    (byte) (cmd & 0xFF),
                    0x00,
                    (byte) (length & 0xFF),
                    (byte) ((length >> 8) & 0xFF)
            };
            gatt.write(UUID_SESSION, payload);
        }

        /**
         * DATA：offset(u16 LE) + payload。offset 须从 0 严格连续递增。
         * DATA: offset(u16 LE) + payload. Offsets must increase contiguously from 0.
         */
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
                    throw new IllegalStateException("设备 status=0xFF（未解锁/长度/offset 等）");
                }
                Thread.sleep(120L);
            }
            throw new IllegalStateException(String.format(
                    "等待 status=0x%02X 超时，最后=0x%02X", expect, last));
        }
    }
}
