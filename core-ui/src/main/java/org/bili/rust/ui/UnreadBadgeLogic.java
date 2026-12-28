package org.bili.rust.ui;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Message badge read-state, identical on Go/HD/TV.
 *
 * Server unread totals include categories the user may never open
 * (private chat, sys, coin...) and mark-read lags, so the raw total
 * kept resurrecting 99+ after leaving the message center. Rule:
 * entering the message center records the current total as the
 * seen baseline; the badge then shows only the increase since
 * then. A new message raises the total above the baseline and the
 * badge reappears with the new count; if the server total drops
 * (real mark-read), the baseline follows it down.
 */
public final class UnreadBadgeLogic {
    private static final String PREF = "msg_center";
    private static final String KEY_BASELINE = "unread_seen_baseline";
    private static final String KEY_MID = "unread_seen_mid";

    private UnreadBadgeLogic() {}

    /** Pure rule, unit-tested. Returns {displayCount, newBaseline}. */
    public static long[] display(long total, long baseline) {
        if (total <= 0) return new long[]{0, 0};
        if (baseline < 0) baseline = 0;
        if (total < baseline) return new long[]{0, total};
        return new long[]{total - baseline, baseline};
    }

    public static long displayCount(Context ctx, long mid, long total) {
        SharedPreferences sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        long baseline = sp.getLong(KEY_MID, -1) == mid
                ? sp.getLong(KEY_BASELINE, 0) : 0;
        long[] r = display(total, baseline);
        if (r[1] != baseline || sp.getLong(KEY_MID, -1) != mid) {
            sp.edit().putLong(KEY_BASELINE, r[1]).putLong(KEY_MID, mid).apply();
        }
        return r[0];
    }

    /** Called when the message center opens: everything currently
     *  unread counts as seen; badge clears until a new message. */
    public static void markSeen(Context ctx, long mid, long total) {
        if (mid <= 0) return;
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putLong(KEY_BASELINE, Math.max(0, total))
                .putLong(KEY_MID, mid)
                .apply();
    }

    public static String badgeText(long count) {
        return count > 99 ? "99+" : String.valueOf(count);
    }
}
