package org.bili.rust.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Unified single-choice sheet: rounded card, title hierarchy, brand-pink
 *  selected state with check, cancel at bottom. Replaces raw AlertDialog
 *  lists so every picker/menu shares one visual language. */
public final class ChoiceSheetDialog {
    public interface OnPick { void onPick(int which); }

    public static void show(Context ctx, String title, String[] labels, int checked, OnPick cb) {
        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ThemeHelper.surface(ctx));
        bg.setCornerRadius(20 * d);
        root.setBackground(bg);
        root.setPadding(Math.round(20 * d), Math.round(18 * d), Math.round(20 * d), Math.round(12 * d));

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
            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setCornerRadius(14 * d);
            rowBg.setColor(selected ? ThemeHelper.brandPinkSoft(ctx) : Color.TRANSPARENT);
            row.setBackground(rowBg);
            row.setClickable(true);
            MotionHelper.addRipple(row);

            TextView radio = new TextView(ctx);
            radio.setText(selected ? "●" : "○");
            radio.setTextSize(15f);
            radio.setTextColor(selected ? ThemeHelper.brandPink(ctx) : ThemeHelper.textTertiary(ctx));
            row.addView(radio);

            TextView label = new TextView(ctx);
            label.setText(labels[i]);
            label.setTextSize(ctx.getResources().getDisplayMetrics().widthPixels
                    / ctx.getResources().getDisplayMetrics().density < 360f ? 14f : 15f);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setTextColor(selected ? ThemeHelper.brandPink(ctx) : ThemeHelper.textPrimary(ctx));
            if (selected) label.setTypeface(null, android.graphics.Typeface.BOLD);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMarginStart(Math.round(12 * d));
            label.setLayoutParams(lp);
            row.addView(label);

            if (selected) {
                android.widget.ImageView check = IconHelper.iconView(
                        ctx, R.drawable.ic_line_check, ThemeHelper.brandPink(ctx), 20);
                row.addView(check);
            }
            row.setOnClickListener(v -> { dialog.dismiss(); cb.onPick(which); });
            root.addView(row);
        }

        TextView cancel = new TextView(ctx);
        cancel.setText("取消");
        cancel.setTextSize(15f);
        cancel.setGravity(Gravity.CENTER);
        cancel.setTextColor(ThemeHelper.textSecondary(ctx));
        cancel.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(50 * d)));
        cancel.setClickable(true);
        cancel.setOnClickListener(v -> dialog.dismiss());
        root.addView(cancel);

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setLayout((int) (ctx.getResources().getDisplayMetrics().widthPixels * 0.88f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            if (MotionHelper.enabled(ctx)) {
                w.setWindowAnimations(R.style.BiliSheetAnimation);
            }
        }
        dialog.show();
    }
}
