package org.bili.rust.tv;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;
import org.bili.rust.ui.FormatUtils;
import org.bili.rust.ui.ImageLoader;
import org.bili.rust.ui.QrLoginDialog;
import org.bili.rust.ui.SettingsCenterDialog;

/**
 * TV independent 我的 page: remote-focus list, real account data.
 * Replaces the old touch-style MaterialAlertDialog menu. Every row
 * is D-Pad focusable with a visible ring; BACK returns home.
 */
public final class TvMineActivity extends AppCompatActivity {
    private BiliRepository repo;
    private LinearLayout menuHost;
    private ImageView ivAvatar;
    private TextView tvName, tvMeta, tvStats;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        org.bili.rust.ui.MotionHelper.applyTvActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        repo = BiliRepository.get(this);
        float d = getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(0xFF141519);
        int padH = (int) (Math.max(56, org.bili.rust.ui.LandscapeLayoutLogic.tvSafeHorizontalPaddingDp(0)) * d);
        int padV = (int) (Math.max(40, org.bili.rust.ui.LandscapeLayoutLogic.tvSafeVerticalPaddingDp(0)) * d);
        root.setPadding(padH, padV, padH, padV);
        org.bili.rust.ui.DisplaySafeAreaHelper.listenSafeInsets(root, (l, t, r, b) -> {
            int lDp = Math.round(l / Math.max(1f, d));
            int tDp = Math.round(t / Math.max(1f, d));
            int rDp = Math.round(r / Math.max(1f, d));
            int bDp = Math.round(b / Math.max(1f, d));
            root.setPadding(
                    Math.round(Math.max(56, org.bili.rust.ui.LandscapeLayoutLogic.tvSafeHorizontalPaddingDp(lDp)) * d),
                    Math.round(Math.max(40, org.bili.rust.ui.LandscapeLayoutLogic.tvSafeVerticalPaddingDp(tDp)) * d),
                    Math.round(Math.max(56, org.bili.rust.ui.LandscapeLayoutLogic.tvSafeHorizontalPaddingDp(rDp)) * d),
                    Math.round(Math.max(40, org.bili.rust.ui.LandscapeLayoutLogic.tvSafeVerticalPaddingDp(bDp)) * d));
        });

        // Left: profile card.
        LinearLayout profile = new LinearLayout(this);
        profile.setOrientation(LinearLayout.VERTICAL);
        profile.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable card = new GradientDrawable();
        card.setColor(0xFF1E2026);
        card.setCornerRadius(20 * d);
        card.setStroke(Math.max(1, (int) d), 0xFF33363C);
        profile.setBackground(card);
        profile.setPadding((int) (28 * d), (int) (32 * d), (int) (28 * d), (int) (32 * d));

        ivAvatar = new ImageView(this);
        ivAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        profile.addView(ivAvatar, new LinearLayout.LayoutParams(
                (int) (104 * d), (int) (104 * d)));

        tvName = new TextView(this);
        tvName.setTextColor(Color.WHITE);
        tvName.setTextSize(24f);
        tvName.setTypeface(null, android.graphics.Typeface.BOLD);
        tvName.setGravity(Gravity.CENTER);
        tvName.setPadding(0, (int) (16 * d), 0, 0);
        profile.addView(tvName);

        tvMeta = new TextView(this);
        tvMeta.setTextColor(org.bili.rust.ui.ThemeHelper.paletteById(
                org.bili.rust.ui.UiPrefs.get(this).getThemePalette()).accentColor);
        tvMeta.setTextSize(14f);
        tvMeta.setGravity(Gravity.CENTER);
        tvMeta.setPadding(0, (int) (6 * d), 0, 0);
        profile.addView(tvMeta);

        tvStats = new TextView(this);
        tvStats.setTextColor(0xFFD4D4D8);
        tvStats.setTextSize(15f);
        tvStats.setGravity(Gravity.CENTER);
        tvStats.setLineSpacing(0, 1.5f);
        tvStats.setPadding(0, (int) (18 * d), 0, 0);
        profile.addView(tvStats);

        int profileW = Math.min((int) (380 * d),
                Math.round(getResources().getDisplayMetrics().widthPixels * 0.36f));
        ScrollView profileScroll = new ScrollView(this);
        profileScroll.setVerticalScrollBarEnabled(false);
        profileScroll.setFocusable(false);
        profileScroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        profileScroll.setBackground(card);
        profile.setBackground(null);
        profileScroll.addView(profile, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(profileScroll, new LinearLayout.LayoutParams(
                profileW, ViewGroup.LayoutParams.MATCH_PARENT));

        // Right: remote menu.
        ScrollView scroll = new ScrollView(this);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        menuHost = new LinearLayout(this);
        menuHost.setOrientation(LinearLayout.VERTICAL);
        menuHost.setPadding((int) (36 * d), 0, 0, 0);
        scroll.addView(menuHost);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        root.addView(scroll, scrollLp);

        setContentView(root);
        render();
        refreshProfile();
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void refreshProfile() {
        BiliModels.AccountSession saved = repo.getSavedSession();
        if (saved != null && saved.sessdata != null && !saved.sessdata.isEmpty()) {
            repo.refreshProfile(new BiliRepository.Callback<BiliModels.AccountSession>() {
                @Override public void onSuccess(BiliModels.AccountSession data) {
                    if (!isFinishing() && !isDestroyed()) render();
                }
                @Override public void onError(String message) {}
            });
        }
    }

    private void render() {
        BiliModels.AccountSession s = repo.getSavedSession();
        boolean loggedIn = s != null && s.mid > 0;
        if (loggedIn) {
            tvName.setText(s.uname != null && !s.uname.isEmpty() ? s.uname : "已登录");
            StringBuilder meta = new StringBuilder();
            if (s.level > 0) meta.append("LV").append(s.level);
            if (s.seniorMember) meta.append(meta.length() > 0 ? " · " : "").append("正式会员");
            tvMeta.setText(meta.toString());
            tvStats.setText("动态 " + FormatUtils.formatCount(s.dynamicCount)
                    + "    关注 " + FormatUtils.formatCount(s.following)
                    + "    粉丝 " + FormatUtils.formatCount(s.follower)
                    + "\n硬币 " + trimNum(s.coins)
                    + "    B币 " + trimNum(s.bcoin)
                    + (s.nextExp > 0
                            ? "\n经验 " + s.currentExp + " / " + s.nextExp : ""));
            if (s.face != null && !s.face.isEmpty()) {
                ImageLoader.loadCircle(ivAvatar, s.face);
            }
        } else {
            tvName.setText("未登录");
            tvMeta.setText("扫码登录同步收藏与历史");
            tvStats.setText("");
            ivAvatar.setImageDrawable(null);
        }

        String focusedKey = null;
        int focusedIdx = -1;
        View curFocus = getCurrentFocus();
        if (curFocus != null && curFocus.getParent() == menuHost) {
            Object tag = curFocus.getTag();
            if (tag instanceof String) focusedKey = (String) tag;
            focusedIdx = menuHost.indexOfChild(curFocus);
        }

        boolean anon = repo.isIncognito();
        View existingIncog = menuHost.findViewWithTag("incognito");
        Boolean builtLoggedIn = menuHost.getTag() instanceof Boolean ? (Boolean) menuHost.getTag() : null;
        if (builtLoggedIn != null && builtLoggedIn == loggedIn && existingIncog instanceof LinearLayout) {
            LinearLayout incogRow = (LinearLayout) existingIncog;
            if (incogRow.getChildCount() >= 2
                    && incogRow.getChildAt(0) instanceof TextView
                    && incogRow.getChildAt(1) instanceof TextView) {
                ((TextView) incogRow.getChildAt(0)).setText(anon ? "退出无痕浏览" : "开启无痕浏览");
                ((TextView) incogRow.getChildAt(1)).setText(anon ? "恢复正常推荐" : "不污染推荐");
            }
            return;
        }
        menuHost.setTag(loggedIn);

        menuHost.removeAllViews();
        View first = null;
        View restoreTarget = null;
        if (!loggedIn) {
            View row = addRow("login", "扫码登录", "用手机哔哩哔哩扫一扫", v -> QrLoginDialog.show(this, ns -> {
                render();
                refreshProfile();
            }));
            first = row;
            if ("login".equals(focusedKey)) restoreTarget = row;
        } else {
            View row = addRow("messages", "消息中心", "回复 / @我 / 点赞 / 私信", v ->
                    org.bili.rust.ui.MessageCenterActivity.launch(this, TvPlayerActivity.class));
            first = row;
            if ("messages".equals(focusedKey)) restoreTarget = row;
            View relRow = addRow("relations", "我的关注与粉丝", "查看关注的 UP 与粉丝", v ->
                    org.bili.rust.ui.RelationListActivity.launch(this, false, TvPlayerActivity.class));
            if ("relations".equals(focusedKey)) restoreTarget = relRow;
        }
        View incogRow = addRow("incognito", anon ? "退出无痕浏览" : "开启无痕浏览",
                anon ? "恢复正常推荐" : "不污染推荐", v -> {
                    repo.setIncognito(!repo.isIncognito());
                    render();
                });
        if ("incognito".equals(focusedKey)) restoreTarget = incogRow;
        View settingsRow = addRow("settings", "设置", "画质 / 弹幕 / 外观 / 隐私", v ->
                SettingsCenterDialog.showForTv(this, this::render));
        if ("settings".equals(focusedKey)) restoreTarget = settingsRow;
        if (loggedIn) {
            View switchRow = addRow("switch_account", "切换账号", "重新扫码登录", v -> QrLoginDialog.show(this, ns -> {
                render();
                refreshProfile();
            }));
            if ("switch_account".equals(focusedKey)) restoreTarget = switchRow;
            View logoutRow = addRow("logout", "退出登录", "清除本机登录状态", v -> {
                repo.clearSession();
                Toast.makeText(this, "已退出登录", Toast.LENGTH_SHORT).show();
                render();
            });
            if ("logout".equals(focusedKey)) restoreTarget = logoutRow;
        }
        View target = restoreTarget;
        if (target == null && focusedIdx >= 0 && menuHost.getChildCount() > 0) {
            target = menuHost.getChildAt(Math.min(focusedIdx, menuHost.getChildCount() - 1));
        }
        if (target == null && getCurrentFocus() == null) {
            target = first;
        }
        if (target != null) {
            View finalTarget = target;
            finalTarget.post(finalTarget::requestFocus);
        }
    }

    private View addRow(String key, String title, String sub, View.OnClickListener click) {
        float d = getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(this);
        row.setTag(key);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight((int) (68 * d));
        row.setPadding((int) (24 * d), (int) (12 * d), (int) (24 * d), (int) (12 * d));
        row.setFocusable(true);
        row.setClickable(true);
        row.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_tv_pill_focus);
        row.setOnClickListener(click);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(18f);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        row.addView(t);

        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextColor(0xFF9AA0A6);
        s.setTextSize(14f);
        row.addView(s);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = (int) (10 * d);
        menuHost.addView(row, lp);
        return row;
    }

    private static String trimNum(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v)
                : String.format(java.util.Locale.US, "%.1f", v);
    }

    @Override
    public void finish() {
        super.finish();
        org.bili.rust.ui.MotionHelper.finishTv(this);
    }
}
