package org.bili.rust.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Message sub-list page: 回复与@ / 收到喜欢 / 新增粉丝 / 系统通知. */
public final class MessageListActivity extends AppCompatActivity {
    public static void launch(Context ctx, String kind, String playerClassName) {
        Intent i = new Intent(ctx, MessageListActivity.class);
        i.putExtra("kind", kind);
        if (playerClassName != null && !playerClassName.isEmpty()) {
            i.putExtra(MessageCenterActivity.EXTRA_PLAYER_CLASS, playerClassName);
        }
        MotionHelper.startWithSlide(ctx, i);
    }

    private LinearLayout listBox;
    private String playerClassName;
    private String kind = "reply_at";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        playerClassName = getIntent().getStringExtra(MessageCenterActivity.EXTRA_PLAYER_CLASS);
        String k = getIntent().getStringExtra("kind");
        kind = k != null ? k : "reply_at";
        String titleText = "like".equals(kind) ? "收到喜欢"
                : "sys".equals(kind) ? "系统通知"
                : "fans".equals(kind) ? "新增粉丝" : "回复与@";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(androidx.core.content.ContextCompat.getColor(
                this, R.color.yt_surface_root));
        DisplaySafeAreaHelper.applySafePadding(root);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(8), dp(16), dp(8));
        ImageView back = IconHelper.iconButton(this, R.drawable.ic_line_chevron_left, ThemeHelper.textPrimary(this), 24, 10, "返回");
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        top.addView(back);
        top.addView(tv(titleText, 19f, ThemeHelper.textPrimary(this), true));
        root.addView(top);
        View div = new View(this);
        div.setBackgroundColor(androidx.core.content.ContextCompat.getColor(
                this, R.color.cinema_divider));
        root.addView(div, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        ScrollView scroll = new ScrollView(this);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        TextView loading = tv("正在加载…", 13f, ThemeHelper.textSecondary(this), false);
        loading.setGravity(Gravity.CENTER);
        loading.setPadding(0, dp(40), 0, dp(40));
        listBox.addView(loading);

        BiliRepository repo = BiliRepository.get(this);
        if ("reply_at".equals(kind)) {
            List<BiliModels.MessageItem> merged = new ArrayList<>();
            int[] done = {0};
            BiliRepository.Callback<List<BiliModels.MessageItem>> cb =
                    new BiliRepository.Callback<List<BiliModels.MessageItem>>() {
                        @Override public void onSuccess(List<BiliModels.MessageItem> data) {
                            if (data != null) merged.addAll(data);
                            if (++done[0] == 2) show(merged);
                        }
                        @Override public void onError(String message) {
                            if (++done[0] == 2) show(merged);
                        }
                    };
            repo.getMessageFeed("reply", cb);
            repo.getMessageFeed("at", cb);
        } else {
            repo.getMessageFeed(kind, new BiliRepository.Callback<List<BiliModels.MessageItem>>() {
                @Override public void onSuccess(List<BiliModels.MessageItem> data) { show(data); }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed()) return;
                    listBox.removeAllViews();
                    TextView err = tv("加载失败：" + message, 13f,
                            ThemeHelper.textSecondary(MessageListActivity.this), false);
                    err.setGravity(Gravity.CENTER);
                    err.setPadding(dp(20), dp(40), dp(20), dp(40));
                    listBox.addView(err);
                }
            });
        }
    }

    private void show(List<BiliModels.MessageItem> data) {
        if (isFinishing() || isDestroyed()) return;
        listBox.removeAllViews();
        if (data == null || data.isEmpty()) {
            TextView empty = tv("暂无消息", 13f, ThemeHelper.textSecondary(this), false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(40), 0, dp(40));
            listBox.addView(empty);
            return;
        }
        List<BiliModels.MessageItem> sorted = new ArrayList<>(data);
        Collections.sort(sorted, (a, b) -> Long.compare(b.timeSec, a.timeSec));
        for (BiliModels.MessageItem m : sorted) listBox.addView(row(m));
    }

    private View row(BiliModels.MessageItem m) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        row.setClickable(true);
        row.setBackgroundResource(android.R.drawable.list_selector_background);
        ImageView avatar = new ImageView(this);
        avatar.setBackgroundResource(R.drawable.bg_circle_avatar);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (m.senderAvatar != null && !m.senderAvatar.isEmpty()) {
            ImageLoader.loadCircle(avatar, m.senderAvatar);
        }
        row.addView(avatar, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colLp.setMarginStart(dp(12));
        col.setLayoutParams(colLp);
        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView name = tv(m.senderName != null ? m.senderName : "", 14.5f,
                ThemeHelper.textPrimary(this), true);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameRow.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nameRow.addView(tv(MessageCenterActivity.formatTime(m.timeSec), 11.5f,
                ThemeHelper.textSecondary(this), false));
        col.addView(nameRow);
        if (m.content != null && !m.content.isEmpty()) {
            TextView content = tv(m.content, 13.5f, ThemeHelper.textPrimary(this), false);
            content.setPadding(0, dp(3), 0, 0);
            col.addView(content);
        }
        if (m.targetTitle != null && !m.targetTitle.isEmpty()
                && !m.targetTitle.equals(m.content)) {
            TextView target = tv(m.targetTitle, 12.5f, ThemeHelper.textSecondary(this), false);
            target.setMaxLines(2);
            target.setEllipsize(android.text.TextUtils.TruncateAt.END);
            target.setPadding(0, dp(3), 0, 0);
            col.addView(target);
        }
        row.addView(col);
        row.setOnClickListener(v -> open(m));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(row);
        View div = new View(this);
        div.setBackgroundColor(androidx.core.content.ContextCompat.getColor(
                this, R.color.cinema_divider));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        divLp.setMarginStart(dp(74));
        wrap.addView(div, divLp);
        return wrap;
    }

    private void open(BiliModels.MessageItem m) {
        final boolean focusComment = "reply_at".equals(kind) || "like".equals(kind);
        final DynamicDetailActivity.OnVideoClick videoCb = card -> {
            if (card != null && MessageCenterActivity.openVideo(
                    this, playerClassName, card.bvid, card.title, false)) {
                finish();
            }
        };
        if (m.bvid != null && !m.bvid.isEmpty()
                && MessageCenterActivity.openVideo(this, playerClassName, m.bvid, m.targetTitle, focusComment)) {
            finish();
        } else if (m.dynamicId != null && !m.dynamicId.isEmpty()) {
            BiliModels.DynamicItem item = new BiliModels.DynamicItem();
            item.idStr = m.dynamicId;
            DynamicDetailActivity.launch(this, item, videoCb, null, focusComment);
        } else if (m.uri != null && !m.uri.isEmpty()) {
            LinkRouter.dispatch(this, m.uri, new LinkRouter.Host() {
                @Override public void onVideo(BiliModels.VideoCard card) {
                    if (card != null && MessageCenterActivity.openVideo(
                            MessageListActivity.this, playerClassName, card.bvid, card.title, focusComment)) {
                        finish();
                    }
                }
                @Override public void onLive(long roomId) {
                    LinkRouter.openExternal(MessageListActivity.this, m.uri);
                }
                @Override public void onDynamic(String idStr) {
                    LinkRouter.openDynamic(MessageListActivity.this, idStr, videoCb, null, focusComment);
                }
                @Override public void onSpace(long mid) {
                    UpSpaceDialog.show(MessageListActivity.this, mid, "", "",
                            card -> {
                                if (card != null && MessageCenterActivity.openVideo(
                                        MessageListActivity.this, playerClassName, card.bvid, card.title, false)) {
                                    finish();
                                }
                            });
                }
            });
        } else if (m.senderMid > 0) {
            UpSpaceDialog.show(this, m.senderMid, m.senderName, m.senderAvatar,
                    card -> {
                        if (card != null && MessageCenterActivity.openVideo(
                                this, playerClassName, card.bvid, card.title, false)) {
                            finish();
                        }
                    });
        }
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
