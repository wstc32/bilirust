package org.bili.rust.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.List;

/**
 * Search Hub Dialog (aligned with PiliPlus):
 * - Search box with IME submit
 * - Sort order selector (综合 / 最多播放 / 最新发布 / 最多弹幕)
 * - Persistent Search History chips with clear button
 * - Live Bilibili Hot Search trending list
 */
public final class SearchHubDialog {
    public interface OnSearchSubmit {
        void onSubmit(String keyword, String order);
    }

    private SearchHubDialog() {}

    public static void show(Context ctx, String initialQuery, String initialOrder, OnSearchSubmit callback) {
        BiliRepository repo = BiliRepository.get(ctx);
        UiPrefs prefs = UiPrefs.get(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;

        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_dialog_card);
        card.setPadding((int) (16 * d), (int) (14 * d), (int) (16 * d), (int) (14 * d));

        // Search input row
        LinearLayout searchRow = new LinearLayout(ctx);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);

        EditText etQuery = new EditText(ctx);
        etQuery.setHint("搜索视频、UP主、BV号...");
        etQuery.setText(initialQuery != null ? initialQuery : "");
        etQuery.setSingleLine(true);
        etQuery.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        etQuery.setTextColor(ThemeHelper.textPrimary(ctx));
        etQuery.setHintTextColor(ThemeHelper.textSecondary(ctx));
        etQuery.setTextSize(14f);
        etQuery.setBackgroundResource(R.drawable.bg_search_pill);
        etQuery.setPadding((int) (14 * d), (int) (9 * d), (int) (14 * d), (int) (9 * d));
        searchRow.addView(etQuery, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnGo = new TextView(ctx);
        btnGo.setText("搜索");
        btnGo.setTextColor(ThemeHelper.ctaText(ctx));
        btnGo.setTextSize(13f);
        btnGo.setTypeface(null, android.graphics.Typeface.BOLD);
        btnGo.setBackgroundResource(R.drawable.bg_chip_selected);
        btnGo.setPadding((int) (14 * d), (int) (9 * d), (int) (14 * d), (int) (9 * d));
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gLp.setMarginStart((int) (8 * d));
        searchRow.addView(btnGo, gLp);
        card.addView(searchRow);

        // Sort order pills
        String[] orderLabels = {"综合排序", "最多播放", "最新发布", "最多弹幕"};
        String[] orderKeys = {"totalrank", "click", "pubdate", "dm"};
        final String[] selectedOrder = {initialOrder != null && !initialOrder.isEmpty() ? initialOrder : "totalrank"};

        LinearLayout orderRow = new LinearLayout(ctx);
        orderRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        oLp.topMargin = (int) (10 * d);
        oLp.bottomMargin = (int) (10 * d);
        card.addView(orderRow, oLp);

        TextView[] orderBtns = new TextView[orderLabels.length];
        Runnable syncOrderUi = () -> {
            for (int i = 0; i < orderBtns.length; i++) {
                boolean active = orderKeys[i].equals(selectedOrder[0]);
                orderBtns[i].setBackgroundResource(active ? R.drawable.bg_ghost_pill_active : R.drawable.bg_ghost_pill);
                orderBtns[i].setTextColor(active ? ThemeHelper.brandPink(ctx) : ThemeHelper.textSecondary(ctx));
                orderBtns[i].setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            }
        };
        for (int i = 0; i < orderLabels.length; i++) {
            final int idx = i;
            TextView tv = new TextView(ctx);
            tv.setText(orderLabels[i]);
            tv.setTextSize(12f);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding((int) (8 * d), (int) (6 * d), (int) (8 * d), (int) (6 * d));
            tv.setOnClickListener(v -> {
                selectedOrder[0] = orderKeys[idx];
                syncOrderUi.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < orderLabels.length - 1) lp.setMarginEnd((int) (6 * d));
            orderRow.addView(tv, lp);
            orderBtns[i] = tv;
        }
        syncOrderUi.run();

        Runnable submit = () -> {
            String kw = etQuery.getText() != null ? etQuery.getText().toString().trim() : "";
            if (kw.isEmpty()) {
                Toast.makeText(ctx, "请输入搜索关键词", Toast.LENGTH_SHORT).show();
                return;
            }
            prefs.addSearchHistory(kw);
            dialog.dismiss();
            if (callback != null) callback.onSubmit(kw, selectedOrder[0]);
        };
        btnGo.setOnClickListener(v -> submit.run());
        etQuery.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                submit.run();
                return true;
            }
            return false;
        });

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        int maxH = Math.min((int) (420 * d), (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.56f));
        card.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));

        // Search History section
        List<String> history = prefs.getSearchHistory();
        if (!history.isEmpty()) {
            LinearLayout histHeader = new LinearLayout(ctx);
            histHeader.setOrientation(LinearLayout.HORIZONTAL);
            histHeader.setGravity(Gravity.CENTER_VERTICAL);
            TextView tvHist = new TextView(ctx);
            tvHist.setText("搜索历史");
            tvHist.setTextColor(ThemeHelper.textPrimary(ctx));
            tvHist.setTextSize(13.5f);
            tvHist.setTypeface(null, android.graphics.Typeface.BOLD);
            histHeader.addView(tvHist, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView btnClear = new TextView(ctx);
            btnClear.setText("清空");
            btnClear.setTextColor(ThemeHelper.textSecondary(ctx));
            btnClear.setTextSize(12f);
            histHeader.addView(btnClear);
            body.addView(histHeader);

            LinearLayout histList = new LinearLayout(ctx);
            histList.setOrientation(LinearLayout.VERTICAL);
            histList.setPadding(0, (int) (6 * d), 0, (int) (10 * d));
            for (String h : history) {
                TextView row = new TextView(ctx);
                row.setText(h);
                IconHelper.compoundStart(row, R.drawable.ic_line_clock,
                        ThemeHelper.textSecondary(ctx), 16);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setMinHeight((int) (48 * d));
                row.setTextColor(ThemeHelper.textPrimary(ctx));
                row.setTextSize(13f);
                row.setPadding((int) (6 * d), (int) (7 * d), (int) (6 * d), (int) (7 * d));
                row.setOnClickListener(v -> {
                    etQuery.setText(h);
                    submit.run();
                });
                histList.addView(row);
            }
            body.addView(histList);

            btnClear.setOnClickListener(v -> {
                prefs.clearSearchHistory();
                histHeader.setVisibility(View.GONE);
                histList.setVisibility(View.GONE);
            });
        }

        // Hot Search section
        TextView tvHotTitle = new TextView(ctx);
        tvHotTitle.setText("B站热搜榜");
        tvHotTitle.setTextColor(ThemeHelper.textPrimary(ctx));
        tvHotTitle.setTextSize(13.5f);
        tvHotTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        tvHotTitle.setPadding(0, (int) (4 * d), 0, (int) (6 * d));
        body.addView(tvHotTitle);

        LinearLayout hotBox = new LinearLayout(ctx);
        hotBox.setOrientation(LinearLayout.VERTICAL);
        TextView tvLoading = new TextView(ctx);
        tvLoading.setText("正在获取实时热搜...");
        tvLoading.setTextColor(ThemeHelper.textSecondary(ctx));
        tvLoading.setTextSize(12.5f);
        tvLoading.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
        hotBox.addView(tvLoading);
        body.addView(hotBox);

        repo.getHotSearch(new BiliRepository.Callback<List<BiliModels.HotSearchItem>>() {
            @Override
            public void onSuccess(List<BiliModels.HotSearchItem> items) {
                if (!dialog.isShowing()) return;
                hotBox.removeAllViews();
                if (items == null || items.isEmpty()) {
                    TextView empty = new TextView(ctx);
                    empty.setText("暂无热搜数据");
                    empty.setTextColor(ThemeHelper.textSecondary(ctx));
                    hotBox.addView(empty);
                    return;
                }
                int limit = Math.min(items.size(), 15);
                for (int i = 0; i < limit; i++) {
                    BiliModels.HotSearchItem item = items.get(i);
                    TextView row = new TextView(ctx);
                    row.setText((i + 1) + ".  " + (item.showName != null && !item.showName.isEmpty() ? item.showName : item.keyword));
                    row.setTextColor(i < 3 ? ThemeHelper.brandPink(ctx) : ThemeHelper.textPrimary(ctx));
                    row.setTextSize(13.5f);
                    row.setTypeface(null, i < 3 ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                    row.setPadding((int) (6 * d), (int) (8 * d), (int) (6 * d), (int) (8 * d));
                    row.setOnClickListener(v -> {
                        etQuery.setText(item.keyword);
                        submit.run();
                    });
                    hotBox.addView(row);
                }
            }

            @Override
            public void onError(String message) {
                if (!dialog.isShowing()) return;
                hotBox.removeAllViews();
                TextView err = new TextView(ctx);
                err.setText("热搜加载失败");
                err.setTextColor(ThemeHelper.textSecondary(ctx));
                hotBox.addView(err);
            }
        });

        dialog.setContentView(card);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min((int) (screenW * 0.92f), (int) (500 * d)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }
}
