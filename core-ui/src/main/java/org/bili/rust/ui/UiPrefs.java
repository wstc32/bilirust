package org.bili.rust.ui;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persistent UI, Player Gesture, Danmaku, and PiliPlus-parity Settings store.
 */
public final class UiPrefs {
    private static final String PREF = "bili_rust_ui_prefs";
    private static final String KEY_ROAMING_DEFAULTS_VER = "roaming_defaults_ver";
    private final SharedPreferences sp;

    private UiPrefs(Context ctx) {
        this.sp = ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
        migrateRoamingDefaultsIfNeeded();
    }

    private void migrateRoamingDefaultsIfNeeded() {
        int ver = sp.getInt(KEY_ROAMING_DEFAULTS_VER, 0);
        if (ver >= RoamingConfigLogic.DEFAULTS_VERSION) return;
        String cn = sp.getString("roaming_cn_srv", "");
        String hk = sp.getString("roaming_hk_srv", "");
        String tw = sp.getString("roaming_tw_srv", "");
        String th = sp.getString("roaming_th_srv", "");
        SharedPreferences.Editor ed = sp.edit();
        if (RoamingConfigLogic.shouldMigrateToDefaults(ver, cn, hk, tw, th)) {
            ed.putString("roaming_cn_srv", RoamingConfigLogic.DEFAULT_CN);
            ed.putString("roaming_hk_srv", RoamingConfigLogic.DEFAULT_HK);
            ed.putString("roaming_tw_srv", RoamingConfigLogic.DEFAULT_TW);
            ed.putString("roaming_th_srv", RoamingConfigLogic.DEFAULT_TH);
        }
        ed.putInt(KEY_ROAMING_DEFAULTS_VER, RoamingConfigLogic.DEFAULTS_VERSION).apply();
    }

    public static UiPrefs get(Context ctx) {
        return new UiPrefs(ctx);
    }

    // Gesture & Player settings
    public float getLeftLongPressSpeed() { return sp.getFloat("left_long_speed", 0.5f); }
    public void setLeftLongPressSpeed(float v) { sp.edit().putFloat("left_long_speed", v).apply(); }

    public float getRightLongPressSpeed() { return sp.getFloat("right_long_speed", 2.0f); }
    public void setRightLongPressSpeed(float v) { sp.edit().putFloat("right_long_speed", v).apply(); }

    public boolean isPinchRotateEnabled() { return sp.getBoolean("pinch_rotate", true); }
    public void setPinchRotateEnabled(boolean v) { sp.edit().putBoolean("pinch_rotate", v).apply(); }

    public boolean isHorizontalSeekEnabled() { return sp.getBoolean("h_seek", true); }
    public void setHorizontalSeekEnabled(boolean v) { sp.edit().putBoolean("h_seek", v).apply(); }

    public boolean isBrightnessVolumeGestureEnabled() { return sp.getBoolean("bv_gesture", true); }
    public void setBrightnessVolumeGestureEnabled(boolean v) { sp.edit().putBoolean("bv_gesture", v).apply(); }

    public boolean hasSeenGestureGuide() { return sp.getBoolean("seen_gesture_guide", false); }
    public void setHasSeenGestureGuide(boolean v) { sp.edit().putBoolean("seen_gesture_guide", v).apply(); }

    // Visual & Appearance

    public boolean isHeatmapEnabled() { return sp.getBoolean("heatmap", true); }
    public void setHeatmapEnabled(boolean v) { sp.edit().putBoolean("heatmap", v).apply(); }

    // Video Quality & HDR/Dolby Activation
    public int getDefaultWifiQn() { return sp.getInt("wifi_qn", 80); }
    public void setDefaultWifiQn(int qn) { sp.edit().putInt("wifi_qn", qn).apply(); }
    public int getLiveQn() { return sp.getInt("live_qn", 10000); }
    public void setLiveQn(int qn) { sp.edit().putInt("live_qn", qn).apply(); }

    public boolean isHdrActivationEnabled() { return sp.getBoolean("hdr_activation", true); }
    public boolean isDmMaskEnabled() { return sp.getBoolean("dm_mask", true); }
    public void setDmMaskEnabled(boolean v) { sp.edit().putBoolean("dm_mask", v).apply(); }
    public boolean isCasSharpenEnabled() { return sp.getBoolean("cas_sharpen", true); }
    public void setCasSharpenEnabled(boolean v) { sp.edit().putBoolean("cas_sharpen", v).apply(); }
    // Quality filter tier: -1=auto (calibration climb), 0=off, 1=CAS, 2=FSR1, 3=NIS, 4=SGSR1.
    // Migrates the legacy cas_sharpen switch: explicitly off stays off.
    public int getQualityFilterMode() {
        if (!sp.contains("quality_filter_mode")) {
            return sp.getBoolean("cas_sharpen", true) ? -1 : 0;
        }
        return sp.getInt("quality_filter_mode", -1);
    }
    public void setQualityFilterMode(int mode) {
        sp.edit().putInt("quality_filter_mode", mode)
                .putBoolean("cas_sharpen", mode != 0).apply();
    }
    // Auto-tier calibration result remembered per device (0 = not calibrated).
    public int getAutoCalibratedTier() { return sp.getInt("auto_tier_calibrated", 0); }
    public String getAutoTierReason() { return sp.getString("auto_tier_reason", ""); }
    public String getGlRendererCached() { return sp.getString("gl_renderer", ""); }
    public void setAutoCalibratedTier(int tier, String reason, String renderer) {
        sp.edit().putInt("auto_tier_calibrated", tier)
                .putString("auto_tier_reason", reason != null ? reason : "")
                .putString("gl_renderer", renderer != null ? renderer : "").apply();
    }
    public void setHdrActivationEnabled(boolean v) { sp.edit().putBoolean("hdr_activation", v).apply(); }

    // Danmaku
    public float getDanmakuAlpha() { return sp.getFloat("dm_alpha_v2", 0.62f); }
    public void setDanmakuAlpha(float v) { sp.edit().putFloat("dm_alpha_v2", v).apply(); }

    public float getDanmakuSafeZone() { return sp.getFloat("dm_safe_zone_v2", 0.92f); }
    public void setDanmakuSafeZone(float v) { sp.edit().putFloat("dm_safe_zone_v2", v).apply(); }

    public float getDanmakuScale() { return sp.getFloat("dm_scale", 1.0f); }
    public void setDanmakuScale(float v) { sp.edit().putFloat("dm_scale", v).apply(); }

    public float getDanmakuSpeed() { return sp.getFloat("dm_speed", 1.0f); }
    public void setDanmakuSpeed(float v) { sp.edit().putFloat("dm_speed", v).apply(); }

    // Per-tab custom grid columns (0 = Auto adaptive, 1..5 = fixed column count)
    public int getTabColumns(String tabKey) { return sp.getInt("grid_cols_" + tabKey, 0); }
    /** True once the user has ever picked a column count (incl. auto=0),
     *  so "never set" can default differently (Go: single column). */
    public boolean hasTabColumns(String tabKey) { return sp.contains("grid_cols_" + tabKey); }
    public void setTabColumns(String tabKey, int cols) { sp.edit().putInt("grid_cols_" + tabKey, cols).apply(); }

    public boolean hasSeenColumnTip() { return sp.getBoolean("seen_column_tip", false); }
    public void setHasSeenColumnTip(boolean v) { sp.edit().putBoolean("seen_column_tip", v).apply(); }

    // Custom Discover Region IDs (comma-separated rids; Recommend rid=0 is always pinned first)
    public String getEnabledRegionIdsRaw() {
        return sp.getString("enabled_region_rids", "1,4,36,188,3,160,211,181");
    }
    public void setEnabledRegionIdsRaw(String csv) {
        sp.edit().putString("enabled_region_rids", csv != null ? csv : "").apply();
    }

    // Feed filter
    public boolean isMotionEnabled() { return sp.getBoolean("motion_enabled", true); }
    public void setMotionEnabled(boolean v) { sp.edit().putBoolean("motion_enabled", v).apply(); }
    public boolean isFilterCommerceEnabled() { return sp.getBoolean("filter_commerce", true); }
    public void setFilterCommerceEnabled(boolean v) { sp.edit().putBoolean("filter_commerce", v).apply(); }

    /** Feed/detail video autoplay. Default off; menu jumps to this switch. */
    public boolean isAutoplayEnabled() { return sp.getBoolean("feed_autoplay", false); }
    public void setAutoplayEnabled(boolean v) { sp.edit().putBoolean("feed_autoplay", v).apply(); }

    /** Show paid/charge-exclusive content in feeds. Default off (filtered). */
    public boolean isShowPaidContent() { return sp.getBoolean("show_paid_content", false); }
    public void setShowPaidContent(boolean v) { sp.edit().putBoolean("show_paid_content", v).apply(); }

    // Theme & Background Audio
    public int getThemeMode() { return sp.getInt("theme_mode", 0); } // 0=daylight(pink), 1=night, 2=system
    public void setThemeMode(int mode) { sp.edit().putInt("theme_mode", mode).apply(); }

    // 0=简洁白 1=少女粉 2=主题黑 3=高能红 4=咸蛋黄 5=早苗绿 6=宝石蓝 7=罗兰紫
    public int getThemePalette() { return sp.getInt("theme_palette_id", 0); }
    public void setThemePalette(int paletteId) { sp.edit().putInt("theme_palette_id", paletteId).apply(); }

    // Official/Custom Splash Screen (Go / HD / TV; default off for instant cold-start)
    public boolean isSplashEnabled() { return sp.getBoolean("splash_enabled_v1", false); }
    public void setSplashEnabled(boolean enabled) { sp.edit().putBoolean("splash_enabled_v1", enabled).apply(); }

    public String getSplashCacheJson() { return sp.getString("splash_cache_json_v1", ""); }
    public void setSplashCacheJson(String json) { sp.edit().putString("splash_cache_json_v1", json != null ? json : "").apply(); }

    public long getSplashLastFetchMs() { return sp.getLong("splash_last_fetch_ms_v1", 0L); }
    public void setSplashLastFetchMs(long ms) { sp.edit().putLong("splash_last_fetch_ms_v1", ms).apply(); }

    public java.util.Set<String> getSelectedSplashIds() {
        String raw = sp.getString("splash_selected_ids_v1", "");
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String s : raw.split(",")) {
            String t = s.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    public void setSelectedSplashIds(java.util.Set<String> ids) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        if (ids != null) {
            for (String id : ids) {
                if (id == null || id.trim().isEmpty()) continue;
                if (!first) sb.append(',');
                first = false;
                sb.append(id.trim().replace(",", ""));
            }
        }
        sp.edit().putString("splash_selected_ids_v1", sb.toString()).apply();
    }

    public java.util.List<String> getCustomSplashPaths() {
        String raw = sp.getString("splash_custom_paths_v1", "");
        java.util.List<String> out = new java.util.ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String s : raw.split("\n")) {
            String t = s.trim();
            if (!t.isEmpty() && new java.io.File(t).isFile()) out.add(t);
        }
        return out;
    }

    public void setCustomSplashPaths(java.util.List<String> paths) {
        StringBuilder sb = new StringBuilder();
        if (paths != null) {
            for (int i = 0; i < paths.size(); i++) {
                String p = paths.get(i);
                if (p == null || p.trim().isEmpty()) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(p.trim());
            }
        }
        sp.edit().putString("splash_custom_paths_v1", sb.toString()).apply();
    }

    public boolean isBackgroundAudioEnabled() { return sp.getBoolean("bg_audio_mode", false); }
    public void setBackgroundAudioEnabled(boolean v) { sp.edit().putBoolean("bg_audio_mode", v).apply(); }

    // Official-style Settings extras
    public int getSleepTimerMinutes() { return sp.getInt("sleep_timer_mins", 0); } // 0=off, 15, 30, 60
    public void setSleepTimerMinutes(int mins) { sp.edit().putInt("sleep_timer_mins", Math.max(0, mins)).apply(); }

    public boolean isPortraitFullscreenModeEnabled() { return sp.getBoolean("portrait_fullscreen_mode", true); }
    public void setPortraitFullscreenModeEnabled(boolean v) { sp.edit().putBoolean("portrait_fullscreen_mode", v).apply(); }

    public boolean isAutoGravityRotateEnabled() { return sp.getBoolean("auto_gravity_rotate", true); }
    public void setAutoGravityRotateEnabled(boolean v) { sp.edit().putBoolean("auto_gravity_rotate", v).apply(); }

    public boolean isAutoPiPOnLeaveEnabled() { return sp.getBoolean("auto_pip_on_leave", false); }
    public void setAutoPiPOnLeaveEnabled(boolean v) { sp.edit().putBoolean("auto_pip_on_leave", v).apply(); }

    public boolean isClipboardAutoJumpEnabled() { return sp.getBoolean("clipboard_auto_jump", true); }
    public void setClipboardAutoJumpEnabled(boolean v) { sp.edit().putBoolean("clipboard_auto_jump", v).apply(); }

    // BiliRoaming high-res (true 4K/HDR/Dolby) & PGC PlayURL settings
    public boolean isRoamingEnabled() { return sp.getBoolean("roaming_enabled", true); }
    public void setRoamingEnabled(boolean v) { sp.edit().putBoolean("roaming_enabled", v).apply(); }

    public boolean isPreferTvPlayUrlEnabled() { return sp.getBoolean("roaming_prefer_tv", true); }
    public void setPreferTvPlayUrlEnabled(boolean v) { sp.edit().putBoolean("roaming_prefer_tv", v).apply(); }

    public String getRoamingCnServer() { return sp.getString("roaming_cn_srv", RoamingConfigLogic.DEFAULT_CN); }
    public void setRoamingCnServer(String v) {
        sp.edit().putString("roaming_cn_srv", v != null ? v.trim() : "")
                .putInt(KEY_ROAMING_DEFAULTS_VER, RoamingConfigLogic.DEFAULTS_VERSION).apply();
    }

    public String getRoamingHkServer() { return sp.getString("roaming_hk_srv", RoamingConfigLogic.DEFAULT_HK); }
    public void setRoamingHkServer(String v) {
        sp.edit().putString("roaming_hk_srv", v != null ? v.trim() : "")
                .putInt(KEY_ROAMING_DEFAULTS_VER, RoamingConfigLogic.DEFAULTS_VERSION).apply();
    }

    public String getRoamingTwServer() { return sp.getString("roaming_tw_srv", RoamingConfigLogic.DEFAULT_TW); }
    public void setRoamingTwServer(String v) {
        sp.edit().putString("roaming_tw_srv", v != null ? v.trim() : "")
                .putInt(KEY_ROAMING_DEFAULTS_VER, RoamingConfigLogic.DEFAULTS_VERSION).apply();
    }

    public String getRoamingThServer() { return sp.getString("roaming_th_srv", RoamingConfigLogic.DEFAULT_TH); }
    public void setRoamingThServer(String v) {
        sp.edit().putString("roaming_th_srv", v != null ? v.trim() : "")
                .putInt(KEY_ROAMING_DEFAULTS_VER, RoamingConfigLogic.DEFAULTS_VERSION).apply();
    }

    public void resetRoamingServersToDefault() {
        sp.edit()
                .putString("roaming_cn_srv", RoamingConfigLogic.DEFAULT_CN)
                .putString("roaming_hk_srv", RoamingConfigLogic.DEFAULT_HK)
                .putString("roaming_tw_srv", RoamingConfigLogic.DEFAULT_TW)
                .putString("roaming_th_srv", RoamingConfigLogic.DEFAULT_TH)
                .putInt(KEY_ROAMING_DEFAULTS_VER, RoamingConfigLogic.DEFAULTS_VERSION)
                .apply();
    }

    public String buildRoamingConfigJson() {
        try {
            org.json.JSONObject obj = new org.json.JSONObject();
            obj.put("enabled", isRoamingEnabled());
            obj.put("prefer_tv_playurl", isPreferTvPlayUrlEnabled());
            obj.put("cn_server", getRoamingCnServer());
            obj.put("hk_server", getRoamingHkServer());
            obj.put("tw_server", getRoamingTwServer());
            obj.put("th_server", getRoamingThServer());
            return obj.toString();
        } catch (Throwable ignored) {
            return "{}";
        }
    }

    // Accessibility Care Mode (anti-tremor / larger slop / disable complex gestures)
    public boolean isCareModeEnabled() { return sp.getBoolean("care_mode", false); }
    public void setCareModeEnabled(boolean v) { sp.edit().putBoolean("care_mode", v).apply(); }

    // Playback Speed memory & Resume Progress
    public float getSavedSpeed() { return sp.getFloat("saved_speed", 1.0f); }
    public void setSavedSpeed(float s) { sp.edit().putFloat("saved_speed", s).apply(); }

    private static final int MAX_PROGRESS_ENTRIES = 200;

    public long getVideoProgress(String bvid) {
        if (bvid == null || bvid.isEmpty()) return 0L;
        return sp.getLong("prog_" + bvid, 0L);
    }

    public void saveVideoProgress(String bvid, long posMs) {
        if (bvid == null || bvid.isEmpty() || posMs < 3000L) return;
        String cleanKey = bvid.trim().replace(",", "");
        if (cleanKey.isEmpty()) return;
        String rawIndex = sp.getString("prog_keys_v1", "");
        java.util.LinkedList<String> keys = new java.util.LinkedList<>();
        if (rawIndex != null && !rawIndex.isEmpty()) {
            for (String k : rawIndex.split(",")) {
                if (!k.isEmpty() && !k.equals(cleanKey)) keys.add(k);
            }
        }
        keys.addFirst(cleanKey);
        SharedPreferences.Editor ed = sp.edit().putLong("prog_" + cleanKey, posMs);
        while (keys.size() > MAX_PROGRESS_ENTRIES) {
            String evicted = keys.removeLast();
            ed.remove("prog_" + evicted);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(keys.get(i));
        }
        ed.putString("prog_keys_v1", sb.toString()).apply();
    }

    // Search history (ordered newest first, up to 12 items)
    public java.util.List<String> getSearchHistory() {
        String raw = sp.getString("search_history_v1", "");
        java.util.List<String> out = new java.util.ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String s : raw.split("\n")) {
            String t = s.trim();
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        return out;
    }

    public void addSearchHistory(String keyword) {
        if (keyword == null) return;
        String kw = keyword.trim().replace("\n", " ");
        if (kw.isEmpty()) return;
        java.util.List<String> list = getSearchHistory();
        list.remove(kw);
        list.add(0, kw);
        if (list.size() > 12) list = list.subList(0, 12);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(list.get(i));
        }
        sp.edit().putString("search_history_v1", sb.toString()).apply();
    }

    public void clearSearchHistory() {
        sp.edit().remove("search_history_v1").apply();
    }

    // Local blocked UP mids (instant feed filtering)
    public java.util.Set<Long> getBlockedMids() {
        String raw = sp.getString("blocked_mids_v1", "");
        java.util.Set<Long> out = new java.util.LinkedHashSet<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String s : raw.split(",")) {
            try {
                long m = Long.parseLong(s.trim());
                if (m > 0) out.add(m);
            } catch (NumberFormatException ignored) {}
        }
        return out;
    }

    public boolean isMidBlocked(long mid) {
        return mid > 0 && getBlockedMids().contains(mid);
    }

    public void blockMid(long mid) {
        if (mid <= 0) return;
        java.util.Set<Long> set = getBlockedMids();
        set.add(mid);
        saveBlockedMids(set);
    }

    public void unblockMid(long mid) {
        if (mid <= 0) return;
        java.util.Set<Long> set = getBlockedMids();
        set.remove(mid);
        saveBlockedMids(set);
    }

    public void clearBlockedMids() {
        sp.edit().remove("blocked_mids_v1").apply();
    }

    private void saveBlockedMids(java.util.Set<Long> set) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Long m : set) {
            if (!first) sb.append(',');
            first = false;
            sb.append(m);
        }
        sp.edit().putString("blocked_mids_v1", sb.toString()).apply();
    }
}
