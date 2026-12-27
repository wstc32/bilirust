package org.bili.rust.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.function.Consumer;

/** Official Bilibili emote picker for the comment composer (PiliPlus-style). */
public final class EmotePickerDialog {
    private EmotePickerDialog() {}

    public static void show(View anchor, Consumer<String> onPick) {
        if (anchor == null) return;
        Context ctx = anchor.getContext();
        EmoteManager manager = EmoteManager.getInstance();
        if (!manager.isLoaded()) {
            Toast.makeText(ctx, "表情加载中...", Toast.LENGTH_SHORT).show();
            manager.load(anchor, ok -> {
                if (ok) showPicker(ctx, manager, onPick);
                else Toast.makeText(ctx, "表情加载失败，请稍后重试", Toast.LENGTH_SHORT).show();
            });
        } else {
            showPicker(ctx, manager, onPick);
        }
    }

    private static void showPicker(Context ctx, EmoteManager manager, Consumer<String> onPick) {
        List<EmoteManager.Package> packages = manager.getPackages();
        if (packages.isEmpty()) return;
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (8 * d));

        HorizontalScrollView tabs = new HorizontalScrollView(ctx);
        tabs.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        LinearLayout tabRow = new LinearLayout(ctx);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setGravity(Gravity.CENTER_VERTICAL);
        tabs.addView(tabRow);

        GridView grid = new GridView(ctx);
        grid.setNumColumns(5);
        grid.setVerticalSpacing((int) (6 * d));
        grid.setHorizontalSpacing((int) (6 * d));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);

        final int[] selected = {0};
        final TextView[] tabViews = new TextView[packages.size()];
        Runnable refresh = () -> {
            for (int i = 0; i < tabViews.length; i++) {
                boolean active = (i == selected[0]);
                tabViews[i].setBackgroundResource(active
                        ? org.bili.rust.ui.R.drawable.bg_chip_selected
                        : org.bili.rust.ui.R.drawable.bg_chip_unselected);
                tabViews[i].setTextColor(active ? ThemeHelper.ctaText(ctx) : ThemeHelper.textPrimary(ctx));
                tabViews[i].setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            }
            grid.setAdapter(new EmoteAdapter(ctx, packages.get(selected[0]).emotes));
        };
        for (int i = 0; i < packages.size(); i++) {
            final int idx = i;
            TextView tab = new TextView(ctx);
            tab.setText(packages.get(i).name);
            tab.setTextSize(12.5f);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding((int) (12 * d), (int) (6 * d), (int) (12 * d), (int) (6 * d));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = (int) (6 * d);
            tab.setOnClickListener(v -> {
                selected[0] = idx;
                refresh.run();
            });
            tabViews[i] = tab;
            tabRow.addView(tab, lp);
        }
        root.addView(tabs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (220 * d)));
        refresh.run();

        grid.setOnItemClickListener((parent, view, position, id) -> {
            EmoteManager.Emote emote = packages.get(selected[0]).emotes.get(position);
            if (onPick != null) onPick.accept(emote.text);
        });

        new AlertDialog.Builder(ctx)
                .setTitle("表情")
                .setView(root)
                .setNegativeButton("关闭", null)
                .show();
    }

    private static final class EmoteAdapter extends BaseAdapter {
        private final Context ctx;
        private final List<EmoteManager.Emote> emotes;
        private final float d;

        EmoteAdapter(Context ctx, List<EmoteManager.Emote> emotes) {
            this.ctx = ctx;
            this.emotes = emotes;
            this.d = ctx.getResources().getDisplayMetrics().density;
        }

        @Override public int getCount() { return emotes.size(); }
        @Override public Object getItem(int position) { return emotes.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            EmoteManager.Emote emote = emotes.get(position);
            int size = (int) (42 * d);
            if (emote.url.isEmpty()) {
                TextView tv = convertView instanceof TextView ? (TextView) convertView : new TextView(ctx);
                tv.setText(emote.text.replaceAll("[\\[\\]]", ""));
                tv.setTextSize(10f);
                tv.setGravity(Gravity.CENTER);
                tv.setMaxLines(2);
                tv.setTextColor(ThemeHelper.textPrimary(ctx));
                tv.setLayoutParams(new GridView.LayoutParams(size, size));
                return tv;
            }
            ImageView iv = convertView instanceof ImageView ? (ImageView) convertView : new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setLayoutParams(new GridView.LayoutParams(size, size));
            iv.setPadding((int) (3 * d), (int) (3 * d), (int) (3 * d), (int) (3 * d));
            iv.setContentDescription(emote.text);
            ImageLoader.loadEmote(iv, emote.url);
            return iv;
        }
    }
}
