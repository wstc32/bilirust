package org.bili.rust.ui;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure Java defaults, parsing, migration rules, and summary formatting
 * for BiliRoaming public/custom server settings.
 */
public final class RoamingConfigLogic {
    public static final String DEFAULT_CN = "bili.nepnep.moe";
    public static final String DEFAULT_HK = "bili.lli.cx, repost.98e.org, bili.nepnep.moe";
    public static final String DEFAULT_TW = "bili.nepnep.moe";
    public static final String DEFAULT_TH = "bili.nepnep.moe";
    public static final int DEFAULTS_VERSION = 1;

    private RoamingConfigLogic() {}

    /**
     * Split a comma-separated server string (ASCII ',' or Chinese '，'),
     * trim whitespace and trailing '/', drop empties, and deduplicate
     * case-insensitively while preserving order.
     */
    public static List<String> parseServerList(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        Set<String> seen = new LinkedHashSet<>();
        String[] parts = raw.split("[,，]");
        for (String part : parts) {
            if (part == null) continue;
            String cleaned = part.trim();
            while (cleaned.endsWith("/")) {
                cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
            }
            if (cleaned.isEmpty()) continue;
            String key = cleaned.toLowerCase(Locale.ROOT);
            if (seen.add(key)) {
                out.add(cleaned);
            }
        }
        return out;
    }

    public static int countConfiguredAreas(String cn, String hk, String tw, String th) {
        int count = 0;
        if (!parseServerList(cn).isEmpty()) count++;
        if (!parseServerList(hk).isEmpty()) count++;
        if (!parseServerList(tw).isEmpty()) count++;
        if (!parseServerList(th).isEmpty()) count++;
        return count;
    }

    public static boolean isDefaultConfig(String cn, String hk, String tw, String th) {
        return sameServerList(cn, DEFAULT_CN)
                && sameServerList(hk, DEFAULT_HK)
                && sameServerList(tw, DEFAULT_TW)
                && sameServerList(th, DEFAULT_TH);
    }

    private static boolean sameServerList(String a, String b) {
        List<String> la = parseServerList(a);
        List<String> lb = parseServerList(b);
        if (la.size() != lb.size()) return false;
        for (int i = 0; i < la.size(); i++) {
            if (!la.get(i).equalsIgnoreCase(lb.get(i))) return false;
        }
        return true;
    }

    public static boolean shouldMigrateToDefaults(int savedVersion, String cn, String hk, String tw, String th) {
        return savedVersion < DEFAULTS_VERSION && countConfiguredAreas(cn, hk, tw, th) == 0;
    }

    public static String formatRowValue(String cn, String hk, String tw, String th) {
        if (isDefaultConfig(cn, hk, tw, th)) {
            return "默认公益源";
        }
        int count = countConfiguredAreas(cn, hk, tw, th);
        if (count == 0) {
            return "仅直连";
        }
        return "已配置 " + count + " 地区";
    }

    public static String formatRowSubtitle(String cn, String hk, String tw, String th) {
        if (isDefaultConfig(cn, hk, tw, th)) {
            return "默认公益源 · 已配置 4/4 地区（支持逗号填多台）";
        }
        int count = countConfiguredAreas(cn, hk, tw, th);
        if (count == 0) {
            return "未配置服务器（仅官方直连）";
        }
        return "已配置 " + count + "/4 地区（自定义）· 支持逗号填多台";
    }

    public static String areaDisplayName(String area) {
        if (area == null) return "HK";
        switch (area.trim().toLowerCase(Locale.ROOT)) {
            case "tw": return "TW";
            case "th": return "TH";
            case "cn": return "CN";
            default: return "HK";
        }
    }

    public static String formatEntrySummary(boolean enabled, String preferredArea,
                                            String cn, String hk, String tw, String th) {
        if (!enabled) {
            return "已关闭";
        }
        return "已开启 · 优先 " + areaDisplayName(preferredArea) + " · "
                + formatRowValue(cn, hk, tw, th);
    }

    public static String uposDisplayName(String host) {
        if (host == null || host.trim().isEmpty() || "$1".equals(host.trim())) {
            return "不替换（默认）";
        }
        String h = host.trim().toLowerCase(Locale.ROOT);
        if (h.contains("mirroraliov")) return "aliov（阿里海外）";
        if (h.contains("mirroralib")) return "alib（阿里）";
        if (h.contains("mirroralio1")) return "alio1（阿里）";
        if (h.contains("mirrorali")) return "ali（阿里）";
        if (h.contains("mirrorbos")) return "bos（百度）";
        if (h.contains("mirrorcosov")) return "cosov（腾讯海外）";
        if (h.contains("mirrorcosb")) return "cosb（腾讯）";
        if (h.contains("mirrorcoso1")) return "coso1（腾讯）";
        if (h.contains("mirrorcos")) return "cos（腾讯）";
        if (h.contains("mirrorhwov")) return "hwov（华为海外）";
        if (h.contains("mirrorhwb")) return "hwb（华为）";
        if (h.contains("mirrorhwo1")) return "hwo1（华为）";
        if (h.contains("mirror08ct")) return "08ct（华为）";
        if (h.contains("mirror08c")) return "08c（华为）";
        if (h.contains("mirror08h")) return "08h（华为）";
        if (h.contains("mirrorhw")) return "hw（华为）";
        if (h.contains("upos-tf-all-hw")) return "tf_hw（华为）";
        if (h.contains("upos-tf-all-tx")) return "tf_tx（腾讯）";
        if (h.contains("akamai")) return "akamai（Akamai海外）";
        if (h.contains("hk-eq-bcache")) return "hk_bcache（Bilibili海外）";
        return host.trim();
    }
}
