package org.bili.rust.ui;

import android.content.Context;
import android.graphics.Color;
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
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;

import java.util.ArrayList;
import java.util.List;

/**
 * YouTube-style "Mine / Library" visual components:
 * 1. Horizontal Watch History thumbnail carousel (16:9 rounded cover + duration pill + progress bar + title + UP)
 * 2. Stacked-cover Media Library rows (Watch Later + real user Favorite Folders)
 */
public final class MineLibraryHelper {
    public interface OnVideoClick {
        void onClick(BiliModels.VideoCard card);
    }

    private MineLibraryHelper() {}

    public static final class HistoryStripAdapter extends RecyclerView.Adapter<HistoryStripAdapter.Holder> {
        private final List<BiliModels.VideoCard> items = new ArrayList<>();
        private final OnVideoClick onClick;

        public HistoryStripAdapter(OnVideoClick onClick) {
            this.onClick = onClick;
        }

        public void setItems(List<BiliModels.VideoCard> list) {
            items.clear();
            if (list != null) {
                int limit = Math.min(list.size(), 15);
                for (int i = 0; i < limit; i++) items.add(list.get(i));
            }
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context ctx = parent.getContext();
            float d = ctx.getResources().getDisplayMetrics().density;
            int cardW = (int) (164 * d);
            int thumbH = (int) (92 * d);

            LinearLayout root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.VERTICAL);
            RecyclerView.LayoutParams rlp = new RecyclerView.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMarginEnd((int) (12 * d));
            root.setLayoutParams(rlp);

            FrameLayout thumbBox = new FrameLayout(ctx);
            GradientDrawable thumbBg = new GradientDrawable();
            thumbBg.setColor(ContextCompat.getColor(ctx, R.color.cinema_surface_3));
            thumbBg.setCornerRadius(10 * d);
            thumbBox.setBackground(thumbBg);
            thumbBox.setClipToOutline(true);

            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumbBox.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            TextView tvDur = new TextView(ctx);
            tvDur.setTextColor(Color.WHITE);
            tvDur.setTextSize(10.5f);
            tvDur.setTypeface(null, android.graphics.Typeface.BOLD);
            GradientDrawable durBg = new GradientDrawable();
            durBg.setColor(0xCC000000);
            durBg.setCornerRadius(5 * d);
            tvDur.setBackground(durBg);
            tvDur.setPadding((int) (5 * d), (int) (2 * d), (int) (5 * d), (int) (2 * d));
            FrameLayout.LayoutParams dLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dLp.gravity = Gravity.BOTTOM | Gravity.END;
            dLp.setMargins(0, 0, (int) (6 * d), (int) (7 * d));
            thumbBox.addView(tvDur, dLp);

            // Real watch-progress accent line at bottom of thumbnail (hidden when unknown)
            View progBar = new View(ctx);
            progBar.setBackgroundColor(ThemeHelper.accentColor(ctx));
            progBar.setVisibility(View.GONE);
            FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(0, (int) (2.5f * d));
            pLp.gravity = Gravity.BOTTOM | Gravity.START;
            thumbBox.addView(progBar, pLp);

            root.addView(thumbBox, new LinearLayout.LayoutParams(cardW, thumbH));

            TextView tvTitle = new TextView(ctx);
            tvTitle.setTextColor(ThemeHelper.textPrimary(ctx));
            tvTitle.setTextSize(13f);
            tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
            tvTitle.setMaxLines(2);
            tvTitle.setEllipsize(TextUtils.TruncateAt.END);
            tvTitle.setLineSpacing(0f, 1.12f);
            tvTitle.setPadding(0, (int) (7 * d), 0, 0);
            root.addView(tvTitle);

            TextView tvAuthor = new TextView(ctx);
            tvAuthor.setTextColor(ThemeHelper.textSecondary(ctx));
            tvAuthor.setTextSize(11.5f);
            tvAuthor.setMaxLines(1);
            tvAuthor.setEllipsize(TextUtils.TruncateAt.END);
            tvAuthor.setPadding(0, (int) (2 * d), 0, 0);
            root.addView(tvAuthor);

            return new Holder(root, iv, tvDur, tvTitle, tvAuthor, progBar, cardW);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            BiliModels.VideoCard c = items.get(position);
            ImageLoader.load(h.iv, c.pic);
            h.tvDur.setText(FormatUtils.formatDuration(c.duration));
            h.tvTitle.setText(c.title != null ? c.title : "");
            h.tvAuthor.setText(c.ownerName != null ? c.ownerName : "");
            float ratio = 0f;
            if (c.progress == -1L) {
                ratio = 1f;
            } else if (c.progress > 0L && c.duration > 0L) {
                ratio = Math.min(1f, c.progress / (float) c.duration);
            } else if (c.bvid != null && !c.bvid.isEmpty() && c.duration > 0L) {
                long savedMs = UiPrefs.get(h.itemView.getContext()).getVideoProgress(c.bvid);
                if (savedMs > 0L) {
                    ratio = Math.min(1f, savedMs / (float) (c.duration * 1000L));
                }
            }
            if (ratio > 0.01f) {
                ViewGroup.LayoutParams lp = h.progBar.getLayoutParams();
                int targetW = Math.max(1, Math.round(h.cardW * ratio));
                if (lp.width != targetW) {
                    lp.width = targetW;
                    h.progBar.setLayoutParams(lp);
                }
                h.progBar.setBackgroundColor(ThemeHelper.accentColor(h.itemView.getContext()));
                h.progBar.setVisibility(View.VISIBLE);
            } else {
                h.progBar.setVisibility(View.GONE);
            }
            h.itemView.setOnClickListener(v -> {
                if (onClick != null) onClick.onClick(c);
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static final class Holder extends RecyclerView.ViewHolder {
            final ImageView iv;
            final TextView tvDur, tvTitle, tvAuthor;
            final View progBar;
            final int cardW;
            Holder(@NonNull View itemView, ImageView iv, TextView tvDur, TextView tvTitle,
                   TextView tvAuthor, View progBar, int cardW) {
                super(itemView);
                this.iv = iv;
                this.tvDur = tvDur;
                this.tvTitle = tvTitle;
                this.tvAuthor = tvAuthor;
                this.progBar = progBar;
                this.cardW = cardW;
            }
        }
    }

    public static HistoryStripAdapter setupHorizontalHistory(RecyclerView rv, OnVideoClick onClick) {
        rv.setLayoutManager(new LinearLayoutManager(rv.getContext(), LinearLayoutManager.HORIZONTAL, false));
        HistoryStripAdapter adapter = new HistoryStripAdapter(onClick);
        rv.setAdapter(adapter);
        return adapter;
    }

    /**
     * Adds a YouTube-style stacked-cover playlist/folder row to the Media Library container.
     */
    public static void addStackedLibraryRow(
            Context ctx,
            LinearLayout container,
            String title,
            String subtitle,
            String coverUrl,
            String badgeText,
            Runnable onClick) {
        float d = ctx.getResources().getDisplayMetrics().density;

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
        row.setOnClickListener(v -> {
            if (onClick != null) onClick.run();
        });

        // Stacked cover art (top back-card peek + 16:9 rounded foreground cover)
        int thumbW = (int) (136 * d);
        int thumbH = (int) (78 * d);
        int stackTop = (int) (6 * d);
        FrameLayout stackWrap = new FrameLayout(ctx);

        View backCard = new View(ctx);
        GradientDrawable backBg = new GradientDrawable();
        backBg.setColor(ContextCompat.getColor(ctx, R.color.cinema_divider));
        backBg.setCornerRadius(8 * d);
        backCard.setBackground(backBg);
        FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(thumbW - (int) (16 * d), thumbH);
        bLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        stackWrap.addView(backCard, bLp);

        int accent = ThemeHelper.accentColor(ctx);
        boolean hasCover = coverUrl != null && !coverUrl.isEmpty();

        FrameLayout frontBox = new FrameLayout(ctx);
        GradientDrawable frontBg = new GradientDrawable();
        frontBg.setColor(ContextCompat.getColor(ctx, R.color.cinema_surface_3));
        frontBg.setStroke((int) Math.max(1, d), ContextCompat.getColor(ctx, R.color.cinema_pill_border));
        frontBg.setCornerRadius(10 * d);
        frontBox.setBackground(frontBg);
        frontBox.setClipToOutline(true);

        ImageView ivCover = new ImageView(ctx);
        ivCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frontBox.addView(ivCover, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (hasCover) {
            ImageLoader.load(ivCover, coverUrl);
        } else {
            int placeholderIcon = "稍后".equals(badgeText) ? R.drawable.ic_line_clock : R.drawable.ic_line_star;
            ImageView ivEmpty = IconHelper.iconView(ctx, placeholderIcon, accent, 26);
            ivEmpty.setContentDescription(null);
            FrameLayout.LayoutParams emptyLp = new FrameLayout.LayoutParams(
                    (int) (26 * d), (int) (26 * d));
            emptyLp.gravity = Gravity.CENTER;
            frontBox.addView(ivEmpty, emptyLp);
        }

        if (badgeText != null && !badgeText.isEmpty()) {
            TextView tvBadge = new TextView(ctx);
            tvBadge.setText(badgeText);
            tvBadge.setTextColor(hasCover ? Color.WHITE : ContextCompat.getColor(ctx, R.color.cinema_text_secondary));
            tvBadge.setTextSize(10.5f);
            tvBadge.setTypeface(null, android.graphics.Typeface.BOLD);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(hasCover ? 0xCC000000 : ContextCompat.getColor(ctx, R.color.cinema_surface_1));
            bg.setCornerRadius(999 * d);
            tvBadge.setBackground(bg);
            tvBadge.setPadding((int) (7 * d), (int) (3 * d), (int) (7 * d), (int) (3 * d));
            FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeLp.gravity = Gravity.BOTTOM | Gravity.END;
            badgeLp.setMargins(0, 0, (int) (6 * d), (int) (6 * d));
            frontBox.addView(tvBadge, badgeLp);
        }

        FrameLayout.LayoutParams fLp = new FrameLayout.LayoutParams(thumbW, thumbH);
        fLp.topMargin = stackTop;
        stackWrap.addView(frontBox, fLp);

        row.addView(stackWrap, new LinearLayout.LayoutParams(thumbW, thumbH + stackTop));

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.setMarginStart((int) (14 * d));
        tLp.setMarginEnd((int) (8 * d));

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextColor(ThemeHelper.textPrimary(ctx));
        tvTitle.setTextSize(15f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(tvTitle);

        TextView tvSub = new TextView(ctx);
        tvSub.setText(subtitle);
        tvSub.setTextColor(ThemeHelper.textSecondary(ctx));
        tvSub.setTextSize(12.5f);
        tvSub.setPadding(0, (int) (4 * d), 0, 0);
        textCol.addView(tvSub);

        row.addView(textCol, tLp);

        ImageView chevron = IconHelper.iconView(ctx, R.drawable.ic_line_chevron_right,
                ThemeHelper.textSecondary(ctx), 18);
        chevron.setContentDescription("打开");
        row.addView(chevron);

        container.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /**
     * Re-arranges stacked library rows into {@code cols} columns (1 or 2)
     * without losing existing row views or click listeners.
     */
    public static void relayoutLibraryColumns(LinearLayout container, int cols) {
        if (container == null) return;
        int targetCols = Math.max(1, Math.min(2, cols));
        java.util.List<View> items = new java.util.ArrayList<>();
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if ("library_grid_row".equals(child.getTag()) && child instanceof LinearLayout) {
                LinearLayout row = (LinearLayout) child;
                for (int j = 0; j < row.getChildCount(); j++) {
                    View cell = row.getChildAt(j);
                    if (!"library_grid_spacer".equals(cell.getTag())) {
                        items.add(cell);
                    }
                }
            } else {
                items.add(child);
            }
        }
        container.removeAllViews();
        for (View v : items) {
            if (v.getParent() instanceof ViewGroup) {
                ((ViewGroup) v.getParent()).removeView(v);
            }
        }
        if (targetCols == 1) {
            for (View v : items) {
                container.addView(v, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            return;
        }
        Context ctx = container.getContext();
        int gapPx = Math.round(16 * ctx.getResources().getDisplayMetrics().density);
        for (int i = 0; i < items.size(); i += targetCols) {
            LinearLayout row = new LinearLayout(ctx);
            row.setTag("library_grid_row");
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            for (int c = 0; c < targetCols; c++) {
                if (c > 0) {
                    View spacer = new View(ctx);
                    spacer.setTag("library_grid_spacer");
                    row.addView(spacer, new LinearLayout.LayoutParams(gapPx, 1));
                }
                if (i + c < items.size()) {
                    row.addView(items.get(i + c), new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                } else {
                    View empty = new View(ctx);
                    empty.setTag("library_grid_spacer");
                    row.addView(empty, new LinearLayout.LayoutParams(0, 1, 1f));
                }
            }
            container.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }
}
