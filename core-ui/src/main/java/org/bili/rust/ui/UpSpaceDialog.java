package org.bili.rust.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.List;

/**
 * UP Space Dialog (aligned with PiliPlus):
 * Shows UP avatar, name, level, bio, fans/following/archive stats,
 * one-tap Follow/Unfollow, Block UP, and paginated uploaded videos.
 */
public final class UpSpaceDialog {
    public interface OnOpenVideo {
        void onOpenVideo(BiliModels.VideoCard card);
    }

    private UpSpaceDialog() {}

    public static void show(Context ctx, long mid, String hintName, String hintFace, OnOpenVideo onOpenVideo) {
        if (mid <= 0) {
            M3Feedback.snackbar(ctx, "无法打开该 UP 主主页", Toast.LENGTH_SHORT).show();
            return;
        }
        BiliRepository repo = BiliRepository.get(ctx);
        UiPrefs prefs = UiPrefs.get(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;

        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_dialog_card);
        root.setPadding((int) (16 * d), (int) (14 * d), (int) (16 * d), (int) (14 * d));

        // Top bar
        LinearLayout topBar = new LinearLayout(ctx);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvHeader = new TextView(ctx);
        tvHeader.setText("UP 主空间");
        tvHeader.setTextColor(ThemeHelper.textPrimary(ctx));
        tvHeader.setTextSize(16.5f);
        tvHeader.setTypeface(null, android.graphics.Typeface.BOLD);
        topBar.addView(tvHeader, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        boolean tvMode = WideLayoutHelper.isTvDevice(ctx);
        TextView btnClose = new TextView(ctx);
        btnClose.setText("关闭");
        btnClose.setTextColor(ThemeHelper.textSecondary(ctx));
        btnClose.setTextSize(12.5f);
        btnClose.setBackgroundResource(tvMode ? R.drawable.bg_tv_pill_focus : R.drawable.bg_ghost_pill);
        btnClose.setFocusable(tvMode);
        btnClose.setPadding((int) (12 * d), (int) (6 * d), (int) (12 * d), (int) (6 * d));
        btnClose.setOnClickListener(v -> dialog.dismiss());
        topBar.addView(btnClose);
        root.addView(topBar);

        // Profile header
        LinearLayout profileRow = new LinearLayout(ctx);
        profileRow.setOrientation(LinearLayout.HORIZONTAL);
        profileRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = (int) (12 * d);
        root.addView(profileRow, prLp);

        ImageView ivAvatar = new ImageView(ctx);
        ivAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable avBg = new GradientDrawable();
        avBg.setShape(GradientDrawable.OVAL);
        avBg.setColor(ThemeHelper.brandPinkSoft(ctx));
        ivAvatar.setBackground(avBg);
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams((int) (54 * d), (int) (54 * d));
        avLp.setMarginEnd((int) (12 * d));
        profileRow.addView(ivAvatar, avLp);
        if (hintFace != null && !hintFace.isEmpty()) {
            ImageLoader.loadCircle(ivAvatar, hintFace);
        }

        LinearLayout infoCol = new LinearLayout(ctx);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvName = new TextView(ctx);
        tvName.setText(hintName != null && !hintName.isEmpty() ? hintName : ("UID " + mid));
        tvName.setTextColor(ThemeHelper.textPrimary(ctx));
        tvName.setTextSize(16f);
        tvName.setTypeface(null, android.graphics.Typeface.BOLD);
        tvName.setOnLongClickListener(v -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && mid > 0) {
                boolean noPrefix = UiPrefs.get(ctx).isUidCopyNoPrefixEnabled();
                String text = noPrefix ? String.valueOf(mid) : ("UID:" + mid);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("uid", text));
                M3Feedback.snackbar(ctx, "已复制 " + text, Toast.LENGTH_SHORT).show();
                return true;
            }
            return false;
        });
        infoCol.addView(tvName);

        TextView tvStats = new TextView(ctx);
        tvStats.setText("正在加载 UP 主信息...");
        tvStats.setTextColor(ThemeHelper.textSecondary(ctx));
        tvStats.setTextSize(12f);
        tvStats.setPadding(0, (int) (3 * d), 0, 0);
        infoCol.addView(tvStats);

        TextView tvSign = new TextView(ctx);
        tvSign.setTextColor(ThemeHelper.textSecondary(ctx));
        tvSign.setTextSize(12f);
        tvSign.setMaxLines(2);
        tvSign.setPadding(0, (int) (3 * d), 0, 0);
        tvSign.setVisibility(View.GONE);
        infoCol.addView(tvSign);

        profileRow.addView(infoCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Action pills row: Follow + Block
        LinearLayout actRow = new LinearLayout(ctx);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arLp.topMargin = (int) (10 * d);
        arLp.bottomMargin = (int) (10 * d);
        root.addView(actRow, arLp);

        final boolean[] isFollowing = {false};
        TextView btnFollow = new TextView(ctx);
        btnFollow.setText("关注");
        btnFollow.setTextColor(ThemeHelper.ctaText(ctx));
        btnFollow.setTextSize(13f);
        btnFollow.setTypeface(null, android.graphics.Typeface.BOLD);
        btnFollow.setGravity(Gravity.CENTER);
        btnFollow.setBackgroundResource(R.drawable.bg_chip_selected);
        btnFollow.setPadding((int) (16 * d), (int) (8 * d), (int) (16 * d), (int) (8 * d));
        IconHelper.compoundStart(btnFollow, R.drawable.ic_line_plus, ThemeHelper.ctaText(ctx), 15);
        LinearLayout.LayoutParams flLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        flLp.setMarginEnd((int) (8 * d));
        actRow.addView(btnFollow, flLp);

        Runnable syncFollowUi = () -> {
            if (isFollowing[0]) {
                btnFollow.setText("已关注");
                IconHelper.compoundStart(btnFollow, R.drawable.ic_line_check,
                        ThemeHelper.brandPink(ctx), 15);
                btnFollow.setBackgroundResource(R.drawable.bg_ghost_pill_active);
                btnFollow.setTextColor(ThemeHelper.brandPink(ctx));
            } else {
                btnFollow.setText("关注");
                IconHelper.compoundStart(btnFollow, R.drawable.ic_line_plus,
                        ThemeHelper.ctaText(ctx), 15);
                btnFollow.setBackgroundResource(R.drawable.bg_chip_selected);
                btnFollow.setTextColor(ThemeHelper.ctaText(ctx));
            }
        };

        btnFollow.setOnClickListener(v -> {
            int act = isFollowing[0] ? 2 : 1;
            btnFollow.setEnabled(false);
            repo.modifyRelation(mid, act, new BiliRepository.Callback<Boolean>() {
                @Override
                public void onSuccess(Boolean ok) {
                    if (!dialog.isShowing()) return;
                    btnFollow.setEnabled(true);
                    isFollowing[0] = (act == 1);
                    syncFollowUi.run();
                    M3Feedback.snackbar(ctx, isFollowing[0] ? "已关注" : "已取消关注", Toast.LENGTH_SHORT).show();
                }

                @Override
                public void onError(String message) {
                    if (!dialog.isShowing()) return;
                    btnFollow.setEnabled(true);
                    M3Feedback.snackbar(ctx, message, Toast.LENGTH_SHORT).show();
                }
            });
        });

        TextView btnBlock = new TextView(ctx);
        final boolean[] isBlocked = {prefs.isMidBlocked(mid)};
        btnBlock.setText(isBlocked[0] ? "已屏蔽 (点击解除)" : "屏蔽该 UP");
        btnBlock.setTextColor(ThemeHelper.textSecondary(ctx));
        btnBlock.setTextSize(12.5f);
        btnBlock.setGravity(Gravity.CENTER);
        btnBlock.setBackgroundResource(R.drawable.bg_ghost_pill);
        btnBlock.setPadding((int) (14 * d), (int) (8 * d), (int) (14 * d), (int) (8 * d));
        btnBlock.setOnClickListener(v -> {
            if (isBlocked[0]) {
                prefs.unblockMid(mid);
                isBlocked[0] = false;
                btnBlock.setText("屏蔽该 UP");
                M3Feedback.snackbar(ctx, "已取消屏蔽该 UP 主", Toast.LENGTH_SHORT).show();
            } else {
                prefs.blockMid(mid);
                isBlocked[0] = true;
                btnBlock.setText("已屏蔽 (点击解除)");
                M3Feedback.snackbar(ctx, "已本地屏蔽该 UP 主，推荐流将自动隐藏其视频", Toast.LENGTH_SHORT).show();
            }
        });
        actRow.addView(btnBlock);

        // Video list
        TextView tvSection = new TextView(ctx);
        tvSection.setText("最新投稿");
        tvSection.setTextColor(ThemeHelper.textPrimary(ctx));
        tvSection.setTextSize(14f);
        tvSection.setTypeface(null, android.graphics.Typeface.BOLD);
        tvSection.setPadding(0, (int) (2 * d), 0, (int) (6 * d));
        root.addView(tvSection);

        RecyclerView rv = new RecyclerView(ctx);
        int dialogWDp = LandscapeLayoutLogic.dialogWidthDp(
                WideLayoutHelper.windowWidthDp(ctx),
                LandscapeLayoutLogic.DIALOG_CONTENT_MAX_DP, 0.94f);
        int upCols = LandscapeLayoutLogic.upSpaceGridColumns(dialogWDp);
        if (upCols >= 2) {
            rv.setLayoutManager(new androidx.recyclerview.widget.GridLayoutManager(ctx, upCols));
        } else {
            rv.setLayoutManager(new LinearLayoutManager(ctx));
        }
        VideoCardAdapter adapter = new VideoCardAdapter(card -> {
            dialog.dismiss();
            if (onOpenVideo != null) onOpenVideo.onOpenVideo(card);
        }, VideoCardAdapter.CardStyle.TABLET_BORDERLESS);
        adapter.setColumns(upCols, Math.max(240f, dialogWDp - 32f));
        adapter.setShowAvatar(upCols == 1);
        rv.setAdapter(adapter);

        int listH = Math.min((int) (420 * d), (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.54f));
        if (LandscapeLayoutLogic.isShortLandscape(
                WideLayoutHelper.windowWidthDp(ctx), WideLayoutHelper.windowHeightDp(ctx))) {
            listH = Math.max((int) (120 * d),
                    Math.min(listH, Math.round(ctx.getResources().getDisplayMetrics().heightPixels * 0.42f)));
        }
        root.addView(rv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listH));

        TextView btnLoadMore = new TextView(ctx);
        btnLoadMore.setText("加载更多投稿");
        btnLoadMore.setTextColor(ThemeHelper.brandPink(ctx));
        btnLoadMore.setTextSize(12.5f);
        btnLoadMore.setGravity(Gravity.CENTER);
        btnLoadMore.setPadding(0, (int) (8 * d), 0, (int) (4 * d));
        btnLoadMore.setVisibility(View.GONE);
        root.addView(btnLoadMore);

        final int[] page = {1};
        final boolean[] loading = {false};
        final String[] resolvedUpName = {hintName != null ? hintName : ""};
        Runnable loadVideos = () -> {
            if (loading[0]) return;
            loading[0] = true;
            btnLoadMore.setText("正在加载...");
            repo.getUserVideos(mid, page[0], 15, new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
                @Override
                public void onSuccess(List<BiliModels.VideoCard> data) {
                    loading[0] = false;
                    if (!dialog.isShowing()) return;
                    if (data != null && !resolvedUpName[0].isEmpty()) {
                        for (BiliModels.VideoCard c : data) {
                            if (c.ownerName == null || c.ownerName.isEmpty()) {
                                c.ownerName = resolvedUpName[0];
                            }
                        }
                    }
                    if (page[0] == 1) {
                        adapter.setItems(data);
                    } else {
                        adapter.appendItems(data);
                    }
                    if (data != null && data.size() >= 15) {
                        page[0]++;
                        btnLoadMore.setVisibility(View.VISIBLE);
                        btnLoadMore.setText("加载更多投稿");
                    } else {
                        btnLoadMore.setVisibility(View.GONE);
                    }
                    if (page[0] == 1 && (data == null || data.isEmpty())) {
                        tvSection.setText("最新投稿 (暂无公开视频)");
                    }
                }

                @Override
                public void onError(String message) {
                    loading[0] = false;
                    if (!dialog.isShowing()) return;
                    btnLoadMore.setText("重试加载投稿");
                    btnLoadMore.setVisibility(View.VISIBLE);
                }
            });
        };
        btnLoadMore.setOnClickListener(v -> loadVideos.run());

        // Fetch card info + first page videos
        repo.getUserCard(mid, new BiliRepository.Callback<BiliModels.UserCardInfo>() {
            @Override
            public void onSuccess(BiliModels.UserCardInfo info) {
                if (!dialog.isShowing() || info == null) return;
                String name = info.name != null && !info.name.isEmpty() ? info.name : "UP主";
                resolvedUpName[0] = name;
                String lv = info.level > 0 ? ("  LV" + info.level) : "";
                tvName.setText(name + lv);
                tvStats.setText("粉丝 " + FormatUtils.formatCount(info.fans)
                        + " · 关注 " + FormatUtils.formatCount(info.attention)
                        + " · 投稿 " + FormatUtils.formatCount(info.archiveCount));
                if (info.sign != null && !info.sign.trim().isEmpty()) {
                    tvSign.setText(info.sign.trim());
                    tvSign.setVisibility(View.VISIBLE);
                }
                if (info.face != null && !info.face.isEmpty()) {
                    ImageLoader.loadCircle(ivAvatar, info.face);
                }
                isFollowing[0] = info.following;
                syncFollowUi.run();
            }

            @Override
            public void onError(String message) {
                tvStats.setText("UID " + mid);
            }
        });
        loadVideos.run();

        // Right swipe returns to the detail page underneath (playback and
        // scroll state preserved: the activity was never destroyed).
        SwipeDismissLayout swipeRoot = new SwipeDismissLayout(ctx);
        swipeRoot.addView(root, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        swipeRoot.setOnSwipeDismiss(dialog::dismiss);
        dialog.setContentView(swipeRoot);
        WideLayoutHelper.configureDialogWindow(dialog, ctx, LandscapeLayoutLogic.DIALOG_CONTENT_MAX_DP, false);
        MotionHelper.applySheetAnimation(dialog);
        dialog.show();
        if (tvMode) {
            btnFollow.setFocusable(true);
            btnBlock.setFocusable(true);
            btnClose.post(btnClose::requestFocus);
        }
    }
}
