package org.bili.rust.tv;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.ui.AspectRatioFrameLayout;
import org.bili.rust.ui.IconHelper;
import org.bili.rust.ui.ImageLoader;
import org.bili.rust.ui.ThemeHelper;
import org.bili.rust.ui.UiPrefs;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure 10-foot dark-cinema TV Bangumi adapter.
 * Renders only non-focusable section headers (full span) and D-Pad focusable
 * 3:4 portrait poster cards with smooth focus scale-up and accent border.
 */
public final class TvBangumiAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    public interface OnItemClickListener {
        void onClick(BiliModels.BangumiItem item);
    }

    public interface OnItemFocusListener {
        void onFocus(BiliModels.BangumiItem item, int adapterPos);
    }

    private final OnItemClickListener clickListener;
    private OnItemFocusListener focusListener;
    private final List<Object> rows = new ArrayList<>(); // String=section title, BangumiItem=poster

    public TvBangumiAdapter(OnItemClickListener clickListener) {
        this.clickListener = clickListener;
    }

    public void setOnItemFocusListener(OnItemFocusListener l) {
        this.focusListener = l;
    }

    public void setSections(List<BiliModels.BangumiSection> sections) {
        rows.clear();
        if (sections != null) {
            for (BiliModels.BangumiSection s : sections) {
                if (s == null || s.items == null || s.items.isEmpty()) continue;
                if (s.title != null && !s.title.isEmpty()) {
                    rows.add(s.title);
                }
                rows.addAll(s.items);
            }
        }
        notifyDataSetChanged();
    }

    public int appendItemsToLastSection(List<BiliModels.BangumiItem> more) {
        if (more == null || more.isEmpty()) return 0;
        int start = rows.size();
        rows.addAll(more);
        notifyItemRangeInserted(start, more.size());
        return more.size();
    }

    public boolean isFullSpan(int pos) {
        return pos >= 0 && pos < rows.size() && rows.get(pos) instanceof String;
    }

    public int firstPosterPosition() {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i) instanceof BiliModels.BangumiItem) return i;
        }
        return -1;
    }

    @Override
    public int getItemViewType(int pos) {
        return rows.get(pos) instanceof String ? 0 : 1;
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    private static int tvAccent(Context ctx) {
        return ThemeHelper.paletteById(UiPrefs.get(ctx).getThemePalette()).accentColor;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        Context ctx = parent.getContext();
        if (type == 0) {
            TextView tv = new TextView(ctx);
            tv.setTextSize(18f);
            tv.setTypeface(null, Typeface.BOLD);
            tv.setTextColor(0xFFFFFFFF);
            tv.setFocusable(false);
            tv.setPadding(IconHelper.dp(ctx, 4), IconHelper.dp(ctx, 18),
                    IconHelper.dp(ctx, 4), IconHelper.dp(ctx, 10));
            tv.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new Holder(tv);
        }
        return new Holder(buildPosterCard(ctx));
    }

    private View buildPosterCard(Context ctx) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        int p = IconHelper.dp(ctx, 8);
        card.setPadding(p, p, p, IconHelper.dp(ctx, 10));
        RecyclerView.LayoutParams rlp = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int m = IconHelper.dp(ctx, 6);
        rlp.setMargins(m, m, m, IconHelper.dp(ctx, 10));
        card.setLayoutParams(rlp);
        card.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_tv_card_focus);

        AspectRatioFrameLayout coverWrap = new AspectRatioFrameLayout(ctx);
        coverWrap.setAspectRatio(0.75f);
        GradientDrawable clipBg = new GradientDrawable();
        clipBg.setColor(0xFF23252C);
        clipBg.setCornerRadius(IconHelper.dp(ctx, 8));
        coverWrap.setBackground(clipBg);
        coverWrap.setClipToOutline(true);

        ImageView cover = new ImageView(ctx);
        cover.setTag("cover");
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverWrap.addView(cover, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView badge = new TextView(ctx);
        badge.setTag("badge");
        badge.setTextSize(11f);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setTextColor(0xFFFFFFFF);
        badge.setPadding(IconHelper.dp(ctx, 7), IconHelper.dp(ctx, 2),
                IconHelper.dp(ctx, 7), IconHelper.dp(ctx, 2));
        GradientDrawable bb = new GradientDrawable();
        bb.setColor(tvAccent(ctx));
        bb.setCornerRadius(IconHelper.dp(ctx, 5));
        badge.setBackground(bb);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        blp.leftMargin = IconHelper.dp(ctx, 6);
        blp.topMargin = IconHelper.dp(ctx, 6);
        coverWrap.addView(badge, blp);

        TextView index = new TextView(ctx);
        index.setTag("index");
        index.setTextSize(11f);
        index.setTextColor(0xFFFFFFFF);
        index.setPadding(IconHelper.dp(ctx, 7), IconHelper.dp(ctx, 2),
                IconHelper.dp(ctx, 7), IconHelper.dp(ctx, 2));
        GradientDrawable ib = new GradientDrawable();
        ib.setColor(0xB3000000);
        ib.setCornerRadius(IconHelper.dp(ctx, 5));
        index.setBackground(ib);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        ilp.rightMargin = IconHelper.dp(ctx, 6);
        ilp.bottomMargin = IconHelper.dp(ctx, 6);
        coverWrap.addView(index, ilp);

        card.addView(coverWrap);

        TextView title = new TextView(ctx);
        title.setTag("title");
        title.setTextSize(14.5f);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(0xFFFFFFFF);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(IconHelper.dp(ctx, 2), IconHelper.dp(ctx, 8), IconHelper.dp(ctx, 2), 0);
        card.addView(title);

        TextView sub = new TextView(ctx);
        sub.setTag("sub");
        sub.setTextSize(12f);
        sub.setTextColor(0xFFB8BDC4);
        sub.setMaxLines(1);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(IconHelper.dp(ctx, 2), IconHelper.dp(ctx, 2), IconHelper.dp(ctx, 2), 0);
        card.addView(sub);

        return card;
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int pos) {
        if (getItemViewType(pos) == 0) {
            ((TextView) h.itemView).setText((String) rows.get(pos));
            return;
        }
        BiliModels.BangumiItem item = (BiliModels.BangumiItem) rows.get(pos);
        Context ctx = h.itemView.getContext();
        int accent = tvAccent(ctx);

        ImageView cover = h.itemView.findViewWithTag("cover");
        ImageLoader.loadSized(cover, item.cover, 260, 346);

        TextView badge = h.itemView.findViewWithTag("badge");
        String badgeText = item.badge != null ? item.badge : "";
        badge.setText(badgeText);
        badge.setVisibility(badgeText.isEmpty() ? View.GONE : View.VISIBLE);
        if (badge.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) badge.getBackground()).setColor(accent);
        }

        TextView index = h.itemView.findViewWithTag("index");
        String indexText = item.indexShow != null ? item.indexShow : "";
        index.setText(indexText);
        index.setVisibility(indexText.isEmpty() ? View.GONE : View.VISIBLE);

        TextView title = h.itemView.findViewWithTag("title");
        title.setText(item.title != null ? item.title : "");
        title.setTextColor(h.itemView.hasFocus() ? accent : 0xFFFFFFFF);

        String score = item.score != null && !item.score.startsWith("BV") ? item.score : "";
        String stat = item.stat != null ? item.stat : "";
        String subText = score.isEmpty() ? stat : (stat.isEmpty() ? score + "分" : score + "分 · " + stat);
        ((TextView) h.itemView.findViewWithTag("sub")).setText(subText);

        org.bili.rust.ui.MotionHelper.resetTvFocus(h.itemView, h.itemView.hasFocus(), 1.05f);
        h.itemView.setOnFocusChangeListener((v, hasFocus) -> {
            org.bili.rust.ui.MotionHelper.animateTvFocus(v, hasFocus, 1.05f);
            title.setTextColor(hasFocus ? accent : 0xFFFFFFFF);
            if (hasFocus && focusListener != null) {
                int adapterPos = h.getBindingAdapterPosition();
                if (adapterPos != RecyclerView.NO_POSITION) {
                    focusListener.onFocus(item, adapterPos);
                }
            }
        });
        h.itemView.setOnClickListener(v -> {
            if (clickListener != null) clickListener.onClick(item);
        });
    }

    static final class Holder extends RecyclerView.ViewHolder {
        Holder(View v) {
            super(v);
        }
    }
}
