package org.bili.rust.ui;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.Context;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Official Bilibili Discover Region catalog & customizable picker.
 * Note: "全部推荐" (rid=0) is ALWAYS pinned first and cannot be disabled.
 */
public final class BiliRegions {
    /** Shared fallback search query for the Bangumi "少儿" sub-tab across all three editions. */
    public static final String KIDS_FALLBACK_QUERY = "少儿动画";

    public static final class Region {
        public final int rid;
        public final String name;

        public Region(int rid, String name) {
            this.rid = rid;
            this.name = name;
        }
    }

    public static final Region[] ALL_SELECTABLE = new Region[]{
            new Region(1, "动画"),
            new Region(13, "番剧"),
            new Region(167, "国创"),
            new Region(3, "音乐"),
            new Region(129, "舞蹈"),
            new Region(4, "游戏"),
            new Region(36, "知识"),
            new Region(188, "科技"),
            new Region(234, "运动"),
            new Region(223, "汽车"),
            new Region(160, "生活"),
            new Region(211, "美食"),
            new Region(217, "动物圈"),
            new Region(119, "鬼畜"),
            new Region(155, "时尚"),
            new Region(5, "娱乐"),
            new Region(181, "影视")
    };

    private BiliRegions() {}

    public static List<Region> getEnabledRegions(Context ctx) {
        String raw = UiPrefs.get(ctx).getEnabledRegionIdsRaw();
        Set<Integer> enabledSet = new HashSet<>();
        if (raw != null && !raw.trim().isEmpty()) {
            for (String p : raw.split(",")) {
                try {
                    enabledSet.add(Integer.parseInt(p.trim()));
                } catch (Exception ignored) {
                }
            }
        }
        List<Region> out = new ArrayList<>();
        for (Region r : ALL_SELECTABLE) {
            if (enabledSet.contains(r.rid)) {
                out.add(r);
            }
        }
        return out;
    }

    public static String getEnabledSummary(Context ctx) {
        List<Region> list = getEnabledRegions(ctx);
        if (list.isEmpty()) return "仅推荐";
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(3, list.size());
        for (int i = 0; i < limit; i++) {
            if (i > 0) sb.append("、");
            sb.append(list.get(i).name);
        }
        if (list.size() > limit) sb.append(" 等 ").append(list.size()).append(" 个");
        return sb.toString();
    }

    public static void showPickerDialog(Context ctx, Runnable onChanged) {
        List<Region> cur = getEnabledRegions(ctx);
        Set<Integer> curSet = new HashSet<>();
        for (Region r : cur) curSet.add(r.rid);

        String[] names = new String[ALL_SELECTABLE.length];
        boolean[] checked = new boolean[ALL_SELECTABLE.length];
        for (int i = 0; i < ALL_SELECTABLE.length; i++) {
            names[i] = ALL_SELECTABLE[i].name;
            checked[i] = curSet.contains(ALL_SELECTABLE[i].rid);
        }

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("自定义发现页分区（推荐固定第一位）")
                .setMultiChoiceItems(names, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setNeutralButton("全选常用", (dialog, which) -> {
                    UiPrefs.get(ctx).setEnabledRegionIdsRaw("1,4,36,188,3,160,211,181");
                    M3Feedback.snackbar(ctx, "已恢复常用分区", Toast.LENGTH_SHORT).show();
                    if (onChanged != null) onChanged.run();
                })
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> {
                    StringBuilder sb = new StringBuilder();
                    int count = 0;
                    for (int i = 0; i < ALL_SELECTABLE.length; i++) {
                        if (checked[i]) {
                            if (count > 0) sb.append(",");
                            sb.append(ALL_SELECTABLE[i].rid);
                            count++;
                        }
                    }
                    UiPrefs.get(ctx).setEnabledRegionIdsRaw(sb.toString());
                    M3Feedback.snackbar(ctx, count == 0 ? "已设为仅显示推荐" : "已启用 " + count + " 个分区", Toast.LENGTH_SHORT).show();
                    if (onChanged != null) onChanged.run();
                })
                .show();
    }
}
