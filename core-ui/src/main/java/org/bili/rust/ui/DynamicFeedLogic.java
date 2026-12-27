package org.bili.rust.ui;

import org.bili.rust.bridge.BiliModels;

import java.util.Set;

/** Pure dynamic-feed decisions (unit-testable, no Android views). */
public final class DynamicFeedLogic {
    private DynamicFeedLogic() {}

    /** Commerce filtering: ads always hidden; paid hidden unless opted in. */
    public static boolean isFiltered(BiliModels.DynamicItem d, boolean showPaid) {
        if (d == null) return true;
        if (d.isAd) return true;
        return d.isPaid && !showPaid;
    }

    public static boolean isVisible(BiliModels.DynamicItem d, boolean showPaid,
                                    Set<Long> blockedMids) {
        if (isFiltered(d, showPaid)) return false;
        return blockedMids == null || d.authorMid <= 0 || !blockedMids.contains(d.authorMid);
    }

    /** Stat cell: count when present, plain label otherwise （转发/评论/点赞）. */
    public static String statLabel(String label, long count) {
        return count > 0 ? label + " " + FormatUtils.formatCount(count) : label;
    }

    /** Long body gets the blue 全文 entry (feed truncates to ~4 lines). */
    public static boolean needsFullText(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.length() > 140) return true;
        int lines = 1;
        for (int i = 0; i < t.length(); i++) {
            if (t.charAt(i) == '\n' && ++lines > 4) return true;
        }
        return false;
    }

    /**
     * Single-image height in dp for a card of the given width: keep the
     * original aspect, portrait capped at 3:4 (height <= width*4/3) so a
     * vertical image is never stretched into a landscape crop; the view
     * uses FIT_CENTER inside that box for taller images. Long images
     * (height > 2.5x width) get a fixed crop height with a 长图 badge.
     */
    public static int singleImageHeightDp(int cardWidthDp, int imgW, int imgH) {
        int width = Math.max(200, cardWidthDp);
        if (imgW <= 0 || imgH <= 0) return 230;
        if (imgH > imgW * 5 / 2) return 320;
        float aspect = (float) imgH / imgW;
        int h = Math.round(width * aspect);
        int maxH = Math.round(width * 4f / 3f);
        int minH = Math.round(width * 0.45f);
        return Math.max(minH, Math.min(maxH, h));
    }

    /** Topic segment text without the surrounding # for search. */
    public static String topicKeyword(String text) {
        if (text == null) return "";
        String t = text.trim();
        if (t.startsWith("#")) t = t.substring(1);
        if (t.endsWith("#") && t.length() > 1) t = t.substring(0, t.length() - 1);
        return t.trim();
    }
}
