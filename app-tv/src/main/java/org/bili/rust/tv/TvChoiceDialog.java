package org.bili.rust.tv;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * TV-only remote-first choice dialog. The TV frontend must not reuse
 * the Go/HD touch sheets (BottomSheet swipe, ripple-only rows, focus
 * lost on re-render): every row here is D-Pad focusable with a
 * visible focus ring, initial focus lands on the checked row, and
 * selection never rebuilds the view tree under the focus.
 */
public final class TvChoiceDialog {
    public interface OnChoice { void onChoice(int which); }

    private TvChoiceDialog() {}

    public static void show(Context ctx, String title, String[] labels,
                            int checked, OnChoice onChoice) {
        showSections(ctx, title,
                new String[][]{labels}, new int[]{checked},
                (section, which) -> { if (onChoice != null) onChoice.onChoice(which); },
                true);
    }

    public interface OnSectionChoice { void onChoice(int section, int which); }

    /** Multi-section variant (清晰度 + 音质): stays open after a pick
     *  so both can be changed in one visit; focus is restored to the
     *  picked row instead of being dropped. */
    public static void showSections(Context ctx, String title, String[] sectionTitles,
                                    String[][] labels, int[] checked,
                                    OnSectionChoice onChoice) {
        showSectionsInternal(ctx, title, sectionTitles, labels, checked, onChoice, false);
    }

    private static void showSections(Context ctx, String title, String[][] labels,
                                     int[] checked, OnSectionChoice onChoice,
                                     boolean dismissOnChoice) {
        showSectionsInternal(ctx, title, null, labels, checked, onChoice, dismissOnChoice);
    }

    private static void showSectionsInternal(Context ctx, String title,
                                             String[] sectionTitles, String[][] labels,
                                             int[] checked, OnSectionChoice onChoice,
                                             boolean dismissOnChoice) {
        float d = ctx.getResources().getDisplayMetrics().density;
        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable card = new GradientDrawable();
        card.setColor(0xFF17181C);
        card.setCornerRadius(18 * d);
        card.setStroke(Math.max(1, (int) d), 0xFF33363C);
        root.setBackground(card);
        int pad = (int) (22 * d);
        root.setPadding(pad, pad, pad, pad);

        TextView titleView = new TextView(ctx);
        titleView.setText(title);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(19f);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(titleView);

        int maxH = (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.62f);
        ScrollView scroll = new ScrollView(ctx) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec,
                        View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST));
            }
        };
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(
                android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, (int) (10 * d), 0, 0);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        final TextView[][] rows = new TextView[labels.length][];
        final View[] initialFocus = new View[1];
        for (int s = 0; s < labels.length; s++) {
            if (sectionTitles != null && s < sectionTitles.length
                    && sectionTitles[s] != null) {
                TextView header = new TextView(ctx);
                header.setText(sectionTitles[s]);
                header.setTextColor(0xFF9AA0A6);
                header.setTextSize(13f);
                header.setPadding((int) (6 * d), (int) (12 * d), 0, (int) (6 * d));
                list.addView(header);
            }
            rows[s] = new TextView[labels[s].length];
            for (int i = 0; i < labels[s].length; i++) {
                final int section = s;
                final int which = i;
                TextView row = new TextView(ctx);
                row.setText(labels[s][i]);
                row.setTextSize(16f);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinHeight((int) (48 * d));
                row.setPadding((int) (18 * d), (int) (10 * d),
                        (int) (18 * d), (int) (10 * d));
                row.setFocusable(true);
                row.setClickable(true);
                row.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_tv_pill_focus);
                applyRowState(row, i == checked[s]);
                row.setOnClickListener(v -> {
                    checked[section] = which;
                    for (int j = 0; j < rows[section].length; j++) {
                        applyRowState(rows[section][j], j == which);
                    }
                    if (onChoice != null) onChoice.onChoice(section, which);
                    if (dismissOnChoice) dialog.dismiss();
                    else v.requestFocus();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = (int) (6 * d);
                list.addView(row, lp);
                rows[s][i] = row;
                if (initialFocus[0] == null && i == checked[s]) {
                    initialFocus[0] = row;
                }
            }
        }

        TextView close = new TextView(ctx);
        close.setText(dismissOnChoice ? "取消" : "完成");
        close.setTextColor(Color.WHITE);
        close.setTextSize(15f);
        close.setTypeface(null, android.graphics.Typeface.BOLD);
        close.setGravity(Gravity.CENTER);
        close.setMinHeight((int) (46 * d));
        close.setFocusable(true);
        close.setClickable(true);
        close.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_tv_pill_focus);
        close.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        cp.topMargin = (int) (12 * d);
        root.addView(close, cp);

        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    new ColorDrawable(Color.TRANSPARENT));
            int w = Math.min((int) (560 * d),
                    (int) (ctx.getResources().getDisplayMetrics().widthPixels * 0.72f));
            dialog.getWindow().setLayout(w,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
        View target = initialFocus[0] != null ? initialFocus[0]
                : (rows.length > 0 && rows[0].length > 0 ? rows[0][0] : close);
        target.post(target::requestFocus);
    }

    private static void applyRowState(TextView row, boolean active) {
        row.setSelected(active);
        int tvAcc = org.bili.rust.ui.ThemeHelper.paletteById(
                org.bili.rust.ui.UiPrefs.get(row.getContext()).getThemePalette()).accentColor;
        row.setTextColor(active ? tvAcc : 0xFFE7E9EB);
        row.setTypeface(null, android.graphics.Typeface.BOLD);
    }
}
