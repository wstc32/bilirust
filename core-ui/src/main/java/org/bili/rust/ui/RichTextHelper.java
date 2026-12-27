package org.bili.rust.ui;

import android.graphics.Color;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;

import org.bili.rust.bridge.BiliModels;

import java.util.List;

/**
 * Renders Rust-parsed rich segments into a TextView: text, inline emotes,
 * and clickable topic/@/web nodes (official blue). Goods nodes degrade to
 * plain text (no shopping card / purchase entry).
 */
public final class RichTextHelper {
    private RichTextHelper() {}

    public interface OnSegmentClickListener {
        /** kind = topic|at|web */
        void onSegmentClick(BiliModels.RichSegment segment);
    }

    private static final int LINK_BLUE = 0xFF00AEEC;
    private static final java.util.regex.Pattern NAKED_URL =
            java.util.regex.Pattern.compile("https?://\\S+|www\\.\\S+");

    /** Display text never shows a naked long URL (official short label). */
    static String shortenUrls(String text) {
        if (text == null) return "";
        return NAKED_URL.matcher(text).replaceAll("网页链接");
    }

    public static void apply(TextView tv, List<BiliModels.RichSegment> segments, String fallbackText) {
        apply(tv, segments, fallbackText, null);
    }

    public static void apply(TextView tv, List<BiliModels.RichSegment> segments,
                             String fallbackText, OnSegmentClickListener listener) {
        if (tv == null) return;
        if (segments == null || segments.isEmpty()) {
            fallbackText = shortenUrls(fallbackText);
            tv.setText(fallbackText != null ? fallbackText : "");
            // Let the emote panel resolve known tokens as a fallback.
            if (fallbackText != null && fallbackText.contains("[")) {
                android.text.SpannableString ss = new android.text.SpannableString(fallbackText);
                EmoteManager.getInstance().applyEmoteSpans(tv, ss);
                tv.setText(ss);
            }
            return;
        }
        float density = tv.getResources().getDisplayMetrics().density;
        SpannableStringBuilder sb = new SpannableStringBuilder();
        boolean hasLink = false;
        for (BiliModels.RichSegment seg : segments) {
            if (seg == null) continue;
            String text = seg.text != null ? seg.text : "";
            if ("emoji".equals(seg.kind)) {
                if (text.isEmpty()) text = "[表情]";
                int start = sb.length();
                sb.append(text);
                // size class 2 = large collectible emote; render square & gapless
                // so 前部/中部/后部 splice seamlessly.
                float sizePx = (seg.size >= 2 ? 40f : 20f) * density;
                sb.setSpan(new EmoteSpan(seg.url, text, sizePx, tv, true),
                        start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (("topic".equals(seg.kind) || "at".equals(seg.kind)
                    || "web".equals(seg.kind)) && !text.isEmpty()) {
                int start = sb.length();
                sb.append(text);
                hasLink = true;
                final BiliModels.RichSegment target = seg;
                sb.setSpan(new ClickableSpan() {
                    @Override
                    public void onClick(@NonNull View widget) {
                        if (listener != null) listener.onSegmentClick(target);
                    }

                    @Override
                    public void updateDrawState(@NonNull TextPaint ds) {
                        ds.setColor(LINK_BLUE);
                        ds.setUnderlineText(false);
                    }
                }, start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                // text and goods (plain-text degradation), URLs shortened.
                sb.append(shortenUrls(text));
            }
        }
        tv.setText(sb);
        if (hasLink && listener != null) {
            tv.setMovementMethod(LinkMovementMethod.getInstance());
            tv.setHighlightColor(Color.TRANSPARENT);
        }
    }

    /** Long-press selects text with system handles (partial + select-all copy). */
    public static void makeSelectable(TextView tv) {
        if (tv == null) return;
        tv.setTextIsSelectable(true);
        tv.setFocusable(false);
        tv.setFocusableInTouchMode(false);
    }
}
