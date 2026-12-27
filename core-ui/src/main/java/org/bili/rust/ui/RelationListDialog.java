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

import java.util.List;

/**
 * Following / Followers List Dialog (aligned with PiliPlus):
 * Switch between 我的关注 and 我的粉丝, one-tap Follow Back / Unfollow, tap row to open UP Space.
 */
public final class RelationListDialog {
    private RelationListDialog() {}

    public static void show(Context ctx, boolean startFollowers, UpSpaceDialog.OnOpenVideo onOpenVideo) {
        BiliRepository repo = BiliRepository.get(ctx);
        BiliModels.AccountSession sess = repo.getSavedSession();
        if (sess == null || sess.mid <= 0) {
            Toast.makeText(ctx, "请先登录账号查看关注与粉丝", Toast.LENGTH_SHORT).show();
            AuthHubDialog.showPhoneTabletAuth(ctx, ns -> {
                if (ns != null && ns.mid > 0) show(ctx, startFollowers, onOpenVideo);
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

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvTitle = new TextView(ctx);
        tvTitle.setText("关注与粉丝");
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

        // Tabs
        LinearLayout tabBar = new LinearLayout(ctx);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tbLp.topMargin = (int) (10 * d);
        tbLp.bottomMargin = (int) (10 * d);
        card.addView(tabBar, tbLp);

        TextView tabFollowings = new TextView(ctx);
        tabFollowings.setText("我的关注");
        tabFollowings.setGravity(Gravity.CENTER);
        tabFollowings.setTextSize(13f);
        tabFollowings.setPadding((int) (12 * d), (int) (8 * d), (int) (12 * d), (int) (8 * d));
        LinearLayout.LayoutParams t1Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        t1Lp.setMarginEnd((int) (8 * d));
        tabBar.addView(tabFollowings, t1Lp);

        TextView tabFollowers = new TextView(ctx);
        tabFollowers.setText("我的粉丝");
        tabFollowers.setGravity(Gravity.CENTER);
        tabFollowers.setTextSize(13f);
        tabFollowers.setPadding((int) (12 * d), (int) (8 * d), (int) (12 * d), (int) (8 * d));
        tabBar.addView(tabFollowers, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout listBox = new LinearLayout(ctx);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);
        int maxH = Math.min((int) (460 * d), (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.6f));
        card.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));

        TextView btnLoadMore = new TextView(ctx);
        btnLoadMore.setText("加载更多");
        btnLoadMore.setTextColor(ThemeHelper.brandPink(ctx));
        btnLoadMore.setTextSize(12.5f);
        btnLoadMore.setGravity(Gravity.CENTER);
        btnLoadMore.setPadding(0, (int) (8 * d), 0, (int) (2 * d));
        btnLoadMore.setVisibility(View.GONE);
        card.addView(btnLoadMore);

        final boolean[] isFollowers = {startFollowers};
        final int[] reqGen = {0};
        final int[] page = {1};
        final boolean[] loadingMore = {false};

        Runnable[] loadRef = new Runnable[1];
        loadRef[0] = () -> {
            final boolean f = isFollowers[0];
            final int curPage = page[0];
            final int gen = curPage == 1 ? ++reqGen[0] : reqGen[0];
            if (curPage > 1 && loadingMore[0]) return;
            loadingMore[0] = true;

            tabFollowings.setBackgroundResource(!f ? R.drawable.bg_ghost_pill_active : R.drawable.bg_ghost_pill);
            tabFollowings.setTextColor(!f ? ThemeHelper.brandPink(ctx) : ThemeHelper.textSecondary(ctx));
            tabFollowings.setTypeface(null, !f ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            tabFollowers.setBackgroundResource(f ? R.drawable.bg_ghost_pill_active : R.drawable.bg_ghost_pill);
            tabFollowers.setTextColor(f ? ThemeHelper.brandPink(ctx) : ThemeHelper.textSecondary(ctx));
            tabFollowers.setTypeface(null, f ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);

            if (curPage == 1) {
                btnLoadMore.setVisibility(View.GONE);
                listBox.removeAllViews();
                TextView loading = new TextView(ctx);
                loading.setText("正在加载" + (f ? "粉丝" : "关注") + "列表...");
                loading.setTextColor(ThemeHelper.textSecondary(ctx));
                loading.setGravity(Gravity.CENTER);
                loading.setPadding(0, (int) (36 * d), 0, (int) (36 * d));
                listBox.addView(loading);
            } else {
                btnLoadMore.setText("正在加载...");
            }

            repo.getRelations(sess.mid, f ? "followers" : "followings", curPage, 40,
                    new BiliRepository.Callback<List<BiliModels.RelationUser>>() {
                        @Override
                        public void onSuccess(List<BiliModels.RelationUser> users) {
                            loadingMore[0] = false;
                            if (!dialog.isShowing() || gen != reqGen[0]) return;
                            if (curPage == 1) {
                                listBox.removeAllViews();
                                if (users == null || users.isEmpty()) {
                                    TextView empty = new TextView(ctx);
                                    empty.setText("暂无" + (f ? "粉丝" : "关注"));
                                    empty.setTextColor(ThemeHelper.textSecondary(ctx));
                                    empty.setGravity(Gravity.CENTER);
                                    empty.setPadding(0, (int) (36 * d), 0, (int) (36 * d));
                                    listBox.addView(empty);
                                    return;
                                }
                            }
                            if (users != null) {
                                for (BiliModels.RelationUser u : users) {
                                    LinearLayout row = new LinearLayout(ctx);
                                    row.setOrientation(LinearLayout.HORIZONTAL);
                                    row.setGravity(Gravity.CENTER_VERTICAL);
                                    row.setPadding((int) (6 * d), (int) (10 * d), (int) (6 * d), (int) (10 * d));

                                    ImageView av = new ImageView(ctx);
                                    av.setScaleType(ImageView.ScaleType.CENTER_CROP);
                                    GradientDrawable avBg = new GradientDrawable();
                                    avBg.setShape(GradientDrawable.OVAL);
                                    avBg.setColor(0x22FB7299);
                                    av.setBackground(avBg);
                                    LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams((int) (40 * d), (int) (40 * d));
                                    aLp.setMarginEnd((int) (10 * d));
                                    row.addView(av, aLp);
                                    ImageLoader.loadCircle(av, u.face);

                                    LinearLayout col = new LinearLayout(ctx);
                                    col.setOrientation(LinearLayout.VERTICAL);
                                    TextView tvName = new TextView(ctx);
                                    tvName.setText(u.uname);
                                    tvName.setTextColor(ThemeHelper.textPrimary(ctx));
                                    tvName.setTextSize(14f);
                                    tvName.setTypeface(null, android.graphics.Typeface.BOLD);
                                    col.addView(tvName);

                                    if (u.sign != null && !u.sign.trim().isEmpty()) {
                                        TextView tvSign = new TextView(ctx);
                                        tvSign.setText(u.sign.trim());
                                        tvSign.setTextColor(ThemeHelper.textSecondary(ctx));
                                        tvSign.setTextSize(11.5f);
                                        tvSign.setMaxLines(1);
                                        col.addView(tvSign);
                                    }
                                    row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                                    final boolean[] followed = {u.attribute == 2 || u.attribute == 6 || !f};
                                    final boolean[] mutual = {u.attribute == 6};
                                    TextView btnAct = new TextView(ctx);
                                    btnAct.setTextSize(12f);
                                    btnAct.setPadding((int) (12 * d), (int) (6 * d), (int) (12 * d), (int) (6 * d));
                                    Runnable syncBtn = () -> {
                                        if (followed[0]) {
                                            btnAct.setText(mutual[0] ? "互相关注" : "已关注");
                                            IconHelper.compoundStart(btnAct, R.drawable.ic_line_check,
                                                    ThemeHelper.textSecondary(ctx), 14);
                                            btnAct.setBackgroundResource(R.drawable.bg_ghost_pill);
                                            btnAct.setTextColor(ThemeHelper.textSecondary(ctx));
                                        } else {
                                            btnAct.setText(f ? "回关" : "关注");
                                            IconHelper.compoundStart(btnAct, R.drawable.ic_line_plus,
                                                    ThemeHelper.brandPink(ctx), 14);
                                            btnAct.setBackgroundResource(R.drawable.bg_ghost_pill_active);
                                            btnAct.setTextColor(ThemeHelper.brandPink(ctx));
                                        }
                                    };
                                    syncBtn.run();
                                    btnAct.setOnClickListener(v -> {
                                        int act = followed[0] ? 2 : 1;
                                        btnAct.setEnabled(false);
                                        repo.modifyRelation(u.mid, act, new BiliRepository.Callback<Boolean>() {
                                            @Override
                                            public void onSuccess(Boolean ok) {
                                                if (!dialog.isShowing()) return;
                                                btnAct.setEnabled(true);
                                                followed[0] = (act == 1);
                                                mutual[0] = followed[0] && (f || u.attribute == 6);
                                                syncBtn.run();
                                            }

                                            @Override
                                            public void onError(String message) {
                                                if (!dialog.isShowing()) return;
                                                btnAct.setEnabled(true);
                                                Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show();
                                            }
                                        });
                                    });
                                    row.addView(btnAct);

                                    row.setOnClickListener(v -> {
                                        dialog.dismiss();
                                        UpSpaceDialog.show(ctx, u.mid, u.uname, u.face, onOpenVideo);
                                    });
                                    listBox.addView(row);

                                    View div = new View(ctx);
                                    div.setBackgroundColor(0x1F888888);
                                    listBox.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
                                }
                            }
                            if (users != null && users.size() >= 40) {
                                page[0] = curPage + 1;
                                btnLoadMore.setText("加载更多");
                                btnLoadMore.setVisibility(View.VISIBLE);
                            } else {
                                btnLoadMore.setVisibility(View.GONE);
                            }
                        }

                        @Override
                        public void onError(String message) {
                            loadingMore[0] = false;
                            if (!dialog.isShowing() || gen != reqGen[0]) return;
                            if (curPage == 1) {
                                listBox.removeAllViews();
                                TextView err = new TextView(ctx);
                                err.setText("加载失败: " + message);
                                err.setTextColor(ThemeHelper.textSecondary(ctx));
                                err.setGravity(Gravity.CENTER);
                                err.setPadding(0, (int) (36 * d), 0, (int) (36 * d));
                                listBox.addView(err);
                            } else {
                                btnLoadMore.setText("加载失败，点击重试");
                                btnLoadMore.setVisibility(View.VISIBLE);
                            }
                        }
                    });
        };

        btnLoadMore.setOnClickListener(v -> loadRef[0].run());
        tabFollowings.setOnClickListener(v -> {
            isFollowers[0] = false;
            page[0] = 1;
            loadRef[0].run();
        });
        tabFollowers.setOnClickListener(v -> {
            isFollowers[0] = true;
            page[0] = 1;
            loadRef[0].run();
        });
        loadRef[0].run();

        dialog.setContentView(card);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min((int) (screenW * 0.92f), (int) (500 * d)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }
}
