package org.bili.rust.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.List;

/**
 * Official-style live room chrome: top bar (back, anchor avatar/name/likes,
 * follow heart, audience count, more-live), bottom bar (more menu, danmaku
 * input + emote, like heart). No guard/anchor-icon, gift, ticket or
 * commerce cards. Rank chips stay hidden until a rank API is verified.
 */
public final class LiveRoomChrome {
    public interface Callbacks {
        void onBack();
        void onFollow();
        void onToggleDanmaku();
        void onMiniWindow();
        void onFullscreen();
    }

    private final Activity activity;
    private final FrameLayout playerContainer;
    private final View chatPane;
    private final Callbacks callbacks;
    private final long roomId;
    private final TextView anchorName;
    private final TextView anchorSub;
    private final ImageView anchorAvatar;
    private final TextView followBtn;
    private final TextView audience;
    private final TextView likeBtn;
    private long likeCount;
    private boolean liked;
    private ViewGroup chatOriginalParent;
    private int chatOriginalIndex = -1;
    private ViewGroup.LayoutParams chatOriginalLp;
    private boolean portraitOverlay;

    private LiveRoomChrome(Activity activity, FrameLayout playerContainer, View chatPane,
                           EditText input, Callbacks callbacks, long roomId) {
        this.activity = activity;
        this.playerContainer = playerContainer;
        this.chatPane = chatPane;
        this.callbacks = callbacks;
        this.roomId = roomId;
        Context ctx = activity;

        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(8), dp(10), dp(8));
        GradientDrawable topBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x99000000, 0x00000000});
        top.setBackground(topBg);

        ImageView back = IconHelper.iconButton(ctx, R.drawable.ic_line_chevron_left,
                0xFFFFFFFF, 24, 10, "返回");
        back.setOnClickListener(v -> callbacks.onBack());
        top.addView(back);

        anchorAvatar = new ImageView(ctx);
        anchorAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        anchorAvatar.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        top.addView(anchorAvatar);

        LinearLayout nameCol = new LinearLayout(ctx);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.setMarginStart(dp(8));
        nameCol.setLayoutParams(nameLp);
        anchorName = label(ctx, "主播", 14f, 0xFFFFFFFF, true);
        anchorName.setMaxLines(1);
        anchorName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameCol.addView(anchorName);
        anchorSub = label(ctx, "", 11f, 0xCCFFFFFF, false);
        nameCol.addView(anchorSub);
        top.addView(nameCol);

        followBtn = label(ctx, "关注", 12.5f, 0xFFFFFFFF, true);
        IconHelper.compoundStart(followBtn, R.drawable.ic_line_heart, 0xFFFFFFFF, 15);
        GradientDrawable followBg = new GradientDrawable();
        followBg.setShape(GradientDrawable.RECTANGLE);
        followBg.setColor(ThemeHelper.brandPink(ctx));
        followBg.setCornerRadius(dp(999));
        followBtn.setBackground(followBg);
        followBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        followBtn.setClickable(true);
        followBtn.setOnClickListener(v -> callbacks.onFollow());
        top.addView(followBtn);

        audience = label(ctx, "", 12f, 0xFFFFFFFF, false);
        audience.setPadding(dp(10), dp(6), dp(2), dp(6));
        top.addView(audience);

        TextView moreLive = label(ctx, "更多直播", 12.5f, 0xFFFFFFFF, false);
        IconHelper.compoundEnd(moreLive, R.drawable.ic_line_chevron_right, 0xFFFFFFFF, 15);
        moreLive.setPadding(dp(6), dp(8), dp(2), dp(8));
        moreLive.setClickable(true);
        moreLive.setOnClickListener(v -> showMoreLive());
        top.addView(moreLive);

        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        playerContainer.addView(top, topLp);

        // Bottom bar augmentation around the existing danmaku input.
        likeBtn = label(ctx, "", 13f, ThemeHelper.brandPink(ctx), false);
        IconHelper.compoundStart(likeBtn, R.drawable.ic_line_heart,
                ThemeHelper.brandPink(ctx), 22);
        if (input != null && input.getParent() instanceof LinearLayout) {
            LinearLayout bar = (LinearLayout) input.getParent();
            ImageView more = IconHelper.iconButton(ctx, R.drawable.ic_line_danmaku,
                    ThemeHelper.textSecondary(ctx), 24, 10, "更多菜单");
            more.setOnClickListener(v -> showMoreMenu());
            bar.addView(more, 0);

            ImageView emote = IconHelper.iconButton(ctx, R.drawable.ic_line_emote,
                    ThemeHelper.textSecondary(ctx), 24, 10, "表情");
            emote.setOnClickListener(v -> EmotePickerDialog.show(emote, token -> {
                int pos = Math.max(0, input.getSelectionStart());
                input.getText().insert(pos, token);
            }));
            int inputIdx = bar.indexOfChild(input);
            bar.addView(emote, inputIdx + 1);

            likeBtn.setPadding(dp(8), dp(6), dp(10), dp(6));
            likeBtn.setClickable(true);
            likeBtn.setContentDescription("点赞");
            likeBtn.setOnClickListener(v -> {
                liked = !liked;
                if (liked) likeCount++;
                else if (likeCount > 0) likeCount--;
                refreshLike();
            });
            bar.addView(likeBtn);
        }
    }

    public static LiveRoomChrome attach(Activity activity, FrameLayout playerContainer,
                                        View chatPane, EditText input,
                                        Callbacks callbacks, long roomId) {
        if (activity == null || playerContainer == null) return null;
        return new LiveRoomChrome(activity, playerContainer, chatPane, input, callbacks, roomId);
    }

    public void updateInfo(BiliModels.LiveRoomInfo info, boolean following) {
        if (info == null) return;
        if (info.uname != null && !info.uname.isEmpty()) anchorName.setText(info.uname);
        if (info.face != null && !info.face.isEmpty()) {
            ImageLoader.loadCircle(anchorAvatar, info.face);
        }
        likeCount = Math.max(likeCount, info.likeCount);
        StringBuilder sub = new StringBuilder();
        if (info.likeCount > 0) sub.append(FormatUtils.formatCount(info.likeCount)).append("点赞");
        if (info.fans > 0) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append(FormatUtils.formatCount(info.fans)).append("粉丝");
        }
        anchorSub.setText(sub.toString());
        anchorSub.setVisibility(sub.length() > 0 ? View.VISIBLE : View.GONE);
        audience.setText(info.online > 0
                ? FormatUtils.formatCount(info.online) : "");
        if (info.online > 0) IconHelper.compoundStart(audience,
                R.drawable.ic_line_people, 0xFFFFFFFF, 16);
        else IconHelper.clearCompound(audience);
        followBtn.setText(following ? "已关注" : "关注");
        refreshLike();
    }

    public void setFollowing(boolean following) {
        followBtn.setText(following ? "已关注" : "关注");
    }

    private void refreshLike() {
        likeBtn.setText(likeCount > 0 ? FormatUtils.formatCount(likeCount) : "");
        likeBtn.setTextSize(13f);
    }

    /**
     * Portrait stream: chat overlays the lower half of the full-height
     * player with translucent bubbles. Landscape restores the pane below.
     */
    public void setPortrait(boolean portrait, LiveChatAdapter adapter) {
        if (adapter != null) adapter.setOverlayMode(portrait);
        if (chatPane == null || portrait == portraitOverlay) return;
        portraitOverlay = portrait;
        if (portrait) {
            chatOriginalParent = (ViewGroup) chatPane.getParent();
            if (chatOriginalParent != null) {
                chatOriginalIndex = chatOriginalParent.indexOfChild(chatPane);
                chatOriginalLp = chatPane.getLayoutParams();
                chatOriginalParent.removeView(chatPane);
            }
            int h = activity.getResources().getDisplayMetrics().heightPixels;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, (int) (h * 0.42f));
            lp.gravity = Gravity.BOTTOM;
            playerContainer.addView(chatPane, lp);
            if (playerContainer instanceof AspectRatioFrameLayout) {
                ((AspectRatioFrameLayout) playerContainer).setMaxHeightPx(h);
            }
        } else if (chatOriginalParent != null) {
            playerContainer.removeView(chatPane);
            int idx = Math.min(Math.max(0, chatOriginalIndex),
                    chatOriginalParent.getChildCount());
            chatOriginalParent.addView(chatPane, idx, chatOriginalLp);
        }
    }

    private void showMoreMenu() {
        String[] items = {"弹幕开关", "小窗播放", "全屏", "分享直播间", "举报"};
        new AlertDialog.Builder(activity)
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: callbacks.onToggleDanmaku(); break;
                        case 1: callbacks.onMiniWindow(); break;
                        case 2: callbacks.onFullscreen(); break;
                        case 3: {
                            Intent send = new Intent(Intent.ACTION_SEND);
                            send.setType("text/plain");
                            send.putExtra(Intent.EXTRA_TEXT,
                                    anchorName.getText() + "的直播间 https://live.bilibili.com/" + roomId);
                            try {
                                activity.startActivity(Intent.createChooser(send, "分享"));
                            } catch (Exception ignored) {}
                            break;
                        }
                        default:
                            Toast.makeText(activity, "将在官方直播页打开，可在页面内举报",
                                    Toast.LENGTH_SHORT).show();
                            try {
                                activity.startActivity(new Intent(Intent.ACTION_VIEW,
                                        Uri.parse("https://live.bilibili.com/" + roomId)));
                            } catch (Exception ignored) {}
                            break;
                    }
                })
                .show();
    }

    private void showMoreLive() {
        RecyclerView rv = new RecyclerView(activity);
        rv.setLayoutManager(new LinearLayoutManager(activity));
        LiveRoomAdapter adapter = new LiveRoomAdapter(room -> {
            Intent i = new Intent(activity, activity.getClass());
            i.putExtra("live_room_id", room.roomId);
            i.putExtra("live_uname", room.uname);
            i.putExtra("title", room.title);
            activity.startActivity(i);
            activity.finish();
        }, false);
        rv.setAdapter(adapter);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("更多直播")
                .setView(rv)
                .setNegativeButton("关闭", null)
                .create();
        dialog.show();
        BiliRepository.get(activity).getLiveRooms(1, 24,
                new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
                    @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                        adapter.setItems(data);
                    }
                    @Override public void onError(String message) {
                        Toast.makeText(activity, "直播列表加载失败: " + message,
                                Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private TextView label(Context ctx, String s, float size, int color, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(s);
        tv.setTextSize(size);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(null, android.graphics.Typeface.BOLD);
        return tv;
    }

    private int dp(float v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }
}
