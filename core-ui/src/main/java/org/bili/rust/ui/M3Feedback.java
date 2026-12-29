package org.bili.rust.ui;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.snackbar.Snackbar;

/**
 * M3 standard feedback: Snackbar anchored to the current Activity content.
 * Call sites keep the Toast-shaped chain ({@code M3Feedback.snackbar(ctx,
 * msg, Toast.LENGTH_SHORT).show()}) so the 298 former Toast sites migrated
 * mechanically; the rendering is a real Snackbar whenever an Activity is
 * reachable. Contexts with no Activity (background/service) cannot host a
 * Snackbar and fall back to Toast - that is the only remaining Toast path.
 */
public final class M3Feedback {
    private M3Feedback() {}

    public static final class Handle {
        private final Snackbar snackbar;
        private final Toast toast;
        Handle(Snackbar s, Toast t) { snackbar = s; toast = t; }
        public void show() {
            if (snackbar != null) snackbar.show();
            else if (toast != null) toast.show();
        }
    }

    public static Handle snackbar(Context ctx, CharSequence text, int duration) {
        Activity act = unwrap(ctx);
        if (act != null && !act.isFinishing()) {
            View content = act.findViewById(android.R.id.content);
            if (content != null) {
                int d = duration == Toast.LENGTH_LONG
                        ? Snackbar.LENGTH_LONG : Snackbar.LENGTH_SHORT;
                Snackbar sb = Snackbar.make(content, text, d);
                BottomNavigationView bottomNav = findVisibleBottomNav(content);
                if (bottomNav != null) {
                    sb.setAnchorView(bottomNav);
                }
                return new Handle(sb, null);
            }
        }
        return new Handle(null, Toast.makeText(ctx, text, duration));
    }

    private static BottomNavigationView findVisibleBottomNav(View view) {
        if (view == null || view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof BottomNavigationView) return (BottomNavigationView) view;
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                BottomNavigationView found = findVisibleBottomNav(vg.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    static Activity unwrap(Context ctx) {
        Context c = ctx;
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) return (Activity) c;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return c instanceof Activity ? (Activity) c : null;
    }
}
