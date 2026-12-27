package org.bili.rust.ui;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.widget.TextView;

import org.bili.rust.bridge.BiliModels;

import java.util.List;

/** Renders Rust-parsed rich segments (text + inline emote images) into a TextView. */
public final class RichTextHelper {
    private RichTextHelper() {}

    public static void apply(TextView tv, List<BiliModels.RichSegment> segments, String fallbackText) {
        if (tv == null) return;
        if (segments == null || segments.isEmpty()) {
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
            } else {
                sb.append(text);
            }
        }
        tv.setText(sb);
    }

    /** Long-press selects text with system handles (partial + select-all copy). */
    public static void makeSelectable(TextView tv) {
        if (tv == null) return;
        tv.setTextIsSelectable(true);
        tv.setFocusable(false);
        tv.setFocusableInTouchMode(false);
    }
}
