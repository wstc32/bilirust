package org.bili.rust.tv;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;
import org.bili.rust.ui.UiPrefs;
import org.bili.rust.ui.VideoCardAdapter;

import java.util.List;

/**
 * TV search, remote-first (BV / Bilibili TV style):
 * - Left: on-screen keyboard (letters/digits for pinyin-initial or keyword
 *   input), every key D-Pad focusable with a visible ring.
 * - Right: hot-search / history chips (focusable) above a results grid
 *   waterfall with load-more pagination.
 * No touch dialog, no EditText/IME dependency.
 */
public final class TvSearchActivity extends AppCompatActivity {

    private static final String[] KEY_ROWS = {
            "1234567890",
            "QWERTYUIOP",
            "ASDFGHJKL",
            "ZXCVBNM"
    };
    private static final String[] ORDER_LABELS = {"综合", "最多播放", "最新发布", "最多弹幕"};
    private static final String[] ORDER_KEYS = {"totalrank", "click", "pubdate", "dm"};

    private BiliRepository repo;
    private UiPrefs prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final StringBuilder query = new StringBuilder();
    private String order = ORDER_KEYS[0];
    private TextView tvQuery, tvStatus, tvChipsLabel;
    private LinearLayout chipsContainer;
    private VideoCardAdapter adapter;
    private int page = 1;
    private boolean loading;
    private boolean hasMore = true;
    private String searchedQuery = "";
    private String resolvedKeyword = "";
    private int searchGen = 0;
    private View firstKey;

    private final Runnable autoSearch = () -> {
        if (query.length() >= 2) doSearch(true);
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        org.bili.rust.ui.MotionHelper.applyTvActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_tv_search);
        androidx.core.view.WindowInsetsControllerCompat sysCtrl =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (sysCtrl != null) {
            sysCtrl.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            sysCtrl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        }
        repo = BiliRepository.get(this);
        prefs = UiPrefs.get(this);
        tvQuery = findViewById(R.id.tv_query);
        tvStatus = findViewById(R.id.tv_search_status);
        tvChipsLabel = findViewById(R.id.tv_chips_label);
        chipsContainer = findViewById(R.id.chips_container);
        View searchRoot = findViewById(R.id.search_root);
        if (searchRoot != null) {
            org.bili.rust.ui.DisplaySafeAreaHelper.listenSafeInsets(searchRoot, (l, t, r, b) -> {
                float d = Math.max(1f, getResources().getDisplayMetrics().density);
                searchRoot.setPadding(
                        dp(org.bili.rust.ui.LandscapeLayoutLogic.tvSafeHorizontalPaddingDp(Math.round(l / d))),
                        dp(org.bili.rust.ui.LandscapeLayoutLogic.tvSafeVerticalPaddingDp(Math.round(t / d))),
                        dp(org.bili.rust.ui.LandscapeLayoutLogic.tvSafeHorizontalPaddingDp(Math.round(r / d))),
                        dp(org.bili.rust.ui.LandscapeLayoutLogic.tvSafeVerticalPaddingDp(Math.round(b / d))));
            });
        }

        buildKeyboard();
        buildOrderRow();
        setupResults();
        renderQuery();
        loadChips();
        if (firstKey != null) firstKey.post(() -> firstKey.requestFocus());
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView makeKey(String label, float weight, View.OnClickListener click) {
        TextView key = new TextView(this);
        key.setText(label);
        key.setTextColor(0xFFF1F1F1);
        key.setTextSize(16f);
        key.setTypeface(null, android.graphics.Typeface.BOLD);
        key.setGravity(Gravity.CENTER);
        key.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_tv_pill_focus);
        key.setFocusable(true);
        key.setClickable(true);
        key.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), weight);
        lp.setMarginEnd(dp(6));
        lp.bottomMargin = dp(6);
        key.setLayoutParams(lp);
        return key;
    }

    private void buildKeyboard() {
        LinearLayout container = findViewById(R.id.keyboard_container);
        for (String row : KEY_ROWS) {
            LinearLayout rowView = new LinearLayout(this);
            rowView.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < row.length(); i++) {
                final char c = row.charAt(i);
                TextView key = makeKey(String.valueOf(c), 1f, v -> appendChar(c));
                if (firstKey == null) firstKey = key;
                rowView.addView(key);
            }
            container.addView(rowView);
        }
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(makeKey("删除", 2f, v -> {
            if (query.length() > 0) {
                query.deleteCharAt(query.length() - 1);
                resolvedKeyword = "";
                renderQuery();
                scheduleAutoSearch();
            }
        }));
        actions.addView(makeKey("清空", 2f, v -> {
            handler.removeCallbacks(autoSearch);
            query.setLength(0);
            resolvedKeyword = "";
            searchedQuery = "";
            loading = false;
            ++searchGen;
            renderQuery();
            adapter.setItems(null);
            tvStatus.setText("");
            loadChips();
        }));
        actions.addView(makeKey("空格", 2f, v -> appendChar(' ')));
        actions.addView(makeKey("搜索", 3f, v -> submitSearch()));
        container.addView(actions);
    }

    private void buildOrderRow() {
        LinearLayout container = findViewById(R.id.order_container);
        TextView[] buttons = new TextView[ORDER_LABELS.length];
        for (int i = 0; i < ORDER_LABELS.length; i++) {
            final int idx = i;
            TextView btn = makeKey(ORDER_LABELS[i], 1f, v -> {
                order = ORDER_KEYS[idx];
                for (int j = 0; j < buttons.length; j++) {
                    buttons[j].setSelected(j == idx);
                    buttons[j].setTextColor(j == idx ? 0xFFFFFFFF : 0xFFD4D4D8);
                }
                if (query.length() > 0) doSearch(true);
            });
            btn.setTextSize(14f);
            btn.setSelected(i == 0);
            buttons[i] = btn;
            container.addView(btn);
        }
    }

    private void setupResults() {
        RecyclerView rv = findViewById(R.id.rv_search_results);
        float widthDp = org.bili.rust.ui.WideLayoutHelper.windowWidthDp(this);
        int span = org.bili.rust.ui.LandscapeLayoutLogic.tvSearchResultColumns(widthDp, 370f);
        rv.setLayoutManager(new GridLayoutManager(this, span));
        rv.setItemAnimator(null);
        rv.setFocusable(false);
        adapter = new VideoCardAdapter(card -> {
            Intent i = new Intent(this, TvPlayerActivity.class);
            i.putExtra("bvid", card.bvid);
            i.putExtra("title", card.title);
            i.putExtra("pic", card.pic);
            org.bili.rust.ui.MotionHelper.startTv(this, i);
        }, VideoCardAdapter.CardStyle.TV_GRID);
        adapter.setOnVideoLongClickListener((card, pos) ->
                org.bili.rust.ui.VideoActionSheetHelper.show(this, card,
                        org.bili.rust.ui.VideoActionSheetHelper.ContextMode.FEED,
                        c -> {
                            Intent i = new Intent(this, TvPlayerActivity.class);
                            i.putExtra("bvid", c.bvid);
                            i.putExtra("title", c.title);
                            i.putExtra("pic", c.pic);
                            org.bili.rust.ui.MotionHelper.startTv(this, i);
                        }, null));
        final int spanFinal = span;
        adapter.setOnVideoFocusListener((card, pos) -> {
            if (!loading && hasMore && pos >= adapter.getItemCount() - spanFinal * 2) {
                doSearch(false);
            }
        });
        rv.setAdapter(adapter);
    }

    private void appendChar(char c) {
        if (query.length() >= 40) return;
        query.append(c);
        resolvedKeyword = "";
        renderQuery();
        scheduleAutoSearch();
    }

    private void renderQuery() {
        tvQuery.setText(query.length() == 0 ? "输入拼音首字母 / BV 号…" : query.toString());
        tvQuery.setTextColor(query.length() == 0 ? 0xFFAAAAAA : 0xFFFFFFFF);
    }

    private void scheduleAutoSearch() {
        handler.removeCallbacks(autoSearch);
        handler.postDelayed(autoSearch, 700);
    }

    private void submitSearch() {
        String kw = query.toString().trim();
        if (kw.isEmpty()) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "先输入要搜索的内容", Toast.LENGTH_SHORT).show();
            return;
        }
        if (isBvid(kw)) {
            Intent i = new Intent(this, TvPlayerActivity.class);
            i.putExtra("bvid", kw);
            i.putExtra("title", kw);
            org.bili.rust.ui.MotionHelper.startTv(this, i);
            return;
        }
        prefs.addSearchHistory(kw);
        doSearch(true);
    }

    private static boolean isBvid(String kw) {
        return kw.length() >= 10 && (kw.startsWith("BV") || kw.startsWith("bv"));
    }

    private void doSearch(boolean firstPage) {
        String kw = query.toString().trim();
        if (kw.isEmpty()) return;
        if (!firstPage && (loading || !hasMore)) return;
        if (isBvid(kw)) {
            tvStatus.setText("BV 号已识别，按「搜索」直接打开视频");
            return;
        }
        final int gen = firstPage ? ++searchGen : searchGen;
        if (firstPage && isPinyinInitials(kw)) {
            loading = true;
            searchedQuery = kw;
            tvStatus.setText("正在联想「" + kw + "」…");
            repo.searchSuggest(kw, new BiliRepository.Callback<List<String>>() {
                @Override public void onSuccess(List<String> suggestions) {
                    if (isFinishing() || isDestroyed() || gen != searchGen || !kw.equals(searchedQuery)) return;
                    java.util.List<String> merged = new java.util.ArrayList<>(
                            org.bili.rust.ui.PinyinInitials.match(kw));
                    if (suggestions != null) for (String sg : suggestions) {
                        if (!merged.contains(sg)) merged.add(sg);
                    }
                    showSuggestions(kw, merged);
                    resolvedKeyword = !merged.isEmpty() ? merged.get(0) : kw;
                    doSearchResolved(kw, true, gen);
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed() || gen != searchGen || !kw.equals(searchedQuery)) return;
                    java.util.List<String> local =
                            org.bili.rust.ui.PinyinInitials.match(kw);
                    showSuggestions(kw, local);
                    resolvedKeyword = !local.isEmpty() ? local.get(0) : kw;
                    doSearchResolved(kw, true, gen);
                }
            });
            return;
        }
        doSearchResolved(kw, firstPage, gen);
    }

    private static boolean isPinyinInitials(String kw) {
        return kw.length() >= 2 && kw.matches("[A-Za-z]+");
    }

    private void showSuggestions(String kw, List<String> suggestions) {
        chipsContainer.removeAllViews();
        tvChipsLabel.setText("拼音联想「" + kw + "」");
        if (suggestions != null) {
            for (String s : suggestions) chipsContainer.addView(makeChip(s));
        }
    }

    private void doSearchResolved(String kw, boolean firstPage, int gen) {
        String effective = resolvedKeyword == null || resolvedKeyword.isEmpty()
                ? kw : resolvedKeyword;
        loading = true;
        if (firstPage) {
            page = 1;
            hasMore = true;
            searchedQuery = kw;
            tvStatus.setText("正在搜索「" + effective + "」…");
        }
        final int requestPage = page;
        repo.searchVideosOrdered(effective, requestPage, order,
                new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
                    @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                        if (isFinishing() || isDestroyed() || gen != searchGen || !kw.equals(searchedQuery)) return; // stale response
                        loading = false;
                        if (firstPage) {
                            adapter.setItems(data);
                            if (data == null || data.isEmpty()) {
                                hasMore = false;
                                tvStatus.setText("没有搜到「" + effective + "」，换个关键词试试");
                            } else {
                                tvStatus.setText("「" + effective + "」的搜索结果");
                                page = requestPage + 1;
                            }
                        } else {
                            if (adapter.appendItems(data) == 0) hasMore = false;
                            else page = requestPage + 1;
                        }
                    }
                    @Override public void onError(String message) {
                        if (isFinishing() || isDestroyed() || gen != searchGen || !kw.equals(searchedQuery)) return;
                        loading = false;
                        tvStatus.setText("搜索失败: " + message);
                    }
                });
    }

    private void loadChips() {
        chipsContainer.removeAllViews();
        final int gen = searchGen;
        List<String> history = prefs.getSearchHistory();
        if (history != null && !history.isEmpty()) {
            tvChipsLabel.setText("搜索历史");
            for (String kw : history) chipsContainer.addView(makeChip(kw));
        }
        repo.getHotSearch(new BiliRepository.Callback<List<BiliModels.HotSearchItem>>() {
            @Override public void onSuccess(List<BiliModels.HotSearchItem> data) {
                if (isFinishing() || isDestroyed() || gen != searchGen
                        || query.length() > 0 || data == null || data.isEmpty()) return;
                if (chipsContainer.getChildCount() == 0) tvChipsLabel.setText("热搜");
                else tvChipsLabel.setText("搜索历史 · 热搜");
                for (BiliModels.HotSearchItem item : data) {
                    if (item.keyword != null && !item.keyword.isEmpty()) {
                        chipsContainer.addView(makeChip(item.keyword));
                    }
                }
            }
            @Override public void onError(String message) {}
        });
    }

    private TextView makeChip(String keyword) {
        TextView chip = new TextView(this);
        chip.setText(keyword);
        chip.setTextColor(0xFFF1F1F1);
        chip.setTextSize(14f);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(16), dp(9), dp(16), dp(9));
        chip.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_tv_pill_focus);
        chip.setFocusable(true);
        chip.setClickable(true);
        chip.setOnClickListener(v -> {
            query.setLength(0);
            query.append(keyword);
            resolvedKeyword = keyword;
            renderQuery();
            prefs.addSearchHistory(keyword);
            doSearch(true);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(10));
        chip.setLayoutParams(lp);
        return chip;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && getCurrentFocus() == null
                && event.getKeyCode() >= KeyEvent.KEYCODE_DPAD_UP
                && event.getKeyCode() <= KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (firstKey != null) firstKey.requestFocus();
            return true;
        }
        // Hardware keyboard / remote delete key edits the query too.
        if (event.getAction() == KeyEvent.ACTION_DOWN
                && event.getKeyCode() == KeyEvent.KEYCODE_DEL && query.length() > 0) {
            query.deleteCharAt(query.length() - 1);
            resolvedKeyword = "";
            renderQuery();
            scheduleAutoSearch();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void finish() {
        super.finish();
        org.bili.rust.ui.MotionHelper.finishTv(this);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
