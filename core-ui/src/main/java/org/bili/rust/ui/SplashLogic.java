package org.bili.rust.ui;

import org.bili.rust.bridge.BiliModels;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Pure decision logic for official splash screen duration clamping, legacy id
 * migration, validity windows, cold-start selection priority, and settings summary.
 */
public final class SplashLogic {
    public static final String OFFICIAL_PREFIX = "official:";
    public static final String FILE_PREFIX = "file:";
    public static final int DEFAULT_DURATION_MS = 2500;
    public static final int FALLBACK_DURATION_MS = 1500;
    public static final int MIN_DURATION_MS = 1200;
    public static final int MAX_DURATION_MS = 5000;

    private SplashLogic() {}

    public static final class ColdStartChoice {
        public final String key;
        public final String localPath;
        public final BiliModels.SplashItem item; // null for custom file

        public ColdStartChoice(String key, String localPath, BiliModels.SplashItem item) {
            this.key = key;
            this.localPath = localPath;
            this.item = item;
        }
    }

    public static int clampDurationMs(int durationSec) {
        if (durationSec <= 0) return DEFAULT_DURATION_MS;
        long ms = (long) durationSec * 1000L;
        if (ms < MIN_DURATION_MS) return MIN_DURATION_MS;
        if (ms > MAX_DURATION_MS) return MAX_DURATION_MS;
        return (int) ms;
    }

    public static String officialIdKey(long id) {
        return OFFICIAL_PREFIX + id;
    }

    public static boolean isLegacyPresetId(String id) {
        if (id == null) return false;
        String t = id.trim();
        return t.startsWith("off_") || t.startsWith("vip_");
    }

    public static Set<String> sanitizeSelectedIds(Set<String> raw) {
        Set<String> out = new LinkedHashSet<>();
        if (raw == null) return out;
        for (String id : raw) {
            if (id == null) continue;
            String t = id.trim();
            if (t.isEmpty() || isLegacyPresetId(t)) continue;
            if (t.startsWith(OFFICIAL_PREFIX)) {
                String num = t.substring(OFFICIAL_PREFIX.length());
                try {
                    if (Long.parseLong(num) > 0) out.add(t);
                } catch (NumberFormatException ignored) {}
            } else if (t.startsWith(FILE_PREFIX) && t.length() > FILE_PREFIX.length()) {
                out.add(t);
            }
        }
        return out;
    }

    public static boolean isWithinValidityWindow(long beginTime, long endTime, long nowSec) {
        if (beginTime > 0 && nowSec < beginTime) return false;
        if (endTime > 0 && nowSec > endTime) return false;
        return true;
    }

    public interface FileChecker {
        /** Returns absolute local file path if cached and readable, else null. */
        String pathIfCached(String key);
    }

    /**
     * Selection priority for instant cold start (zero network wait):
     * 1. Cached active easter egg chosen by Rust (within validity window).
     * 2. User-selected cached official or custom images (random among cached).
     * 3. Any cached official image (random among valid cached items).
     * 4. null -> caller shows lightweight brand fallback.
     */
    public static ColdStartChoice chooseColdStartItem(
            BiliModels.SplashBundle cachedBundle,
            Set<String> rawSelectedIds,
            long nowSec,
            FileChecker checker,
            Random random) {
        if (checker == null) return null;
        Random rng = random != null ? random : new Random();

        // 1. Active cached easter egg selected by Rust
        if (cachedBundle != null && cachedBundle.selectedEasterEgg != null) {
            BiliModels.SplashItem egg = cachedBundle.selectedEasterEgg;
            if (egg.id > 0 && isWithinValidityWindow(egg.beginTime, egg.endTime, nowSec)) {
                String key = officialIdKey(egg.id);
                String path = checker.pathIfCached(key);
                if (path != null) {
                    return new ColdStartChoice(key, path, egg);
                }
            }
        }

        Set<String> selected = sanitizeSelectedIds(rawSelectedIds);
        List<ColdStartChoice> selectedCandidates = new ArrayList<>();
        List<ColdStartChoice> allOfficialCandidates = new ArrayList<>();

        if (cachedBundle != null && cachedBundle.items != null) {
            for (BiliModels.SplashItem it : cachedBundle.items) {
                if (it == null || it.id <= 0) continue;
                if (!isWithinValidityWindow(it.beginTime, it.endTime, nowSec)) continue;
                String key = officialIdKey(it.id);
                String path = checker.pathIfCached(key);
                if (path == null) continue;
                ColdStartChoice choice = new ColdStartChoice(key, path, it);
                allOfficialCandidates.add(choice);
                if (selected.contains(key)) {
                    selectedCandidates.add(choice);
                }
            }
        }

        for (String id : selected) {
            if (id.startsWith(FILE_PREFIX)) {
                String path = checker.pathIfCached(id);
                if (path != null) {
                    selectedCandidates.add(new ColdStartChoice(id, path, null));
                }
            }
        }

        if (!selectedCandidates.isEmpty()) {
            return selectedCandidates.get(rng.nextInt(selectedCandidates.size()));
        }
        if (!allOfficialCandidates.isEmpty()) {
            return allOfficialCandidates.get(rng.nextInt(allOfficialCandidates.size()));
        }
        return null;
    }

    public static String formatSettingsSummary(boolean enabled, int selectedCount) {
        if (!enabled) return "已关闭";
        if (selectedCount <= 0) return "已开启 · 自动官方开屏";
        return "已开启 · " + selectedCount + " 张";
    }
}
