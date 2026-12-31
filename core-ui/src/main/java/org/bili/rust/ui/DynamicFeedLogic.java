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

    /** Long body gets the blue 全文 entry (feed truncates to 4 lines in single column,
     *  3 lines in multi-column). */
    public static boolean needsFullText(String text) {
        return needsFullText(text, 1);
    }

    public static boolean needsFullText(String text, int columns) {
        if (text == null) return false;
        String t = text.trim();
        boolean multi = columns >= 2;
        int charThreshold = multi ? 65 : 100;
        int maxLines = multi ? 3 : 4;
        if (t.length() > charThreshold) return true;
        int lines = 1;
        for (int i = 0; i < t.length(); i++) {
            if (t.charAt(i) == '\n' && ++lines > maxLines) return true;
        }
        return false;
    }

    /** Max visible body lines for a dynamic card. */
    public static int bodyMaxLines(int columns, boolean embedded) {
        return (embedded || columns >= 2) ? 3 : 4;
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

    /**
     * Column-aware single-image height in dp.
     * Single column keeps the existing 3:4 portrait cap; multi-column (>=2)
     * caps height at 1:1 (card width) so tall images never dominate a waterfall column.
     */
    public static int singleImageHeightDp(int cardWidthDp, int imgW, int imgH, int columns) {
        if (columns <= 1) return singleImageHeightDp(cardWidthDp, imgW, imgH);
        int width = Math.max(120, cardWidthDp);
        if (imgW <= 0 || imgH <= 0) return Math.round(width * 0.75f);
        if (imgH > imgW * 5 / 2) return width;
        float aspect = (float) imgH / imgW;
        int h = Math.round(width * aspect);
        int minH = Math.round(width * 0.45f);
        return Math.max(minH, Math.min(width, h));
    }

    /** What a 图文 body renders: title / body text / images, in that order. */
    public static final class BodyPlan {
        public final boolean showTitle;
        public final boolean showBody;
        public final boolean showImages;
        /** text_image | text_only | image_only | empty */
        public final String kind;

        BodyPlan(boolean showTitle, boolean showBody, boolean showImages, String kind) {
            this.showTitle = showTitle;
            this.showBody = showBody;
            this.showImages = showImages;
            this.kind = kind;
        }
    }

    /**
     * 图文展示计划：正文与图片同时完整展示，只去真重复——标题与正文完全
     * 相同（或标题是正文第一行）时保正文、去标题，绝不因去重把正文屏蔽掉。
     */
    public static BodyPlan planBody(String title, String body, int imageCount) {
        String tt = title == null ? "" : title.trim();
        String bt = body == null ? "" : body.trim();
        boolean showBody = !bt.isEmpty();
        boolean showTitle = !tt.isEmpty()
                && !(showBody && (bt.equals(tt) || bt.startsWith(tt + "\n")));
        boolean showImages = imageCount > 0;
        String kind = showBody && showImages ? "text_image"
                : showBody ? "text_only"
                : showImages ? "image_only" : "empty";
        return new BodyPlan(showTitle, showBody, showImages, kind);
    }

    /** Feed tabs: all=全部 video=投稿 pgc=番剧 article=专栏 up=UP主动态. */
    public static String serverTypeForTab(String tab) {
        if ("video".equals(tab) || "pgc".equals(tab) || "article".equals(tab)) return tab;
        return "all"; // all + up (up has no server type, filtered client-side)
    }

    /** UP主动态 excludes PGC （番剧） cards; everything else is UP-authored. */
    public static boolean isUpDynamic(BiliModels.DynamicItem d) {
        if (d == null) return false;
        String kind = d.kind == null ? "" : d.kind.toLowerCase(java.util.Locale.ROOT);
        return !kind.contains("pgc");
    }

    public static boolean matchesTab(BiliModels.DynamicItem d, String tab) {
        return !"up".equals(tab) || isUpDynamic(d);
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
