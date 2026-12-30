package org.bili.rust.ui;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

/**
 * Tiny glue helpers bridging synced `UiPrefs` roaming preferences to
 * Phone / Tablet / TV Activities without duplicating boilerplate.
 */
public final class RoamingRuntimeHelper {
    public static final class ExtraBangumiTab {
        public final String label;
        public final String area;
        public final int seasonType;

        public ExtraBangumiTab(String label, String area, int seasonType) {
            this.label = label;
            this.area = area;
            this.seasonType = seasonType;
        }
    }

    private RoamingRuntimeHelper() {}

    public static boolean isWifiConnected(Context ctx) {
        if (ctx == null) return true;
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network active = cm.getActiveNetwork();
                if (active == null) return true;
                NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                if (caps == null) return true;
                return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
            } else {
                NetworkInfo ni = cm.getActiveNetworkInfo();
                if (ni == null || !ni.isConnected()) return true;
                int t = ni.getType();
                return t == ConnectivityManager.TYPE_WIFI || t == ConnectivityManager.TYPE_ETHERNET;
            }
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static int resolveInitialQn(Context ctx, UiPrefs prefs,
                                       boolean isLive, boolean isFullscreen, boolean isMini) {
        boolean wifi = isWifiConnected(ctx);
        if (isLive) {
            return wifi ? prefs.getLiveQn() : prefs.getLiveQualityCell();
        }
        boolean useFull = isFullscreen || (isMini && prefs.isMiniFollowFullEnabled());
        if (wifi) {
            return useFull ? prefs.getDefaultWifiQn() : prefs.getHalfScreenQualityWifi();
        }
        return useFull ? prefs.getFullScreenQualityCell() : prefs.getHalfScreenQualityCell();
    }

    public static void persistUserSelectedVodQn(Context ctx, UiPrefs prefs,
                                                boolean isFullscreen, int qn) {
        if (prefs == null || qn <= 0) return;
        boolean wifi = isWifiConnected(ctx);
        if (wifi) {
            if (QualitySelectionLogic.shouldPersistToWifiFull(true, isFullscreen)) {
                prefs.setDefaultWifiQn(qn);
            } else {
                prefs.setHalfScreenQualityWifi(qn);
            }
        } else {
            if (isFullscreen) {
                prefs.setFullScreenQualityCell(qn);
            } else {
                prefs.setHalfScreenQualityCell(qn);
            }
        }
    }

    public static float resolveInitialSpeed(UiPrefs prefs) {
        if (prefs.isRememberPlaybackSpeedEnabled()) {
            return prefs.getSavedSpeed();
        }
        return prefs.getDefaultSpeed();
    }

    public static List<ExtraBangumiTab> getEnabledBangumiTabs(UiPrefs prefs) {
        List<ExtraBangumiTab> out = new ArrayList<>();
        if (prefs == null || !prefs.isRoamingEnabled()) return out;
        if (prefs.isAddBangumiEnabled()) {
            out.add(new ExtraBangumiTab("港澳台番剧", "hk", 1));
        }
        if (prefs.isAddMovieEnabled()) {
            out.add(new ExtraBangumiTab("海外影视", "hk", 2));
        }
        if (prefs.isAddKoreaEnabled()) {
            out.add(new ExtraBangumiTab("港澳台韩综", "hk", 7));
        }
        if (prefs.isAddThaiAnimationEnabled()) {
            out.add(new ExtraBangumiTab("泰区动画", "th", 1));
        }
        if (prefs.isAddThaiMovieEnabled()) {
            out.add(new ExtraBangumiTab("泰区影视", "th", 2));
        }
        return out;
    }

    public static String formatIdBadge(UiPrefs prefs, String bvid, long aid) {
        if (prefs != null && prefs.isEnableAvEnabled() && aid > 0) {
            return "av" + aid;
        }
        return bvid != null ? bvid : "";
    }
}
