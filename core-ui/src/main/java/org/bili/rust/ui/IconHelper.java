package org.bili.rust.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

/**
 * Single entry point for the ic_line_* vector icon family (24dp, 1.8 stroke,
 * round caps, white artwork). Every icon MUST be tinted here or via
 * android:tint in layout; never use emoji / text symbols as icons.
 * See docs/icon-inventory.md.
 */
public final class IconHelper {
    private IconHelper() {}

    public static int dp(Context ctx, float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    /** Tinted, sized copy of an ic_line_* drawable. */
    public static Drawable icon(Context ctx, int resId, int tintColor, float sizeDp) {
        Drawable d = ContextCompat.getDrawable(ctx, resId);
        if (d == null) return null;
        d = DrawableCompat.wrap(d.mutate());
        DrawableCompat.setTint(d, tintColor);
        int s = dp(ctx, sizeDp);
        d.setBounds(0, 0, s, s);
        return d;
    }

    public static ImageView iconView(Context ctx, int resId, int tintColor, float sizeDp) {
        ImageView iv = new ImageView(ctx);
        iv.setImageDrawable(icon(ctx, resId, tintColor, sizeDp));
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp)));
        return iv;
    }

    /** Tappable icon with padding touch area (back / close / more). */
    public static ImageView iconButton(Context ctx, int resId, int tintColor,
                                       float sizeDp, float padDp, String desc) {
        ImageView iv = iconView(ctx, resId, tintColor, sizeDp);
        int pad = dp(ctx, padDp);
        iv.setPadding(pad, pad, pad, pad);
        iv.setLayoutParams(new LinearLayout.LayoutParams(
                dp(ctx, sizeDp + padDp * 2), dp(ctx, sizeDp + padDp * 2)));
        iv.setClickable(true);
        iv.setFocusable(true);
        iv.setContentDescription(desc);
        android.util.TypedValue tv = new android.util.TypedValue();
        ctx.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, tv, true);
        iv.setBackgroundResource(tv.resourceId);
        return iv;
    }

    /** Compound start icon; keeps any existing end drawable. */
    public static void compoundStart(TextView tv, int resId, int tintColor, float sizeDp) {
        Drawable[] cur = tv.getCompoundDrawablesRelative();
        tv.setCompoundDrawablesRelative(
                icon(tv.getContext(), resId, tintColor, sizeDp), cur[1], cur[2], cur[3]);
        tv.setCompoundDrawablePadding(dp(tv.getContext(), 6));
    }

    /** Compound end icon (e.g. chevron after 更多 / 展开全部). */
    public static void compoundEnd(TextView tv, int resId, int tintColor, float sizeDp) {
        Drawable[] cur = tv.getCompoundDrawablesRelative();
        tv.setCompoundDrawablesRelative(
                cur[0], cur[1], icon(tv.getContext(), resId, tintColor, sizeDp), cur[3]);
        tv.setCompoundDrawablePadding(dp(tv.getContext(), 4));
    }

    public static void clearCompound(TextView tv) {
        tv.setCompoundDrawablesRelative(null, null, null, null);
    }

    /**
     * Inline icon+text for stat lines (play/danmaku/like counts).
     * Parts alternate: Integer = drawable res id, String = literal text.
     */
    public static CharSequence inline(Context ctx, int tintColor, float sizeDp, Object... parts) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (Object part : parts) {
            if (part instanceof Integer) {
                int start = sb.length();
                sb.append("￼");
                Drawable d = icon(ctx, (Integer) part, tintColor, sizeDp);
                if (d != null) {
                    sb.setSpan(new CenteredImageSpan(d),
                            start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            } else if (part != null) {
                sb.append(part.toString());
            }
        }
        return sb;
    }

    /**
     * ImageSpan centred on the text line. ALIGN_BASELINE puts the icon's
     * bottom on the baseline, so stat icons floated above the digits and
     * every cover overlay looked skewed; this centres icon and text.
     */
    private static final class CenteredImageSpan extends ImageSpan {
        CenteredImageSpan(Drawable d) {
            super(d, ALIGN_BASELINE);
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end,
                           Paint.FontMetricsInt fm) {
            Drawable d = getDrawable();
            if (fm != null) {
                Paint.FontMetricsInt pfm = paint.getFontMetricsInt();
                fm.ascent = pfm.ascent;
                fm.descent = pfm.descent;
                fm.top = pfm.top;
                fm.bottom = pfm.bottom;
            }
            return d.getBounds().width();
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end,
                         float x, int top, int y, int bottom, Paint paint) {
            Drawable d = getDrawable();
            Paint.FontMetricsInt fm = paint.getFontMetricsInt();
            int textCenter = y + (fm.ascent + fm.descent) / 2;
            int iconHeight = d.getBounds().height();
            canvas.save();
            canvas.translate(x, textCenter - iconHeight / 2f);
            d.draw(canvas);
            canvas.restore();
        }
    }

    /**
     * Canonical full-bleed menu row (mine menu / sheets): 56dp, 24dp icon,
     * 15sp label, 18dp chevron, no capsule or box. Caller adds divider.
     */
    public static LinearLayout menuRow(Context ctx, int iconRes, String label,
                                       boolean danger, boolean chevron,
                                       View.OnClickListener click) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(ctx, 56));
        row.setPadding(dp(ctx, 16), 0, dp(ctx, 16), 0);
        android.util.TypedValue tv = new android.util.TypedValue();
        ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);
        int labelColor = danger
                ? ContextCompat.getColor(ctx, R.color.bili_danger)
                : ThemeHelper.textPrimary(ctx);
        int iconColor = danger ? labelColor : ThemeHelper.textSecondary(ctx);
        if (iconRes != 0) row.addView(iconView(ctx, iconRes, iconColor, 24));
        TextView tvLabel = new TextView(ctx);
        tvLabel.setText(label);
        tvLabel.setTextSize(15f);
        tvLabel.setTextColor(labelColor);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginStart(dp(ctx, iconRes != 0 ? 14 : 0));
        row.addView(tvLabel, lp);
        if (chevron) {
            row.addView(iconView(ctx, R.drawable.ic_line_chevron_right,
                    ContextCompat.getColor(ctx, R.color.cinema_text_tertiary), 18));
        }
        if (click != null) {
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(click);
        }
        return row;
    }

    /** 1dp full-bleed divider matching Bili.MenuDivider. */
    public static View divider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(ContextCompat.getColor(ctx, R.color.cinema_divider));
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1))));
        return v;
    }
}
