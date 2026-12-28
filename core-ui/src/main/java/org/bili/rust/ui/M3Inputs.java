package org.bili.rust.ui;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/**
 * M3 standard text input: TextInputLayout (outlined, brand rounded shape
 * from Widget.Bili.TextInput) wrapping a TextInputEditText. The hint moves
 * to the layout as the floating label; callers keep using the EditText
 * reference for text/IME options.
 *
 * Composer-style inputs (comment / private-chat / search pill bars) are
 * wrapped with the filled, label-less variant so the bar height and pill
 * look do not jump: same component, boxBackgroundMode=filled, no label.
 */
public final class M3Inputs {
    private M3Inputs() {}

    public static TextInputEditText editText(Context ctx) {
        return new TextInputEditText(ctx);
    }

    /** Outlined box with floating label (forms, dialogs). */
    public static TextInputLayout wrap(Context ctx, EditText edit, String label) {
        TextInputLayout layout = new TextInputLayout(ctx, null,
                com.google.android.material.R.attr.textInputOutlinedStyle);
        layout.setHint(label);
        layout.setBoxCornerRadii(IconHelper.dp(ctx, 12), IconHelper.dp(ctx, 12),
                IconHelper.dp(ctx, 12), IconHelper.dp(ctx, 12));
        edit.setBackground(null);
        layout.addView(edit, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return layout;
    }

    /** Label-less, transparent variant inside an existing composite pill
     *  (search bar with icon + clear button): component without double bg. */
    public static TextInputLayout wrapTransparent(Context ctx, EditText edit) {
        TextInputLayout layout = wrapComposer(ctx, edit);
        layout.setBoxBackgroundColor(android.graphics.Color.TRANSPARENT);
        return layout;
    }

    /** Filled, label-less variant for composer/search pill bars. */
    public static TextInputLayout wrapComposer(Context ctx, EditText edit) {
        TextInputLayout layout = new TextInputLayout(ctx, null,
                com.google.android.material.R.attr.textInputFilledStyle);
        layout.setHintEnabled(false);
        layout.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_FILLED);
        layout.setBoxBackgroundColor(
                androidx.core.content.ContextCompat.getColor(ctx, R.color.cinema_pill_bg));
        layout.setBoxCornerRadii(IconHelper.dp(ctx, 999), IconHelper.dp(ctx, 999),
                IconHelper.dp(ctx, 999), IconHelper.dp(ctx, 999));
        layout.setBoxStrokeWidth(0);
        layout.setBoxStrokeWidthFocused(0);
        edit.setBackground(null);
        layout.addView(edit, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return layout;
    }
}
