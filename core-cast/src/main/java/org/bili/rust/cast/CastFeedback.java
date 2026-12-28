package org.bili.rust.cast;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.View;
import android.widget.Toast;

import com.google.android.material.snackbar.Snackbar;

/**
 * M3 Snackbar feedback for the cast module (which does not depend on
 * core-ui, so it cannot reuse M3Feedback). Same contract: Snackbar when an
 * Activity is reachable, Toast only for non-Activity contexts.
 */
final class CastFeedback {
    private CastFeedback() {}

    static final class Handle {
        private final Snackbar snackbar;
        private final Toast toast;
        Handle(Snackbar s, Toast t) { snackbar = s; toast = t; }
        void show() {
            if (snackbar != null) snackbar.show();
            else if (toast != null) toast.show();
        }
    }

    static Handle snackbar(Context ctx, CharSequence text, int duration) {
        Context c = ctx;
        while (c instanceof ContextWrapper && !(c instanceof Activity)) {
            c = ((ContextWrapper) c).getBaseContext();
        }
        if (c instanceof Activity && !((Activity) c).isFinishing()) {
            View content = ((Activity) c).findViewById(android.R.id.content);
            if (content != null) {
                int d = duration == Toast.LENGTH_LONG
                        ? Snackbar.LENGTH_LONG : Snackbar.LENGTH_SHORT;
                return new Handle(Snackbar.make(content, text, d), null);
            }
        }
        return new Handle(null, Toast.makeText(ctx, text, duration));
    }
}
