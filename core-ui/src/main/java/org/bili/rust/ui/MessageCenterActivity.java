package org.bili.rust.ui;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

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

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Official-style 消息 page: top bar, three entries （回复与@ / 收到喜欢 /
 * 新增粉丝）, then the private-message session list full-bleed.
 * Names are normal colour and no VIP badge is rendered; 认证闪电 kept.
 */
public final class MessageCenterActivity extends AppCompatActivity {
    public static final String EXTRA_PLAYER_CLASS = "player_class";

    public static void launch(Context ctx, Class<?> playerActivityClass) {
        Intent i = new Intent(ctx, MessageCenterActivity.class);
        if (playerActivityClass != null) {
            i.putExtra(EXTRA_PLAYER_CLASS, playerActivityClass.getName());
        }
        MotionHelper.startWithSlide(ctx, i);
    }

    static boolean openVideo(Context ctx, String playerClassName, String bvid, String title) {
        return openVideo(ctx, playerClassName, bvid, title, false);
    }

    static boolean openVideo(Context ctx, String playerClassName, String bvid, String title,
                             boolean openComments) {
        if (ctx == null || playerClassName == null || playerClassName.isEmpty()
                || bvid == null || bvid.isEmpty()) {
            return false;
        }
        Intent i = new Intent();
        i.setClassName(ctx, playerClassName);
        i.putExtra("bvid", bvid);
        i.putExtra("title", title != null ? title : bvid);
        if (openComments) i.putExtra("open_comments", true);
        try {
            MotionHelper.startWithSlide(ctx, i);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private BiliRepository repo;
    private String playerClassName;
    private LinearLayout sessionBox;
    private TextView replyDot;
    private TextView likeDot;
    private TextView fansDot;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        repo = BiliRepository.get(this);
        playerClassName = getIntent().getStringExtra(EXTRA_PLAYER_CLASS);
        float d = getResources().getDisplayMetrics().density;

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
        top.setPadding(dp(6), dp(8), dp(8), dp(8));
        ImageView back = IconHelper.iconButton(this, R.drawable.ic_line_chevron_left, ThemeHelper.textPrimary(this), 24, 10, "返回");
        back.setClickable(true);
        if (tvMode) {
            back.setFocusable(true);
            back.setBackgroundResource(R.drawable.bg_tv_pill_focus);
        }
        back.setOnClickListener(v -> finish());
        top.addView(back);
        TextView title = tv("消息", 19f, ThemeHelper.textPrimary(this), true);
        top.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView more = IconHelper.iconButton(this, R.drawable.ic_line_more_vert,
                ThemeHelper.textPrimary(this), 24, 10, "更多");
        more.setClickable(true);
        if (tvMode) {
            more.setFocusable(true);
            more.setBackgroundResource(R.drawable.bg_tv_pill_focus);
        }
        more.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                .setItems(new String[]{"系统通知", "刷新"}, (dlg, which) -> {
                    if (which == 0) MessageListActivity.launch(this, "sys", playerClassName);
                    else loadAll();
                }).show());
        top.addView(more);
        root.addView(top);
        wideTopBar = top;

        LinearLayout entries = new LinearLayout(this);
        entries.setOrientation(LinearLayout.HORIZONTAL);
        entries.setPadding(dp(8), dp(6), dp(8), dp(10));
        replyDot = addEntry(entries, R.drawable.ic_line_chat, 0xFF2ECC71, "回复与@",
                v -> { setDot(replyDot, 0); MessageListActivity.launch(this, "reply_at", playerClassName); });
        likeDot = addEntry(entries, R.drawable.ic_line_thumb, 0xFFFB7299, "收到喜欢",
                v -> { setDot(likeDot, 0); MessageListActivity.launch(this, "like", playerClassName); });
        fansDot = addEntry(entries, R.drawable.ic_line_person, 0xFF00A1D6, "新增粉丝",
                v -> {
                    getSharedPreferences("msg_center", MODE_PRIVATE).edit()
                            .putLong("fans_seen_sec", System.currentTimeMillis() / 1000)
                            .apply();
                    setDot(fansDot, 0);
                    MessageListActivity.launch(this, "fans", playerClassName);
                });
        root.addView(entries);
        wideEntries = entries;

        View div = new View(this);
        div.setBackgroundColor(androidx.core.content.ContextCompat.getColor(
                this, R.color.cinema_divider));
        root.addView(div, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        ScrollView scroll = new ScrollView(this);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        sessionBox = new LinearLayout(this);
        sessionBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(sessionBox);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        applyWideLayout();
        if (tvMode && entries.getChildCount() > 0) {
            View firstEntry = entries.getChildAt(0);
            firstEntry.post(firstEntry::requestFocus);
        }
        loadAll();
    }

    private View wideTopBar;
    private View wideEntries;

    private void applyWideLayout() {
        applyWideLayout(null);
    }

    private void applyWideLayout(android.content.res.Configuration config) {
        WideLayoutHelper.applyCenteredMaxWidth(wideTopBar, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 8, config);
        WideLayoutHelper.applyCenteredMaxWidth(wideEntries, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 8, config);
        WideLayoutHelper.applyCenteredMaxWidth(sessionBox, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 0, config);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyWideLayout(newConfig);
    }

    private TextView addEntry(LinearLayout parent, int icon, int color, String label,
                              View.OnClickListener click) {
        boolean tvMode = WideLayoutHelper.isTvDevice(this)
                || (playerClassName != null && playerClassName.contains("TvPlayerActivity"));
        FrameLayout cell = new FrameLayout(this);
        cell.setClickable(true);
        cell.setFocusable(tvMode);
        cell.setBackgroundResource(tvMode
                ? R.drawable.bg_tv_pill_focus
                : android.R.drawable.list_selector_background);
        cell.setOnClickListener(click);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(0, dp(8), 0, dp(8));
        ImageView ic = IconHelper.iconView(this, icon, 0xFFFFFFFF, 26);
        ic.setPadding(dp(13), dp(13), dp(13), dp(13));
        ic.setContentDescription(label);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(color);
        ic.setBackground(bg);
        FrameLayout iconWrap = new FrameLayout(this);
        iconWrap.addView(ic, new FrameLayout.LayoutParams(dp(52), dp(52)));
        col.addView(iconWrap, new LinearLayout.LayoutParams(dp(52), dp(52)));
        TextView lb = tv(label, 13f, ThemeHelper.textPrimary(this), false);
        lb.setGravity(Gravity.CENTER);
        lb.setPadding(0, dp(6), 0, 0);
        col.addView(lb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cell.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView dot = tv("", 10f, 0xFFFFFFFF, true);
        dot.setGravity(Gravity.CENTER);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.RECTANGLE);
        dotBg.setColor(androidx.core.content.ContextCompat.getColor(this, R.color.bili_danger));
        dotBg.setCornerRadius(dp(999));
        dot.setBackground(dotBg);
        dot.setPadding(dp(5), dp(1), dp(5), dp(1));
        dot.setVisibility(View.GONE);
        FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dotLp.gravity = Gravity.TOP | Gravity.END;
        dotLp.topMargin = dp(0);
        dotLp.setMarginEnd(dp(0));
        // dot anchored to the 52dp icon frame, same spot in every column
        ((FrameLayout) col.getChildAt(0)).addView(dot, dotLp);
        parent.addView(cell, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return dot;
    }

    private boolean firstLoad = true;
    @Override protected void onResume() {
        super.onResume();
        if (!firstLoad) loadAll();
        firstLoad = false;
    }

    private void loadAll() {
        repo.getUnreadCount(new BiliRepository.Callback<BiliModels.UnreadCount>() {
            @Override public void onSuccess(BiliModels.UnreadCount c) {
                if (isFinishing() || c == null) return;
                // Entering the message center = seen: clear the home
                // badge until a genuinely new message arrives.
                BiliModels.AccountSession s = repo.getSavedSession();
                if (s != null) UnreadBadgeLogic.markSeen(
                        MessageCenterActivity.this, s.mid, c.total);
                setDot(replyDot, c.reply + c.at);
                setDot(likeDot, c.like);
            }
            @Override public void onError(String message) {}
        });
        // 新增粉丝未读: followers newer than the last time the entry was
        // opened (msgfeed/unread has no fans field; mtime is real data).
        android.content.SharedPreferences prefs =
                getSharedPreferences("msg_center", MODE_PRIVATE);
        long fansSeen = prefs.getLong("fans_seen_sec", 0);
        if (fansSeen <= 0) {
            prefs.edit().putLong("fans_seen_sec",
                    System.currentTimeMillis() / 1000).apply();
        } else {
            repo.getMessageFeed("fans", new BiliRepository.Callback<List<BiliModels.MessageItem>>() {
                @Override public void onSuccess(List<BiliModels.MessageItem> data) {
                    if (isFinishing() || data == null) return;
                    long n = 0;
                    for (BiliModels.MessageItem m : data) {
                        if (m.timeSec > fansSeen) n++;
                    }
                    setDot(fansDot, n);
                }
                @Override public void onError(String message) {}
            });
        }
        sessionBox.removeAllViews();
        TextView loading = tv("正在加载会话…", 13f, ThemeHelper.textSecondary(this), false);
        loading.setGravity(Gravity.CENTER);
        loading.setPadding(0, dp(40), 0, dp(40));
        sessionBox.addView(loading);
        loadSessionsPage(0L, false);
    }

    private long sessionsEndTs = 0L;
    private boolean sessionsLoading = false;
    private boolean sessionsHasMore = false;
    private TextView sessionsMoreBtn;

    private void loadSessionsPage(long endTs, boolean append) {
        if (sessionsLoading) return;
        sessionsLoading = true;
        if (append && sessionsMoreBtn != null) sessionsMoreBtn.setText("正在加载…");
        BiliRepository.get(this).getMessageSessionsPaged(endTs, 50,
                new BiliRepository.Callback<BiliModels.MessageSessionPage>() {
            @Override public void onSuccess(BiliModels.MessageSessionPage page) {
                if (isFinishing() || isDestroyed()) return;
                sessionsLoading = false;
                if (!append) sessionBox.removeAllViews();
                else if (sessionsMoreBtn != null) { sessionBox.removeView(sessionsMoreBtn); sessionsMoreBtn = null; }
                List<BiliModels.MessageSession> data = page != null ? page.items : null;
                if (!append && (data == null || data.isEmpty())) {
                    TextView empty = tv("暂无会话", 13f, ThemeHelper.textSecondary(
                            MessageCenterActivity.this), false);
                    empty.setGravity(Gravity.CENTER);
                    empty.setPadding(0, dp(40), 0, dp(40));
                    sessionBox.addView(empty);
                    sessionsHasMore = false;
                    return;
                }
                if (data != null) {
                    for (BiliModels.MessageSession s : data) sessionBox.addView(sessionRow(s));
                }
                sessionsEndTs = page != null ? page.nextEndTs : 0L;
                sessionsHasMore = page != null && page.hasMore && sessionsEndTs > 0L;
                if (sessionsHasMore) {
                    TextView more = tv("加载更多会话", 13f, ThemeHelper.brandPink(MessageCenterActivity.this), true);
                    more.setGravity(Gravity.CENTER);
                    more.setPadding(0, dp(16), 0, dp(20));
                    more.setClickable(true);
                    more.setOnClickListener(v -> loadSessionsPage(sessionsEndTs, true));
                    sessionsMoreBtn = more;
                    sessionBox.addView(more);
                }
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                sessionsLoading = false;
                if (!append) {
                    sessionBox.removeAllViews();
                    TextView err = tv("会话加载失败：" + message, 13f,
                            ThemeHelper.textSecondary(MessageCenterActivity.this), false);
                    err.setGravity(Gravity.CENTER);
                    err.setPadding(dp(20), dp(40), dp(20), dp(40));
                    sessionBox.addView(err);
                } else if (sessionsMoreBtn != null) {
                    sessionsMoreBtn.setText("加载失败，点击重试");
                }
            }
        });
    }

    private void setDot(TextView dot, long count) {
        if (count <= 0) { dot.setVisibility(View.GONE); return; }
        dot.setText(count > 99 ? "99+" : String.valueOf(count));
        dot.setVisibility(View.VISIBLE);
    }

    private View sessionRow(BiliModels.MessageSession s) {
        boolean tvMode = WideLayoutHelper.isTvDevice(this)
                || (playerClassName != null && playerClassName.contains("TvPlayerActivity"));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(11), dp(16), dp(11));
        row.setClickable(true);
        row.setFocusable(tvMode);
        row.setBackgroundResource(tvMode
                ? R.drawable.bg_tv_pill_focus
                : android.R.drawable.list_selector_background);

        FrameLayout avatarWrap = new FrameLayout(this);
        ImageView avatar = new ImageView(this);
        avatar.setBackgroundResource(R.drawable.bg_circle_avatar);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (s.face != null && !s.face.isEmpty()) ImageLoader.loadCircle(avatar, s.face);
        avatarWrap.addView(avatar, new FrameLayout.LayoutParams(dp(50), dp(50)));
        if (s.officialType == 0 || s.officialType == 1) {
            ImageView bolt = IconHelper.iconView(this, R.drawable.ic_line_bolt, 0xFFFFFFFF, 11);
            bolt.setPadding(dp(3), dp(3), dp(3), dp(3));
            bolt.setContentDescription("认证");
            GradientDrawable bb = new GradientDrawable();
            bb.setShape(GradientDrawable.OVAL);
            bb.setColor(s.officialType == 0 ? 0xFFF5A623 : 0xFF00AEEC);
            bolt.setBackground(bb);
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(17), dp(17));
            blp.gravity = Gravity.BOTTOM | Gravity.END;
            avatarWrap.addView(bolt, blp);
        }
        if (s.liveStatus == 1) {
            TextView live = tv("直播中", 9f, 0xFFFFFFFF, true);
            live.setGravity(Gravity.CENTER);
            GradientDrawable lb = new GradientDrawable();
            lb.setShape(GradientDrawable.RECTANGLE);
            lb.setColor(ThemeHelper.brandPink(this));
            lb.setCornerRadius(dp(999));
            live.setBackground(lb);
            live.setPadding(dp(5), dp(1), dp(5), dp(1));
            FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            avatarWrap.addView(live, llp);
        }
        row.addView(avatarWrap);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colLp.setMarginStart(dp(12));
        col.setLayoutParams(colLp);
        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = tv(s.name != null ? s.name : "", 15f,
                ThemeHelper.textPrimary(this), false);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameRow.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView time = tv(formatTime(s.timeSec), 11.5f,
                ThemeHelper.textSecondary(this), false);
        nameRow.addView(time);
        col.addView(nameRow);
        LinearLayout sumRow = new LinearLayout(this);
        sumRow.setOrientation(LinearLayout.HORIZONTAL);
        sumRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView summary = tv(s.summary != null ? s.summary : "", 13f,
                ThemeHelper.textSecondary(this), false);
        summary.setMaxLines(1);
        summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sumRow.addView(summary, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (s.isDnd) {
            ImageView dnd = IconHelper.iconView(this, R.drawable.ic_line_bell_off,
                    ThemeHelper.textSecondary(this), 16);
            dnd.setContentDescription("免打扰");
            LinearLayout.LayoutParams dndLp = new LinearLayout.LayoutParams(dp(16), dp(16));
            dndLp.setMarginStart(dp(6));
            sumRow.addView(dnd, dndLp);
        }
        if (s.unreadCount > 0) {
            TextView badge = tv(s.unreadCount > 99 ? "99+" : String.valueOf(s.unreadCount),
                    10.5f, 0xFFFFFFFF, true);
            badge.setGravity(Gravity.CENTER);
            GradientDrawable bb = new GradientDrawable();
            bb.setShape(GradientDrawable.RECTANGLE);
            bb.setColor(s.isDnd
                    ? androidx.core.content.ContextCompat.getColor(this, R.color.cinema_text_tertiary)
                    : androidx.core.content.ContextCompat.getColor(this, R.color.bili_danger));
            bb.setCornerRadius(dp(999));
            badge.setBackground(bb);
            badge.setPadding(dp(6), dp(1), dp(6), dp(1));
            LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeLp.setMarginStart(dp(6));
            sumRow.addView(badge, badgeLp);
        }
        col.addView(sumRow);
        row.addView(col);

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

        row.setOnClickListener(v -> {
            if (s.talkerId > 0) {
                PrivateChatActivity.launch(this, s, playerClassName);
            }
        });
        return wrap;
    }

    static String formatTime(long sec) {
        if (sec <= 0) return "";
        long now = System.currentTimeMillis() / 1000;
        long diff = now - sec;
        if (diff < 60) return "刚刚";
        if (diff < 3600) return (diff / 60) + "分钟前";
        SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.CHINA);
        String today = day.format(new Date());
        String that = day.format(new Date(sec * 1000));
        if (today.equals(that)) {
            return new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(sec * 1000));
        }
        if (diff < 86400 * 365L) {
            return new SimpleDateFormat("M月d日", Locale.CHINA).format(new Date(sec * 1000));
        }
        return new SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(new Date(sec * 1000));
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
