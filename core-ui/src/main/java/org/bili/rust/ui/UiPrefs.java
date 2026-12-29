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
            org.json.JSONArray areaArr = new org.json.JSONArray();
            for (String a : getRoamingAreaOrder()) areaArr.put(a);
            obj.put("area_order", areaArr);
            obj.put("custom_link", getRoamingCustomLink());

            obj.put("search_area_bangumi", isSearchAreaBangumiEnabled());
            obj.put("search_area_movie", isSearchAreaMovieEnabled());
            obj.put("add_bangumi", isAddBangumiEnabled());
            obj.put("add_movie", isAddMovieEnabled());
            obj.put("add_korea", isAddKoreaEnabled());
            obj.put("add_thai_animation", isAddThaiAnimationEnabled());
            obj.put("add_thai_movie", isAddThaiMovieEnabled());
            obj.put("purify_search", isPurifySearchEnabled());

            obj.put("allow_download", isAllowDownloadEnabled());
            obj.put("fix_download", isFixDownloadEnabled());
            obj.put("custom_download_thread", getCustomDownloadThread());

            obj.put("upos_host", getUposHost());
            obj.put("force_upos", isForceUposEnabled());
            obj.put("block_pcdn", isBlockPcdnEnabled());
            obj.put("block_pcdn_live", isBlockPcdnLiveEnabled());

            obj.put("full_screen_quality_wifi", getDefaultWifiQn());
            obj.put("full_screen_quality_cell", getFullScreenQualityCell());
            obj.put("half_screen_quality_wifi", getHalfScreenQualityWifi());
            obj.put("half_screen_quality_cell", getHalfScreenQualityCell());
            obj.put("live_quality_wifi", getLiveQn());
            obj.put("live_quality_cell", getLiveQualityCell());
            obj.put("mini_follow_full", isMiniFollowFullEnabled());
            obj.put("disable_try_watch_vip_quality", isDisableTryWatchVipQualityEnabled());
            obj.put("trial_vip_quality", isTrialVipQualityEnabled());
            obj.put("prefer_lossless", isPreferLosslessEnabled());
            obj.put("clear_audio", isClearAudioEnabled());
            obj.put("remember_lossless_setting", isRememberLosslessSettingEnabled());

            obj.put("custom_subtitle", isCustomSubtitleEnabled());
            obj.put("auto_select_ai_subtitle", isAutoSelectAiSubtitleEnabled());
            obj.put("auto_generate_subtitle", isAutoGenerateSubtitleEnabled());
            obj.put("mini_subtitle", isMiniSubtitleEnabled());
            obj.put("subtitle_import_save", isSubtitleImportSaveEnabled());

            obj.put("danmaku_filter_level", getDanmakuFilterLevel());
            obj.put("danmaku_block_keywords", toJsonArray(getDanmakuBlockKeywords()));
            obj.put("disable_vip_dm_colorful", isDisableVipDmColorfulEnabled());

            obj.put("default_speed", getDefaultSpeed());
            obj.put("long_press_speed", getRightLongPressSpeed());
            obj.put("remember_playback_speed", isRememberPlaybackSpeedEnabled());
            obj.put("disable_auto_next_play", isDisableAutoNextPlayEnabled());
            obj.put("forbid_player_long_click_accelerate", isForbidPlayerLongClickAccelerateEnabled());
            obj.put("scale_to_switch_ratio", isScaleToSwitchRatioEnabled());
            obj.put("release_audio_focus", isReleaseAudioFocusEnabled());
            obj.put("allow_mini_play", isAllowMiniPlayEnabled());
            obj.put("replace_story_video", isReplaceStoryVideoEnabled());
            obj.put("auto_like", isAutoLikeEnabled());
            obj.put("enable_av", isEnableAvEnabled());

            obj.put("filter_home_keywords", toJsonArray(getFilterHomeKeywords()));
            obj.put("block_popular_live", isBlockPopularLiveEnabled());
            obj.put("filter_comment_keywords", toJsonArray(getFilterCommentKeywords()));
            obj.put("block_comment_only_at", isBlockCommentOnlyAtEnabled());
            obj.put("block_comment_goods", isBlockCommentGoodsEnabled());
            obj.put("uid_copy_no_prefix", isUidCopyNoPrefixEnabled());
            obj.put("force_browser", isForceBrowserEnabled());

            obj.put("sponsor_block", isSponsorBlockEnabled());
            obj.put("sponsor_server", getSponsorServer());
            return obj.toString();
        } catch (Throwable ignored) {
            return "{}";
        }
    }

    public boolean applyRoamingConfigJson(String json) {
        if (json == null || json.trim().isEmpty()) return false;
        try {
            org.json.JSONObject obj = new org.json.JSONObject(json);
            SharedPreferences.Editor ed = sp.edit();
            if (obj.has("enabled")) ed.putBoolean("roaming_enabled", obj.optBoolean("enabled", true));
            if (obj.has("prefer_tv_playurl")) ed.putBoolean("roaming_prefer_tv", obj.optBoolean("prefer_tv_playurl", true));
            if (obj.has("cn_server")) ed.putString("roaming_cn_srv", obj.optString("cn_server", RoamingConfigLogic.DEFAULT_CN));
            if (obj.has("hk_server")) ed.putString("roaming_hk_srv", obj.optString("hk_server", RoamingConfigLogic.DEFAULT_HK));
            if (obj.has("tw_server")) ed.putString("roaming_tw_srv", obj.optString("tw_server", RoamingConfigLogic.DEFAULT_TW));
            if (obj.has("th_server")) ed.putString("roaming_th_srv", obj.optString("th_server", RoamingConfigLogic.DEFAULT_TH));
            if (obj.has("area_order")) {
                org.json.JSONArray arr = obj.optJSONArray("area_order");
                if (arr != null && arr.length() > 0) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < arr.length(); i++) {
                        if (i > 0) sb.append(',');
                        sb.append(arr.optString(i, ""));
                    }
                    ed.putString("roaming_area_order", sb.toString());
                }
            }
            if (obj.has("custom_link")) ed.putString("roaming_custom_link", obj.optString("custom_link", ""));
            if (obj.has("search_area_bangumi")) ed.putBoolean("roaming_search_area_bangumi", obj.optBoolean("search_area_bangumi"));
            if (obj.has("search_area_movie")) ed.putBoolean("roaming_search_area_movie", obj.optBoolean("search_area_movie"));
            if (obj.has("add_bangumi")) ed.putBoolean("roaming_add_bangumi", obj.optBoolean("add_bangumi"));
            if (obj.has("add_movie")) ed.putBoolean("roaming_add_movie", obj.optBoolean("add_movie"));
            if (obj.has("add_korea")) ed.putBoolean("roaming_add_korea", obj.optBoolean("add_korea"));
            if (obj.has("add_thai_animation")) ed.putBoolean("roaming_add_thai_animation", obj.optBoolean("add_thai_animation"));
            if (obj.has("add_thai_movie")) ed.putBoolean("roaming_add_thai_movie", obj.optBoolean("add_thai_movie"));
            if (obj.has("purify_search")) ed.putBoolean("roaming_purify_search", obj.optBoolean("purify_search"));
            if (obj.has("allow_download")) ed.putBoolean("roaming_allow_download", obj.optBoolean("allow_download"));
            if (obj.has("fix_download")) ed.putBoolean("roaming_fix_download", obj.optBoolean("fix_download"));
            if (obj.has("custom_download_thread")) ed.putInt("roaming_download_thread", Math.max(1, Math.min(8, obj.optInt("custom_download_thread", 2))));
            if (obj.has("upos_host")) ed.putString("roaming_upos_host", obj.optString("upos_host", ""));
            if (obj.has("force_upos")) ed.putBoolean("roaming_force_upos", obj.optBoolean("force_upos"));
            if (obj.has("block_pcdn")) ed.putBoolean("roaming_block_pcdn", obj.optBoolean("block_pcdn"));
            if (obj.has("block_pcdn_live")) ed.putBoolean("roaming_block_pcdn_live", obj.optBoolean("block_pcdn_live"));
            if (obj.has("full_screen_quality_wifi")) ed.putInt("wifi_qn", obj.optInt("full_screen_quality_wifi", 80));
            if (obj.has("full_screen_quality_cell")) ed.putInt("roaming_fs_qn_cell", obj.optInt("full_screen_quality_cell", 64));
            if (obj.has("half_screen_quality_wifi")) ed.putInt("roaming_hs_qn_wifi", obj.optInt("half_screen_quality_wifi", 80));
            if (obj.has("half_screen_quality_cell")) ed.putInt("roaming_hs_qn_cell", obj.optInt("half_screen_quality_cell", 64));
            if (obj.has("live_quality_wifi")) ed.putInt("live_qn", obj.optInt("live_quality_wifi", 10000));
            if (obj.has("live_quality_cell")) ed.putInt("roaming_live_qn_cell", obj.optInt("live_quality_cell", 400));
            if (obj.has("mini_follow_full")) ed.putBoolean("roaming_mini_follow_full", obj.optBoolean("mini_follow_full"));
            if (obj.has("disable_try_watch_vip_quality")) ed.putBoolean("roaming_disable_try_vip", obj.optBoolean("disable_try_watch_vip_quality"));
            if (obj.has("trial_vip_quality")) {
                boolean trial = obj.optBoolean("trial_vip_quality");
                ed.putBoolean("roaming_trial_vip_quality", trial);
                if (trial) ed.putBoolean("roaming_disable_try_vip", false);
            }
            if (obj.has("prefer_lossless")) ed.putBoolean("roaming_prefer_lossless", obj.optBoolean("prefer_lossless"));
            if (obj.has("clear_audio")) ed.putBoolean("roaming_clear_audio", obj.optBoolean("clear_audio"));
            if (obj.has("remember_lossless_setting")) ed.putBoolean("roaming_remember_lossless", obj.optBoolean("remember_lossless_setting"));
            if (obj.has("custom_subtitle")) ed.putBoolean("roaming_custom_subtitle", obj.optBoolean("custom_subtitle"));
            if (obj.has("auto_select_ai_subtitle")) ed.putBoolean("roaming_auto_select_ai_sub", obj.optBoolean("auto_select_ai_subtitle"));
            if (obj.has("auto_generate_subtitle")) ed.putBoolean("roaming_auto_gen_sub", obj.optBoolean("auto_generate_subtitle"));
            if (obj.has("mini_subtitle")) ed.putBoolean("roaming_mini_subtitle", obj.optBoolean("mini_subtitle"));
            if (obj.has("subtitle_import_save")) ed.putBoolean("roaming_sub_import_save", obj.optBoolean("subtitle_import_save"));
            if (obj.has("danmaku_filter_level")) ed.putInt("roaming_dm_filter_level", Math.max(0, Math.min(10, obj.optInt("danmaku_filter_level", 0))));
            if (obj.has("danmaku_block_keywords")) ed.putString("roaming_dm_block_kw", joinCsv(obj.optJSONArray("danmaku_block_keywords")));
            if (obj.has("disable_vip_dm_colorful")) ed.putBoolean("roaming_disable_vip_dm_colorful", obj.optBoolean("disable_vip_dm_colorful"));
            if (obj.has("default_speed")) ed.putFloat("roaming_default_speed", (float) obj.optDouble("default_speed", 1.0));
            if (obj.has("long_press_speed")) ed.putFloat("right_long_speed", (float) obj.optDouble("long_press_speed", 2.0));
            if (obj.has("remember_playback_speed")) ed.putBoolean("roaming_remember_speed", obj.optBoolean("remember_playback_speed", true));
            if (obj.has("disable_auto_next_play")) ed.putBoolean("roaming_disable_auto_next", obj.optBoolean("disable_auto_next_play"));
            if (obj.has("forbid_player_long_click_accelerate")) ed.putBoolean("roaming_forbid_long_accel", obj.optBoolean("forbid_player_long_click_accelerate"));
            if (obj.has("scale_to_switch_ratio")) ed.putBoolean("roaming_scale_switch_ratio", obj.optBoolean("scale_to_switch_ratio"));
            if (obj.has("release_audio_focus")) ed.putBoolean("roaming_release_audio_focus", obj.optBoolean("release_audio_focus"));
            if (obj.has("allow_mini_play")) ed.putBoolean("roaming_allow_mini_play", obj.optBoolean("allow_mini_play", true));
            if (obj.has("replace_story_video")) ed.putBoolean("roaming_replace_story", obj.optBoolean("replace_story_video"));
            if (obj.has("auto_like")) ed.putBoolean("roaming_auto_like", obj.optBoolean("auto_like"));
            if (obj.has("enable_av")) ed.putBoolean("roaming_enable_av", obj.optBoolean("enable_av"));
            if (obj.has("filter_home_keywords")) ed.putString("roaming_home_filter_kw", joinCsv(obj.optJSONArray("filter_home_keywords")));
            if (obj.has("block_popular_live")) ed.putBoolean("roaming_block_pop_live", obj.optBoolean("block_popular_live"));
            if (obj.has("filter_comment_keywords")) ed.putString("roaming_comment_filter_kw", joinCsv(obj.optJSONArray("filter_comment_keywords")));
            if (obj.has("block_comment_only_at")) ed.putBoolean("roaming_block_comment_at", obj.optBoolean("block_comment_only_at"));
            if (obj.has("block_comment_goods")) ed.putBoolean("roaming_block_comment_goods", obj.optBoolean("block_comment_goods"));
            if (obj.has("uid_copy_no_prefix")) ed.putBoolean("roaming_uid_no_prefix", obj.optBoolean("uid_copy_no_prefix"));
            if (obj.has("force_browser")) ed.putBoolean("roaming_force_browser", obj.optBoolean("force_browser"));
            if (obj.has("sponsor_block")) ed.putBoolean("roaming_sponsor_block", obj.optBoolean("sponsor_block", true));
            if (obj.has("sponsor_server")) ed.putString("roaming_sponsor_server", obj.optString("sponsor_server", DEFAULT_SPONSOR_SERVER));
            ed.putInt(KEY_ROAMING_DEFAULTS_VER, RoamingConfigLogic.DEFAULTS_VERSION).apply();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static final String DEFAULT_SPONSOR_SERVER = "https://bsb.prts.cc/api/skipSegments";

    public java.util.List<String> getRoamingAreaOrder() {
        String raw = sp.getString("roaming_area_order", "hk,tw,th,cn");
        java.util.List<String> out = new java.util.ArrayList<>();
        if (raw != null) {
            for (String p : raw.split("[,，]")) {
                String k = p.trim().toLowerCase(java.util.Locale.ROOT);
                if (("hk".equals(k) || "tw".equals(k) || "th".equals(k) || "cn".equals(k)) && !out.contains(k)) {
                    out.add(k);
                }
            }
        }
        for (String d : new String[]{"hk", "tw", "th", "cn"}) {
            if (!out.contains(d)) out.add(d);
        }
        return out;
    }

    public String getRoamingPreferredArea() {
        java.util.List<String> order = getRoamingAreaOrder();
        return order.isEmpty() ? "hk" : order.get(0);
    }

    public void setRoamingPreferredArea(String area) {
        if (area == null) return;
        String k = area.trim().toLowerCase(java.util.Locale.ROOT);
        if (!("hk".equals(k) || "tw".equals(k) || "th".equals(k) || "cn".equals(k))) return;
        java.util.List<String> next = new java.util.ArrayList<>();
        next.add(k);
        for (String a : getRoamingAreaOrder()) {
            if (!a.equals(k)) next.add(a);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < next.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(next.get(i));
        }
        sp.edit().putString("roaming_area_order", sb.toString()).apply();
    }

    public String getRoamingCustomLink() { return sp.getString("roaming_custom_link", ""); }
    public void setRoamingCustomLink(String v) { sp.edit().putString("roaming_custom_link", v != null ? v.trim() : "").apply(); }

    public boolean isSearchAreaBangumiEnabled() { return sp.getBoolean("roaming_search_area_bangumi", false); }
    public void setSearchAreaBangumiEnabled(boolean v) { sp.edit().putBoolean("roaming_search_area_bangumi", v).apply(); }
    public boolean isSearchAreaMovieEnabled() { return sp.getBoolean("roaming_search_area_movie", false); }
    public void setSearchAreaMovieEnabled(boolean v) { sp.edit().putBoolean("roaming_search_area_movie", v).apply(); }
    public boolean isAddBangumiEnabled() { return sp.getBoolean("roaming_add_bangumi", false); }
    public void setAddBangumiEnabled(boolean v) { sp.edit().putBoolean("roaming_add_bangumi", v).apply(); }
    public boolean isAddMovieEnabled() { return sp.getBoolean("roaming_add_movie", false); }
    public void setAddMovieEnabled(boolean v) { sp.edit().putBoolean("roaming_add_movie", v).apply(); }
    public boolean isAddKoreaEnabled() { return sp.getBoolean("roaming_add_korea", false); }
    public void setAddKoreaEnabled(boolean v) { sp.edit().putBoolean("roaming_add_korea", v).apply(); }
    public boolean isAddThaiAnimationEnabled() { return sp.getBoolean("roaming_add_thai_animation", false); }
    public void setAddThaiAnimationEnabled(boolean v) { sp.edit().putBoolean("roaming_add_thai_animation", v).apply(); }
    public boolean isAddThaiMovieEnabled() { return sp.getBoolean("roaming_add_thai_movie", false); }
    public void setAddThaiMovieEnabled(boolean v) { sp.edit().putBoolean("roaming_add_thai_movie", v).apply(); }
    public boolean isPurifySearchEnabled() { return sp.getBoolean("roaming_purify_search", false); }
    public void setPurifySearchEnabled(boolean v) { sp.edit().putBoolean("roaming_purify_search", v).apply(); }

    public boolean isAllowDownloadEnabled() { return sp.getBoolean("roaming_allow_download", false); }
    public void setAllowDownloadEnabled(boolean v) { sp.edit().putBoolean("roaming_allow_download", v).apply(); }
    public boolean isFixDownloadEnabled() { return sp.getBoolean("roaming_fix_download", false); }
    public void setFixDownloadEnabled(boolean v) { sp.edit().putBoolean("roaming_fix_download", v).apply(); }
    public int getCustomDownloadThread() { return Math.max(1, Math.min(8, sp.getInt("roaming_download_thread", 2))); }
    public void setCustomDownloadThread(int v) { sp.edit().putInt("roaming_download_thread", Math.max(1, Math.min(8, v))).apply(); }

    public String getUposHost() { return sp.getString("roaming_upos_host", ""); }
    public void setUposHost(String v) { sp.edit().putString("roaming_upos_host", v != null ? v.trim() : "").apply(); }
    public boolean isForceUposEnabled() { return sp.getBoolean("roaming_force_upos", false); }
    public void setForceUposEnabled(boolean v) { sp.edit().putBoolean("roaming_force_upos", v).apply(); }
    public boolean isBlockPcdnEnabled() { return sp.getBoolean("roaming_block_pcdn", false); }
    public void setBlockPcdnEnabled(boolean v) { sp.edit().putBoolean("roaming_block_pcdn", v).apply(); }
    public boolean isBlockPcdnLiveEnabled() { return sp.getBoolean("roaming_block_pcdn_live", false); }
    public void setBlockPcdnLiveEnabled(boolean v) { sp.edit().putBoolean("roaming_block_pcdn_live", v).apply(); }

    public int getFullScreenQualityCell() { return sp.getInt("roaming_fs_qn_cell", 64); }
    public void setFullScreenQualityCell(int qn) { sp.edit().putInt("roaming_fs_qn_cell", qn).apply(); }
    public int getHalfScreenQualityWifi() { return sp.getInt("roaming_hs_qn_wifi", 80); }
    public void setHalfScreenQualityWifi(int qn) { sp.edit().putInt("roaming_hs_qn_wifi", qn).apply(); }
    public int getHalfScreenQualityCell() { return sp.getInt("roaming_hs_qn_cell", 64); }
    public void setHalfScreenQualityCell(int qn) { sp.edit().putInt("roaming_hs_qn_cell", qn).apply(); }
    public int getLiveQualityCell() { return sp.getInt("roaming_live_qn_cell", 400); }
    public void setLiveQualityCell(int qn) { sp.edit().putInt("roaming_live_qn_cell", qn).apply(); }
    public boolean isMiniFollowFullEnabled() { return sp.getBoolean("roaming_mini_follow_full", false); }
    public void setMiniFollowFullEnabled(boolean v) { sp.edit().putBoolean("roaming_mini_follow_full", v).apply(); }
    public boolean isDisableTryWatchVipQualityEnabled() { return sp.getBoolean("roaming_disable_try_vip", false); }
    public void setDisableTryWatchVipQualityEnabled(boolean v) {
        SharedPreferences.Editor ed = sp.edit().putBoolean("roaming_disable_try_vip", v);
        if (v) ed.putBoolean("roaming_trial_vip_quality", false);
        ed.apply();
    }
    public boolean isTrialVipQualityEnabled() { return sp.getBoolean("roaming_trial_vip_quality", false); }
    public void setTrialVipQualityEnabled(boolean v) {
        SharedPreferences.Editor ed = sp.edit().putBoolean("roaming_trial_vip_quality", v);
        if (v) ed.putBoolean("roaming_disable_try_vip", false);
        ed.apply();
    }
    public boolean isCustomSubtitleEnabled() { return sp.getBoolean("roaming_custom_subtitle", false); }
    public void setCustomSubtitleEnabled(boolean v) { sp.edit().putBoolean("roaming_custom_subtitle", v).apply(); }
    public boolean isAutoSelectAiSubtitleEnabled() { return sp.getBoolean("roaming_auto_select_ai_sub", false); }
    public void setAutoSelectAiSubtitleEnabled(boolean v) { sp.edit().putBoolean("roaming_auto_select_ai_sub", v).apply(); }
    public boolean isAutoGenerateSubtitleEnabled() { return sp.getBoolean("roaming_auto_gen_sub", false); }
    public void setAutoGenerateSubtitleEnabled(boolean v) { sp.edit().putBoolean("roaming_auto_gen_sub", v).apply(); }
    public boolean isMiniSubtitleEnabled() { return sp.getBoolean("roaming_mini_subtitle", false); }
    public void setMiniSubtitleEnabled(boolean v) { sp.edit().putBoolean("roaming_mini_subtitle", v).apply(); }
    public boolean isSubtitleImportSaveEnabled() { return sp.getBoolean("roaming_sub_import_save", false); }
    public void setSubtitleImportSaveEnabled(boolean v) { sp.edit().putBoolean("roaming_sub_import_save", v).apply(); }
    public int getSubtitleFontSizeSp() { return Math.max(12, Math.min(36, sp.getInt("sub_font_size_sp", 18))); }
    public void setSubtitleFontSizeSp(int v) { sp.edit().putInt("sub_font_size_sp", Math.max(12, Math.min(36, v))).apply(); }
    public int getSubtitleTextColor() { return sp.getInt("sub_text_color", 0xFFFFFFFF); }
    public void setSubtitleTextColor(int c) { sp.edit().putInt("sub_text_color", c).apply(); }
    public int getSubtitleStrokeColor() { return sp.getInt("sub_stroke_color", 0xFF000000); }
    public void setSubtitleStrokeColor(int c) { sp.edit().putInt("sub_stroke_color", c).apply(); }
    public float getSubtitleStrokeWidthDp() { return Math.max(0f, Math.min(6f, sp.getFloat("sub_stroke_width_dp", 2.5f))); }
    public void setSubtitleStrokeWidthDp(float w) { sp.edit().putFloat("sub_stroke_width_dp", Math.max(0f, Math.min(6f, w))).apply(); }
    public int getSubtitleBgColor() { return sp.getInt("sub_bg_color", 0x88000000); }
    public void setSubtitleBgColor(int c) { sp.edit().putInt("sub_bg_color", c).apply(); }
    public boolean isSubtitleRemoveBg() { return sp.getBoolean("sub_remove_bg", false); }
    public void setSubtitleRemoveBg(boolean v) { sp.edit().putBoolean("sub_remove_bg", v).apply(); }
    public int getSubtitleBottomOffsetPercent() { return Math.max(4, Math.min(40, sp.getInt("sub_bottom_offset_pct", 10))); }
    public void setSubtitleBottomOffsetPercent(int v) { sp.edit().putInt("sub_bottom_offset_pct", Math.max(4, Math.min(40, v))).apply(); }
    public boolean isSubtitleBold() { return sp.getBoolean("sub_bold", true); }
    public void setSubtitleBold(boolean v) { sp.edit().putBoolean("sub_bold", v).apply(); }
    public boolean isPreferLosslessEnabled() { return sp.getBoolean("roaming_prefer_lossless", false); }
    public void setPreferLosslessEnabled(boolean v) { sp.edit().putBoolean("roaming_prefer_lossless", v).apply(); }
    public boolean isClearAudioEnabled() { return sp.getBoolean("roaming_clear_audio", false); }
    public void setClearAudioEnabled(boolean v) { sp.edit().putBoolean("roaming_clear_audio", v).apply(); }
    public boolean isRememberLosslessSettingEnabled() { return sp.getBoolean("roaming_remember_lossless", false); }
    public void setRememberLosslessSettingEnabled(boolean v) { sp.edit().putBoolean("roaming_remember_lossless", v).apply(); }
    public int getSavedPreferredAudioId() { return sp.getInt("roaming_saved_audio_id", 0); }
    public void setSavedPreferredAudioId(int id) { sp.edit().putInt("roaming_saved_audio_id", id).apply(); }

    public int getDanmakuFilterLevel() { return Math.max(0, Math.min(10, sp.getInt("roaming_dm_filter_level", 0))); }
    public void setDanmakuFilterLevel(int v) { sp.edit().putInt("roaming_dm_filter_level", Math.max(0, Math.min(10, v))).apply(); }
    public java.util.List<String> getDanmakuBlockKeywords() { return splitCsvList(sp.getString("roaming_dm_block_kw", "")); }
    public String getDanmakuBlockKeywordsRaw() { return sp.getString("roaming_dm_block_kw", ""); }
    public void setDanmakuBlockKeywordsRaw(String csv) { sp.edit().putString("roaming_dm_block_kw", csv != null ? csv.trim() : "").apply(); }
    public boolean isDisableVipDmColorfulEnabled() { return sp.getBoolean("roaming_disable_vip_dm_colorful", false); }
    public void setDisableVipDmColorfulEnabled(boolean v) { sp.edit().putBoolean("roaming_disable_vip_dm_colorful", v).apply(); }

    public float getDefaultSpeed() { return sp.getFloat("roaming_default_speed", 1.0f); }
    public void setDefaultSpeed(float v) {
        float clamped = Math.max(0.25f, Math.min(4.0f, v));
        sp.edit().putFloat("roaming_default_speed", clamped).putFloat("saved_speed", clamped).apply();
    }
    public boolean isRememberPlaybackSpeedEnabled() { return sp.getBoolean("roaming_remember_speed", true); }
    public void setRememberPlaybackSpeedEnabled(boolean v) { sp.edit().putBoolean("roaming_remember_speed", v).apply(); }
    public boolean isDisableAutoNextPlayEnabled() { return sp.getBoolean("roaming_disable_auto_next", false); }
    public void setDisableAutoNextPlayEnabled(boolean v) { sp.edit().putBoolean("roaming_disable_auto_next", v).apply(); }
    public boolean isForbidPlayerLongClickAccelerateEnabled() { return sp.getBoolean("roaming_forbid_long_accel", false); }
    public void setForbidPlayerLongClickAccelerateEnabled(boolean v) { sp.edit().putBoolean("roaming_forbid_long_accel", v).apply(); }
    public boolean isScaleToSwitchRatioEnabled() { return sp.getBoolean("roaming_scale_switch_ratio", false); }
    public void setScaleToSwitchRatioEnabled(boolean v) { sp.edit().putBoolean("roaming_scale_switch_ratio", v).apply(); }
    public boolean isReleaseAudioFocusEnabled() { return sp.getBoolean("roaming_release_audio_focus", false); }
    public void setReleaseAudioFocusEnabled(boolean v) { sp.edit().putBoolean("roaming_release_audio_focus", v).apply(); }
    public boolean isAllowMiniPlayEnabled() { return sp.getBoolean("roaming_allow_mini_play", true); }
    public void setAllowMiniPlayEnabled(boolean v) { sp.edit().putBoolean("roaming_allow_mini_play", v).apply(); }
    public boolean isReplaceStoryVideoEnabled() { return sp.getBoolean("roaming_replace_story", false); }
    public void setReplaceStoryVideoEnabled(boolean v) { sp.edit().putBoolean("roaming_replace_story", v).apply(); }
    public boolean isAutoLikeEnabled() { return sp.getBoolean("roaming_auto_like", false); }
    public void setAutoLikeEnabled(boolean v) { sp.edit().putBoolean("roaming_auto_like", v).apply(); }
    public boolean isEnableAvEnabled() { return sp.getBoolean("roaming_enable_av", false); }
    public void setEnableAvEnabled(boolean v) { sp.edit().putBoolean("roaming_enable_av", v).apply(); }

    public java.util.List<String> getFilterHomeKeywords() { return splitCsvList(sp.getString("roaming_home_filter_kw", "")); }
    public String getFilterHomeKeywordsRaw() { return sp.getString("roaming_home_filter_kw", ""); }
    public void setFilterHomeKeywordsRaw(String csv) { sp.edit().putString("roaming_home_filter_kw", csv != null ? csv.trim() : "").apply(); }
    public boolean isBlockPopularLiveEnabled() { return sp.getBoolean("roaming_block_pop_live", false); }
    public void setBlockPopularLiveEnabled(boolean v) { sp.edit().putBoolean("roaming_block_pop_live", v).apply(); }
    public java.util.List<String> getFilterCommentKeywords() { return splitCsvList(sp.getString("roaming_comment_filter_kw", "")); }
    public String getFilterCommentKeywordsRaw() { return sp.getString("roaming_comment_filter_kw", ""); }
    public void setFilterCommentKeywordsRaw(String csv) { sp.edit().putString("roaming_comment_filter_kw", csv != null ? csv.trim() : "").apply(); }
    public boolean isBlockCommentOnlyAtEnabled() { return sp.getBoolean("roaming_block_comment_at", false); }
    public void setBlockCommentOnlyAtEnabled(boolean v) { sp.edit().putBoolean("roaming_block_comment_at", v).apply(); }
    public boolean isBlockCommentGoodsEnabled() { return sp.getBoolean("roaming_block_comment_goods", false); }
    public void setBlockCommentGoodsEnabled(boolean v) { sp.edit().putBoolean("roaming_block_comment_goods", v).apply(); }
    public boolean isUidCopyNoPrefixEnabled() { return sp.getBoolean("roaming_uid_no_prefix", false); }
    public void setUidCopyNoPrefixEnabled(boolean v) { sp.edit().putBoolean("roaming_uid_no_prefix", v).apply(); }
    public boolean isForceBrowserEnabled() { return sp.getBoolean("roaming_force_browser", false); }
    public void setForceBrowserEnabled(boolean v) { sp.edit().putBoolean("roaming_force_browser", v).apply(); }

    public boolean isSponsorBlockEnabled() { return sp.getBoolean("roaming_sponsor_block", true); }
    public void setSponsorBlockEnabled(boolean v) { sp.edit().putBoolean("roaming_sponsor_block", v).apply(); }
    public String getSponsorServer() {
        String s = sp.getString("roaming_sponsor_server", DEFAULT_SPONSOR_SERVER);
        return (s == null || s.trim().isEmpty()) ? DEFAULT_SPONSOR_SERVER : s.trim();
    }
    public void setSponsorServer(String v) {
        String safe = (v == null || v.trim().isEmpty()) ? DEFAULT_SPONSOR_SERVER : v.trim();
        sp.edit().putString("roaming_sponsor_server", safe).apply();
    }

    private static java.util.List<String> splitCsvList(String raw) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String s : raw.split("[,，\\n]")) {
            String t = s.trim();
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        return out;
    }

    private static org.json.JSONArray toJsonArray(java.util.List<String> list) {
        org.json.JSONArray arr = new org.json.JSONArray();
        if (list != null) {
            for (String s : list) arr.put(s);
        }
        return arr;
    }

    private static String joinCsv(org.json.JSONArray arr) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            String t = arr.optString(i, "").trim();
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(t);
        }
        return sb.toString();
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
