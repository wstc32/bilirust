package org.bili.rust.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Official-style search page: back + input + clear + search button,
 * 大家都在搜 (2-col hot list with 热/梗 tags, full board, refresh),
 * 搜索发现 (2-col, update time, refresh), search history chips.
 * Hot words come from Rust get_hot_search (hotword / search-square).
 * No verified personalized-discovery API: 搜索发现 reuses the tail of
 * the hot list and is labelled with its fetch time (degraded).
 */
public final class SearchActivity extends AppCompatActivity {
    public static final String EXTRA_QUERY = "query";
    public static final String EXTRA_ORDER = "order";

    public static Intent createIntent(Context ctx, String initialQuery, String order) {
        Intent i = new Intent(ctx, SearchActivity.class);
        i.putExtra(EXTRA_QUERY, initialQuery != null ? initialQuery : "");
        i.putExtra(EXTRA_ORDER, order != null ? order : "totalrank");
        return i;
    }

    private BiliRepository repo;
    private UiPrefs prefs;
    private EditText input;
    private ImageView clearBtn;
    private View wideTopBar;
    private View wideContent;

    private void applyWideLayout() {
        WideLayoutHelper.applyCenteredMaxWidth(wideTopBar, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 12);
        WideLayoutHelper.applyCenteredMaxWidth(wideContent, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 16);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyWideLayout();
    }
    private LinearLayout hotBox;
    private LinearLayout discoverBox;
    private LinearLayout historyBox;
    private TextView discoverTime;
    private List<BiliModels.HotSearchItem> hotItems = new ArrayList<>();
    private boolean showFullBoard;
    private int discoverOffset;
    private String order = "totalrank";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        repo = BiliRepository.get(this);
        prefs = UiPrefs.get(this);
        order = getIntent().getStringExtra("order");
        if (order == null || order.isEmpty()) order = "totalrank";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(androidx.core.content.ContextCompat.getColor(
                this, R.color.yt_surface_root));
        DisplaySafeAreaHelper.applySafePadding(root);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(8), dp(12), dp(8));
        ImageView back = IconHelper.iconButton(this, R.drawable.ic_line_chevron_left, ThemeHelper.textPrimary(this), 24, 10, "返回");
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        top.addView(back);

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackgroundResource(R.drawable.bg_search_pill);
        pill.setPadding(dp(12), 0, dp(6), 0);
        ImageView magnifier = IconHelper.iconView(this, R.drawable.ic_line_search, ThemeHelper.textSecondary(this), 18);
        pill.addView(magnifier);
        input = M3Inputs.editText(this);
        input.setHint("搜索视频、UP 主或 BV 号");
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setTextColor(ThemeHelper.textPrimary(this));
        input.setHintTextColor(ThemeHelper.textSecondary(this));
        input.setTextSize(14f);
        input.setBackground(null);
        input.setPadding(dp(8), dp(9), dp(4), dp(9));
        String q = getIntent().getStringExtra("query");
        if (q != null) input.setText(q);
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) { submit(input.getText().toString()); return true; }
            return false;
        });
        pill.addView(M3Inputs.wrapTransparent(this, input), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        clearBtn = IconHelper.iconButton(this, R.drawable.ic_line_close,
                ThemeHelper.textSecondary(this), 16, 8, "清除");
        clearBtn.setClickable(true);
        clearBtn.setVisibility(input.getText().length() > 0 ? View.VISIBLE : View.GONE);
        clearBtn.setOnClickListener(v -> input.setText(""));
        pill.addView(clearBtn);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                clearBtn.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        top.addView(pill, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView searchBtn = tv("搜索", 15f, ThemeHelper.brandPink(this), true);
        searchBtn.setPadding(dp(12), dp(8), dp(4), dp(8));
        searchBtn.setClickable(true);
        searchBtn.setOnClickListener(v -> submit(input.getText().toString()));
        top.addView(searchBtn);
        root.addView(top);
        wideTopBar = top;

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(6), dp(16), dp(24));
        wideContent = content;
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        applyWideLayout();

        // 大家都在搜
        content.addView(sectionHeader("大家都在搜", "完整榜单",
                v -> { showFullBoard = !showFullBoard; renderHot(); },
                v -> loadHot()));
        hotBox = new LinearLayout(this);
        hotBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(hotBox);

        // 搜索发现
        LinearLayout discoverHeader = sectionHeader("搜索发现", null, null,
                v -> { discoverOffset += 10; renderDiscover(); });
        discoverTime = tv("", 11.5f, ThemeHelper.textSecondary(this), false);
        discoverHeader.addView(discoverTime, 1);
        content.addView(discoverHeader);
        discoverBox = new LinearLayout(this);
        discoverBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(discoverBox);

        // 搜索历史
        content.addView(sectionHeader("搜索历史", "清空", v -> {
            prefs.clearSearchHistory();
            renderHistory();
        }, null));
        historyBox = new LinearLayout(this);
        historyBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(historyBox);

        renderHistory();
        loadHot();
        input.requestFocus();
    }

    private LinearLayout sectionHeader(String title, String action,
                                       View.OnClickListener actionClick,
                                       View.OnClickListener refreshClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(16), 0, dp(8));
        TextView t = tv(title, 16f, ThemeHelper.textPrimary(this), true);
        row.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View spacer = new View(this);
        row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        if (action != null) {
            TextView a = tv(action, 12.5f, ThemeHelper.textSecondary(this), false);
            IconHelper.compoundEnd(a, R.drawable.ic_line_chevron_right,
                    ThemeHelper.textSecondary(this), 14);
            a.setPadding(dp(8), dp(4), dp(8), dp(4));
            a.setClickable(true);
            a.setOnClickListener(actionClick);
            row.addView(a);
        }
        if (refreshClick != null) {
            TextView r = tv("刷新", 12.5f, ThemeHelper.textSecondary(this), false);
            IconHelper.compoundStart(r, R.drawable.ic_line_refresh,
                    ThemeHelper.textSecondary(this), 14);
            r.setPadding(dp(8), dp(4), 0, dp(4));
            r.setClickable(true);
            r.setOnClickListener(refreshClick);
            row.addView(r);
        }
        return row;
    }

    private void loadHot() {
        repo.getHotSearch(new BiliRepository.Callback<List<BiliModels.HotSearchItem>>() {
            @Override public void onSuccess(List<BiliModels.HotSearchItem> data) {
                if (isFinishing() || isDestroyed()) return;
                hotItems = data != null ? data : new ArrayList<>();
                discoverOffset = 0;
                renderHot();
                renderDiscover();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                hotBox.removeAllViews();
                hotBox.addView(tv("热搜加载失败：" + message, 13f,
                        ThemeHelper.textSecondary(SearchActivity.this), false));
            }
        });
    }

    private void renderHot() {
        hotBox.removeAllViews();
        int limit = showFullBoard ? hotItems.size() : Math.min(10, hotItems.size());
        for (int i = 0; i < limit; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(hotCell(i), new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (i + 1 < limit) {
                row.addView(hotCell(i + 1), new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            }
            hotBox.addView(row);
        }
        if (hotItems.isEmpty()) {
            hotBox.addView(tv("暂无热搜", 13f, ThemeHelper.textSecondary(this), false));
        }
    }

    private View hotCell(int idx) {
        BiliModels.HotSearchItem item = hotItems.get(idx);
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.HORIZONTAL);
        cell.setGravity(Gravity.CENTER_VERTICAL);
        cell.setPadding(0, dp(8), dp(10), dp(8));
        cell.setClickable(true);
        cell.setBackgroundResource(android.R.drawable.list_selector_background);
        TextView rank = tv(String.valueOf(idx + 1), 14f,
                idx < 3 ? 0xFFE53935 : ThemeHelper.textSecondary(this), true);
        rank.setMinWidth(dp(22));
        cell.addView(rank);
        TextView word = tv(item.showName != null && !item.showName.isEmpty()
                ? item.showName : item.keyword, 14f, ThemeHelper.textPrimary(this), false);
        word.setMaxLines(1);
        word.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cell.addView(word, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (item.tag != null && !item.tag.isEmpty()) {
            TextView tag = tv(item.tag, 10f, 0xFFFFFFFF, true);
            tag.setGravity(Gravity.CENTER);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(dp(3));
            bg.setColor("梗".equals(item.tag) ? 0xFF9B7EDE
                    : "新".equals(item.tag) ? 0xFF2ECC71 : 0xFFE53935);
            tag.setBackground(bg);
            tag.setPadding(dp(4), dp(1), dp(4), dp(1));
            cell.addView(tag);
        }
        cell.setOnClickListener(v -> submit(item.keyword));
        return cell;
    }

    private void renderDiscover() {
        discoverBox.removeAllViews();
        discoverTime.setText("  " + new SimpleDateFormat("HH:mm 更新", Locale.CHINA)
                .format(new Date()));
        if (hotItems.size() <= 10) {
            discoverBox.addView(tv("暂无更多发现", 13f,
                    ThemeHelper.textSecondary(this), false));
            return;
        }
        int start = 10 + (discoverOffset % Math.max(1, hotItems.size() - 10));
        for (int n = 0; n < 10; n += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(discoverCell(hotItems.get((start + n) % hotItems.size())),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(discoverCell(hotItems.get((start + n + 1) % hotItems.size())),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            discoverBox.addView(row);
        }
    }

    private View discoverCell(BiliModels.HotSearchItem item) {
        TextView cell = tv(item.showName != null && !item.showName.isEmpty()
                ? item.showName : item.keyword, 14f, ThemeHelper.textPrimary(this), false);
        cell.setMaxLines(1);
        cell.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cell.setPadding(0, dp(8), dp(10), dp(8));
        cell.setClickable(true);
        cell.setBackgroundResource(android.R.drawable.list_selector_background);
        cell.setOnClickListener(v -> submit(item.keyword));
        return cell;
    }

    private void renderHistory() {
        historyBox.removeAllViews();
        List<String> history = prefs.getSearchHistory();
        if (history == null || history.isEmpty()) {
            historyBox.addView(tv("暂无搜索历史", 13f,
                    ThemeHelper.textSecondary(this), false));
            return;
        }
        com.google.android.material.chip.ChipGroup chipGroup =
                new com.google.android.material.chip.ChipGroup(this);
        chipGroup.setChipSpacingHorizontal(dp(8));
        chipGroup.setChipSpacingVertical(dp(8));
        for (String kw : history) {
            TextView chip = tv(kw, 13f, ThemeHelper.textPrimary(this), false);
            chip.setMaxLines(1);
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels * 0.72f));
            chip.setBackgroundResource(R.drawable.bg_ghost_pill);
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            chip.setClickable(true);
            chip.setOnClickListener(v -> submit(kw));
            chipGroup.addView(chip, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        historyBox.addView(chipGroup, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void submit(String keyword) {
        String kw = keyword != null ? keyword.trim() : "";
        if (kw.isEmpty()) return;
        prefs.addSearchHistory(kw);
        Intent data = new Intent();
        data.putExtra(EXTRA_QUERY, kw);
        data.putExtra(EXTRA_ORDER, order);
        setResult(RESULT_OK, data);
        finish();
    }

    private TextView tv(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void finish() {
        super.finish();
        MotionHelper.finishWithSlide(this);
    }
}
