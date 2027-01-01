package org.bili.rust.ui;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.app.Activity;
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


import org.bili.rust.bridge.BiliModels;


/**
 * Official-style live room chrome: top bar (back, anchor avatar/name/likes,
 * follow heart, audience count), bottom bar (more menu, danmaku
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
    private final LinearLayout topBar;
    private final TextView anchorName;
    private final TextView anchorSub;
    private final ImageView anchorAvatar;
    private final TextView followBtn;
    private final TextView chatToggleBtn;
    private final TextView audience;
    private final TextView likeBtn;
    private long likeCount;
    private boolean liked;
    private final EditText input;
    private View voiceOverlay;
    private View backdrop;
    private View coStreamOverlay;
    private TextView coStreamTimer;
    private long coStreamStartMs;
    private final android.os.Handler coHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable coTick = new Runnable() {
        @Override public void run() {
            if (coStreamTimer == null || activity.isFinishing() || activity.isDestroyed()) {
                coHandler.removeCallbacks(this);
                return;
            }
            long sec = Math.max(0, (System.currentTimeMillis() - coStreamStartMs) / 1000);
            coStreamTimer.setText(String.format(java.util.Locale.US, "连线中 %02d:%02d", sec / 60, sec % 60));
            coHandler.postDelayed(this, 1000);
        }
    };
    private int bottomInsetPx;
    private int[] chatOriginalPadding;
    private android.graphics.drawable.Drawable chatOriginalBg;
    private android.graphics.drawable.Drawable inputOriginalBg;
    private android.content.res.ColorStateList inputOriginalTextColor;
    private android.content.res.ColorStateList inputOriginalHintColor;
    private ViewGroup chatOriginalParent;
    private int chatOriginalIndex = -1;
    private ViewGroup.LayoutParams chatOriginalLp;
    private boolean portraitOverlay;
    private boolean landscapeDrawerOverlay;
    private Runnable landscapeChatToggleListener;

    private LiveRoomChrome(Activity activity, FrameLayout playerContainer, View chatPane,
                           EditText input, Callbacks callbacks, long roomId) {
        this.activity = activity;
        this.playerContainer = playerContainer;
        this.chatPane = chatPane;
        this.callbacks = callbacks;
        this.roomId = roomId;
        this.input = input;
        Context ctx = activity;

        LinearLayout top = new LinearLayout(ctx);
        this.topBar = top;
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), dp(6), dp(12), dp(8));
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(top, (v, insets) -> {
            androidx.core.graphics.Insets sys = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.statusBars()
                    | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            v.setPadding(sys.left + dp(12), sys.top + dp(6), sys.right + dp(12), dp(8));
            return insets;
        });
        GradientDrawable topBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x99000000, 0x00000000});
        top.setBackground(topBg);

        ImageView back = IconHelper.iconButton(ctx, R.drawable.ic_line_chevron_left,
                0xFFFFFFFF, 24, 10, "返回");
        back.setOnClickListener(v -> callbacks.onBack());
        top.addView(back);

        anchorAvatar = new ImageView(ctx);
        anchorAvatar.setBackgroundResource(R.drawable.bg_circle_avatar);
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
        anchorSub.setMaxLines(1);
        anchorSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameCol.addView(anchorSub);
        top.addView(nameCol);

        followBtn = label(ctx, "关注", 12.5f, 0xFFFFFFFF, true);
        IconHelper.compoundStart(followBtn, R.drawable.ic_line_heart, 0xFFFFFFFF, 15);
        GradientDrawable followBg = new GradientDrawable();
        followBg.setShape(GradientDrawable.RECTANGLE);
        followBg.setColor(ThemeHelper.brandPink(ctx));
        followBg.setCornerRadius(dp(999));
        followBtn.setBackground(followBg);
        followBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        followBtn.setMinHeight(dp(40));
        followBtn.setGravity(Gravity.CENTER);
        followBtn.setSingleLine(true);
        MotionHelper.addRipple(followBtn);
        followBtn.setClickable(true);
        followBtn.setOnClickListener(v -> callbacks.onFollow());
        top.addView(followBtn);

        chatToggleBtn = label(ctx, "互动", 12.5f, 0xFFFFFFFF, true);
        GradientDrawable chatToggleBg = new GradientDrawable();
        chatToggleBg.setShape(GradientDrawable.RECTANGLE);
        chatToggleBg.setColor(0x66000000);
        chatToggleBg.setStroke(Math.max(1, dp(1)), 0x66FFFFFF);
        chatToggleBg.setCornerRadius(dp(999));
        chatToggleBtn.setBackground(chatToggleBg);
        chatToggleBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        chatToggleBtn.setMinHeight(dp(40));
        chatToggleBtn.setGravity(Gravity.CENTER);
        chatToggleBtn.setSingleLine(true);
        LinearLayout.LayoutParams ctLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctLp.setMarginStart(dp(8));
        chatToggleBtn.setLayoutParams(ctLp);
        MotionHelper.addRipple(chatToggleBtn);
        chatToggleBtn.setClickable(true);
        chatToggleBtn.setVisibility(View.GONE);
        chatToggleBtn.setOnClickListener(v -> {
            if (landscapeChatToggleListener != null) landscapeChatToggleListener.run();
        });
        top.addView(chatToggleBtn);

        audience = label(ctx, "", 12f, 0xFFFFFFFF, false);
        audience.setPadding(dp(8), dp(6), dp(2), dp(6));
        audience.setSingleLine(true);
        audience.setEllipsize(android.text.TextUtils.TruncateAt.END);
        audience.setMinHeight(dp(40));
        audience.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(audience);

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
            likeBtn.setMinHeight(dp(40));
            likeBtn.setSingleLine(true);
            likeBtn.setClickable(false);
            likeBtn.setFocusable(false);
            likeBtn.setContentDescription("点赞数");
            likeBtn.setVisibility(View.GONE);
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
        if (likeCount <= 0) {
            likeBtn.setVisibility(View.GONE);
            return;
        }
        likeBtn.setVisibility(View.VISIBLE);
        likeBtn.setText(FormatUtils.formatCount(likeCount));
        likeBtn.setTextSize(13f);
        IconHelper.compoundStart(likeBtn,
                R.drawable.ic_line_heart,
                ThemeHelper.brandPink(likeBtn.getContext()), 22);
    }

    public void setTopBarVisible(boolean visible) {
        if (topBar != null) {
            topBar.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    public void setLandscapeFullscreenControls(boolean active, boolean chatOpen, Runnable onToggleChat) {
        landscapeChatToggleListener = onToggleChat;
        if (chatToggleBtn != null) {
            chatToggleBtn.setVisibility(active ? View.VISIBLE : View.GONE);
            chatToggleBtn.setText(chatOpen ? "收起互动" : "互动");
        }
    }

    /**
     * Tablet landscape fullscreen right-edge translucent chat drawer.
     * Kept completely separate from {@link #setPortrait(boolean, LiveChatAdapter)} bubble overlay.
     */
    public void setLandscapeChatDrawer(boolean show, LiveChatAdapter adapter,
                                       int rightInsetPx, int bottomInsetPx) {
        if (show && portraitOverlay) {
            setPortrait(false, adapter);
        }
        if (chatPane == null) return;
        if (adapter != null && !portraitOverlay) {
            adapter.setOverlayMode(show);
        }
        float wDp = WideLayoutHelper.windowWidthDp(activity);
        float hDp = WideLayoutHelper.windowHeightDp(activity);
        boolean shortLand = LandscapeLayoutLogic.isShortLandscape(wDp, hDp);
        int topPadPx = dp(shortLand ? 48 : 56);
        int targetDrawerW = shortLand
                ? dp(LandscapeLayoutLogic.phoneLiveDrawerWidthDp(wDp))
                : Math.min(dp(340), Math.round(activity.getResources().getDisplayMetrics().widthPixels * 0.42f));
        if (show == landscapeDrawerOverlay) {
            if (show) {
                chatPane.setPadding(0, topPadPx, Math.max(0, rightInsetPx), Math.max(0, bottomInsetPx));
                ViewGroup.LayoutParams curLp = chatPane.getLayoutParams();
                if (curLp != null && curLp.width != targetDrawerW) {
                    curLp.width = targetDrawerW;
                    chatPane.setLayoutParams(curLp);
                }
            }
            return;
        }
        landscapeDrawerOverlay = show;
        if (show) {
            if (chatPane.getParent() instanceof ViewGroup && chatPane.getParent() != playerContainer) {
                chatOriginalParent = (ViewGroup) chatPane.getParent();
                chatOriginalIndex = chatOriginalParent.indexOfChild(chatPane);
                chatOriginalLp = chatPane.getLayoutParams();
                chatOriginalParent.removeView(chatPane);
            }
            chatOriginalPadding = new int[]{chatPane.getPaddingLeft(), chatPane.getPaddingTop(),
                    chatPane.getPaddingRight(), chatPane.getPaddingBottom()};
            chatOriginalBg = chatPane.getBackground();
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    targetDrawerW, ViewGroup.LayoutParams.MATCH_PARENT);
            lp.gravity = Gravity.END;
            chatPane.setBackgroundColor(0xCC141519);
            chatPane.setPadding(0, topPadPx, Math.max(0, rightInsetPx), Math.max(0, bottomInsetPx));
            chatPane.setVisibility(View.VISIBLE);
            playerContainer.addView(chatPane, lp);
            styleChatOverlay(true, true);
        } else {
            styleChatOverlay(false, true);
            chatPane.setBackground(chatOriginalBg);
            if (chatOriginalPadding != null) {
                chatPane.setPadding(chatOriginalPadding[0], chatOriginalPadding[1],
                        chatOriginalPadding[2], chatOriginalPadding[3]);
            }
            if (chatPane.getParent() == playerContainer) {
                playerContainer.removeView(chatPane);
            }
            if (chatOriginalParent != null && chatPane.getParent() == null) {
                int idx = Math.min(Math.max(0, chatOriginalIndex),
                        chatOriginalParent.getChildCount());
                chatOriginalParent.addView(chatPane, idx, chatOriginalLp);
            }
        }
    }

    /**
     * Portrait stream / voice hall: chat overlays the lower part of the
     * full-height player with translucent bubbles and the input pinned to
     * the bottom safe area. Landscape restores the pane below / side.
     */
    public void setPortrait(boolean portrait, LiveChatAdapter adapter) {
        if (portrait && landscapeDrawerOverlay) {
            setLandscapeChatDrawer(false, adapter, 0, 0);
        }
        if (adapter != null && !landscapeDrawerOverlay) adapter.setOverlayMode(portrait);
        if (chatPane == null || portrait == portraitOverlay) {
            if (portrait) applyChatBottomInset();
            return;
        }
        portraitOverlay = portrait;
        if (portrait) {
            chatOriginalParent = (ViewGroup) chatPane.getParent();
            if (chatOriginalParent != null) {
                chatOriginalIndex = chatOriginalParent.indexOfChild(chatPane);
                chatOriginalLp = chatPane.getLayoutParams();
                chatOriginalParent.removeView(chatPane);
            }
            chatOriginalPadding = new int[]{chatPane.getPaddingLeft(), chatPane.getPaddingTop(),
                    chatPane.getPaddingRight(), chatPane.getPaddingBottom()};
            int h = activity.getResources().getDisplayMetrics().heightPixels;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, (int) (h * 0.34f));
            lp.gravity = Gravity.BOTTOM;
            playerContainer.addView(chatPane, lp);
            if (playerContainer instanceof AspectRatioFrameLayout) {
                ((AspectRatioFrameLayout) playerContainer).setMaxHeightPx(h);
            }
            styleChatOverlay(true, false);
            applyChatBottomInset();
        } else if (chatOriginalParent != null) {
            styleChatOverlay(false, false);
            if (chatOriginalPadding != null) {
                chatPane.setPadding(chatOriginalPadding[0], chatOriginalPadding[1],
                        chatOriginalPadding[2], chatOriginalPadding[3]);
            }
            playerContainer.removeView(chatPane);
            int idx = Math.min(Math.max(0, chatOriginalIndex),
                    chatOriginalParent.getChildCount());
            chatOriginalParent.addView(chatPane, idx, chatOriginalLp);
        }
    }

    private static boolean isDescendantOf(View view, View ancestor) {
        View cur = view;
        while (cur != null) {
            if (cur == ancestor) return true;
            android.view.ViewParent parent = cur.getParent();
            cur = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    /** Navigation-bar inset so the input sits above the gesture bar. */
    public void setBottomInset(int insetPx) {
        bottomInsetPx = Math.max(0, insetPx);
        if (portraitOverlay) applyChatBottomInset();
    }

    private void applyChatBottomInset() {
        if (chatPane == null) return;
        int base = chatOriginalPadding != null ? chatOriginalPadding[3] : 0;
        chatPane.setPadding(chatPane.getPaddingLeft(), chatPane.getPaddingTop(),
                chatPane.getPaddingRight(), base + bottomInsetPx);
    }

    /** Hide the chat header/divider and darken the input over video. */
    private void styleChatOverlay(boolean overlay, boolean isLandscapeDrawer) {
        if (chatPane instanceof ViewGroup) {
            ViewGroup pane = (ViewGroup) chatPane;
            // Keep the message list and the input bar; hide header/dividers.
            // (Phone pane: header, divider, list, divider, input.
            //  Tablet pane: list, divider, input.)
            for (int i = 0; i < pane.getChildCount(); i++) {
                View child = pane.getChildAt(i);
                boolean keep = child instanceof androidx.recyclerview.widget.RecyclerView
                        || (input != null && isDescendantOf(input, child));
                if (child instanceof androidx.recyclerview.widget.RecyclerView) {
                    // Portrait bubbles hug the start edge at 76% width;
                    // landscape drawer keeps MATCH_PARENT width inside the 340dp drawer.
                    LinearLayout.LayoutParams rlp =
                            (LinearLayout.LayoutParams) child.getLayoutParams();
                    int screenW = activity.getResources().getDisplayMetrics().widthPixels;
                    rlp.width = (overlay && !isLandscapeDrawer) ? (int) (screenW * 0.76f)
                            : ViewGroup.LayoutParams.MATCH_PARENT;
                    rlp.gravity = Gravity.START;
                    child.setLayoutParams(rlp);
                    child.setAlpha(overlay && !isLandscapeDrawer ? 0.92f : 1f);
                }
                if (!keep) {
                    child.setVisibility(overlay ? View.GONE : View.VISIBLE);
                }
            }
        }
        if (input != null) {
            if (overlay) {
                if (inputOriginalBg == null) {
                    inputOriginalBg = input.getBackground();
                    inputOriginalTextColor = input.getTextColors();
                    inputOriginalHintColor = input.getHintTextColors();
                }
                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.RECTANGLE);
                bg.setColor(0x66000000);
                bg.setCornerRadius(dp(999));
                input.setBackground(bg);
                input.setTextColor(0xFFFFFFFF);
                input.setHintTextColor(0xB3FFFFFF);
            } else if (inputOriginalBg != null) {
                input.setBackground(inputOriginalBg);
                input.setTextColor(inputOriginalTextColor);
                input.setHintTextColor(inputOriginalHintColor);
            }
        }
    }

    /**
     * Cover backdrop behind the player for FIT letterboxing (co-stream /
     * square streams that must not be cropped) and voice halls.
     */
    public void setBackdrop(String coverUrl) {
        if (coverUrl == null || coverUrl.isEmpty()) {
            if (backdrop != null) {
                playerContainer.removeView(backdrop);
                backdrop = null;
            }
            return;
        }
        if (backdrop == null) {
            FrameLayout wrap = new FrameLayout(activity);
            ImageView cover = new ImageView(activity);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            wrap.addView(cover, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            View scrim = new View(activity);
            scrim.setBackgroundColor(0x59000000);
            wrap.addView(scrim, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            wrap.setTag(cover);
            backdrop = wrap;
            // BEHIND PlayerView (index 0): inserting above it covered the
            // whole video with the opaque cover (normal live regression).
            // The shrunken FIT player box lets it show only in letterbox.
            playerContainer.addView(backdrop, 0,
                    new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
        }
        ImageLoader.load((ImageView) backdrop.getTag(), coverUrl);
    }

    /**
     * Voice hall: full-screen cover + anchor + 4x2 mic-seat grid (empty
     * seats are "+" placeholders). Heart values only when reported.
     * Chat bubbles/input overlay below via setPortrait(true).
     */
    public void showVoiceRoom(BiliModels.LiveRoomInfo info) {
        hideVoiceRoom();
        if (info == null) return;
        Context ctx = activity;
        FrameLayout root = new FrameLayout(ctx);
        ImageView cover = new ImageView(ctx);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        String coverUrl = info.cover != null && !info.cover.isEmpty() ? info.cover : info.face;
        if (coverUrl != null && !coverUrl.isEmpty()) ImageLoader.load(cover, coverUrl);
        root.addView(cover, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View scrim = new View(ctx);
        GradientDrawable grad = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x73000000, 0x40000000, 0x99000000});
        scrim.setBackground(grad);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(16), dp(76), dp(16), 0);
        root.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView anchor = new ImageView(ctx);
        anchor.setBackgroundResource(R.drawable.bg_circle_avatar);
        anchor.setScaleType(ImageView.ScaleType.CENTER_CROP);
        anchor.setLayoutParams(new LinearLayout.LayoutParams(dp(84), dp(84)));
        if (info.face != null && !info.face.isEmpty()) ImageLoader.loadCircle(anchor, info.face);
        col.addView(anchor);
        TextView anchorNameTv = label(ctx,
                info.uname != null && !info.uname.isEmpty() ? info.uname : "主播",
                16f, 0xFFFFFFFF, true);
        anchorNameTv.setGravity(Gravity.CENTER);
        anchorNameTv.setPadding(0, dp(8), 0, 0);
        col.addView(anchorNameTv);
        StringBuilder sub = new StringBuilder();
        if (info.areaName != null && !info.areaName.isEmpty()) sub.append(info.areaName);
        if (info.liveStatus == 1) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append("直播中");
        }
        if (info.likeCount > 0) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append(FormatUtils.formatCount(info.likeCount)).append("点赞");
        }
        if (sub.length() > 0) {
            TextView subTv = label(ctx, sub.toString(), 12f, 0xCCFFFFFF, false);
            subTv.setGravity(Gravity.CENTER);
            subTv.setPadding(0, dp(4), 0, 0);
            col.addView(subTv);
        }
        if (info.title != null && !info.title.isEmpty()) {
            TextView titleTv = label(ctx, info.title, 13f, 0xE6FFFFFF, false);
            titleTv.setGravity(Gravity.CENTER);
            titleTv.setMaxLines(1);
            titleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            titleTv.setPadding(dp(24), dp(6), dp(24), 0);
            col.addView(titleTv);
        }

        // 4 columns x 2 rows of mic seats.
        java.util.List<BiliModels.LiveSeat> seats = info.seats;
        for (int row = 0; row < 2; row++) {
            LinearLayout rowView = new LinearLayout(ctx);
            rowView.setOrientation(LinearLayout.HORIZONTAL);
            rowView.setPadding(0, dp(row == 0 ? 22 : 14), 0, 0);
            for (int c = 0; c < 4; c++) {
                int idx = row * 4 + c;
                BiliModels.LiveSeat seat = seats != null && idx < seats.size()
                        ? seats.get(idx) : null;
                // No seat data at all: anchor occupies the first seat.
                boolean anchorSeat = seat == null && (seats == null || seats.isEmpty()) && idx == 0;
                rowView.addView(seatCell(ctx, seat, anchorSeat, info, idx),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            col.addView(rowView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        voiceOverlay = root;
        playerContainer.addView(root, Math.min(1, playerContainer.getChildCount()),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private View seatCell(Context ctx, BiliModels.LiveSeat seat, boolean anchorSeat,
                          BiliModels.LiveRoomInfo info, int idx) {
        LinearLayout cell = new LinearLayout(ctx);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        String face = seat != null ? seat.face : (anchorSeat ? info.face : "");
        String name = seat != null && seat.uname != null && !seat.uname.isEmpty()
                ? seat.uname : (anchorSeat ? info.uname : "");
        if (face != null && !face.isEmpty()) {
            ImageView avatar = new ImageView(ctx);
            avatar.setBackgroundResource(R.drawable.bg_circle_avatar);
            avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(56)));
            ImageLoader.loadCircle(avatar, face);
            cell.addView(avatar);
        } else {
            TextView plus = label(ctx, "+", 26f, 0xCCFFFFFF, false);
            plus.setGravity(Gravity.CENTER);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(0x4DFFFFFF);
            plus.setBackground(circle);
            plus.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(56)));
            cell.addView(plus);
        }
        String labelText;
        if (name != null && !name.isEmpty()) {
            labelText = (seat != null && seat.isAdmin ? "管 " : "") + name;
        } else {
            labelText = (idx + 1) + "麦";
        }
        TextView nameTv = label(ctx, labelText, 11.5f, 0xFFFFFFFF, false);
        nameTv.setGravity(Gravity.CENTER);
        nameTv.setMaxLines(1);
        nameTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameTv.setPadding(dp(2), dp(5), dp(2), 0);
        cell.addView(nameTv);
        if (seat != null && seat.heart > 0) {
            TextView heartTv = label(ctx, "♥ " + FormatUtils.formatCount(seat.heart),
                    11f, 0xFFFF9EBB, false);
            heartTv.setGravity(Gravity.CENTER);
            cell.addView(heartTv);
        }
        return cell;
    }

    /**
     * Co-stream （连线） presentation over the composite stream: 连线中
     * timer chip top-centre of the video box, 本房主播 label bottom-left,
     * other participants bottom-right (only when data exists). The
     * composite itself is never cropped (FIT in the activities).
     */
    public void showCoStream(String anchorName, java.util.List<BiliModels.LiveSeat> others) {
        hideCoStream();
        Context ctx = activity;
        FrameLayout root = new FrameLayout(ctx);
        root.setClickable(false);
        coStreamTimer = label(ctx, "连线中 00:00", 12f, 0xFFFFFFFF, true);
        GradientDrawable chipBg = new GradientDrawable();
        chipBg.setShape(GradientDrawable.RECTANGLE);
        chipBg.setColor(0x66000000);
        chipBg.setCornerRadius(dp(999));
        coStreamTimer.setBackground(chipBg);
        coStreamTimer.setPadding(dp(10), dp(4), dp(10), dp(4));
        FrameLayout.LayoutParams chipLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        chipLp.topMargin = dp(56);
        root.addView(coStreamTimer, chipLp);

        TextView anchor = label(ctx, "本房主播"
                + (anchorName != null && !anchorName.isEmpty() ? " · " + anchorName : ""),
                12f, 0xFFFFFFFF, false);
        anchor.setShadowLayer(dp(2), 0, dp(1), 0xCC000000);
        FrameLayout.LayoutParams anchorLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        anchorLp.gravity = Gravity.BOTTOM | Gravity.START;
        anchorLp.setMargins(dp(10), 0, 0, dp(10));
        root.addView(anchor, anchorLp);

        if (others != null && !others.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (BiliModels.LiveSeat seat : others) {
                if (seat == null || seat.uname == null || seat.uname.isEmpty()) continue;
                if (sb.length() > 0) sb.append("  ");
                sb.append(seat.uname);
                if (seat.heart > 0) sb.append(" ♥").append(FormatUtils.formatCount(seat.heart));
            }
            if (sb.length() > 0) {
                TextView other = label(ctx, sb.toString(), 12f, 0xFFFFFFFF, false);
                other.setShadowLayer(dp(2), 0, dp(1), 0xCC000000);
                other.setMaxLines(1);
                other.setEllipsize(android.text.TextUtils.TruncateAt.END);
                FrameLayout.LayoutParams otherLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                otherLp.gravity = Gravity.BOTTOM | Gravity.END;
                otherLp.setMargins(0, 0, dp(10), dp(10));
                root.addView(other, otherLp);
            }
        }
        coStreamOverlay = root;
        playerContainer.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        coStreamStartMs = System.currentTimeMillis();
        coHandler.removeCallbacks(coTick);
        coHandler.post(coTick);
    }

    public void hideCoStream() {
        coHandler.removeCallbacks(coTick);
        coStreamTimer = null;
        if (coStreamOverlay != null) {
            playerContainer.removeView(coStreamOverlay);
            coStreamOverlay = null;
        }
    }

    public void release() {
        hideCoStream();
        coHandler.removeCallbacksAndMessages(null);
    }

    public void hideVoiceRoom() {
        if (voiceOverlay != null) {
            playerContainer.removeView(voiceOverlay);
            voiceOverlay = null;
        }
    }

    private void showMoreMenu() {
        String[] items = {"弹幕开关", "小窗播放", "全屏", "分享直播间", "举报"};
        new MaterialAlertDialogBuilder(activity)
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
                            M3Feedback.snackbar(activity, "将在官方直播页打开，可在页面内举报",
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
