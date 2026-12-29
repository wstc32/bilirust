package org.bili.rust.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.View;
import android.widget.HorizontalScrollView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

/**
 * M3 standard single-choice pills: ChipGroup + checkable filter Chips on
 * brand tokens (selected = brand-pink container + check, unselected =
 * surface pill). Replaces hand-rolled TextView pills with bg_chip_* /
 * bg_ghost_pill backgrounds wherever the pills are a choice set.
 * Action pills that are not a choice (like/coin/fav, follow) stay buttons.
 */
public final class M3Chips {
    private M3Chips() {}

    public interface OnPick { void onPick(int index); }

    /** Horizontally scrollable single-selection chip row. */
    public static HorizontalScrollView choiceRow(Context ctx, String[] labels,
                                                 int checked, OnPick cb) {
        ChipGroup group = choiceGroup(ctx, labels, checked, cb);
        HorizontalScrollView scroll = new HorizontalScrollView(ctx);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(group);
        return scroll;
    }

    public static ChipGroup choiceGroup(Context ctx, String[] labels,
                                        int checked, OnPick cb) {
        return choiceGroupInternal(ctx, labels, checked, false, cb);
    }

    /** Width-invariant choice chip group (no check icon toggle, constant text weight). */
    public static ChipGroup choiceGroupStable(Context ctx, String[] labels,
                                              int checked, OnPick cb) {
        return choiceGroupInternal(ctx, labels, checked, false, cb);
    }

    private static ChipGroup choiceGroupInternal(Context ctx, String[] labels,
                                                 int checked, boolean showCheckIcon, OnPick cb) {
        ChipGroup group = new ChipGroup(ctx);
        group.setSingleSelection(true);
        group.setSelectionRequired(true);
        group.setChipSpacingHorizontal(IconHelper.dp(ctx, 8));
        for (int i = 0; i < labels.length; i++) {
            group.addView(chip(ctx, labels[i], i == checked, showCheckIcon));
        }
        group.setOnCheckedStateChangeListener((g, ids) -> {
            if (ids.isEmpty()) return;
            int idx = g.indexOfChild(g.findViewById(ids.get(0)));
            if (idx >= 0 && cb != null) cb.onPick(idx);
        });
        return group;
    }

    public static Chip chip(Context ctx, String label, boolean checked) {
        return chip(ctx, label, checked, true);
    }

    public static Chip chip(Context ctx, String label, boolean checked, boolean showCheckIcon) {
        Chip chip = new Chip(ctx);
        chip.setText(label);
        chip.setCheckable(true);
        chip.setChecked(checked);
        chip.setCheckedIconVisible(showCheckIcon);
        int accent = ThemeHelper.brandPink(ctx);
        if (showCheckIcon) {
            chip.setCheckedIconResource(R.drawable.ic_line_check);
            chip.setCheckedIconTint(ColorStateList.valueOf(ThemeHelper.contrastOnColor(accent)));
        } else {
            chip.setTextAppearance(R.style.TextAppearance_Bili_LabelLarge);
        }
        chip.setChipIconVisible(false);
        int[][] states = {{android.R.attr.state_checked}, {}};
        chip.setChipBackgroundColor(new ColorStateList(states, new int[]{
                accent,
                androidx.core.content.ContextCompat.getColor(ctx, R.color.cinema_pill_bg)}));
        chip.setTextColor(new ColorStateList(states, new int[]{
                ThemeHelper.contrastOnColor(accent), ThemeHelper.textPrimary(ctx)}));
        chip.setChipStrokeColor(new ColorStateList(states, new int[]{
                accent,
                androidx.core.content.ContextCompat.getColor(ctx, R.color.cinema_pill_border)}));
        chip.setChipStrokeWidth(IconHelper.dp(ctx, 1));
        chip.setMinHeight(IconHelper.dp(ctx, 40));
        chip.setFocusable(true);
        return chip;
    }

    /** Update selection without firing the pick callback. */
    public static void select(ChipGroup group, int index) {
        if (group == null || index < 0 || index >= group.getChildCount()) return;
        View child = group.getChildAt(index);
        if (child instanceof Chip) {
            ChipGroup.OnCheckedStateChangeListener none = null;
            group.setOnCheckedStateChangeListener(none);
            ((Chip) child).setChecked(true);
        }
    }
}
