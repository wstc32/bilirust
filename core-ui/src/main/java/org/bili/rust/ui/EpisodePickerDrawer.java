package org.bili.rust.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;

import java.util.ArrayList;
import java.util.List;

/**
 * High-speed range-tabbed Episode Picker Drawer (supports 1000+ episodes like Conan):
 * - Landscape: slides in from the right edge (dark cinema glass).
 * - Portrait: clean rounded bottom drawer.
 * - Includes quick 上一集 / 下一集 buttons, range tabs (1-100, 101-200...),
 *   and a 5-column RecyclerView grid highlighting the currently playing episode.
 */
public final class EpisodePickerDrawer {
    public interface Listener {
        void onSelect(int index);
        void onPrev();
        void onNext();
    }

    private static final int RANGE_SIZE = 100;

    private EpisodePickerDrawer() {}

    public static void showPgc(Context ctx, List<BiliModels.BangumiEpisode> eps,
                               int currentIndex, Listener listener) {
        if (eps == null || eps.isEmpty()) return;
        List<String> nums = new ArrayList<>(eps.size());
        List<String> titles = new ArrayList<>(eps.size());
        for (int i = 0; i < eps.size(); i++) {
            BiliModels.BangumiEpisode ep = eps.get(i);
            nums.add(ep.title != null && !ep.title.isEmpty() ? ep.title : String.valueOf(i + 1));
            titles.add(ep.longTitle != null ? ep.longTitle : "");
        }
        showInternal(ctx, "选集（共 " + eps.size() + " 集）", nums, titles, currentIndex, listener);
    }

    public static void showPages(Context ctx, List<BiliModels.VideoPage> pages,
                                 int currentIndex, Listener listener) {
        if (pages == null || pages.isEmpty()) return;
        List<String> nums = new ArrayList<>(pages.size());
        List<String> titles = new ArrayList<>(pages.size());
        for (int i = 0; i < pages.size(); i++) {
            BiliModels.VideoPage p = pages.get(i);
            nums.add("P" + (p.page > 0 ? p.page : (i + 1)));
            titles.add(p.part != null ? p.part : "");
        }
        showInternal(ctx, "选择分P（共 " + pages.size() + " P）", nums, titles, currentIndex, listener);
    }

    private static void showInternal(Context ctx, String headerTitle, List<String> nums,
                                     List<String> titles, int currentIndex, Listener listener) {
        float d = ctx.getResources().getDisplayMetrics().density;
        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
        boolean landscape = screenW > screenH;
        boolean dark = landscape || ThemeHelper.isNightActive(ctx);
        int accent = ThemeHelper.paletteById(UiPrefs.get(ctx).getThemePalette()).accentColor;
        int total = nums.size();
        int safeCur = Math.max(0, Math.min(currentIndex, total - 1));

        int width = landscape
                ? Math.min((int) (390 * d), Math.round(screenW * 0.50f))
                : ViewGroup.LayoutParams.MATCH_PARENT;
        int height = landscape
                ? ViewGroup.LayoutParams.MATCH_PARENT
                : Math.round(screenH * 0.64f);

        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(landscape && dark ? 0xEE14161D : ThemeHelper.surface(ctx));
        if (!landscape) {
            float r = 18 * d;
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        } else {
            bg.setStroke((int) Math.max(1, d), 0x26FFFFFF);
        }
        root.setBackground(bg);
        root.setPadding((int) (16 * d), (int) (16 * d), (int) (16 * d), (int) (14 * d));

        int fg = landscape && dark ? 0xFFFFFFFF : ThemeHelper.textPrimary(ctx);
        int muted = landscape && dark ? 0xFF9CA3AF : ThemeHelper.textSecondary(ctx);

        // Top Header + Prev/Next + Close
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(headerTitle);
        tvTitle.setTextColor(fg);
        tvTitle.setTextSize(16f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        header.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnPrev = makeMiniPill(ctx, "上一集", dark, accent, d);
        btnPrev.setOnClickListener(v -> {
            dialog.dismiss();
            if (listener != null) listener.onPrev();
        });
        header.addView(btnPrev);

        TextView btnNext = makeMiniPill(ctx, "下一集", dark, accent, d);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nLp.setMarginStart((int) (6 * d));
        btnNext.setOnClickListener(v -> {
            dialog.dismiss();
            if (listener != null) listener.onNext();
        });
        header.addView(btnNext, nLp);

        TextView btnClose = new TextView(ctx);
        btnClose.setText("×");
        btnClose.setTextColor(muted);
        btnClose.setTextSize(22f);
        btnClose.setPadding((int) (12 * d), 0, (int) (4 * d), 0);
        btnClose.setOnClickListener(v -> dialog.dismiss());
        header.addView(btnClose);
        root.addView(header);

        // Subtitle preview of current episode
        TextView tvCur = new TextView(ctx);
        String curLt = titles.get(safeCur);
        tvCur.setText("当前：第 " + nums.get(safeCur) + " 集"
                + (curLt != null && !curLt.isEmpty() ? (" · " + curLt) : ""));
        tvCur.setTextColor(accent);
        tvCur.setTextSize(12.5f);
        tvCur.setMaxLines(1);
        tvCur.setEllipsize(TextUtils.TruncateAt.END);
        tvCur.setPadding(0, (int) (6 * d), 0, (int) (8 * d));
        root.addView(tvCur);

        // RecyclerView
        int cols = landscape ? 5 : 4;
        RecyclerView rv = new RecyclerView(ctx);
        rv.setLayoutManager(new GridLayoutManager(ctx, cols));
        rv.setHasFixedSize(true);

        final int[] activeRange = {safeCur / RANGE_SIZE};
        int rangeCount = (total + RANGE_SIZE - 1) / RANGE_SIZE;
        LinearLayout rangeRow = null;
        if (total > 60) {
            HorizontalScrollView hScroll = new HorizontalScrollView(ctx);
            hScroll.setHorizontalScrollBarEnabled(false);
            rangeRow = new LinearLayout(ctx);
            rangeRow.setOrientation(LinearLayout.HORIZONTAL);
            rangeRow.setPadding(0, 0, 0, (int) (10 * d));
            hScroll.addView(rangeRow);
            root.addView(hScroll);
        }

        final LinearLayout finalRangeRow = rangeRow;
        final List<TextView> rangeTabs = new ArrayList<>();
        final Runnable[] bindRange = new Runnable[1];
        if (finalRangeRow != null) {
            for (int r = 0; r < rangeCount; r++) {
                final int ri = r;
                int rs = r * RANGE_SIZE + 1;
                int re = Math.min(total, (r + 1) * RANGE_SIZE);
                TextView tab = new TextView(ctx);
                tab.setText(rs + "-" + re);
                tab.setTextSize(12.5f);
                tab.setTypeface(null, Typeface.BOLD);
                tab.setPadding((int) (12 * d), (int) (6 * d), (int) (12 * d), (int) (6 * d));
                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tLp.setMarginEnd((int) (8 * d));
                tab.setOnClickListener(v -> {
                    if (activeRange[0] == ri) return;
                    activeRange[0] = ri;
                    bindRange[0].run();
                });
                rangeTabs.add(tab);
                finalRangeRow.addView(tab, tLp);
            }
        }
        bindRange[0] = () -> {
            int start = activeRange[0] * RANGE_SIZE;
            int end = Math.min(total, start + RANGE_SIZE);
            for (int r = 0; r < rangeTabs.size(); r++) {
                boolean sel = r == activeRange[0];
                TextView tab = rangeTabs.get(r);
                tab.setTextColor(sel ? accent : muted);
                GradientDrawable tBg = new GradientDrawable();
                tBg.setCornerRadius(14 * d);
                tBg.setColor(sel ? ((accent & 0x00FFFFFF) | 0x24000000)
                        : (dark ? 0x16FFFFFF : androidx.core.content.ContextCompat.getColor(ctx, R.color.cinema_pill_bg)));
                tab.setBackground(tBg);
            }
            rv.setAdapter(new EpAdapter(nums, start, end, safeCur, dark, accent, d, idx -> {
                dialog.dismiss();
                if (listener != null) listener.onSelect(idx);
            }));
            int localCur = safeCur - start;
            if (localCur >= 0 && localCur < (end - start)) {
                rv.scrollToPosition(localCur);
            }
        };
        bindRange[0].run();

        root.addView(rv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        dialog.setContentView(root, new ViewGroup.LayoutParams(width, height));
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.setGravity(landscape ? Gravity.END : Gravity.BOTTOM);
            win.setLayout(width, height);
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.32f);
        }
        if (landscape) MotionHelper.applyRightDrawerAnimation(dialog);
        else MotionHelper.applySheetAnimation(dialog);
        dialog.show();
    }

    private static TextView makeMiniPill(Context ctx, String label, boolean dark, int accent, float d) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(12f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(accent);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(14 * d);
        bg.setColor((accent & 0x00FFFFFF) | (dark ? 0x26000000 : 0x1A000000));
        tv.setBackground(bg);
        tv.setPadding((int) (10 * d), (int) (5 * d), (int) (10 * d), (int) (5 * d));
        return tv;
    }

    private static final class EpAdapter extends RecyclerView.Adapter<EpAdapter.VH> {
        interface PickCb { void onPick(int globalIdx); }

        private final List<String> nums;
        private final int start;
        private final int count;
        private final int current;
        private final boolean dark;
        private final int accent;
        private final float d;
        private final PickCb cb;

        EpAdapter(List<String> nums, int start, int end, int current,
                  boolean dark, int accent, float d, PickCb cb) {
            this.nums = nums;
            this.start = start;
            this.count = Math.max(0, end - start);
            this.current = current;
            this.dark = dark;
            this.accent = accent;
            this.d = d;
            this.cb = cb;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            TextView tv = new TextView(parent.getContext());
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(13.5f);
            tv.setMaxLines(1);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setMinHeight((int) (44 * d));
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            int m = (int) (4 * d);
            lp.setMargins(m, m, m, m);
            tv.setLayoutParams(lp);
            return new VH(tv);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            int globalIdx = start + pos;
            boolean sel = globalIdx == current;
            TextView tv = (TextView) h.itemView;
            tv.setText(nums.get(globalIdx));
            tv.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
            tv.setTextColor(sel ? accent : (dark ? 0xFFEAECEF : ThemeHelper.textPrimary(tv.getContext())));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(8 * d);
            if (sel) {
                bg.setColor((accent & 0x00FFFFFF) | 0x28000000);
                bg.setStroke((int) Math.max(1, d * 1.4f), accent);
            } else {
                bg.setColor(dark ? 0x18FFFFFF : androidx.core.content.ContextCompat.getColor(tv.getContext(), R.color.cinema_pill_bg));
            }
            tv.setBackground(bg);
            tv.setOnClickListener(v -> cb.onPick(globalIdx));
        }

        @Override
        public int getItemCount() {
            return count;
        }

        static final class VH extends RecyclerView.ViewHolder {
            VH(View v) { super(v); }
        }
    }
}
