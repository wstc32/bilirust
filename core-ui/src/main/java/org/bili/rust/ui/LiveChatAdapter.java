package org.bili.rust.ui;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Live room chat bubbles: level badge, fan medal, 房管 tag, coloured uname,
 * body on a rounded translucent bubble; enter/follow/share as system lines.
 * Paid SC/gift events are dropped in Rust and never reach here.
 */
public final class LiveChatAdapter extends RecyclerView.Adapter<LiveChatAdapter.Holder> {
    private static final int TYPE_DANMU = 0;
    private static final int TYPE_SYSTEM = 1;
    private static final int MAX_MESSAGES = 200;
    private static final int MAX_SEEN_KEYS = 1000;
    private static final int[] NAME_COLORS = {
            0xFF00A1D6, 0xFFFB7299, 0xFF23C9A8, 0xFFF5A623, 0xFF9B7EDE, 0xFF4C8DFF};
    private final List<BiliModels.LiveDanmakuMsg> items = new ArrayList<>();
    private final Set<String> seenKeys = new LinkedHashSet<>();
    private boolean overlayMode;

    private static String messageKey(BiliModels.LiveDanmakuMsg m) {
        return m.kind + "|" + m.uid + "|" + m.timeline + "|" + m.text;
    }

    private boolean recordSeenKey(String key) {
        if (!seenKeys.add(key)) return false;
        while (seenKeys.size() > MAX_SEEN_KEYS) {
            Iterator<String> it = seenKeys.iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
        return true;
    }

    /** Portrait overlay: bubbles translucent dark with white text. */
    public void setOverlayMode(boolean overlay) {
        if (overlayMode != overlay) {
            overlayMode = overlay;
            notifyDataSetChanged();
        }
    }

    public List<BiliModels.LiveDanmakuMsg> appendNewMessages(List<BiliModels.LiveDanmakuMsg> incoming) {
        List<BiliModels.LiveDanmakuMsg> added = new ArrayList<>();
        if (incoming == null || incoming.isEmpty()) return added;
        int start = items.size();
        for (BiliModels.LiveDanmakuMsg m : incoming) {
            if (m == null) continue;
            boolean system = m.kind != null && !"danmu".equals(m.kind);
            if (!system && (m.text == null || m.text.isEmpty())) continue;
            if (recordSeenKey(messageKey(m))) {
                items.add(m);
                added.add(m);
            }
        }
        if (added.isEmpty()) return added;
        if (items.size() > MAX_MESSAGES) {
            int drop = items.size() - MAX_MESSAGES;
            items.subList(0, drop).clear();
            notifyDataSetChanged();
        } else {
            notifyItemRangeInserted(start, added.size());
        }
        return added;
    }

    public void addLocalMessage(String uname, String text) {
        if (text == null || text.isEmpty()) return;
        BiliModels.LiveDanmakuMsg m = new BiliModels.LiveDanmakuMsg();
        m.uid = -1;
        m.uname = (uname != null && !uname.isEmpty()) ? uname : "我";
        m.text = text;
        m.kind = "danmu";
        m.timeline = String.valueOf(System.currentTimeMillis());
        if (!recordSeenKey(messageKey(m))) return;
        items.add(m);
        if (items.size() > MAX_MESSAGES) {
            int drop = items.size() - MAX_MESSAGES;
            items.subList(0, drop).clear();
            notifyDataSetChanged();
        } else {
            notifyItemInserted(items.size() - 1);
        }
    }

    public void clear() {
        items.clear();
        seenKeys.clear();
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        BiliModels.LiveDanmakuMsg m = items.get(position);
        return (m.kind != null && !"danmu".equals(m.kind)) ? TYPE_SYSTEM : TYPE_DANMU;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        android.content.Context ctx = parent.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;
        FrameLayout wrap = new FrameLayout(ctx);
        wrap.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView tv = new TextView(ctx);
        tv.setLineSpacing(0f, 1.25f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (viewType == TYPE_SYSTEM) {
            tv.setTextSize(11.5f);
            tv.setPadding((int) (12 * d), (int) (3 * d), (int) (12 * d), (int) (3 * d));
            lp.gravity = Gravity.CENTER_HORIZONTAL;
        } else {
            tv.setTextSize(13f);
            tv.setPadding((int) (10 * d), (int) (5 * d), (int) (10 * d), (int) (5 * d));
            lp.gravity = Gravity.START;
            lp.setMarginStart((int) (10 * d));
            lp.setMarginEnd((int) (40 * d));
            lp.topMargin = (int) (3 * d);
            lp.bottomMargin = (int) (3 * d);
        }
        tv.setLayoutParams(lp);
        wrap.addView(tv);
        return new Holder(wrap, tv);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        BiliModels.LiveDanmakuMsg m = items.get(position);
        android.content.Context ctx = h.tv.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;
        if (getItemViewType(position) == TYPE_SYSTEM) {
            String verb = "enter".equals(m.kind) ? "进入直播间"
                    : "follow".equals(m.kind) ? "关注了主播" : "分享了直播间";
            h.tv.setText((m.uname != null ? m.uname : "观众") + " " + verb);
            h.tv.setTextColor(overlayMode ? 0xCCFFFFFF : ThemeHelper.textSecondary(ctx));
            h.tv.setBackground(null);
            return;
        }
        GradientDrawable bubble = new GradientDrawable();
        bubble.setShape(GradientDrawable.RECTANGLE);
        bubble.setCornerRadius(14 * d);
        bubble.setColor(overlayMode ? 0x4D000000
                : androidx.core.content.ContextCompat.getColor(ctx, R.color.cinema_surface_2));
        h.tv.setBackground(bubble);

        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (m.userLevel > 0) {
            int s = sb.length();
            sb.append(" UL").append(String.valueOf(m.userLevel)).append(" ");
            sb.setSpan(new BackgroundColorSpan(0xFF00A1D6), s, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(0xFFFFFFFF), s, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(" ");
        }
        if (m.medalName != null && !m.medalName.isEmpty() && m.medalLevel > 0) {
            int s = sb.length();
            sb.append(" ").append(m.medalName).append(" ")
                    .append(String.valueOf(m.medalLevel)).append(" ");
            int medalBg = m.medalColor > 0 ? (0xFF000000 | (int) (m.medalColor & 0xFFFFFF))
                    : 0xFFFB7299;
            sb.setSpan(new BackgroundColorSpan(medalBg), s, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(0xFFFFFFFF), s, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(" ");
        }
        if (m.isAdmin) {
            int s = sb.length();
            sb.append(" 房管 ");
            sb.setSpan(new BackgroundColorSpan(0xFFF5A623), s, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(0xFFFFFFFF), s, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(" ");
        }
        int us = sb.length();
        sb.append(m.uname != null && !m.uname.isEmpty() ? m.uname : "观众").append("：");
        int nameColor = m.uid == -1
                ? (overlayMode ? 0xFFFF7AA3 : ThemeHelper.brandPink(h.itemView.getContext()))
                : NAME_COLORS[(int) (Math.abs(m.uid) % NAME_COLORS.length)];
        sb.setSpan(new ForegroundColorSpan(nameColor), us, sb.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new StyleSpan(Typeface.BOLD), us, sb.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int ts = sb.length();
        sb.append(m.text != null ? m.text : "");
        sb.setSpan(new ForegroundColorSpan(overlayMode ? 0xFFFFFFFF
                        : ThemeHelper.textPrimary(ctx)), ts, sb.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        h.tv.setText(sb);
    }

    @Override
    public int getItemCount() { return items.size(); }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView tv;
        Holder(@NonNull FrameLayout wrap, TextView tv) {
            super(wrap);
            this.tv = tv;
        }
    }
}
