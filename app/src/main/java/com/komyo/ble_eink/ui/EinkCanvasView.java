package com.komyo.ble_eink.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import com.komyo.ble_eink.eink.GeoTagEink;

/**
 * 176×264 逻辑像素画布编辑器（黑/白/红），Demo UI 用。
 * 176×264 logical-pixel canvas editor (B/W/R) for the demo UI.
 */
public class EinkCanvasView extends View {

    private static final int[] ARGB = {
            Color.BLACK,
            Color.WHITE,
            0xFFE53935
    };

    private final int[] pixels = new int[GeoTagEink.WIDTH * GeoTagEink.HEIGHT];
    private final Bitmap bitmap = Bitmap.createBitmap(
            GeoTagEink.WIDTH, GeoTagEink.HEIGHT, Bitmap.Config.ARGB_8888);
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);

    private int brushColor = GeoTagEink.PIX_BLACK;
    private int brushRadius = 3;
    private float scaleX = 1f;
    private float scaleY = 1f;

    public EinkCanvasView(Context context) {
        super(context);
        init();
    }

    public EinkCanvasView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public EinkCanvasView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        clearCanvas();
    }

    public void setBrushColor(int colorIndex) {
        if (colorIndex == GeoTagEink.PIX_BLACK || colorIndex == GeoTagEink.PIX_RED) {
            brushColor = colorIndex;
        } else {
            brushColor = GeoTagEink.PIX_WHITE;
        }
    }

    public int getBrushColor() {
        return brushColor;
    }

    public void setBrushRadius(int radius) {
        brushRadius = Math.max(0, Math.min(20, radius));
    }

    public void fill(int colorIndex) {
        int c = colorIndex == GeoTagEink.PIX_BLACK || colorIndex == GeoTagEink.PIX_RED
                ? colorIndex : GeoTagEink.PIX_WHITE;
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = c;
        }
        syncBitmap();
        invalidate();
    }

    /** 清空为白底 */
    public void clearCanvas() {
        fill(GeoTagEink.PIX_WHITE);
    }

    /** 写入已量化好的逻辑像素（长度须为 WIDTH*HEIGHT） */
    public void loadPixels(int[] src) {
        if (src == null || src.length != pixels.length) {
            throw new IllegalArgumentException("像素数组须为 " + pixels.length);
        }
        System.arraycopy(src, 0, pixels, 0, pixels.length);
        syncBitmap();
        invalidate();
    }

    /** 任意位图：默认铺满 + 量化黑白红后载入画布 */
    public void loadFromBitmap(Bitmap src) {
        loadPixels(GeoTagEink.quantizeBitmap(src, GeoTagEink.ScaleMode.COVER));
    }

    public void loadFromBitmap(Bitmap src, GeoTagEink.ScaleMode mode) {
        loadPixels(GeoTagEink.quantizeBitmap(src, mode));
    }

    /** 黑 / 白 / 红 三色竖条 */
    public void loadThreeColorBars() {
        int band = GeoTagEink.WIDTH / 3;
        for (int y = 0; y < GeoTagEink.HEIGHT; y++) {
            for (int x = 0; x < GeoTagEink.WIDTH; x++) {
                int c;
                if (x < band) {
                    c = GeoTagEink.PIX_BLACK;
                } else if (x < band * 2) {
                    c = GeoTagEink.PIX_WHITE;
                } else {
                    c = GeoTagEink.PIX_RED;
                }
                pixels[y * GeoTagEink.WIDTH + x] = c;
            }
        }
        syncBitmap();
        invalidate();
    }

    public byte[] encodeFrame() {
        return GeoTagEink.encodePixels(pixels);
    }

    private void syncBitmap() {
        int[] argb = new int[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            int c = pixels[i];
            if (c < 0 || c > GeoTagEink.PIX_RED) {
                c = GeoTagEink.PIX_WHITE;
            }
            argb[i] = ARGB[c];
        }
        bitmap.setPixels(argb, 0, GeoTagEink.WIDTH, 0, 0, GeoTagEink.WIDTH, GeoTagEink.HEIGHT);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        scaleX = w / (float) GeoTagEink.WIDTH;
        scaleY = h / (float) GeoTagEink.HEIGHT;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawBitmap(bitmap, null,
                new android.graphics.RectF(0, 0, getWidth(), getHeight()), paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN
                || action == MotionEvent.ACTION_MOVE
                || action == MotionEvent.ACTION_POINTER_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(true);
            paintAt(event.getX(), event.getY());
            return true;
        }
        return super.onTouchEvent(event);
    }

    private void paintAt(float viewX, float viewY) {
        int cx = (int) (viewX / scaleX);
        int cy = (int) (viewY / scaleY);
        boolean changed = false;
        int r = brushRadius;
        int argb = ARGB[brushColor];
        for (int dy = -r; dy <= r; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                if (dx * dx + dy * dy > r * r) {
                    continue;
                }
                int x = cx + dx;
                int y = cy + dy;
                if (x < 0 || y < 0 || x >= GeoTagEink.WIDTH || y >= GeoTagEink.HEIGHT) {
                    continue;
                }
                int idx = y * GeoTagEink.WIDTH + x;
                if (pixels[idx] != brushColor) {
                    pixels[idx] = brushColor;
                    bitmap.setPixel(x, y, argb);
                    changed = true;
                }
            }
        }
        if (changed) {
            invalidate();
        }
    }
}
