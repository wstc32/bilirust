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
    private final WeakReference<View> host;
    private Bitmap bitmap;
    private boolean requested;

    EmoteSpan(String url, String token, float sizePx, View host) {
        this.url = url;
        this.token = token;
        this.sizePx = sizePx;
        this.host = new WeakReference<>(host);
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
        return Math.round(sizePx * 1.15f);
    }

    @Override
    public void draw(Canvas canvas, CharSequence text, int start, int end, float x,
                     int top, int ascent, int descent, Paint paint) {
        if (bitmap == null) {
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
        float scale = Math.min(sizePx / bitmap.getWidth(), sizePx / bitmap.getHeight());
        int w = Math.max(1, Math.round(bitmap.getWidth() * scale));
        int h = Math.max(1, Math.round(bitmap.getHeight() * scale));
        int lineHeight = Math.max(h, descent - ascent);
        int y = top + Math.max(0, (lineHeight - h) / 2);
        canvas.drawBitmap(bitmap, null,
                new Rect(Math.round(x), y, Math.round(x) + w, y + h), paint);
    }
}
