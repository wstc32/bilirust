package org.bili.rust.ui;

import android.app.Activity;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

/** Bangumi detail: cover/title/evaluate + full episode grid -> play. */
public final class BangumiDetailDialog {
    public interface OnPlay { void play(BiliModels.VideoCard card); }
    private BangumiDetailDialog() {}

    public static void show(Activity act, BiliModels.BangumiItem item, OnPlay onPlay) {
        if (act == null || item == null) return;
        if (item.seasonId <= 0 && item.epId <= 0) {
            M3Feedback.snackbar(act, "该剧暂无可播分集", Toast.LENGTH_SHORT).show();
            return;
        }
        BottomSheetDialog dialog = new BottomSheetDialog(act);
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = IconHelper.dp(act, 18);
        root.setPadding(pad, pad, pad, pad);
        TextView title = text(act, item.title, 19, true);
        root.addView(title);
        TextView meta = text(act, item.indexShow, 13, false);
        root.addView(meta);
        TextView desc = text(act, "正在加载分集…", 13.5f, false);
        desc.setPadding(0, IconHelper.dp(act, 8), 0, IconHelper.dp(act, 8));
        root.addView(desc);
        ScrollView scroll = new ScrollView(act);
        GridLayout grid = new GridLayout(act);
        float widthDp = act.getResources().getDisplayMetrics().widthPixels
                / act.getResources().getDisplayMetrics().density;
        int cols = Math.max(3, Math.min(6, Math.round((widthDp - 36f) / 85f)));
        grid.setColumnCount(cols);
        scroll.addView(grid);
        int maxH = DisplaySafeAreaHelper.clampDialogHeight(act, 360);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, maxH));
        dialog.setContentView(root);
        WideLayoutHelper.configureBottomSheetForWide(dialog, act, LandscapeLayoutLogic.DIALOG_CONTENT_MAX_DP);
        MotionHelper.applySheetAnimation(dialog);
        dialog.show();
        BiliRepository.get(act).getBangumiDetail(item.seasonId, item.epId,
                new BiliRepository.Callback<BiliModels.BangumiDetail>() {
            @Override public void onSuccess(BiliModels.BangumiDetail d) {
                if (act.isFinishing() || act.isDestroyed()) return;
                if (d.title != null && !d.title.isEmpty()) title.setText(d.title);
                meta.setText((d.indexShow == null ? "" : d.indexShow)
                        + " · 共" + d.episodes.size() + "集");
                desc.setText(d.evaluate == null ? "" : d.evaluate);
                desc.setMaxLines(4);
                desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
                grid.removeAllViews();
                for (BiliModels.BangumiEpisode ep : d.episodes) {
                    TextView btn = text(act, ep.title.isEmpty() ? "播放" : ep.title, 14, false);
                    btn.setGravity(Gravity.CENTER);
                    btn.setMinHeight(IconHelper.dp(act, 48));
                    btn.setFocusable(true);
                    btn.setClickable(true);
                    android.graphics.drawable.GradientDrawable epBg = new android.graphics.drawable.GradientDrawable();
                    epBg.setColor(androidx.core.content.ContextCompat.getColor(act, R.color.cinema_pill_bg));
                    epBg.setCornerRadius(IconHelper.dp(act, 10));
                    epBg.setStroke(IconHelper.dp(act, 1),
                            androidx.core.content.ContextCompat.getColor(act, R.color.cinema_pill_border));
                    btn.setBackground(epBg);
                    btn.setTextColor(ThemeHelper.textPrimary(act));
                    btn.setContentDescription("第" + ep.title + "集 " + ep.longTitle);
                    btn.setOnClickListener(v -> {
                        dialog.dismiss();
                        BiliModels.VideoCard c = new BiliModels.VideoCard();
                        c.bvid = ep.bvid; c.cid = ep.cid;
                        c.seasonId = d.seasonId > 0 ? d.seasonId : item.seasonId;
                        c.epId = ep.epId;
                        c.title = d.title + " 第" + ep.title + "集 " + ep.longTitle;
                        c.pic = d.cover.isEmpty() ? item.cover : d.cover;
                        if (onPlay != null) onPlay.play(c);
                    });
                    GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                    lp.width = 0; lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
                    int m = IconHelper.dp(act, 4);
                    lp.setMargins(m, m, m, m);
                    grid.addView(btn, lp);
                }
                if (!d.episodes.isEmpty() && grid.getChildCount() > 0) {
                    grid.getChildAt(0).post(() -> grid.getChildAt(0).requestFocus());
                }
                if (d.episodes.isEmpty()) desc.setText("暂无可播分集");
            }
            @Override public void onError(String message) {
                desc.setText("分集加载失败: " + message);
            }
        });
    }

    private static TextView text(Activity act, String s, float sp, boolean bold) {
        TextView tv = new TextView(act);
        tv.setText(s == null ? "" : s);
        tv.setTextSize(sp);
        tv.setTextColor(ThemeHelper.textPrimary(act));
        if (bold) tv.setTypeface(null, android.graphics.Typeface.BOLD);
        return tv;
    }
}
