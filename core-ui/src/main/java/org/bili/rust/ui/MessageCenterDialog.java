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

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Message Center Dialog (aligned with PiliPlus):
 * Tabs: 回复我的 / @我的 / 收到的赞 / 系统通知
 */
public final class MessageCenterDialog {
    public interface OnOpenVideo {
        void onOpenBvid(String bvid, String title);
    }

    private MessageCenterDialog() {}

    public static void show(Context ctx, OnOpenVideo onOpenVideo) {
        BiliRepository repo = BiliRepository.get(ctx);
        BiliModels.AccountSession sess = repo.getSavedSession();
        if (sess == null || sess.mid <= 0) {
            M3Feedback.snackbar(ctx, "请先登录后查看消息通知", Toast.LENGTH_SHORT).show();
            AuthHubDialog.showPhoneTabletAuth(ctx, ns -> {
                if (ns != null && ns.mid > 0) show(ctx, onOpenVideo);
            });
            return;
        }

        float d = ctx.getResources().getDisplayMetrics().density;
        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_dialog_card);
        card.setPadding((int) (16 * d), (int) (14 * d), (int) (16 * d), (int) (14 * d));

        // Header
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvTitle = new TextView(ctx);
        tvTitle.setText("消息中心");
        tvTitle.setTextColor(ThemeHelper.textPrimary(ctx));
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnClose = new TextView(ctx);
        btnClose.setText("关闭");
        btnClose.setTextColor(ThemeHelper.textSecondary(ctx));
        btnClose.setTextSize(12.5f);
        btnClose.setBackgroundResource(R.drawable.bg_ghost_pill);
        btnClose.setPadding((int) (12 * d), (int) (6 * d), (int) (12 * d), (int) (6 * d));
        btnClose.setOnClickListener(v -> dialog.dismiss());
        header.addView(btnClose);
        card.addView(header);

        // 4 Tabs
        String[] tabLabels = {"回复我的", "@我的", "收到的赞", "系统通知"};
        String[] tabKinds = {"reply", "at", "like", "sys"};
        LinearLayout tabBar = new LinearLayout(ctx);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tbLp.topMargin = (int) (12 * d);
        tbLp.bottomMargin = (int) (10 * d);
        card.addView(tabBar, tbLp);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout listBox = new LinearLayout(ctx);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);
        int maxH = Math.min((int) (460 * d), (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.62f));
        card.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));

        TextView[] tabViews = new TextView[tabLabels.length];
        final int[] activeIdx = {0};
        final int[] reqGen = {0};

        Runnable[] loadTabRef = new Runnable[1];
        loadTabRef[0] = () -> {
            final int idx = activeIdx[0];
            final int myGen = ++reqGen[0];
            for (int i = 0; i < tabViews.length; i++) {
                boolean active = (i == idx);
                tabViews[i].setBackgroundResource(active ? R.drawable.bg_ghost_pill_active : R.drawable.bg_ghost_pill);
                tabViews[i].setTextColor(active ? 0xFFD81B60 : ThemeHelper.textSecondary(ctx));
                tabViews[i].setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            }
            listBox.removeAllViews();
            TextView loading = new TextView(ctx);
            loading.setText("正在加载 " + tabLabels[idx] + " ...");
            loading.setTextColor(ThemeHelper.textSecondary(ctx));
            loading.setTextSize(13f);
            loading.setGravity(Gravity.CENTER);
            loading.setPadding(0, (int) (36 * d), 0, (int) (36 * d));
            listBox.addView(loading);

            repo.getMessageFeed(tabKinds[idx], new BiliRepository.Callback<List<BiliModels.MessageItem>>() {
                @Override
                public void onSuccess(List<BiliModels.MessageItem> items) {
                    if (!dialog.isShowing() || reqGen[0] != myGen) return;
                    listBox.removeAllViews();
                    if (items == null || items.isEmpty()) {
                        TextView empty = new TextView(ctx);
                        empty.setText("暂无" + tabLabels[idx]);
                        empty.setTextColor(ThemeHelper.textSecondary(ctx));
                        empty.setTextSize(13f);
                        empty.setGravity(Gravity.CENTER);
                        empty.setPadding(0, (int) (40 * d), 0, (int) (40 * d));
                        listBox.addView(empty);
                        return;
                    }
                    SimpleDateFormat sdf = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
                    for (BiliModels.MessageItem item : items) {
                        LinearLayout row = new LinearLayout(ctx);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setPadding((int) (8 * d), (int) (10 * d), (int) (8 * d), (int) (10 * d));

                        ImageView av = new ImageView(ctx);
                        av.setBackgroundResource(R.drawable.bg_circle_avatar);
                        av.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        GradientDrawable avBg = new GradientDrawable();
                        avBg.setShape(GradientDrawable.OVAL);
                        avBg.setColor(0x22FB7299);
                        av.setBackground(avBg);
                        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams((int) (36 * d), (int) (36 * d));
                        aLp.setMarginEnd((int) (10 * d));
                        row.addView(av, aLp);
                        if (item.senderAvatar != null && !item.senderAvatar.isEmpty()) {
                            ImageLoader.loadCircle(av, item.senderAvatar);
                        }

                        LinearLayout col = new LinearLayout(ctx);
                        col.setOrientation(LinearLayout.VERTICAL);

                        TextView tvName = new TextView(ctx);
                        String timeStr = item.timeSec > 0 ? "  ·  " + sdf.format(new Date(item.timeSec * 1000L)) : "";
                        tvName.setText((item.senderName != null ? item.senderName : "通知") + timeStr);
                        tvName.setTextColor(ThemeHelper.textSecondary(ctx));
                        tvName.setTextSize(11.5f);
                        tvName.setTypeface(null, android.graphics.Typeface.BOLD);
                        col.addView(tvName);

                        TextView tvContent = new TextView(ctx);
                        tvContent.setText(item.content != null ? item.content : "");
                        tvContent.setTextColor(ThemeHelper.textPrimary(ctx));
                        tvContent.setTextSize(13.5f);
                        tvContent.setMaxLines(4);
                        tvContent.setPadding(0, (int) (3 * d), 0, 0);
                        col.addView(tvContent);

                        if (item.targetTitle != null && !item.targetTitle.isEmpty() && !"sys".equals(item.kind)) {
                            TextView tvTarget = new TextView(ctx);
                            tvTarget.setText("来源：" + item.targetTitle);
                            tvTarget.setTextColor(0xFFD81B60);
                            tvTarget.setTextSize(11.5f);
                            tvTarget.setMaxLines(1);
                            tvTarget.setPadding(0, (int) (4 * d), 0, 0);
                            col.addView(tvTarget);
                        }

                        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        if (item.bvid != null && !item.bvid.isEmpty() && onOpenVideo != null) {
                            row.setOnClickListener(v -> {
                                dialog.dismiss();
                                onOpenVideo.onOpenBvid(item.bvid, item.targetTitle);
                            });
                        }
                        listBox.addView(row);

                        View div = new View(ctx);
                        div.setBackgroundColor(0x18888888);
                        listBox.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
                    }
                }

                @Override
                public void onError(String message) {
                    if (!dialog.isShowing() || reqGen[0] != myGen) return;
                    listBox.removeAllViews();
                    TextView err = new TextView(ctx);
                    err.setText("加载失败：" + message);
                    err.setTextColor(ThemeHelper.textSecondary(ctx));
                    err.setTextSize(12.5f);
                    err.setGravity(Gravity.CENTER);
                    err.setPadding(0, (int) (36 * d), 0, (int) (36 * d));
                    listBox.addView(err);
                }
            });
        };

        for (int i = 0; i < tabLabels.length; i++) {
            final int idx = i;
            TextView tv = new TextView(ctx);
            tv.setText(tabLabels[i]);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(12f);
            tv.setPadding((int) (4 * d), (int) (8 * d), (int) (4 * d), (int) (8 * d));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < tabLabels.length - 1) lp.setMarginEnd((int) (6 * d));
            tv.setOnClickListener(v -> {
                activeIdx[0] = idx;
                loadTabRef[0].run();
            });
            tabViews[i] = tv;
            tabBar.addView(tv, lp);
        }

        dialog.setOnDismissListener(di -> reqGen[0]++);
        dialog.setContentView(card);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(
                    DisplaySafeAreaHelper.clampDialogWidth(ctx, 440),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
        loadTabRef[0].run();
    }
}
