package org.bili.rust.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;

import java.util.ArrayList;
import java.util.List;

/**
 * Official-style bangumi page: sub-tabs （番剧/国创/UP动画/少儿）, entry row,
 * then section titles with 3-column poster cards. Real PGC data only;
 * member badges are already dropped in Rust (de-commercialised).
 */
public final class BangumiAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    public interface Listener {
        void onSubTab(int index);
        void onEntry(String label);
        void onItem(BiliModels.BangumiItem item);
    }

    private static final String[] SUB_TABS = {"番剧", "国创", "UP动画", "少儿"};
    private static final String[] ENTRIES = {"热门榜", "我追看", "继续观看", "本周推荐", "时间表"};

    private final Listener listener;
    private int subTab = 0;
    private final List<String> extraTabs = new ArrayList<>();
    private final List<Object> rows = new ArrayList<>(); // String=section, BangumiItem=poster

    public BangumiAdapter(Listener listener) { this.listener = listener; }

    public void setExtraTabs(List<String> labels) {
        extraTabs.clear();
        if (labels != null) extraTabs.addAll(labels);
        notifyItemChanged(0);
    }

    public void setSubTab(int index) { subTab = index; notifyItemChanged(0); }

    public void setSections(List<BiliModels.BangumiSection> sections) {
        rows.clear();
        if (sections != null) for (BiliModels.BangumiSection s : sections) {
            rows.add(s.title);
            rows.addAll(s.items);
        }
        notifyDataSetChanged();
    }

    public int appendItemsToLastSection(List<BiliModels.BangumiItem> more) {
        if (more == null || more.isEmpty()) return 0;
        int start = rows.size() + 1;
        rows.addAll(more);
        notifyItemRangeInserted(start, more.size());
        return more.size();
    }

    public int sectionPosition(String title) {
        for (int i = 0; i < rows.size(); i++) {
            if (title.equals(rows.get(i))) return i + 1;
        }
        return -1;
    }

    @Override public int getItemViewType(int pos) {
        if (pos <= 0 || pos - 1 >= rows.size()) return 0;
        return rows.get(pos - 1) instanceof String ? 1 : 2;
    }

    @Override public int getItemCount() { return rows.size() + 1; }

    public boolean isFullSpan(int pos) {
        if (pos <= 0 || pos - 1 >= rows.size()) return true;
        return getItemViewType(pos) != 2;
    }

    @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
        Context ctx = parent.getContext();
        if (type == 0) return new Holder(buildHeader(ctx));
        if (type == 1) {
            TextView tv = new TextView(ctx);
            tv.setTextSize(17f); tv.setTypeface(null, Typeface.BOLD);
            tv.setTextColor(ThemeHelper.textPrimary(ctx));
            int p = IconHelper.dp(ctx, 14);
            tv.setPadding(p, IconHelper.dp(ctx, 18), p, IconHelper.dp(ctx, 8));
            tv.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new Holder(tv);
        }
        return new Holder(buildPoster(ctx));
    }

    private View buildHeader(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        HorizontalScrollView tabScroll = new HorizontalScrollView(ctx);
        tabScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tabs = new LinearLayout(ctx);
        tabs.setTag("subtab_bar");
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(IconHelper.dp(ctx, 8), IconHelper.dp(ctx, 6), IconHelper.dp(ctx, 8), 0);
        populateSubTabs(ctx, tabs);
        tabScroll.addView(tabs);
        root.addView(tabScroll);
        HorizontalScrollView scroll = new HorizontalScrollView(ctx);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout entries = new LinearLayout(ctx);
        entries.setOrientation(LinearLayout.HORIZONTAL);
        entries.setPadding(IconHelper.dp(ctx, 10), IconHelper.dp(ctx, 4), IconHelper.dp(ctx, 10), IconHelper.dp(ctx, 6));
        for (String e : ENTRIES) {
            TextView tv = new TextView(ctx);
            tv.setText(e); tv.setTextSize(13.5f);
            tv.setTextColor(ThemeHelper.textPrimary(ctx));
            tv.setGravity(Gravity.CENTER);
            tv.setMinHeight(IconHelper.dp(ctx, 40));
            tv.setPadding(IconHelper.dp(ctx, 14), 0, IconHelper.dp(ctx, 14), 0);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(ThemeHelper.brandPinkSoft(ctx));
            bg.setCornerRadius(IconHelper.dp(ctx, 20));
            tv.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = IconHelper.dp(ctx, 8);
            tv.setLayoutParams(lp);
            tv.setOnClickListener(v -> { if (listener != null) listener.onEntry(e); });
            entries.addView(tv);
        }
        scroll.addView(entries);
        root.addView(scroll);
        return root;
    }

    private View buildPoster(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = IconHelper.dp(ctx, 5);
        root.setPadding(p, p, p, p);
        root.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AspectRatioFrameLayout coverWrap = new AspectRatioFrameLayout(ctx);
        coverWrap.setAspectRatio(0.75f);
        ImageView cover = new ImageView(ctx);
        cover.setTag("cover");
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverWrap.addView(cover, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView badge = new TextView(ctx);
        badge.setTag("badge"); badge.setTextSize(10.5f);
        badge.setTextColor(0xFFFFFFFF);
        badge.setPadding(IconHelper.dp(ctx, 5), IconHelper.dp(ctx, 1),
                IconHelper.dp(ctx, 5), IconHelper.dp(ctx, 1));
        GradientDrawable bb = new GradientDrawable();
        bb.setColor(ThemeHelper.brandPink(ctx));
        bb.setCornerRadius(IconHelper.dp(ctx, 4));
        badge.setBackground(bb);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.TOP | Gravity.START;
        blp.leftMargin = IconHelper.dp(ctx, 4); blp.topMargin = IconHelper.dp(ctx, 4);
        coverWrap.addView(badge, blp);
        TextView index = new TextView(ctx);
        index.setTag("index"); index.setTextSize(10.5f);
        index.setTextColor(0xFFFFFFFF);
        index.setPadding(IconHelper.dp(ctx, 5), IconHelper.dp(ctx, 1),
                IconHelper.dp(ctx, 5), IconHelper.dp(ctx, 1));
        GradientDrawable ib = new GradientDrawable();
        ib.setColor(0x99000000); ib.setCornerRadius(IconHelper.dp(ctx, 4));
        index.setBackground(ib);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.gravity = Gravity.BOTTOM | Gravity.END;
        ilp.rightMargin = IconHelper.dp(ctx, 4); ilp.bottomMargin = IconHelper.dp(ctx, 4);
        coverWrap.addView(index, ilp);
        root.addView(coverWrap);
        TextView title = new TextView(ctx);
        title.setTag("title"); title.setTextSize(13.5f);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(ThemeHelper.textPrimary(ctx));
        title.setMaxLines(1); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(0, IconHelper.dp(ctx, 5), 0, 0);
        root.addView(title);
        TextView sub = new TextView(ctx);
        sub.setTag("sub"); sub.setTextSize(11.5f);
        sub.setTextColor(ThemeHelper.textSecondary(ctx));
        sub.setMaxLines(1); sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        root.addView(sub);
        return root;
    }

    private void populateSubTabs(Context ctx, LinearLayout tabs) {
        tabs.removeAllViews();
        int total = SUB_TABS.length + extraTabs.size();
        for (int i = 0; i < total; i++) {
            final int idx = i;
            String label = i < SUB_TABS.length ? SUB_TABS[i] : extraTabs.get(i - SUB_TABS.length);
            TextView tv = new TextView(ctx);
            tv.setText(label);
            tv.setTextSize(15.5f);
            tv.setGravity(Gravity.CENTER);
            tv.setMinHeight(IconHelper.dp(ctx, 44));
            tv.setPadding(IconHelper.dp(ctx, 14), 0, IconHelper.dp(ctx, 14), 0);
            tv.setTag("subtab" + i);
            tv.setFocusable(true);
            tv.setClickable(true);
            tv.setTextColor(idx == subTab ? ThemeHelper.brandPink(ctx) : ThemeHelper.textPrimary(ctx));
            tv.setTypeface(null, Typeface.BOLD);
            tv.setOnClickListener(v -> { if (listener != null) listener.onSubTab(idx); });
            tabs.addView(tv);
        }
    }

    @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int pos) {
        int type = getItemViewType(pos);
        if (type == 0) {
            LinearLayout bar = h.itemView.findViewWithTag("subtab_bar");
            if (bar != null) {
                populateSubTabs(bar.getContext(), bar);
            }
            return;
        }
        if (type == 1) {
            ((TextView) h.itemView).setText((String) rows.get(pos - 1));
            return;
        }
        BiliModels.BangumiItem item = (BiliModels.BangumiItem) rows.get(pos - 1);
        ImageView cover = h.itemView.findViewWithTag("cover");
        ImageLoader.loadSized(cover, item.cover, IconHelper.dp(h.itemView.getContext(), 240),
                IconHelper.dp(h.itemView.getContext(), 320));
        TextView badge = h.itemView.findViewWithTag("badge");
        badge.setText(item.badge);
        badge.setVisibility(item.badge.isEmpty() ? View.GONE : View.VISIBLE);
        TextView index = h.itemView.findViewWithTag("index");
        index.setText(item.indexShow);
        index.setVisibility(item.indexShow.isEmpty() ? View.GONE : View.VISIBLE);
        ((TextView) h.itemView.findViewWithTag("title")).setText(item.title);
        String sub = item.score.isEmpty() ? item.stat
                : (item.stat.isEmpty() ? item.score + "分" : item.score + "分 · " + item.stat);
        ((TextView) h.itemView.findViewWithTag("sub")).setText(sub);
        h.itemView.setFocusable(true); h.itemView.setClickable(true);
        h.itemView.setOnClickListener(v -> { if (listener != null) listener.onItem(item); });
    }

    static final class Holder extends RecyclerView.ViewHolder {
        Holder(View v) { super(v); }
    }
}
