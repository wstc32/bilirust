package org.bili.rust.ui;

import java.util.Locale;

public final class FormatUtils {
    private FormatUtils() {}

    public static String formatCount(long count) {
        if (count >= 100_000_000L) {
            return String.format(Locale.CHINA, "%.1f亿", count / 100_000_000.0);
        }
        if (count >= 10_000L) {
            return String.format(Locale.CHINA, "%.1f万", count / 10_000.0);
        }
        return String.valueOf(count);
    }

    public static String formatDuration(long seconds) {
        if (seconds <= 0) return "00:00";
        long h = seconds / 3600;
        long m = (seconds % 3600) / 60;
        long s = seconds % 60;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%02d:%02d", m, s);
    }
}
