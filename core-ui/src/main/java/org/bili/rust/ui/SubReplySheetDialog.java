package org.bili.rust.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.Collections;

/**
 * Sub-Reply (楼中楼) Dialog aligned with PiliPlus:
 * Shows root comment + paginated sub-replies + like + timestamp jump + direct reply.
 */
public final class SubReplySheetDialog {
    private SubReplySheetDialog() {}

    public static void show(
            Context ctx,
            long aid,
            BiliModels.ReplyItem rootItem,
            ReplyAdapter.OnTimestampClickListener tsListener
    ) {
        if (aid <= 0 || rootItem == null || rootItem.rpid <= 0) return;
        BiliRepository repo = BiliRepository.get(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;

        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_dialog_card);
        root.setPadding((int) (14 * d), (int) (14 * d), (int) (14 * d), (int) (12 * d));

        // Header
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvTitle = new TextView(ctx);
        tvTitle.setText("评论详情 · " + rootItem.rcount + " 条回复");
        tvTitle.setTextColor(ThemeHelper.textPrimary(ctx));
        tvTitle.setTextSize(16f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnClose = new TextView(ctx);
        btnClose.setText("关闭");
        btnClose.setTextColor(ThemeHelper.textSecondary(ctx));
        btnClose.setTextSize(12.5f);
        btnClose.setBackgroundResource(R.drawable.bg_ghost_pill);
        btnClose.setPadding((int) (12 * d), (int) (5 * d), (int) (12 * d), (int) (5 * d));
        btnClose.setOnClickListener(v -> dialog.dismiss());
        header.addView(btnClose);
        root.addView(header);

        // Root comment highlight box
        LinearLayout rootBox = new LinearLayout(ctx);
        rootBox.setOrientation(LinearLayout.VERTICAL);
        rootBox.setBackgroundResource(R.drawable.bg_ghost_pill);
        rootBox.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.topMargin = (int) (10 * d);
        rbLp.bottomMargin = (int) (8 * d);

        TextView tvRootUser = new TextView(ctx);
        tvRootUser.setText((rootItem.uname != null ? rootItem.uname : "用户") + "  ·  楼主");
        tvRootUser.setTextColor(ThemeHelper.brandPink(ctx));
        tvRootUser.setTextSize(12.5f);
        tvRootUser.setTypeface(null, android.graphics.Typeface.BOLD);
        rootBox.addView(tvRootUser);

        TextView tvRootMsg = new TextView(ctx);
        tvRootMsg.setText(rootItem.message != null ? rootItem.message : "");
        tvRootMsg.setTextColor(ThemeHelper.textPrimary(ctx));
        tvRootMsg.setTextSize(13.5f);
        tvRootMsg.setPadding(0, (int) (4 * d), 0, 0);
        rootBox.addView(tvRootMsg);
        root.addView(rootBox, rbLp);

        // Sub replies list
        RecyclerView rv = new RecyclerView(ctx);
        rv.setLayoutManager(new LinearLayoutManager(ctx));
        ReplyAdapter adapter = new ReplyAdapter();
        if (tsListener != null) {
            adapter.setOnTimestampClickListener((targetMs, label) -> {
                dialog.dismiss();
                tsListener.onTimestampClick(targetMs, label);
            });
        }
        adapter.setOnReplyLikeListener((item, nextLike, onSuccessUi) ->
                repo.likeReply(aid, item.rpid, nextLike, new BiliRepository.Callback<Boolean>() {
                    @Override
                    public void onSuccess(Boolean ok) {
                        if (Boolean.TRUE.equals(ok)) onSuccessUi.run();
                    }

                    @Override
                    public void onError(String message) {
                        Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show();
                    }
                })
        );
        rv.setAdapter(adapter);

        int maxH = Math.min((int) (360 * d), (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.48f));
        root.addView(rv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));

        TextView btnMore = new TextView(ctx);
        btnMore.setText("加载更多回复");
        btnMore.setTextColor(ThemeHelper.brandPink(ctx));
        btnMore.setTextSize(12.5f);
        btnMore.setGravity(Gravity.CENTER);
        btnMore.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
        btnMore.setVisibility(View.GONE);
        root.addView(btnMore);

        // Bottom reply composer
        final long[] targetParentRpid = {rootItem.rpid};
        LinearLayout composer = new LinearLayout(ctx);
        composer.setOrientation(LinearLayout.HORIZONTAL);
        composer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cpLp.topMargin = (int) (8 * d);

        EditText etReply = new EditText(ctx);
        etReply.setHint("回复 @" + (rootItem.uname != null ? rootItem.uname : "楼主") + "...");
        etReply.setTextColor(ThemeHelper.textPrimary(ctx));
        etReply.setHintTextColor(ThemeHelper.textSecondary(ctx));
        etReply.setTextSize(13f);
        etReply.setBackgroundResource(R.drawable.bg_search_pill);
        etReply.setPadding((int) (12 * d), (int) (8 * d), (int) (12 * d), (int) (8 * d));
        composer.addView(etReply, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnSend = new TextView(ctx);
        btnSend.setText("发送");
        btnSend.setTextColor(ThemeHelper.ctaText(ctx));
        btnSend.setTextSize(13f);
        btnSend.setTypeface(null, android.graphics.Typeface.BOLD);
        btnSend.setBackgroundResource(R.drawable.bg_chip_selected);
        btnSend.setPadding((int) (14 * d), (int) (8 * d), (int) (14 * d), (int) (8 * d));
        LinearLayout.LayoutParams bsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bsLp.setMarginStart((int) (8 * d));
        composer.addView(btnSend, bsLp);
        root.addView(composer, cpLp);

        adapter.setOnReplyActionListener(subItem -> {
            targetParentRpid[0] = subItem.rpid;
            etReply.setHint("回复 @" + subItem.uname + "...");
            etReply.requestFocus();
        });

        final int[] pn = {1};
        final boolean[] loading = {false};
        Runnable[] loadPageRef = new Runnable[1];
        loadPageRef[0] = () -> {
            if (loading[0]) return;
            loading[0] = true;
            btnMore.setText("正在加载...");
            repo.getSubReplies(aid, rootItem.rpid, pn[0], 20, new BiliRepository.Callback<BiliModels.ReplyPage>() {
                @Override
                public void onSuccess(BiliModels.ReplyPage page) {
                    loading[0] = false;
                    if (!dialog.isShowing()) return;
                    if (pn[0] == 1) {
                        adapter.setItems(page.items);
                    } else {
                        adapter.appendItems(page.items);
                    }
                    if (!page.isEnd) {
                        pn[0]++;
                        btnMore.setVisibility(View.VISIBLE);
                        btnMore.setText("加载更多回复");
                    } else {
                        btnMore.setVisibility(View.GONE);
                    }
                }

                @Override
                public void onError(String message) {
                    loading[0] = false;
                    if (!dialog.isShowing()) return;
                    btnMore.setVisibility(View.VISIBLE);
                    btnMore.setText("加载失败，点击重试");
                }
            });
        };
        btnMore.setOnClickListener(v -> loadPageRef[0].run());

        btnSend.setOnClickListener(v -> {
            String msg = etReply.getText() != null ? etReply.getText().toString().trim() : "";
            if (msg.isEmpty()) return;
            btnSend.setEnabled(false);
            repo.postReply(aid, msg, rootItem.rpid, targetParentRpid[0], new BiliRepository.Callback<Boolean>() {
                @Override
                public void onSuccess(Boolean ok) {
                    if (!dialog.isShowing()) return;
                    btnSend.setEnabled(true);
                    etReply.setText("");
                    targetParentRpid[0] = rootItem.rpid;
                    etReply.setHint("回复 @" + rootItem.uname + "...");
                    Toast.makeText(ctx, "回复已发送", Toast.LENGTH_SHORT).show();
                    pn[0] = 1;
                    loadPageRef[0].run();
                }

                @Override
                public void onError(String message) {
                    if (!dialog.isShowing()) return;
                    btnSend.setEnabled(true);
                    Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show();
                }
            });
        });

        loadPageRef[0].run();

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min((int) (screenW * 0.94f), (int) (540 * d)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }
}
