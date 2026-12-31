package org.bili.rust.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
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

/**
 * Private-message detail: real bubble history from svr_sync
 * fetch_session_msgs (user / fans-group / system sessions), opening marks
 * the session read, and text sending goes through web_im send_msg.
 * System sessions are read-only (no composer), like the official client.
 */
public final class PrivateChatActivity extends AppCompatActivity {
    public static void launch(Context ctx, BiliModels.MessageSession s, String playerClassName) {
        Intent i = new Intent(ctx, PrivateChatActivity.class);
        i.putExtra("talker_id", s.talkerId);
        i.putExtra("session_type", s.sessionType);
        i.putExtra("system_msg_type", s.systemMsgType);
        i.putExtra("name", s.name != null ? s.name : "");
        i.putExtra("face", s.face != null ? s.face : "");
        if (playerClassName != null && !playerClassName.isEmpty()) {
            i.putExtra(MessageCenterActivity.EXTRA_PLAYER_CLASS, playerClassName);
        }
        MotionHelper.startWithSlide(ctx, i);
    }

    private BiliRepository repo;
    private String playerClassName;
    private long talkerId;
    private long sessionType;
    private String peerName = "";
    private String peerFace = "";
    private String selfFace = "";
    private LinearLayout bubbleBox;
    private ScrollView scroll;
    private TextView loadOlder;
    private long minSeqno = 0;
    private boolean loadingOlder;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        repo = BiliRepository.get(this);
        playerClassName = getIntent().getStringExtra(MessageCenterActivity.EXTRA_PLAYER_CLASS);
        talkerId = getIntent().getLongExtra("talker_id", 0);
        sessionType = getIntent().getLongExtra("session_type", 1);
        long systemMsgType = getIntent().getLongExtra("system_msg_type", 0);
        peerName = getIntent().getStringExtra("name");
        if (peerName == null) peerName = "";
        peerFace = getIntent().getStringExtra("face");
        if (peerFace == null) peerFace = "";
        BiliModels.AccountSession sess = repo.getSavedSession();
        if (sess != null && sess.face != null) selfFace = sess.face;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(androidx.core.content.ContextCompat.getColor(
                this, R.color.yt_surface_root));
        DisplaySafeAreaHelper.applySafePadding(root);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(8), dp(16), dp(8));
        ImageView back = IconHelper.iconButton(this, R.drawable.ic_line_chevron_left,
                ThemeHelper.textPrimary(this), 24, 10, "返回");
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        top.addView(back);
        TextView title = tv(peerName.isEmpty() ? "私信" : peerName, 17f,
                ThemeHelper.textPrimary(this), true);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(top);
        wideTopBar = top;
        root.addView(divider());

        scroll = new ScrollView(this);
        bubbleBox = new LinearLayout(this);
        bubbleBox.setOrientation(LinearLayout.VERTICAL);
        bubbleBox.setPadding(dp(12), dp(10), dp(12), dp(16));
        scroll.addView(bubbleBox);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (systemMsgType <= 0) {
            root.addView(divider());
            LinearLayout composer = new LinearLayout(this);
            composer.setOrientation(LinearLayout.HORIZONTAL);
            composer.setGravity(Gravity.CENTER_VERTICAL);
            composer.setPadding(dp(12), dp(8), dp(12), dp(8));
            EditText input = M3Inputs.editText(this);
            input.setHint("发消息…");
            input.setTextSize(14f);
            input.setTextColor(ThemeHelper.textPrimary(this));
            input.setHintTextColor(ThemeHelper.textSecondary(this));
                        input.setPadding(dp(14), dp(9), dp(14), dp(9));
            input.setMaxLines(4);
            composer.addView(M3Inputs.wrapComposer(this, input), new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView send = tv("发送", 14f, ThemeHelper.contrastOnColor(ThemeHelper.brandPink(this)), true);
            send.setGravity(Gravity.CENTER);
            GradientDrawable sendBg = new GradientDrawable();
            sendBg.setShape(GradientDrawable.RECTANGLE);
            sendBg.setColor(ThemeHelper.brandPink(this));
            sendBg.setCornerRadius(dp(999));
            send.setBackground(sendBg);
            send.setPadding(dp(18), dp(9), dp(18), dp(9));
            LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sendLp.setMarginStart(dp(8));
            send.setLayoutParams(sendLp);
            send.setClickable(true);
            send.setOnClickListener(v -> {
                String text = input.getText().toString().trim();
                if (text.isEmpty()) return;
                send.setEnabled(false);
                repo.sendPrivateMessage(talkerId, sessionType, text,
                        new BiliRepository.Callback<Boolean>() {
                            @Override public void onSuccess(Boolean ok) {
                                if (isFinishing() || isDestroyed()) return;
                                send.setEnabled(true);
                                input.setText("");
                                BiliModels.PrivateMessage m = new BiliModels.PrivateMessage();
                                m.text = text;
                                m.isSelf = true;
                                m.timestamp = System.currentTimeMillis() / 1000;
                                bubbleBox.addView(bubble(m));
                                scrollToBottom();
                            }
                            @Override public void onError(String message) {
                                if (isFinishing() || isDestroyed()) return;
                                send.setEnabled(true);
                                M3Feedback.snackbar(PrivateChatActivity.this,
                                        "发送失败：" + message, Toast.LENGTH_LONG).show();
                            }
                        });
            });
            composer.addView(send);
            wideComposer = composer;
            root.addView(composer);
        }
        setContentView(root);
        applyWideLayout();
        load(0, false);
    }

    private View wideTopBar;
    private View wideComposer;

    private void applyWideLayout() {
        WideLayoutHelper.applyCenteredMaxWidth(wideTopBar, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 8);
        WideLayoutHelper.applyCenteredMaxWidth(bubbleBox, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 12);
        WideLayoutHelper.applyCenteredMaxWidth(wideComposer, LandscapeLayoutLogic.FORM_MAX_WIDTH_DP, 12);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyWideLayout();
    }

    private void load(long endSeqno, boolean older) {
        if (!older) {
            TextView loading = tv("正在加载私信…", 13f, ThemeHelper.textSecondary(this), false);
            loading.setGravity(Gravity.CENTER);
            loading.setPadding(0, dp(40), 0, dp(40));
            bubbleBox.addView(loading);
        }
        repo.getSessionMsgs(talkerId, sessionType, endSeqno,
                new BiliRepository.Callback<List<BiliModels.PrivateMessage>>() {
                    @Override public void onSuccess(List<BiliModels.PrivateMessage> data) {
                        if (isFinishing() || isDestroyed()) return;
                        loadingOlder = false;
                        if (!older) bubbleBox.removeAllViews();
                        if (data == null || data.isEmpty()) {
                            if (!older) {
                                TextView empty = tv("暂无私信记录", 13f,
                                        ThemeHelper.textSecondary(PrivateChatActivity.this), false);
                                empty.setGravity(Gravity.CENTER);
                                empty.setPadding(0, dp(40), 0, dp(40));
                                bubbleBox.addView(empty);
                            } else if (loadOlder != null) {
                                loadOlder.setText("没有更早的消息了");
                                loadOlder.setOnClickListener(null);
                            }
                            return;
                        }
                        for (BiliModels.PrivateMessage m : data) {
                            if (m.seqno > 0 && (minSeqno == 0 || m.seqno < minSeqno)) {
                                minSeqno = m.seqno;
                            }
                        }
                        if (older) {
                            int insertAt = loadOlder != null ? 1 : 0;
                            for (BiliModels.PrivateMessage m : data) {
                                bubbleBox.addView(bubble(m), insertAt++);
                            }
                            if (loadOlder != null) {
                                if (data.size() < 50) {
                                    loadOlder.setText("没有更早的消息了");
                                    loadOlder.setOnClickListener(null);
                                } else {
                                    loadOlder.setText("加载更早消息");
                                }
                            }
                        } else {
                            if (data.size() >= 50) {
                                loadOlder = tv("加载更早消息", 12.5f,
                                        ThemeHelper.textSecondary(PrivateChatActivity.this), false);
                                loadOlder.setGravity(Gravity.CENTER);
                                loadOlder.setPadding(0, dp(4), 0, dp(10));
                                loadOlder.setClickable(true);
                                loadOlder.setOnClickListener(v -> {
                                    if (loadingOlder || minSeqno <= 0) return;
                                    loadingOlder = true;
                                    loadOlder.setText("正在加载…");
                                    load(minSeqno, true);
                                });
                                bubbleBox.addView(loadOlder);
                            }
                            for (BiliModels.PrivateMessage m : data) {
                                bubbleBox.addView(bubble(m));
                            }
                            scrollToBottom();
                        }
                    }
                    @Override public void onError(String message) {
                        if (isFinishing() || isDestroyed()) return;
                        loadingOlder = false;
                        if (!older) {
                            bubbleBox.removeAllViews();
                            TextView err = tv("私信加载失败：" + message, 13f,
                                    ThemeHelper.textSecondary(PrivateChatActivity.this), false);
                            err.setGravity(Gravity.CENTER);
                            err.setPadding(dp(20), dp(40), dp(20), dp(40));
                            bubbleBox.addView(err);
                        } else {
                            M3Feedback.snackbar(PrivateChatActivity.this,
                                    "加载失败：" + message, Toast.LENGTH_SHORT).show();
                            if (loadOlder != null) loadOlder.setText("加载更早消息");
                        }
                    }
                });
    }

    private void scrollToBottom() {
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private View bubble(BiliModels.PrivateMessage m) {
        if (m.recalled || m.msgType == 18) {
            TextView sys = tv(m.text, 12f, ThemeHelper.textSecondary(this), false);
            sys.setGravity(Gravity.CENTER);
            sys.setPadding(dp(24), dp(6), dp(24), dp(6));
            return sys;
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(m.isSelf ? Gravity.END : Gravity.START);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(5);
        rowLp.bottomMargin = dp(5);
        row.setLayoutParams(rowLp);

        String face = m.isSelf ? selfFace
                : (m.senderFace != null && !m.senderFace.isEmpty() ? m.senderFace : peerFace);
        ImageView avatar = new ImageView(this);
        avatar.setBackgroundResource(R.drawable.bg_circle_avatar);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (face != null && !face.isEmpty()) ImageLoader.loadCircle(avatar, face);
        LinearLayout.LayoutParams avatarLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        if (m.isSelf) avatarLp.setMarginStart(dp(8)); else avatarLp.setMarginEnd(dp(8));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(m.isSelf ? Gravity.END : Gravity.START);
        if (!m.isSelf && sessionType == 2 && m.senderName != null && !m.senderName.isEmpty()) {
            TextView name = tv(m.senderName, 11.5f, ThemeHelper.textSecondary(this), false);
            name.setPadding(dp(2), 0, dp(2), dp(2));
            col.addView(name);
        }
        View content;
        if (m.imageUrl != null && !m.imageUrl.isEmpty()) {
            ImageView img = new ImageView(this);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setAdjustViewBounds(true);
            ImageLoader.load(img, m.imageUrl);
            img.setLayoutParams(new LinearLayout.LayoutParams(dp(180),
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            content = img;
        } else {
            TextView text = tv(m.text != null ? m.text : "", 14.5f,
                    m.isSelf ? ThemeHelper.contrastOnColor(ThemeHelper.brandPink(this)) : ThemeHelper.textPrimary(this), false);
            text.setLineSpacing(0, 1.25f);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(dp(14));
            bg.setColor(m.isSelf ? ThemeHelper.brandPink(this)
                    : androidx.core.content.ContextCompat.getColor(this, R.color.cinema_surface_3));
            text.setBackground(bg);
            text.setPadding(dp(12), dp(9), dp(12), dp(9));
            text.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.68f));
            content = text;
        }
        if (m.bvid != null && !m.bvid.isEmpty()) {
            content.setClickable(true);
            String bvid = m.bvid;
            String title = m.text != null ? m.text : "";
            content.setOnClickListener(v -> {
                if (MessageCenterActivity.openVideo(this, playerClassName, bvid, title)) {
                    finish();
                }
            });
        }
        col.addView(content);
        if (m.timestamp > 0) {
            TextView time = tv(MessageCenterActivity.formatTime(m.timestamp), 10.5f,
                    ThemeHelper.textSecondary(this), false);
            time.setPadding(dp(2), dp(2), dp(2), 0);
            col.addView(time);
        }
        if (m.isSelf) {
            row.addView(col);
            row.addView(avatar, avatarLp);
        } else {
            row.addView(avatar, avatarLp);
            row.addView(col);
        }
        return row;
    }

    private View divider() {
        View div = new View(this);
        div.setBackgroundColor(androidx.core.content.ContextCompat.getColor(
                this, R.color.cinema_divider));
        div.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        return div;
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
