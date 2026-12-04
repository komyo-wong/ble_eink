package com.komyo.ble_eink.ble;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 设备名/MAC 模糊过滤：忽略大小写、空白、冒号；
 * 支持子串与子序列（如 za25 → GeoTag ZA25GM2D）。
 * Fuzzy filter for device name/MAC: case/space/colon insensitive;
 * substring + subsequence match (e.g. za25 → GeoTag ZA25GM2D).
 */
public final class DeviceFuzzyFilter {

    private DeviceFuzzyFilter() {
    }

    public static String normalize(String s) {
        if (s == null) {
            return "";
        }
        return s.toLowerCase(Locale.US)
                .replace(":", "")
                .replace("-", "")
                .replace(" ", "")
                .replace("_", "");
    }

    /**
     * @return 匹配分，越大越靠前；&lt;0 表示不匹配
     */
    public static int score(String query, GeoTagBleScanner.DeviceItem item) {
        String q = normalize(query);
        if (q.isEmpty()) {
            return 0;
        }
        String name = normalize(item.name);
        String addr = normalize(item.address);
        int nameScore = scoreAgainst(q, name);
        int addrScore = scoreAgainst(q, addr);
        int best = Math.max(nameScore, addrScore);
        if (best < 0) {
            return -1;
        }
        // RSSI 作轻微加权，信号强的略靠前
        return best * 1000 + (item.rssi + 100);
    }

    private static int scoreAgainst(String q, String text) {
        if (text.isEmpty()) {
            return -1;
        }
        if (text.equals(q)) {
            return 100;
        }
        int idx = text.indexOf(q);
        if (idx >= 0) {
            return 80 - Math.min(30, idx);
        }
        if (isSubsequence(q, text)) {
            return 40;
        }
        return -1;
    }

    /** q 的字符是否按顺序出现在 text 中 */
    public static boolean isSubsequence(String q, String text) {
        int j = 0;
        for (int i = 0; i < text.length() && j < q.length(); i++) {
            if (text.charAt(i) == q.charAt(j)) {
                j++;
            }
        }
        return j == q.length();
    }

    public static List<GeoTagBleScanner.DeviceItem> filter(
            List<GeoTagBleScanner.DeviceItem> all, String query) {
        String q = query == null ? "" : query.trim();
        List<GeoTagBleScanner.DeviceItem> out = new ArrayList<>();
        if (q.isEmpty()) {
            out.addAll(all);
            out.sort(Comparator.comparingInt((GeoTagBleScanner.DeviceItem d) -> d.rssi).reversed());
            return out;
        }
        List<Scored> scored = new ArrayList<>();
        for (GeoTagBleScanner.DeviceItem item : all) {
            int s = score(q, item);
            if (s >= 0) {
                scored.add(new Scored(item, s));
            }
        }
        scored.sort((a, b) -> Integer.compare(b.score, a.score));
        for (Scored s : scored) {
            out.add(s.item);
        }
        return out;
    }

    private static final class Scored {
        final GeoTagBleScanner.DeviceItem item;
        final int score;

        Scored(GeoTagBleScanner.DeviceItem item, int score) {
            this.item = item;
            this.score = score;
        }
    }
}
