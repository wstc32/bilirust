package org.bili.rust.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputLayout;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shared subtitle track picker, style dialog, and auto-selection helper across Go/HD/TV.
 */
public final class SubtitleSheetHelper {
    public interface OnTrackSelected {
        void onSelectOff();
        void onSelectTrack(BiliModels.SubtitleTrack track);
        void onImportCues(List<BiliModels.SubtitleCue> cues, String label);
    }

    private SubtitleSheetHelper() {}

    public static String formatTrackLabel(BiliModels.SubtitleTrack t) {
        if (t == null) return "未知字幕";
        String base = (t.lanDoc != null && !t.lanDoc.isEmpty()) ? t.lanDoc : t.lan;
        StringBuilder sb = new StringBuilder(base);
        if (t.isConvertedZhCn) {
            sb.append(" [简中转换]");
        } else {
            if (t.isAi) sb.append(" [AI]");
            if (t.isTranslation) sb.append(" [翻译]");
        }
        return sb.toString();
    }

    public static BiliModels.SubtitleTrack pickAutoTrack(BiliModels.SubtitleListResponse resp, UiPrefs prefs) {
        if (resp == null || resp.tracks.isEmpty()) return null;
        if (!prefs.isAutoSelectAiSubtitleEnabled() && !prefs.isAutoGenerateSubtitleEnabled()) {
            return null;
        }
        // 1. Prefer official Simplified Chinese CC track
        for (BiliModels.SubtitleTrack t : resp.tracks) {
            String l = t.lan != null ? t.lan.toLowerCase(Locale.ROOT) : "";
            if (!t.isAi && !t.isConvertedZhCn && (l.equals("zh-cn") || l.equals("zh-hans"))) {
                return t;
            }
        }
        // 2. Prefer converted Simplified Chinese track when auto_generate_subtitle is enabled
        if (prefs.isAutoGenerateSubtitleEnabled()) {
            for (BiliModels.SubtitleTrack t : resp.tracks) {
                if (t.isConvertedZhCn) return t;
            }
        }
        // 3. Prefer official AI Chinese track
        for (BiliModels.SubtitleTrack t : resp.tracks) {
            String l = t.lan != null ? t.lan.toLowerCase(Locale.ROOT) : "";
            if (l.startsWith("ai-zh") || (t.isAi && l.contains("zh"))) {
                return t;
            }
        }
        // 4. Fallback to any AI / zh track
        for (BiliModels.SubtitleTrack t : resp.tracks) {
            String l = t.lan != null ? t.lan.toLowerCase(Locale.ROOT) : "";
            if (l.startsWith("zh") || t.isAi) return t;
        }
        return resp.tracks.get(0);
    }

    public static void showTrackDialog(Context ctx,
                                       BiliModels.SubtitleListResponse resp,
                                       String activeLan,
                                       List<BiliModels.SubtitleCue> activeCues,
                                       String videoTitle,
                                       UiPrefs prefs,
                                       BiliRepository repo,
                                       boolean isTv,
                                       OnTrackSelected cb) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        boolean hasTracks = resp != null && !resp.tracks.isEmpty();
        boolean needLogin = resp != null && resp.needLoginSubtitle;

        labels.add(("".equals(activeLan) || activeLan == null ? "✓ " : "") + "关闭字幕");
        actions.add(() -> {
            if (cb != null) cb.onSelectOff();
        });

        if (hasTracks) {
            for (BiliModels.SubtitleTrack t : resp.tracks) {
                boolean selected = t.lan != null && t.lan.equals(activeLan);
                labels.add((selected ? "✓ " : "") + formatTrackLabel(t));
                actions.add(() -> {
                    if (cb != null) cb.onSelectTrack(t);
                });
            }
        } else {
            String emptyMsg = needLogin
                    ? "该视频有字幕，请登录后查看"
                    : "该视频无字幕";
            labels.add(emptyMsg);
            actions.add(() -> M3Feedback.snackbar(ctx, emptyMsg, Toast.LENGTH_SHORT).show());
        }

        if (prefs.isSubtitleImportSaveEnabled()) {
            if (activeCues != null && !activeCues.isEmpty()) {
                labels.add("保存当前字幕 (.srt)");
                actions.add(() -> {
                    String srt = MediaExportHelper.formatSrtFromCues(activeCues);
                    MediaExportHelper.saveSubtitleTextToDownloads(ctx, videoTitle, srt);
                });
            }
            labels.add("导入字幕（粘贴 BCC JSON / SRT）");
            actions.add(() -> showImportSubtitleDialog(ctx, repo, cb));
        }

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("选择字幕轨")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    if (which >= 0 && which < actions.size()) actions.get(which).run();
                })
                .setNeutralButton("字幕样式", (d, w) -> showStyleDialog(ctx, prefs, isTv, null))
                .setNegativeButton("关闭", null)
                .show();
    }

    private static void showImportSubtitleDialog(Context ctx, BiliRepository repo, OnTrackSelected cb) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (12 * d), (int) (20 * d), (int) (4 * d));
        EditText et = M3Inputs.editText(ctx);
        et.setMinLines(4);
        et.setMaxLines(10);
        TextInputLayout til = M3Inputs.wrap(ctx, et, "粘贴 BCC JSON 或 SRT 字幕全文");
        box.addView(til, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("导入本地字幕")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("解析并加载", (dlg, w) -> {
                    String raw = et.getText().toString();
                    repo.parseSubtitleContent(raw, false, new BiliRepository.Callback<List<BiliModels.SubtitleCue>>() {
                        @Override
                        public void onSuccess(List<BiliModels.SubtitleCue> cues) {
                            if (cues == null || cues.isEmpty()) {
                                M3Feedback.snackbar(ctx, "字幕为空，未加载", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            if (cb != null) cb.onImportCues(cues, "本地导入");
                            M3Feedback.snackbar(ctx, "已加载 " + cues.size() + " 条字幕", Toast.LENGTH_SHORT).show();
                        }

                        @Override
                        public void onError(String message) {
                            M3Feedback.snackbar(ctx, "字幕解析失败：" + message, Toast.LENGTH_LONG).show();
                        }
                    });
                })
                .show();
    }

    public static void showStyleDialog(Context ctx, UiPrefs prefs, boolean isTv, Runnable onApplied) {
        float d = ctx.getResources().getDisplayMetrics().density;
        ScrollView sv = new ScrollView(ctx);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (12 * d), (int) (20 * d), (int) (12 * d));
        sv.addView(box);

        // Font size slider
        TextView tvSize = new TextView(ctx);
        tvSize.setText("字号：" + prefs.getSubtitleFontSizeSp() + " sp");
        box.addView(tvSize);
        Slider slSize = new Slider(ctx);
        slSize.setValueFrom(12f);
        slSize.setValueTo(36f);
        slSize.setStepSize(1f);
        slSize.setValue(prefs.getSubtitleFontSizeSp());
        slSize.addOnChangeListener((s, v, fromUser) -> tvSize.setText("字号：" + Math.round(v) + " sp"));
        box.addView(slSize);

        // Stroke width slider
        TextView tvStroke = new TextView(ctx);
        tvStroke.setText(String.format(Locale.US, "描边宽度：%.1f dp", prefs.getSubtitleStrokeWidthDp()));
        tvStroke.setPadding(0, (int) (10 * d), 0, 0);
        box.addView(tvStroke);
        Slider slStroke = new Slider(ctx);
        slStroke.setValueFrom(0f);
        slStroke.setValueTo(6f);
        slStroke.setStepSize(0.5f);
        slStroke.setValue(prefs.getSubtitleStrokeWidthDp());
        slStroke.addOnChangeListener((s, v, fromUser) ->
                tvStroke.setText(String.format(Locale.US, "描边宽度：%.1f dp", v)));
        box.addView(slStroke);

        // Bottom offset slider
        TextView tvPos = new TextView(ctx);
        tvPos.setText("底部位置偏移：" + prefs.getSubtitleBottomOffsetPercent() + "%");
        tvPos.setPadding(0, (int) (10 * d), 0, 0);
        box.addView(tvPos);
        Slider slPos = new Slider(ctx);
        slPos.setValueFrom(4f);
        slPos.setValueTo(40f);
        slPos.setStepSize(1f);
        slPos.setValue(prefs.getSubtitleBottomOffsetPercent());
        slPos.addOnChangeListener((s, v, fromUser) -> tvPos.setText("底部位置偏移：" + Math.round(v) + "%"));
        box.addView(slPos);

        // Text color picker button
        final int[] colorVals = {0xFFFFFFFF, 0xFFFFEB3B, 0xFF4DD0E1, 0xFFFB7299, 0xFF81C784};
        final String[] colorNames = {"纯白", "亮黄", "青蓝", "粉红", "柔绿"};
        final int[] selectedTextColor = {prefs.getSubtitleTextColor()};
        TextView tvColor = new TextView(ctx);
        tvColor.setText("字体颜色：" + findColorName(colorVals, colorNames, selectedTextColor[0]));
        tvColor.setPadding(0, (int) (12 * d), 0, (int) (8 * d));
        tvColor.setFocusable(isTv);
        tvColor.setOnClickListener(v -> new MaterialAlertDialogBuilder(ctx)
                .setTitle("字体颜色")
                .setItems(colorNames, (dlg, idx) -> {
                    selectedTextColor[0] = colorVals[idx];
                    tvColor.setText("字体颜色：" + colorNames[idx]);
                }).show());
        box.addView(tvColor);

        // Stroke color picker
        final int[] strokeVals = {0xFF000000, 0xFF1A237E, 0xFF4A148C, 0xFFFFFFFF};
        final String[] strokeNames = {"纯黑", "深蓝", "深紫", "纯白"};
        final int[] selectedStrokeColor = {prefs.getSubtitleStrokeColor()};
        TextView tvStrokeColor = new TextView(ctx);
        tvStrokeColor.setText("描边颜色：" + findColorName(strokeVals, strokeNames, selectedStrokeColor[0]));
        tvStrokeColor.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
        tvStrokeColor.setFocusable(isTv);
        tvStrokeColor.setOnClickListener(v -> new MaterialAlertDialogBuilder(ctx)
                .setTitle("描边颜色")
                .setItems(strokeNames, (dlg, idx) -> {
                    selectedStrokeColor[0] = strokeVals[idx];
                    tvStrokeColor.setText("描边颜色：" + strokeNames[idx]);
                }).show());
        box.addView(tvStrokeColor);

        // Remove background switch
        LinearLayout bgRow = new LinearLayout(ctx);
        bgRow.setOrientation(LinearLayout.HORIZONTAL);
        bgRow.setGravity(Gravity.CENTER_VERTICAL);
        bgRow.setPadding(0, (int) (8 * d), 0, (int) (4 * d));
        TextView bgLabel = new TextView(ctx);
        bgLabel.setText("移除半透明底色");
        bgRow.addView(bgLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        MaterialSwitch swRemoveBg = new MaterialSwitch(ctx);
        swRemoveBg.setChecked(prefs.isSubtitleRemoveBg());
        bgRow.addView(swRemoveBg);
        box.addView(bgRow);

        // Bold switch
        LinearLayout boldRow = new LinearLayout(ctx);
        boldRow.setOrientation(LinearLayout.HORIZONTAL);
        boldRow.setGravity(Gravity.CENTER_VERTICAL);
        boldRow.setPadding(0, (int) (4 * d), 0, (int) (4 * d));
        TextView boldLabel = new TextView(ctx);
        boldLabel.setText("字幕文字加粗");
        boldRow.addView(boldLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        MaterialSwitch swBold = new MaterialSwitch(ctx);
        swBold.setChecked(prefs.isSubtitleBold());
        boldRow.addView(swBold);
        box.addView(boldRow);

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("字幕样式设置")
                .setView(sv)
                .setNegativeButton("取消", null)
                .setPositiveButton("应用", (dlg, w) -> {
                    prefs.setSubtitleFontSizeSp(Math.round(slSize.getValue()));
                    prefs.setSubtitleStrokeWidthDp(slStroke.getValue());
                    prefs.setSubtitleBottomOffsetPercent(Math.round(slPos.getValue()));
                    prefs.setSubtitleTextColor(selectedTextColor[0]);
                    prefs.setSubtitleStrokeColor(selectedStrokeColor[0]);
                    prefs.setSubtitleRemoveBg(swRemoveBg.isChecked());
                    prefs.setSubtitleBold(swBold.isChecked());
                    if (onApplied != null) onApplied.run();
                    M3Feedback.snackbar(ctx, "字幕样式已更新", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private static String findColorName(int[] vals, String[] names, int target) {
        for (int i = 0; i < vals.length; i++) {
            if (vals[i] == target) return names[i];
        }
        return String.format(Locale.US, "#%06X", target & 0xFFFFFF);
    }
}
