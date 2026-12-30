package org.bili.rust.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.bili.rust.bridge.BiliModels;

import java.util.List;

/**
 * Right-side slide-in drawer for Video Quality + Audio Track (Dolby Atmos / Hi-Res):
 * - Opens cleanly from the right edge so the center video remains visible.
 * - Selecting quality or audio updates immediately without closing, letting users
 *   switch both 4K and Dolby Atmos in one visit.
 */
public final class QualitySheetDialog {
    public interface OnSelectListener {
        void onQualitySelected(int qn, String desc);
        void onAudioSelected(int audioId, String desc);
    }

    public static final class Handle {
        private final Dialog dialog;
        private final int[] selQn;
        private final java.util.List<TextView> qnRows;
        private final java.util.List<Integer> qnIds;
        private final java.util.List<BiliModels.QualityOption> qnOpts;
        private final java.util.List<String> qnLabels;
        private final Runnable updateStates;
        private BiliModels.PlayStreamInfo currentStream;

        Handle(Dialog dialog, int[] selQn,
               java.util.List<TextView> qnRows,
               java.util.List<Integer> qnIds,
               java.util.List<BiliModels.QualityOption> qnOpts,
               java.util.List<String> qnLabels,
               BiliModels.PlayStreamInfo initialStream,
               Runnable updateStates) {
            this.dialog = dialog;
            this.selQn = selQn;
            this.qnRows = qnRows;
            this.qnIds = qnIds;
            this.qnOpts = qnOpts;
            this.qnLabels = qnLabels;
            this.currentStream = initialStream;
            this.updateStates = updateStates;
        }

        public boolean isShowing() {
            return dialog != null && dialog.isShowing();
        }

        public void syncState(int actualQn, BiliModels.PlayStreamInfo updatedStream) {
            if (!isShowing()) return;
            if (updatedStream != null) {
                this.currentStream = updatedStream;
            }
            this.selQn[0] = actualQn;
            for (int i = 0; i < qnLabels.size(); i++) {
                BiliModels.QualityOption opt = i < qnOpts.size() ? qnOpts.get(i) : null;
                if (opt != null) {
                    qnLabels.set(i, QualitySelectionLogic.formatMenuOptionLabel(opt, this.currentStream));
                }
            }
            updateStates.run();
        }
    }

    private QualitySheetDialog() {}

    public static void show(
            Context ctx,
            BiliModels.PlayStreamInfo stream,
            int currentQn,
            int currentAudioId,
            OnSelectListener listener) {
        showWithHandle(ctx, stream, currentQn, currentAudioId, null, listener);
    }

    public static void show(
            Context ctx,
            BiliModels.PlayStreamInfo stream,
            int currentQn,
            int currentAudioId,
            String hardwareBadge,
            OnSelectListener listener) {
        showWithHandle(ctx, stream, currentQn, currentAudioId, hardwareBadge, listener);
    }

    public static Handle showWithHandle(
            Context ctx,
            BiliModels.PlayStreamInfo stream,
            int currentQn,
            int currentAudioId,
            String hardwareBadge,
            OnSelectListener listener) {
        float d = ctx.getResources().getDisplayMetrics().density;
        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
        boolean landscape = screenW > screenH;
        int drawerW = landscape
                ? Math.min((int) (320 * d), Math.round(screenW * 0.44f))
                : Math.min((int) (300 * d), Math.round(screenW * 0.78f));
        int accent = ThemeHelper.paletteById(UiPrefs.get(ctx).getThemePalette()).accentColor;

        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xEE14161D);
        bg.setStroke((int) Math.max(1, d), 0x26FFFFFF);
        root.setBackground(bg);
        int padH = (int) (18 * d);
        int padV = (int) (20 * d);
        root.setPadding(padH, padV, padH, padV);

        // Header
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(ctx);
        title.setText("画质与音质");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(17f);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnClose = new TextView(ctx);
        btnClose.setText("×");
        btnClose.setTextColor(0xFFD4D4D8);
        btnClose.setTextSize(22f);
        btnClose.setGravity(Gravity.CENTER);
        btnClose.setPadding((int) (10 * d), (int) (2 * d), (int) (6 * d), (int) (2 * d));
        btnClose.setOnClickListener(v -> dialog.dismiss());
        header.addView(btnClose);
        root.addView(header);

        if (hardwareBadge != null && !hardwareBadge.isEmpty()) {
            TextView badge = new TextView(ctx);
            badge.setText("已激活：" + hardwareBadge);
            badge.setTextColor(accent);
            badge.setTextSize(11.5f);
            badge.setPadding(0, (int) (4 * d), 0, (int) (6 * d));
            root.addView(badge);
        }

        View div = new View(ctx);
        div.setBackgroundColor(0x22FFFFFF);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) Math.max(1, d * 0.7f));
        dLp.topMargin = (int) (6 * d);
        dLp.bottomMargin = (int) (6 * d);
        root.addView(div, dLp);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, (int) (4 * d), 0, (int) (12 * d));
        scroll.addView(list);

        final int[] selQn = {currentQn};
        final int[] selAudio = {currentAudioId};
        final java.util.List<android.widget.TextView> qnRows = new java.util.ArrayList<>();
        final java.util.List<Integer> qnIds = new java.util.ArrayList<>();
        final java.util.List<BiliModels.QualityOption> qnOpts = new java.util.ArrayList<>();
        final java.util.List<String> qnLabels = new java.util.ArrayList<>();
        final java.util.List<android.widget.TextView> audioRows = new java.util.ArrayList<>();
        final java.util.List<Integer> audioIds = new java.util.ArrayList<>();

        final Runnable updateStates = () -> {
            for (int i = 0; i < qnRows.size(); i++) {
                int q = qnIds.get(i);
                boolean active = (q == selQn[0]) || (stream != null && stream.quality == q && selQn[0] <= 0);
                applyOptionRowState(qnRows.get(i), qnLabels.get(i), active, accent, d);
            }
            for (int i = 0; i < audioRows.size(); i++) {
                int aId = audioIds.get(i);
                boolean active = (selAudio[0] > 0 && aId == selAudio[0]) || (selAudio[0] <= 0 && i == 0);
                applyOptionRowState(audioRows.get(i), (String) audioRows.get(i).getTag(), active, accent, d);
            }
        };

        addSectionHeader(list, ctx, "清晰度", d);
        if (stream != null && !stream.acceptQualities.isEmpty()) {
            for (BiliModels.QualityOption opt : stream.acceptQualities) {
                String baseDesc = (opt.desc != null && !opt.desc.isEmpty()) ? opt.desc : defaultQnDesc(opt.qn);
                String label = QualitySelectionLogic.formatMenuOptionLabel(opt, stream);
                boolean active = (opt.qn == selQn[0]) || (stream.quality == opt.qn && selQn[0] <= 0);
                TextView row = addOptionRow(ctx, list, label, active, accent, d, () -> {
                    if (selQn[0] == opt.qn) return;
                    selQn[0] = opt.qn;
                    updateStates.run();
                    if (listener != null) listener.onQualitySelected(opt.qn, baseDesc);
                });
                qnRows.add(row);
                qnIds.add(opt.qn);
                qnOpts.add(opt);
                qnLabels.add(label);
            }
        } else {
            int[] fallbackQns = {126, 125, 120, 116, 112, 80, 64, 32};
            for (int q : fallbackQns) {
                BiliModels.QualityOption opt = new BiliModels.QualityOption();
                opt.qn = q;
                opt.desc = defaultQnDesc(q);
                String label = QualitySelectionLogic.formatMenuOptionLabel(opt, stream);
                TextView row = addOptionRow(ctx, list, label, q == selQn[0], accent, d, () -> {
                    if (selQn[0] == q) return;
                    selQn[0] = q;
                    updateStates.run();
                    if (listener != null) listener.onQualitySelected(q, opt.desc);
                });
                qnRows.add(row);
                qnIds.add(q);
                qnOpts.add(opt);
                qnLabels.add(label);
            }
        }

        if (stream != null && !stream.dashAudios.isEmpty()) {
            addSectionHeader(list, ctx, "音质", d);
            List<BiliModels.DashTrack> audios = stream.dashAudios;
            for (int i = 0; i < audios.size(); i++) {
                BiliModels.DashTrack tr = audios.get(i);
                String aLabel = audioLabel(tr.id, tr.codecs);
                boolean active = (selAudio[0] > 0 && tr.id == selAudio[0]) || (selAudio[0] <= 0 && i == 0);
                TextView row = addOptionRow(ctx, list, aLabel, active, accent, d, () -> {
                    if (selAudio[0] == tr.id) return;
                    selAudio[0] = tr.id;
                    updateStates.run();
                    if (listener != null) listener.onAudioSelected(tr.id, aLabel);
                });
                row.setTag(aLabel);
                audioRows.add(row);
                audioIds.add(tr.id);
            }
        }
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        dialog.setContentView(root, new ViewGroup.LayoutParams(drawerW, ViewGroup.LayoutParams.MATCH_PARENT));
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.setGravity(Gravity.END);
            win.setLayout(drawerW, ViewGroup.LayoutParams.MATCH_PARENT);
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.32f);
        }
        MotionHelper.applyRightDrawerAnimation(dialog);
        dialog.show();
        list.post(() -> {
            for (int i = 0; i < list.getChildCount(); i++) {
                View c = list.getChildAt(i);
                if (c.isFocusable() && c.isSelected()) {
                    c.requestFocus();
                    return;
                }
            }
        });
        return new Handle(dialog, selQn, qnRows, qnIds, qnOpts, qnLabels, stream, updateStates);
    }

    private static void addSectionHeader(LinearLayout parent, Context ctx, String text, float d) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(0xFF9CA3AF);
        tv.setTextSize(12f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding((int) (4 * d), (int) (12 * d), 0, (int) (6 * d));
        parent.addView(tv);
    }

    private static TextView addOptionRow(Context ctx, LinearLayout parent, String text, boolean active,
                                         int accent, float d, Runnable onClick) {
        TextView tv = new TextView(ctx);
        tv.setTextSize(13.5f);
        tv.setMinHeight((int) (44 * d));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding((int) (14 * d), (int) (9 * d), (int) (14 * d), (int) (9 * d));
        tv.setFocusable(true);
        applyOptionRowState(tv, text, active, accent, d);
        tv.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = (int) (8 * d);
        parent.addView(tv, lp);
        return tv;
    }

    private static void applyOptionRowState(TextView tv, String text, boolean active, int accent, float d) {
        tv.setText(active ? ("✓  " + text) : ("     " + text));
        tv.setSelected(active);
        tv.setTextColor(active ? accent : 0xFFEAECEF);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(10 * d);
        int strokeW = (int) Math.max(1, d * 1.2f);
        if (active) {
            bg.setColor((accent & 0x00FFFFFF) | 0x26000000);
            bg.setStroke(strokeW, accent);
        } else {
            bg.setColor(0x18FFFFFF);
            bg.setStroke(strokeW, 0x18FFFFFF);
        }
        tv.setBackground(bg);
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
