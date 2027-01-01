package org.bili.rust.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.List;

/** 关注与粉丝 standalone page: dual tabs, full-bleed rows, follow state. */
public final class RelationListActivity extends AppCompatActivity {
    public static void launch(Context ctx, boolean followersFirst, Class<?> playerActivityClass) {
        Intent i = new Intent(ctx, RelationListActivity.class);
        i.putExtra("followers", followersFirst);
        if (playerActivityClass != null) {
            i.putExtra(MessageCenterActivity.EXTRA_PLAYER_CLASS, playerActivityClass.getName());
        }
        MotionHelper.startWithSlide(ctx, i);
    }

    private BiliRepository repo;
    private String playerClassName;
    private LinearLayout listBox;
    private TextView tabFollowing;
    private TextView tabFollowers;
    private boolean followers;
    private int page = 1;
    private boolean loading;
    private boolean end;
    private int gen;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        repo = BiliRepository.get(this);
        playerClassName = getIntent().getStringExtra(MessageCenterActivity.EXTRA_PLAYER_CLASS);
        followers = getIntent().getBooleanExtra("followers", false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(androidx.core.content.ContextCompat.getColor(
                this, R.color.yt_surface_root));
        DisplaySafeAreaHelper.applySafePadding(root);
        boolean tvMode = WideLayoutHelper.isTvDevice(this)
                || (playerClassName != null && playerClassName.contains("TvPlayerActivity"));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(8), dp(16), dp(4));
        ImageView back = IconHelper.iconButton(this, R.drawable.ic_line_chevron_left, ThemeHelper.textPrimary(this), 24, 10, "返回");
        back.setClickable(true);
        if (tvMode) {
            back.setFocusable(true);
            back.setBackgroundResource(R.drawable.bg_tv_pill_focus);
        }
        back.setOnClickListener(v -> finish());
        top.addView(back);
        top.addView(tv("关注与粉丝", 19f, ThemeHelper.textPrimary(this), true));
        root.addView(top);
        wideTopBar = top;

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        wideTabs = tabs;
        tabFollowing = tabView("关注", false);
        tabFollowers = tabView("粉丝", true);
        tabs.addView(tabFollowing, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabs.addView(tabFollowers, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(tabs);
        View div = new View(this);
        div.setBackgroundColor(androidx.core.content.ContextCompat.getColor(
                this, R.color.cinema_divider));
        root.addView(div, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        ScrollView scroll = new ScrollView(this);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            View child = scroll.getChildAt(0);
            if (child != null && y + scroll.getHeight() >= child.getHeight() - dp(200)) {
                loadMore();
            }
        });
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        applyWideLayout();
        selectTab(followers);
        if (tvMode) {
            TextView initTab = followers ? tabFollowers : tabFollowing;
            initTab.post(initTab::requestFocus);
        }
    }

    private View wideTopBar;
    private View wideTabs;

    private void applyWideLayout() {
        applyWideLayout(null);
    }

    private void applyWideLayout(android.content.res.Configuration config) {
        WideLayoutHelper.applyCenteredMaxWidth(wideTopBar, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 8, config);
        WideLayoutHelper.applyCenteredMaxWidth(wideTabs, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 0, config);
        WideLayoutHelper.applyCenteredMaxWidth(listBox, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 0, config);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyWideLayout(newConfig);
    }

    private TextView tabView(String label, boolean isFollowers) {
        boolean tvMode = WideLayoutHelper.isTvDevice(this)
                || (playerClassName != null && playerClassName.contains("TvPlayerActivity"));
        TextView t = tv(label, 15f, ThemeHelper.textSecondary(this), false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(10), 0, dp(10));
        t.setClickable(true);
        t.setFocusable(tvMode);
        if (tvMode) t.setBackgroundResource(R.drawable.bg_tv_pill_focus);
        t.setOnClickListener(v -> selectTab(isFollowers));
        return t;
    }

    private void selectTab(boolean isFollowers) {
        followers = isFollowers;
        styleTab(tabFollowing, !followers);
        styleTab(tabFollowers, followers);
        page = 1;
        end = false;
        gen++;
        listBox.removeAllViews();
        TextView loadingTv = tv("正在加载…", 13f, ThemeHelper.textSecondary(this), false);
        loadingTv.setGravity(Gravity.CENTER);
        loadingTv.setPadding(0, dp(40), 0, dp(40));
        listBox.addView(loadingTv);
        loadMore();
    }

    private void styleTab(TextView t, boolean selected) {
        boolean tvMode = WideLayoutHelper.isTvDevice(this)
                || (playerClassName != null && playerClassName.contains("TvPlayerActivity"));
        t.setTextColor(selected ? ThemeHelper.brandPink(this)
                : ThemeHelper.textSecondary(this));
        t.setTypeface(null, selected ? android.graphics.Typeface.BOLD
                : android.graphics.Typeface.NORMAL);
        t.setSelected(selected);
        if (tvMode) {
            t.setBackgroundResource(R.drawable.bg_tv_pill_focus);
            return;
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(0x00000000);
        if (selected) {
            // underline via bottom stroke trick: use layer-less bottom padding bar
            t.setBackgroundResource(R.drawable.bg_tab_underline);
        } else {
            t.setBackground(null);
        }
    }

    private void loadMore() {
        if (loading || end) return;
        BiliModels.AccountSession sess = repo.getSavedSession();
        if (sess == null || sess.mid <= 0) {
            listBox.removeAllViews();
            TextView t = tv("请先登录后查看关注与粉丝", 13f,
                    ThemeHelper.textSecondary(this), false);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(40), 0, dp(40));
            listBox.addView(t);
            end = true;
            return;
        }
        loading = true;
        final int myGen = gen;
        repo.getRelations(sess.mid, followers ? "followers" : "followings", page, 30,
                new BiliRepository.Callback<List<BiliModels.RelationUser>>() {
                    @Override public void onSuccess(List<BiliModels.RelationUser> data) {
                        loading = false;
                        if (isFinishing() || isDestroyed() || myGen != gen) return;
                        if (page == 1) listBox.removeAllViews();
                        if (data == null || data.isEmpty()) {
                            end = true;
                            if (page == 1) {
                                TextView t = tv(followers ? "暂无粉丝" : "暂无关注", 13f,
                                        ThemeHelper.textSecondary(RelationListActivity.this), false);
                                t.setGravity(Gravity.CENTER);
                                t.setPadding(0, dp(40), 0, dp(40));
                                listBox.addView(t);
                            }
                            return;
                        }
                        for (BiliModels.RelationUser u : data) listBox.addView(row(u));
                        page++;
                        if (data.size() < 30) end = true;
                    }
                    @Override public void onError(String message) {
                        loading = false;
                        if (isFinishing() || isDestroyed() || myGen != gen) return;
                        if (page == 1) {
                            listBox.removeAllViews();
                            TextView t = tv("加载失败：" + message, 13f,
                                    ThemeHelper.textSecondary(RelationListActivity.this), false);
                            t.setGravity(Gravity.CENTER);
                            t.setPadding(dp(20), dp(40), dp(20), dp(40));
                            listBox.addView(t);
                        }
                    }
                });
    }

    private View row(BiliModels.RelationUser u) {
        boolean tvMode = WideLayoutHelper.isTvDevice(this)
                || (playerClassName != null && playerClassName.contains("TvPlayerActivity"));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(10), dp(16), dp(10));
        row.setClickable(true);
        row.setFocusable(tvMode);
        row.setBackgroundResource(tvMode
                ? R.drawable.bg_tv_pill_focus
                : android.R.drawable.list_selector_background);
        FrameLayout avatarWrap = new FrameLayout(this);
        ImageView avatar = new ImageView(this);
        avatar.setBackgroundResource(R.drawable.bg_circle_avatar);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (u.face != null && !u.face.isEmpty()) ImageLoader.loadCircle(avatar, u.face);
        avatarWrap.addView(avatar, new FrameLayout.LayoutParams(dp(50), dp(50)));
        if (u.officialType == 0 || u.officialType == 1) {
            ImageView bolt = IconHelper.iconView(this, R.drawable.ic_line_bolt, 0xFFFFFFFF, 11);
            bolt.setPadding(dp(3), dp(3), dp(3), dp(3));
            bolt.setContentDescription("认证");
            GradientDrawable bb = new GradientDrawable();
            bb.setShape(GradientDrawable.OVAL);
            bb.setColor(u.officialType == 0 ? 0xFFF5A623 : 0xFF00AEEC);
            bolt.setBackground(bb);
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(17), dp(17));
            blp.gravity = Gravity.BOTTOM | Gravity.END;
            avatarWrap.addView(bolt, blp);
        }
        row.addView(avatarWrap);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colLp.setMarginStart(dp(12));
        col.setLayoutParams(colLp);
        TextView name = tv(u.uname != null ? u.uname : "", 15f,
                ThemeHelper.textPrimary(this), false);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(name);
        if (u.sign != null && !u.sign.isEmpty()) {
            TextView sign = tv(u.sign, 12.5f, ThemeHelper.textSecondary(this), false);
            sign.setMaxLines(1);
            sign.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sign.setPadding(0, dp(2), 0, 0);
            col.addView(sign);
        }
        row.addView(col);

        // attribute: 0 none, 2 following, 6 mutual (relation API)
        boolean[] followingState = {u.attribute == 2 || u.attribute == 6};
        TextView followBtn = tv("", 12.5f, ThemeHelper.contrastOnColor(ThemeHelper.brandPink(this)), true);
        followBtn.setGravity(Gravity.CENTER);
        followBtn.setPadding(dp(16), dp(7), dp(16), dp(7));
        followBtn.setClickable(true);
        Runnable styleBtn = () -> {
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(dp(999));
            if (followingState[0]) {
                bg.setColor(androidx.core.content.ContextCompat.getColor(
                        this, R.color.cinema_surface_2));
                followBtn.setText(u.attribute == 6 ? "互相关注" : "已关注");
                followBtn.setTextColor(ThemeHelper.textSecondary(this));
            } else {
                bg.setColor(ThemeHelper.brandPink(this));
                followBtn.setText(followers ? "回关" : "关注");
                followBtn.setTextColor(ThemeHelper.contrastOnColor(ThemeHelper.brandPink(this)));
            }
            followBtn.setBackground(bg);
        };
        styleBtn.run();
        followBtn.setOnClickListener(v -> {
            int act = followingState[0] ? 2 : 1;
            repo.modifyRelation(u.mid, act, new BiliRepository.Callback<Boolean>() {
                @Override public void onSuccess(Boolean ok) {
                    if (isFinishing() || isDestroyed()) return;
                    followingState[0] = !followingState[0];
                    if (!followingState[0]) u.attribute = 0;
                    styleBtn.run();
                    M3Feedback.snackbar(RelationListActivity.this,
                            followingState[0] ? "已关注" : "已取消关注",
                            Toast.LENGTH_SHORT).show();
                }
                @Override public void onError(String message) {
                    M3Feedback.snackbar(RelationListActivity.this, "操作失败：" + message,
                            Toast.LENGTH_SHORT).show();
                }
            });
        });
        row.addView(followBtn);
        row.setOnClickListener(v -> UpSpaceDialog.show(this, u.mid, u.uname, u.face,
                card -> {
                    if (card == null || !MessageCenterActivity.openVideo(
                            this, playerClassName, card.bvid, card.title)) {
                        Toast.makeText(this, "无法打开视频", Toast.LENGTH_SHORT).show();
                    }
                }));

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(row);
        View div = new View(this);
        div.setBackgroundColor(androidx.core.content.ContextCompat.getColor(
                this, R.color.cinema_divider));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        divLp.setMarginStart(dp(78));
        wrap.addView(div, divLp);
        return wrap;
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
