package com.komyo.ble_eink.eink;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 176×264 常见墨水屏业务模板（工位牌/会议室/价签等），文字字段可替换。
 * Common 176×264 e-ink business templates with replaceable text fields.
 *
 * <p>Demo 用途；客户 App 可照此自行绘制 UI 再调用 {@link GeoTagEink#encodePixels}。
 * For demo; customer apps can draw their own UI then call {@link GeoTagEink#encodePixels}.
 */
public final class EinkTemplates {

    /** 可编辑字段定义 Editable field definition */
    public static final class Field {
        public final String key;
        public final String label;
        public final String defaultValue;

        public Field(String key, String label, String defaultValue) {
            this.key = key;
            this.label = label;
            this.defaultValue = defaultValue;
        }
    }

    public static final class Template {
        public final String id;
        public final String name;
        public final List<Field> fields;
        private final Renderer renderer;

        Template(String id, String name, List<Field> fields, Renderer renderer) {
            this.id = id;
            this.name = name;
            this.fields = Collections.unmodifiableList(fields);
            this.renderer = renderer;
        }

        public Map<String, String> defaultValues() {
            Map<String, String> m = new LinkedHashMap<>();
            for (Field f : fields) {
                m.put(f.key, f.defaultValue);
            }
            return m;
        }

        public int[] render(Map<String, String> values) {
            Bitmap bmp = Bitmap.createBitmap(
                    GeoTagEink.WIDTH, GeoTagEink.HEIGHT, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            canvas.drawColor(Color.WHITE);
            Map<String, String> merged = defaultValues();
            if (values != null) {
                for (Map.Entry<String, String> e : values.entrySet()) {
                    if (e.getValue() != null) {
                        merged.put(e.getKey(), e.getValue());
                    }
                }
            }
            renderer.draw(canvas, merged);
            int[] pixels = GeoTagEink.pixelsFromCleanBitmap(bmp);
            bmp.recycle();
            return pixels;
        }
    }

    private interface Renderer {
        void draw(Canvas canvas, Map<String, String> v);
    }

    private EinkTemplates() {
    }

    public static List<Template> all() {
        return Arrays.asList(
                deskPlate(),
                meetingRoom(),
                priceTag(),
                noticeBoard(),
                bigTitle(),
                welcome()
        );
    }

    public static Template byId(String id) {
        for (Template t : all()) {
            if (t.id.equals(id)) {
                return t;
            }
        }
        return null;
    }

    /** 工位牌 */
    private static Template deskPlate() {
        return new Template("desk", "工位牌",
                Arrays.asList(
                        new Field("name", "姓名", "张三"),
                        new Field("title", "职位", "工程师"),
                        new Field("dept", "部门", "研发部")
                ),
                (canvas, v) -> {
                    drawTopBar(canvas, "工位牌");
                    Paint p = textPaint(Color.BLACK, 36f, true);
                    drawCentered(canvas, text(v, "name"), 120, p);
                    p.setTextSize(20f);
                    p.setTypeface(Typeface.DEFAULT);
                    drawCentered(canvas, text(v, "title"), 170, p);
                    p.setTextSize(16f);
                    p.setColor(0xFFE53935);
                    drawCentered(canvas, text(v, "dept"), 210, p);
                    drawBottomLine(canvas);
                });
    }

    /** 会议室 */
    private static Template meetingRoom() {
        return new Template("meeting", "会议室",
                Arrays.asList(
                        new Field("room", "会议室", "A-301"),
                        new Field("status", "状态", "空闲"),
                        new Field("time", "时段", "09:00-10:00")
                ),
                (canvas, v) -> {
                    drawTopBar(canvas, "会议室");
                    Paint p = textPaint(Color.BLACK, 40f, true);
                    drawCentered(canvas, text(v, "room"), 110, p);
                    String status = text(v, "status");
                    boolean busy = status.contains("忙") || status.contains("占用")
                            || status.contains("会议");
                    p.setTextSize(28f);
                    p.setColor(busy ? 0xFFE53935 : Color.BLACK);
                    drawCentered(canvas, status, 165, p);
                    p.setColor(Color.BLACK);
                    p.setTextSize(18f);
                    p.setTypeface(Typeface.DEFAULT);
                    drawCentered(canvas, text(v, "time"), 210, p);
                    drawBottomLine(canvas);
                });
    }

    /** 价签 */
    private static Template priceTag() {
        return new Template("price", "价签",
                Arrays.asList(
                        new Field("product", "品名", "有机牛奶"),
                        new Field("price", "价格", "12.8"),
                        new Field("unit", "单位", "元/盒")
                ),
                (canvas, v) -> {
                    Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
                    border.setStyle(Paint.Style.STROKE);
                    border.setStrokeWidth(3f);
                    border.setColor(Color.BLACK);
                    canvas.drawRect(6, 6, GeoTagEink.WIDTH - 6, GeoTagEink.HEIGHT - 6, border);

                    Paint p = textPaint(Color.BLACK, 22f, true);
                    drawCentered(canvas, text(v, "product"), 70, p);

                    p.setColor(0xFFE53935);
                    p.setTextSize(48f);
                    String price = text(v, "price");
                    if (!price.startsWith("¥") && !price.startsWith("￥")) {
                        price = "¥" + price;
                    }
                    drawCentered(canvas, price, 145, p);

                    p.setColor(Color.BLACK);
                    p.setTextSize(18f);
                    p.setTypeface(Typeface.DEFAULT);
                    drawCentered(canvas, text(v, "unit"), 200, p);
                });
    }

    /** 提示牌 */
    private static Template noticeBoard() {
        return new Template("notice", "提示牌",
                Arrays.asList(
                        new Field("title", "标题", "温馨提示"),
                        new Field("body", "正文", "请保持安静\n谢谢配合")
                ),
                (canvas, v) -> {
                    Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
                    bar.setColor(0xFFE53935);
                    canvas.drawRect(0, 0, GeoTagEink.WIDTH, 36, bar);
                    Paint tp = textPaint(Color.WHITE, 20f, true);
                    drawCentered(canvas, text(v, "title"), 26, tp);

                    drawMultiline(canvas, text(v, "body"), 50, 28f, Color.BLACK);
                });
    }

    /** 大标题 */
    private static Template bigTitle() {
        return new Template("title", "大标题",
                Arrays.asList(
                        new Field("title", "主标题", "深圳"),
                        new Field("sub", "副标题", "改革开放")
                ),
                (canvas, v) -> {
                    Paint p = textPaint(Color.BLACK, 56f, true);
                    fitAndDrawCentered(canvas, text(v, "title"), 120, p, 56f, 28f);
                    p.setTextSize(22f);
                    p.setTypeface(Typeface.DEFAULT);
                    p.setColor(0xFFE53935);
                    drawCentered(canvas, text(v, "sub"), 190, p);
                    Paint line = new Paint();
                    line.setColor(Color.BLACK);
                    line.setStrokeWidth(2f);
                    canvas.drawLine(40, 155, GeoTagEink.WIDTH - 40, 155, line);
                });
    }

    /** 欢迎牌 */
    private static Template welcome() {
        return new Template("welcome", "欢迎牌",
                Arrays.asList(
                        new Field("hello", "欢迎语", "欢迎光临"),
                        new Field("name", "对象", "贵宾"),
                        new Field("note", "备注", "Welcome")
                ),
                (canvas, v) -> {
                    drawTopBar(canvas, text(v, "hello"));
                    Paint p = textPaint(Color.BLACK, 34f, true);
                    fitAndDrawCentered(canvas, text(v, "name"), 140, p, 34f, 20f);
                    p.setTextSize(16f);
                    p.setTypeface(Typeface.DEFAULT);
                    p.setColor(0xFFE53935);
                    drawCentered(canvas, text(v, "note"), 200, p);
                    drawBottomLine(canvas);
                });
    }

    private static String text(Map<String, String> v, String key) {
        String s = v.get(key);
        return s == null ? "" : s.trim();
    }

    private static Paint textPaint(int color, float size, boolean bold) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setTextSize(size);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return p;
    }

    private static void drawCentered(Canvas canvas, String text, float baselineY, Paint paint) {
        if (TextUtils.isEmpty(text)) {
            return;
        }
        canvas.drawText(text, GeoTagEink.WIDTH / 2f, baselineY, paint);
    }

    private static void fitAndDrawCentered(
            Canvas canvas, String text, float baselineY, Paint paint, float maxSize, float minSize) {
        if (TextUtils.isEmpty(text)) {
            return;
        }
        float size = maxSize;
        paint.setTextSize(size);
        while (size > minSize && paint.measureText(text) > GeoTagEink.WIDTH - 16) {
            size -= 2f;
            paint.setTextSize(size);
        }
        canvas.drawText(text, GeoTagEink.WIDTH / 2f, baselineY, paint);
    }

    private static void drawMultiline(
            Canvas canvas, String text, float top, float textSize, int color) {
        if (TextUtils.isEmpty(text)) {
            return;
        }
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(color);
        tp.setTextSize(textSize);
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        StaticLayout layout = StaticLayout.Builder
                .obtain(text, 0, text.length(), tp, GeoTagEink.WIDTH - 24)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(4f, 1f)
                .setIncludePad(false)
                .build();
        canvas.save();
        canvas.translate(12, top);
        layout.draw(canvas);
        canvas.restore();
    }

    private static void drawTopBar(Canvas canvas, String title) {
        Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        bar.setColor(Color.BLACK);
        canvas.drawRect(0, 0, GeoTagEink.WIDTH, 40, bar);
        Paint p = textPaint(Color.WHITE, 18f, true);
        drawCentered(canvas, title, 28, p);
        Paint accent = new Paint();
        accent.setColor(0xFFE53935);
        canvas.drawRect(0, 40, GeoTagEink.WIDTH, 46, accent);
    }

    private static void drawBottomLine(Canvas canvas) {
        Paint accent = new Paint();
        accent.setColor(0xFFE53935);
        canvas.drawRect(0, GeoTagEink.HEIGHT - 8, GeoTagEink.WIDTH, GeoTagEink.HEIGHT, accent);
        Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
        box.setStyle(Paint.Style.STROKE);
        box.setStrokeWidth(2f);
        box.setColor(Color.BLACK);
        canvas.drawRoundRect(new RectF(8, 54, GeoTagEink.WIDTH - 8, GeoTagEink.HEIGHT - 16),
                6, 6, box);
    }
}
