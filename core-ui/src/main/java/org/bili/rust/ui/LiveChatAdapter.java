package org.bili.rust.ui;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * PiliPlus-style real-time live room chat/danmaku adapter.
 */
public final class LiveChatAdapter extends RecyclerView.Adapter<LiveChatAdapter.Holder> {
    private static final int MAX_MESSAGES = 200;
    private final List<BiliModels.LiveDanmakuMsg> items = new ArrayList<>();
    private final Set<String> seenKeys = new HashSet<>();

    /**
     * Appends only unseen messages and returns the newly added items (for overlaying on screen).
     */
    public List<BiliModels.LiveDanmakuMsg> appendNewMessages(List<BiliModels.LiveDanmakuMsg> incoming) {
        List<BiliModels.LiveDanmakuMsg> added = new ArrayList<>();
        if (incoming == null || incoming.isEmpty()) return added;
        int start = items.size();
        for (BiliModels.LiveDanmakuMsg m : incoming) {
            if (m == null || m.text == null || m.text.isEmpty()) continue;
            String key = m.uid + "|" + m.timeline + "|" + m.text;
            if (seenKeys.add(key)) {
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
        BiliModels.LiveDanmakuMsg m = new BiliModels.LiveDanmakuMsg();
        m.uid = -1;
        m.uname = (uname != null && !uname.isEmpty()) ? uname : "我";
        m.text = text;
        m.timeline = String.valueOf(System.currentTimeMillis());
        items.add(m);
        notifyItemInserted(items.size() - 1);
    }

    public void clear() {
        items.clear();
        seenKeys.clear();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        float d = parent.getResources().getDisplayMetrics().density;
        TextView tv = new TextView(parent.getContext());
        tv.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tv.setPadding((int) (12 * d), (int) (5 * d), (int) (12 * d), (int) (5 * d));
        tv.setTextSize(13.5f);
        tv.setLineSpacing(0f, 1.2f);
        return new Holder(tv);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        BiliModels.LiveDanmakuMsg m = items.get(position);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (m.medalName != null && !m.medalName.isEmpty() && m.medalLevel > 0) {
            int ms = sb.length();
            sb.append("[").append(m.medalName).append(" ").append(String.valueOf(m.medalLevel)).append("] ");
            sb.setSpan(new ForegroundColorSpan(0xFFFB7299), ms, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(Typeface.BOLD), ms, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        int us = sb.length();
        sb.append(m.uname != null && !m.uname.isEmpty() ? m.uname : "观众").append("：");
        int nameColor = (m.uid == -1) ? 0xFFD81B60 : 0xFF00A1D6;
        sb.setSpan(new ForegroundColorSpan(nameColor), us, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new StyleSpan(Typeface.BOLD), us, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        int ts = sb.length();
        sb.append(m.text != null ? m.text : "");
        sb.setSpan(new ForegroundColorSpan(ThemeHelper.textPrimary(h.tv.getContext())), ts, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        h.tv.setText(sb);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView tv;
        Holder(@NonNull TextView tv) {
            super(tv);
            this.tv = tv;
        }
    }
}
