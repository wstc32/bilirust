package org.bili.rust.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.text.style.ReplacementSpan;
import android.view.View;

import java.lang.ref.WeakReference;

/** Inline lazily-loaded Bilibili emote image span inside comment text. */
final class EmoteSpan extends ReplacementSpan {
    private final String url;
    private final String token;
    private final float sizePx;
    private final boolean exactSquare;
    private final WeakReference<View> host;
    private Bitmap bitmap;
    private boolean requested;

    EmoteSpan(String url, String token, float sizePx, View host) {
        this(url, token, sizePx, host, false);
    }

    EmoteSpan(String url, String token, float sizePx, View host, boolean exactSquare) {
        this.url = url;
        this.token = token;
        this.sizePx = sizePx;
        this.host = new WeakReference<>(host);
        this.exactSquare = exactSquare;
    }

    @Override
    public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
        int h = Math.round(sizePx);
        if (fm != null) {
            fm.ascent = -(int) (h * 0.85f);
            fm.descent = (int) (h * 0.15f);
            fm.top = fm.ascent;
            fm.bottom = fm.descent;
        }
        return Math.round(exactSquare ? sizePx : sizePx * 1.15f);
    }

    @Override
    public void draw(Canvas canvas, CharSequence text, int start, int end, float x,
                     int top, int ascent, int descent, Paint paint) {
        if (bitmap == null) {
            if (url == null || url.isEmpty()) {
                // No image data (collectible pack): draw a quiet placeholder
                // instead of leaking the raw bracket token.
                Paint ph = new Paint(Paint.ANTI_ALIAS_FLAG);
                android.view.View hv = host != null ? host.get() : null;
                int softBg = hv != null ? ThemeHelper.brandPinkSoft(hv.getContext()) : 0x24FB7299;
                int fgCol = hv != null ? ThemeHelper.brandPink(hv.getContext()) : 0xFFFB7299;
                ph.setColor(softBg);
                float w = exactSquare ? sizePx : sizePx * 1.15f;
                canvas.drawRoundRect(x + 1, top + 1, x + w - 1, top + sizePx - 1,
                        sizePx * 0.22f, sizePx * 0.22f, ph);
                ph.setColor(fgCol);
                ph.setTextSize(sizePx * 0.42f);
                ph.setTextAlign(Paint.Align.CENTER);
                canvas.drawText("表情", x + w / 2f,
                        top + sizePx / 2f + sizePx * 0.15f, ph);
                return;
            }
            if (!requested) {
                requested = true;
                EmoteManager.fetchAsync(url, bmp -> {
                    bitmap = bmp;
                    View v = host.get();
                    if (v != null) {
                        v.post(() -> {
                            v.invalidate();
                            v.requestLayout();
                        });
                    }
                });
            }
            canvas.drawText(text, start, end, x, top - ascent, paint);
            return;
        }
        int w;
        int h;
        if (exactSquare) {
            // Fill the square exactly so spliced pack parts have no seam.
            w = Math.round(sizePx);
            h = Math.round(sizePx);
        } else {
            float scale = Math.min(sizePx / bitmap.getWidth(), sizePx / bitmap.getHeight());
            w = Math.max(1, Math.round(bitmap.getWidth() * scale));
            h = Math.max(1, Math.round(bitmap.getHeight() * scale));
        }
        int lineHeight = Math.max(h, descent - ascent);
        int y = top + Math.max(0, (lineHeight - h) / 2);
        canvas.drawBitmap(bitmap, null,
                new Rect(Math.round(x), y, Math.round(x) + w, y + h), paint);
    }
}
