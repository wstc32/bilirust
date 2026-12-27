package org.bili.rust.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.bili.rust.bridge.BiliModels;

import java.util.List;

/**
 * Balanced Video Quality + Audio Track (Dolby Atmos / Hi-Res) selector:
 * - Selecting quality or audio updates state immediately WITHOUT dismissing,
 *   so power users can switch both 4K and Dolby Atmos in one visit.
 * - Scrollable body capped at 52% screen height so the 48dp "完成" button is
 *   always reachable even under 200% system font scale or compact screens.
 */
public final class QualitySheetDialog {
    public interface OnSelectListener {
        void onQualitySelected(int qn, String desc);
        void onAudioSelected(int audioId, String desc);
    }

    private QualitySheetDialog() {}

    public static void show(
            Context ctx,
            BiliModels.PlayStreamInfo stream,
            int currentQn,
            int currentAudioId,
            OnSelectListener listener) {
        show(ctx, stream, currentQn, currentAudioId, null, listener);
    }

    public static void show(
            Context ctx,
            BiliModels.PlayStreamInfo stream,
            int currentQn,
            int currentAudioId,
            String hardwareBadge,
            OnSelectListener listener) {
        float d = ctx.getResources().getDisplayMetrics().density;
        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_dialog_card);
        int pad = (int) (18 * d);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(ctx);
        title.setText("画质与音质");
        title.setTextColor(ThemeHelper.textPrimary(ctx));
        title.setTextSize(16f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(title);

        if (hardwareBadge != null && !hardwareBadge.isEmpty()) {
            TextView badge = new TextView(ctx);
            badge.setText("本机已激活：" + hardwareBadge);
            badge.setTextColor(ThemeHelper.brandPink(ctx));
            badge.setTextSize(11.5f);
            badge.setPadding(0, (int) (4 * d), 0, (int) (2 * d));
            root.addView(badge);
        }

        ScrollView scroll = new ScrollView(ctx);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, (int) (8 * d), 0, (int) (6 * d));
        scroll.addView(list);

        final int[] selQn = {currentQn};
        final int[] selAudio = {currentAudioId};
        final Runnable[] renderRef = new Runnable[1];

        renderRef[0] = () -> {
            list.removeAllViews();
            addSectionHeader(ctx, list, "清晰度", d);
            if (stream != null && !stream.acceptQualities.isEmpty()) {
                for (BiliModels.QualityOption opt : stream.acceptQualities) {
                    String label = (opt.desc != null && !opt.desc.isEmpty()) ? opt.desc : defaultQnDesc(opt.qn);
                    boolean active = (opt.qn == selQn[0]) || (stream.quality == opt.qn && selQn[0] <= 0);
                    addOptionRow(ctx, list, label, active, d, () -> {
                        selQn[0] = opt.qn;
                        renderRef[0].run();
                        if (listener != null) listener.onQualitySelected(opt.qn, label);
                    });
                }
            } else {
                int[] fallbackQns = {126, 125, 120, 116, 112, 80, 64, 32};
                for (int q : fallbackQns) {
                    String label = defaultQnDesc(q);
                    addOptionRow(ctx, list, label, q == selQn[0], d, () -> {
                        selQn[0] = q;
                        renderRef[0].run();
                        if (listener != null) listener.onQualitySelected(q, label);
                    });
                }
            }

            if (stream != null && !stream.dashAudios.isEmpty()) {
                addSectionHeader(ctx, list, "音质", d);
                List<BiliModels.DashTrack> audios = stream.dashAudios;
                for (int i = 0; i < audios.size(); i++) {
                    BiliModels.DashTrack tr = audios.get(i);
                    String aLabel = audioLabel(tr.id, tr.codecs);
                    boolean active = (selAudio[0] > 0 && tr.id == selAudio[0]) || (selAudio[0] <= 0 && i == 0);
                    addOptionRow(ctx, list, aLabel, active, d, () -> {
                        selAudio[0] = tr.id;
                        renderRef[0].run();
                        if (listener != null) listener.onAudioSelected(tr.id, aLabel);
                    });
                }
            }
        };
        renderRef[0].run();

        int maxScrollH = Math.min((int) (320 * d), (int) (screenH * 0.52f));
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max((int) (160 * d), maxScrollH)));

        TextView close = new TextView(ctx);
        close.setText("完成");
        close.setTextColor(ThemeHelper.ctaText(ctx));
        close.setTextSize(14f);
        close.setTypeface(null, android.graphics.Typeface.BOLD);
        close.setGravity(Gravity.CENTER);
        close.setMinHeight((int) (46 * d));
        close.setBackgroundResource(R.drawable.bg_white_cta);
        close.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        close.setFocusable(true);
        close.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cp.topMargin = (int) (10 * d);
        root.addView(close, cp);

        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int w = DisplaySafeAreaHelper.clampDialogWidth(ctx, 340);
            dialog.getWindow().setLayout(w, LinearLayout.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
        // TV/remote: land focus on the active quality row immediately.
        list.post(() -> {
            for (int i = 0; i < list.getChildCount(); i++) {
                android.view.View c = list.getChildAt(i);
                if (c.isFocusable() && c instanceof TextView
                        && ((TextView) c).getCurrentTextColor() == ThemeHelper.brandPink(ctx)) {
                    c.requestFocus();
                    return;
                }
            }
            for (int i = 0; i < list.getChildCount(); i++) {
                if (list.getChildAt(i).isFocusable()) { list.getChildAt(i).requestFocus(); return; }
            }
        });
    }

    private static void addSectionHeader(Context ctx, LinearLayout parent, String text, float d) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(ThemeHelper.textSecondary(ctx));
        tv.setTextSize(12f);
        tv.setPadding(0, (int) (10 * d), 0, (int) (6 * d));
        parent.addView(tv);
    }

    private static void addOptionRow(Context ctx, LinearLayout parent, String text, boolean active, float d, Runnable onClick) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        if (active) IconHelper.compoundStart(tv, R.drawable.ic_line_check,
                ThemeHelper.brandPink(ctx), 16);
        tv.setTextColor(active ? ThemeHelper.brandPink(ctx) : ThemeHelper.textPrimary(ctx));
        tv.setTextSize(13.5f);
        tv.setMinHeight((int) (44 * d));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        tv.setBackgroundResource(active ? R.drawable.bg_ghost_pill_active : R.drawable.bg_ghost_pill);
        tv.setPadding((int) (14 * d), (int) (10 * d), (int) (14 * d), (int) (10 * d));
        tv.setFocusable(true);
        tv.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = (int) (6 * d);
        parent.addView(tv, lp);
    }

    public static String defaultQnDesc(int qn) {
        switch (qn) {
            case 127: return "8K 超高清";
            case 126: return "杜比视界";
            case 125: return "HDR 真彩";
            case 120: return "4K 超清";
            case 116: return "1080P 60帧";
            case 112: return "1080P 高码率";
            case 80: return "1080P 高清";
            case 64: return "720P 清晰";
            case 32: return "480P 流畅";
            default: return "360P";
        }
    }

    public static String audioLabel(int id, String codecs) {
        if (id == 30250 || (codecs != null && codecs.toLowerCase().contains("ec-3"))) {
            return "杜比全景声";
        }
        if (id == 30251 || (codecs != null && codecs.toLowerCase().contains("flac"))) {
            return "无损音质";
        }
        if (id == 30280) return "高音质";
        if (id == 30232) return "标准音质";
        if (id == 30216) return "省流音质";
        return "默认音质";
    }
}
