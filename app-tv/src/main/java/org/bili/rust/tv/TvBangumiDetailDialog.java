package org.bili.rust.tv;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;
import org.bili.rust.ui.IconHelper;
import org.bili.rust.ui.ImageLoader;
import org.bili.rust.ui.M3Feedback;
import org.bili.rust.ui.ThemeHelper;
import org.bili.rust.ui.UiPrefs;

import java.util.ArrayList;
import java.util.List;

/**
 * Widescreen 10-foot dark cinema Bangumi detail & episode selector for TV.
 * Replaces the touch BottomSheetDialog with a D-Pad-first two-pane dialog:
 * left poster + primary CTA, right synopsis + live focus preview + 6-column
 * recycled episode grid.
 */
public final class TvBangumiDetailDialog {
    public interface OnPlay {
        void play(BiliModels.VideoCard card);
    }

    private TvBangumiDetailDialog() {}

    public static void show(Activity act, BiliModels.BangumiItem item, OnPlay onPlay) {
        if (act == null || act.isFinishing() || act.isDestroyed() || item == null) return;
        if (item.seasonId <= 0 && item.epId <= 0) {
            M3Feedback.snackbar(act, "该剧暂无可播分集", Toast.LENGTH_SHORT).show();
            return;
        }
        int accent = ThemeHelper.paletteById(UiPrefs.get(act).getThemePalette()).accentColor;
        int screenW = act.getResources().getDisplayMetrics().widthPixels;
        int screenH = act.getResources().getDisplayMetrics().heightPixels;

        Dialog dialog = new Dialog(act);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);

        LinearLayout panel = new LinearLayout(act);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable panelBg = new GradientDrawable();
        panelBg.setColor(0xFF18191F);
        panelBg.setCornerRadius(IconHelper.dp(act, 18));
        panelBg.setStroke(IconHelper.dp(act, 1), 0xFF2B2E38);
        panel.setBackground(panelBg);
        int pad = IconHelper.dp(act, 24);
        panel.setPadding(pad, pad, pad, pad);

        // Left pane: 3:4 cover poster + Play First + Close (scrollable on short viewports)
        android.widget.ScrollView leftScroll = new android.widget.ScrollView(act);
        leftScroll.setVerticalScrollBarEnabled(false);
        leftScroll.setFocusable(false);
        leftScroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        LinearLayout left = new LinearLayout(act);
        left.setOrientation(LinearLayout.VERTICAL);
        int leftW = Math.min(IconHelper.dp(act, 220), Math.round(screenW * 0.28f));

        FrameLayout posterWrap = new FrameLayout(act);
        GradientDrawable posterClip = new GradientDrawable();
        posterClip.setColor(0xFF23252C);
        posterClip.setCornerRadius(IconHelper.dp(act, 10));
        posterWrap.setBackground(posterClip);
        posterWrap.setClipToOutline(true);

        int posterH = Math.min(Math.round(leftW * 4f / 3f), Math.round(screenH * 0.44f));
        ImageView ivCover = new ImageView(act);
        ivCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ImageLoader.loadSized(ivCover, item.cover, 360, 480);
        posterWrap.addView(ivCover, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, posterH));
        left.addView(posterWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, posterH));

        TextView btnPlayFirst = makeActionButton(act, "立即播放", accent, 0xFFFFFFFF);
        LinearLayout.LayoutParams pfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, IconHelper.dp(act, 48));
        pfLp.topMargin = IconHelper.dp(act, 16);
        left.addView(btnPlayFirst, pfLp);

        TextView btnClose = makeActionButton(act, "关闭", 0xFF262830, 0xFFE4E4E7);
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, IconHelper.dp(act, 44));
        clLp.topMargin = IconHelper.dp(act, 10);
        btnClose.setOnClickListener(v -> dialog.dismiss());
        left.addView(btnClose, clLp);

        leftScroll.addView(left, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(leftScroll, new LinearLayout.LayoutParams(leftW, ViewGroup.LayoutParams.MATCH_PARENT));

        // Right pane: title, meta, synopsis, live focus preview, 6-col recycled episode grid
        LinearLayout right = new LinearLayout(act);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        rLp.setMarginStart(IconHelper.dp(act, 26));

        TextView tvTitle = new TextView(act);
        tvTitle.setText(item.title != null ? item.title : "");
        tvTitle.setTextColor(0xFFFFFFFF);
        tvTitle.setTextSize(22f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        right.addView(tvTitle);

        TextView tvMeta = new TextView(act);
        tvMeta.setText(item.indexShow != null ? item.indexShow : "");
        tvMeta.setTextColor(accent);
        tvMeta.setTextSize(14f);
        tvMeta.setTypeface(null, Typeface.BOLD);
        tvMeta.setPadding(0, IconHelper.dp(act, 6), 0, 0);
        right.addView(tvMeta);

        TextView tvDesc = new TextView(act);
        tvDesc.setText("正在加载分集...");
        tvDesc.setTextColor(0xFFD4D4D8);
        tvDesc.setTextSize(13.5f);
        tvDesc.setMaxLines(3);
        tvDesc.setEllipsize(TextUtils.TruncateAt.END);
        tvDesc.setPadding(0, IconHelper.dp(act, 10), 0, IconHelper.dp(act, 10));
        right.addView(tvDesc);

        TextView tvPreview = new TextView(act);
        tvPreview.setText("选集（按确认键播放，返回键关闭）");
        tvPreview.setTextColor(0xFF9CA3AF);
        tvPreview.setTextSize(13f);
        tvPreview.setMaxLines(1);
        tvPreview.setEllipsize(TextUtils.TruncateAt.END);
        tvPreview.setPadding(0, IconHelper.dp(act, 2), 0, IconHelper.dp(act, 8));
        right.addView(tvPreview);

        RecyclerView rvEps = new RecyclerView(act);
        int rightAvailPx = Math.max(IconHelper.dp(act, 260),
                Math.round(screenW * 0.86f) - pad * 2 - leftW - IconHelper.dp(act, 26));
        float rightAvailDp = rightAvailPx / Math.max(1f, act.getResources().getDisplayMetrics().density);
        int epCols = Math.max(4, Math.min(8, Math.round(rightAvailDp / 92f)));
        rvEps.setLayoutManager(new GridLayoutManager(act, epCols));
        rvEps.setHasFixedSize(true);
        rvEps.setFocusable(false);
        right.addView(rvEps, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        panel.addView(right, rLp);

        dialog.setContentView(panel, new ViewGroup.LayoutParams(
                Math.round(screenW * 0.86f), Math.round(screenH * 0.82f)));
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.setLayout(Math.round(screenW * 0.86f), Math.round(screenH * 0.82f));
        }
        btnPlayFirst.setAlpha(0.5f);
        btnPlayFirst.setOnClickListener(v -> {});
        dialog.show();
        btnPlayFirst.post(btnPlayFirst::requestFocus);

        BiliRepository.get(act).getBangumiDetail(item.seasonId, item.epId,
                new BiliRepository.Callback<BiliModels.BangumiDetail>() {
                    @Override
                    public void onSuccess(BiliModels.BangumiDetail d) {
                        if (act.isFinishing() || act.isDestroyed() || !dialog.isShowing()) return;
                        if (d.title != null && !d.title.isEmpty()) tvTitle.setText(d.title);
                        if (d.cover != null && !d.cover.isEmpty()) {
                            ImageLoader.loadSized(ivCover, d.cover, 360, 480);
                        }
                        List<BiliModels.BangumiEpisode> eps = d.episodes != null
                                ? d.episodes : new ArrayList<>();
                        tvMeta.setText((d.indexShow != null ? d.indexShow : "")
                                + " · 共 " + eps.size() + " 集");
                        tvDesc.setText(d.evaluate != null && !d.evaluate.isEmpty()
                                ? d.evaluate : "暂无简介");
                        if (eps.isEmpty()) {
                            tvPreview.setText("暂无可播分集");
                            return;
                        }
                        Runnable playFirst = () -> {
                            dialog.dismiss();
                            playEpisode(d, item, eps.get(0), onPlay);
                        };
                        btnPlayFirst.setAlpha(1f);
                        btnPlayFirst.setOnClickListener(v -> playFirst.run());

                        EpisodeAdapter adapter = new EpisodeAdapter(eps, accent,
                                ep -> {
                                    dialog.dismiss();
                                    playEpisode(d, item, ep, onPlay);
                                },
                                ep -> {
                                    String num = ep.title != null && !ep.title.isEmpty() ? ep.title : "1";
                                    String lt = ep.longTitle != null && !ep.longTitle.isEmpty()
                                            ? (" · " + ep.longTitle) : "";
                                    tvPreview.setText("当前选中：第 " + num + " 集" + lt);
                                    tvPreview.setTextColor(0xFFFFFFFF);
                                });
                        rvEps.setAdapter(adapter);
                        rvEps.post(() -> {
                            if (!dialog.isShowing()) return;
                            View cur = dialog.getCurrentFocus();
                            if (cur != null && cur != btnPlayFirst) return;
                            RecyclerView.ViewHolder vh = rvEps.findViewHolderForAdapterPosition(0);
                            if (vh != null) vh.itemView.requestFocus();
                            else btnPlayFirst.requestFocus();
                        });
                    }

                    @Override
                    public void onError(String message) {
                        if (act.isFinishing() || act.isDestroyed() || !dialog.isShowing()) return;
                        tvDesc.setText("分集加载失败: " + message);
                    }
                });
    }

    private static void playEpisode(BiliModels.BangumiDetail d, BiliModels.BangumiItem fallback,
                                    BiliModels.BangumiEpisode ep, OnPlay onPlay) {
        if (onPlay == null || ep == null) return;
        BiliModels.VideoCard c = new BiliModels.VideoCard();
        c.bvid = ep.bvid;
        c.cid = ep.cid;
        c.seasonId = d.seasonId > 0 ? d.seasonId : fallback.seasonId;
        c.epId = ep.epId;
        String baseTitle = d.title != null && !d.title.isEmpty() ? d.title : fallback.title;
        String epNum = ep.title != null ? ep.title : "";
        String epLong = ep.longTitle != null ? ep.longTitle : "";
        c.title = baseTitle + " 第" + epNum + "集 " + epLong;
        c.pic = d.cover != null && !d.cover.isEmpty() ? d.cover : fallback.cover;
        onPlay.play(c);
    }

    private static TextView makeActionButton(Activity act, String label, int bgColor, int fgColor) {
        TextView tv = new TextView(act);
        tv.setText(label);
        tv.setTextColor(fgColor);
        tv.setTextSize(15f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setFocusable(true);
        tv.setClickable(true);
        android.graphics.drawable.StateListDrawable sld = new android.graphics.drawable.StateListDrawable();
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(bgColor);
        focused.setCornerRadius(IconHelper.dp(act, 24));
        focused.setStroke(IconHelper.dp(act, 3), 0xFFFFFFFF);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(bgColor);
        normal.setCornerRadius(IconHelper.dp(act, 24));
        sld.addState(new int[]{android.R.attr.state_focused}, focused);
        sld.addState(new int[]{}, normal);
        tv.setBackground(sld);
        tv.setOnFocusChangeListener((v, hasFocus) ->
                org.bili.rust.ui.MotionHelper.animateTvFocus(v, hasFocus, 1.04f));
        return tv;
    }

    private static final class EpisodeAdapter extends RecyclerView.Adapter<EpisodeAdapter.VH> {
        interface EpCb { void onEp(BiliModels.BangumiEpisode ep); }

        private final List<BiliModels.BangumiEpisode> list;
        private final int accent;
        private final EpCb onClick;
        private final EpCb onFocus;

        EpisodeAdapter(List<BiliModels.BangumiEpisode> list, int accent, EpCb onClick, EpCb onFocus) {
            this.list = list;
            this.accent = accent;
            this.onClick = onClick;
            this.onFocus = onFocus;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            TextView tv = new TextView(parent.getContext());
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(14f);
            tv.setTypeface(null, Typeface.BOLD);
            tv.setTextColor(0xFFFFFFFF);
            tv.setMinHeight(IconHelper.dp(parent.getContext(), 48));
            tv.setMaxLines(1);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setFocusable(true);
            tv.setClickable(true);
            tv.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_tv_pill_focus);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            int m = IconHelper.dp(parent.getContext(), 5);
            lp.setMargins(m, m, m, m);
            tv.setLayoutParams(lp);
            return new VH(tv);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            BiliModels.BangumiEpisode ep = list.get(pos);
            TextView tv = (TextView) h.itemView;
            tv.setText(ep.title != null && !ep.title.isEmpty() ? ep.title : String.valueOf(pos + 1));
            org.bili.rust.ui.MotionHelper.resetTvFocus(tv, tv.hasFocus(), 1.05f);
            tv.setOnFocusChangeListener((v, hasFocus) -> {
                tv.setTextColor(hasFocus ? accent : 0xFFFFFFFF);
                org.bili.rust.ui.MotionHelper.animateTvFocus(v, hasFocus, 1.05f);
                if (hasFocus && onFocus != null) onFocus.onEp(ep);
            });
            tv.setOnClickListener(v -> {
                if (onClick != null) onClick.onEp(ep);
            });
        }

        @Override
        public int getItemCount() {
            return list.size();
        }

        static final class VH extends RecyclerView.ViewHolder {
            VH(View v) { super(v); }
        }
    }
}
