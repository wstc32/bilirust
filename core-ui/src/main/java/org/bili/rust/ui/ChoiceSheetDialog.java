package org.bili.rust.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * Unified single-choice sheet on the M3 standard BottomSheetDialog
 * (brand shape/surface from ThemeOverlay.Bili.BottomSheet): title,
 * brand-pink selected row with check, cancel at bottom. Rows are
 * focusable so D-Pad/TV navigation keeps working. API unchanged from the
 * former hand-rolled Dialog version.
 */
public final class ChoiceSheetDialog {
    public interface OnPick { void onPick(int which); }

    public static void show(Context ctx, String title, String[] labels, int checked, OnPick cb) {
        BottomSheetDialog dialog = new BottomSheetDialog(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Math.round(20 * d), Math.round(18 * d),
                Math.round(20 * d), Math.round(12 * d));

        TextView titleView = new TextView(ctx);
        titleView.setText(title);
        titleView.setTextSize(17f);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        titleView.setTextColor(ThemeHelper.textPrimary(ctx));
        root.addView(titleView);

        View spacer = new View(ctx);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(1, Math.round(10 * d)));
        root.addView(spacer);

        for (int i = 0; i < labels.length; i++) {
            final int which = i;
            boolean selected = i == checked;
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Math.round(14 * d), 0, Math.round(14 * d), 0);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.round(52 * d)));
            if (selected) {
                android.graphics.drawable.GradientDrawable rowBg =
                        new android.graphics.drawable.GradientDrawable();
                rowBg.setCornerRadius(14 * d);
                rowBg.setColor(ThemeHelper.brandPinkSoft(ctx));
                row.setBackground(rowBg);
            }
            row.setClickable(true);
            row.setFocusable(true);
            MotionHelper.addRipple(row);

            ImageView radio = IconHelper.iconView(ctx,
                    selected ? R.drawable.ic_line_check : R.drawable.ic_line_live_dot,
                    selected ? ThemeHelper.brandPink(ctx) : ThemeHelper.textTertiary(ctx),
                    selected ? 20 : 10);
            row.addView(radio);

            TextView label = new TextView(ctx);
            label.setText(labels[i]);
            label.setTextSize(ctx.getResources().getDisplayMetrics().widthPixels
                    / ctx.getResources().getDisplayMetrics().density < 360f ? 14f : 15f);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setTextColor(selected ? ThemeHelper.brandPink(ctx)
                    : ThemeHelper.textPrimary(ctx));
            if (selected) label.setTypeface(null, android.graphics.Typeface.BOLD);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMarginStart(Math.round(12 * d));
            label.setLayoutParams(lp);
            row.addView(label);

            row.setOnClickListener(v -> { dialog.dismiss(); cb.onPick(which); });
            root.addView(row);
            if (selected) row.post(row::requestFocus);
        }

        TextView cancel = new TextView(ctx);
        cancel.setText("取消");
        cancel.setTextSize(15f);
        cancel.setGravity(Gravity.CENTER);
        cancel.setTextColor(ThemeHelper.textSecondary(ctx));
        cancel.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(50 * d)));
        cancel.setClickable(true);
        cancel.setFocusable(true);
        cancel.setOnClickListener(v -> dialog.dismiss());
        root.addView(cancel);

        dialog.setContentView(root);
        WideLayoutHelper.configureBottomSheetForWide(dialog, ctx, LandscapeLayoutLogic.DIALOG_STANDARD_MAX_DP);
        MotionHelper.applySheetAnimation(dialog);
        dialog.show();
    }
}
