package org.bili.rust.ui;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persistent UI, Player Gesture, Danmaku, and PiliPlus-parity Settings store.
 */
public final class UiPrefs {
    private static final String PREF = "bili_rust_ui_prefs";
    private final SharedPreferences sp;

    private UiPrefs(Context ctx) {
        this.sp = ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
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
    public boolean isAmbientModeEnabled() { return sp.getBoolean("ambient_mode", true); }
    public void setAmbientModeEnabled(boolean v) { sp.edit().putBoolean("ambient_mode", v).apply(); }

    public boolean isHeatmapEnabled() { return sp.getBoolean("heatmap", true); }
    public void setHeatmapEnabled(boolean v) { sp.edit().putBoolean("heatmap", v).apply(); }

    // Video Quality & HDR/Dolby Activation
    public int getDefaultWifiQn() { return sp.getInt("wifi_qn", 80); }
    public void setDefaultWifiQn(int qn) { sp.edit().putInt("wifi_qn", qn).apply(); }

    public boolean isHdrActivationEnabled() { return sp.getBoolean("hdr_activation", true); }
    public void setHdrActivationEnabled(boolean v) { sp.edit().putBoolean("hdr_activation", v).apply(); }

    // Danmaku
    public float getDanmakuAlpha() { return sp.getFloat("dm_alpha", 0.85f); }
    public void setDanmakuAlpha(float v) { sp.edit().putFloat("dm_alpha", v).apply(); }

    public float getDanmakuSafeZone() { return sp.getFloat("dm_safe_zone", 0.72f); }
    public void setDanmakuSafeZone(float v) { sp.edit().putFloat("dm_safe_zone", v).apply(); }

    public float getDanmakuScale() { return sp.getFloat("dm_scale", 1.0f); }
    public void setDanmakuScale(float v) { sp.edit().putFloat("dm_scale", v).apply(); }

    public float getDanmakuSpeed() { return sp.getFloat("dm_speed", 1.0f); }
    public void setDanmakuSpeed(float v) { sp.edit().putFloat("dm_speed", v).apply(); }

    // Per-tab custom grid columns (0 = Auto adaptive, 1..5 = fixed column count)
    public int getTabColumns(String tabKey) { return sp.getInt("grid_cols_" + tabKey, 0); }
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
    public boolean isFilterCommerceEnabled() { return sp.getBoolean("filter_commerce", true); }
    public void setFilterCommerceEnabled(boolean v) { sp.edit().putBoolean("filter_commerce", v).apply(); }

    // Theme & Background Audio
    public int getThemeMode() { return sp.getInt("theme_mode", 0); } // 0=daylight(pink), 1=night, 2=system
    public void setThemeMode(int mode) { sp.edit().putInt("theme_mode", mode).apply(); }

    public boolean isBackgroundAudioEnabled() { return sp.getBoolean("bg_audio_mode", false); }
    public void setBackgroundAudioEnabled(boolean v) { sp.edit().putBoolean("bg_audio_mode", v).apply(); }

    // Accessibility Care Mode (anti-tremor / larger slop / disable complex gestures)
    public boolean isCareModeEnabled() { return sp.getBoolean("care_mode", false); }
    public void setCareModeEnabled(boolean v) { sp.edit().putBoolean("care_mode", v).apply(); }

    // Playback Speed memory & Resume Progress
    public float getSavedSpeed() { return sp.getFloat("saved_speed", 1.0f); }
    public void setSavedSpeed(float s) { sp.edit().putFloat("saved_speed", s).apply(); }

    public long getVideoProgress(String bvid) {
        if (bvid == null || bvid.isEmpty()) return 0L;
        return sp.getLong("prog_" + bvid, 0L);
    }

    public void saveVideoProgress(String bvid, long posMs) {
        if (bvid == null || bvid.isEmpty() || posMs < 3000L) return;
        sp.edit().putLong("prog_" + bvid, posMs).apply();
    }
}
