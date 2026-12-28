package org.bili.rust.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;

import org.bili.rust.bridge.BiliRepository;

/**
 * Fullscreen standalone Settings Page (replaces modal dialog) with unified daylight/dark styling.
 * Adapts smoothly between Phone (top category chips + rounded cards) and Tablet/TV >=600dp (List-Detail).
 */
public final class SettingsActivity extends AppCompatActivity {
    public static final String EXTRA_IS_TV = "is_tv";
    private static Runnable pendingOnChanged;

    public static void launch(Context ctx, Runnable onChanged, boolean isTv) {
        pendingOnChanged = onChanged;
        Intent i = new Intent(ctx, SettingsActivity.class);
        i.putExtra(EXTRA_IS_TV, isTv);
        if (!(ctx instanceof android.app.Activity)) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        ctx.startActivity(i);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        boolean isTv = getIntent().getBooleanExtra(EXTRA_IS_TV, false);
        if (!isTv) {
            ThemeHelper.applySavedTheme(this);
        }
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        float d = getResources().getDisplayMetrics().density;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        boolean wide = (screenW / d) >= 600f;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(isTv ? 0xFF141519 : ContextCompat.getColor(this, R.color.yt_surface_root));
        DisplaySafeAreaHelper.applySafePadding(root);

        // Unified Top AppBar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding((int) (10 * d), (int) (10 * d), (int) (16 * d), (int) (10 * d));

        ImageView btnBack = new ImageView(this);
        btnBack.setImageResource(R.drawable.ic_bili_back);
        btnBack.setColorFilter(isTv ? 0xFFFFFFFF : ThemeHelper.textPrimary(this));
        btnBack.setPadding((int) (10 * d), (int) (10 * d), (int) (10 * d), (int) (10 * d));
        btnBack.setFocusable(true);
        btnBack.setOnClickListener(v -> finish());
        topBar.addView(btnBack, new LinearLayout.LayoutParams((int) (44 * d), (int) (44 * d)));

        TextView title = new TextView(this);
        title.setText("设置");
        title.setTextColor(isTv ? 0xFFFFFFFF : ThemeHelper.textPrimary(this));
        title.setTextSize(20f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.setMarginStart((int) (6 * d));
        topBar.addView(title, tLp);

        TextView badge = new TextView(this);
        badge.setText(isTv ? "TV 版" : (wide ? "HD 版" : "Go 版"));
        badge.setTextColor(isTv ? 0xFFFF9EBB : ThemeHelper.brandPink(this));
        badge.setTextSize(11.5f);
        badge.setTypeface(null, android.graphics.Typeface.BOLD);
        badge.setBackgroundResource(R.drawable.bg_ghost_pill_active);
        badge.setPadding((int) (10 * d), (int) (5 * d), (int) (10 * d), (int) (5 * d));
        topBar.addView(badge);
        root.addView(topBar);

        View div = new View(this);
        div.setBackgroundColor(isTv ? 0xFF2A2C33 : ContextCompat.getColor(this, R.color.cinema_divider));
        root.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) Math.max(1, d)));

        // Content Host
        UiPrefs prefs = UiPrefs.get(this);
        BiliRepository repo = BiliRepository.get(this);
        String[] groups = SettingsCenterDialog.GROUPS;
        final int[] activeGroup = {isTv ? 1 : 0};

        LinearLayout detailCard = new LinearLayout(this);
        detailCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(isTv ? 0xFF1E2026 : ContextCompat.getColor(this, R.color.cinema_surface_1));
        cardBg.setCornerRadius(16 * d);
        detailCard.setBackground(cardBg);
        detailCard.setPadding((int) (16 * d), (int) (8 * d), (int) (16 * d), (int) (12 * d));

        LinearLayout detailOuter = new LinearLayout(this);
        detailOuter.setOrientation(LinearLayout.VERTICAL);
        detailOuter.setPadding((int) (14 * d), (int) (12 * d), (int) (14 * d), (int) (24 * d));
        detailOuter.addView(detailCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView detailScroll = new ScrollView(this);
        detailScroll.addView(detailOuter);

        LinearLayout navContainer = new LinearLayout(this);
        Runnable notifyChanged = () -> {
            if (pendingOnChanged != null) pendingOnChanged.run();
        };
        // Nav is built once and updated in place: rebuilding it on
        // every selection destroyed the focused view on TV.
        final java.util.List<TextView> navItems = new java.util.ArrayList<>();
        Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            for (int i = 0; i < navItems.size(); i++) {
                TextView item = navItems.get(i);
                int idx = (Integer) item.getTag();
                boolean sel = idx == activeGroup[0];
                item.setSelected(sel);
                item.setTextColor(sel ? 0xFFFF9EBB
                        : (isTv ? 0xFFE7E9EB : ThemeHelper.textPrimary(this)));
                item.setTypeface(null, sel
                        ? android.graphics.Typeface.BOLD
                        : android.graphics.Typeface.NORMAL);
            }
            SettingsCenterDialog.populateGroupInto(this, detailCard, activeGroup[0], prefs, repo, d, notifyChanged, isTv);
        };
        for (int i = 0; i < groups.length; i++) {
            if (isTv && i == 0) continue; // no touch-gesture group on TV
            final int idx = i;
            TextView tab = new TextView(this);
            tab.setText(groups[i]);
            tab.setTag(idx);
            tab.setTextSize(isTv ? 16f : 14f);
            tab.setGravity(Gravity.CENTER_VERTICAL);
            tab.setMinHeight((int) ((isTv ? 56 : 44) * d));
            tab.setPadding((int) (18 * d), (int) (10 * d), (int) (18 * d), (int) (10 * d));
            tab.setFocusable(true);
            tab.setClickable(true);
            tab.setBackgroundResource(isTv
                    ? R.drawable.bg_tv_pill_focus : R.drawable.bg_ghost_pill);
            LinearLayout.LayoutParams lp = wide
                    ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (wide) lp.bottomMargin = (int) (8 * d);
            else lp.setMarginEnd((int) (8 * d));
            tab.setOnClickListener(v -> {
                activeGroup[0] = idx;
                renderRef[0].run();
            });
            navItems.add(tab);
            navContainer.addView(tab, lp);
        }

        if (wide) {
            LinearLayout split = new LinearLayout(this);
            split.setOrientation(LinearLayout.HORIZONTAL);
            navContainer.setOrientation(LinearLayout.VERTICAL);
            navContainer.setPadding((int) (14 * d), (int) (14 * d), (int) (14 * d), (int) (14 * d));
            ScrollView leftScroll = new ScrollView(this);
            leftScroll.addView(navContainer);
            int navW = Math.min((int) (220 * d), (int) (screenW * 0.28f));
            split.addView(leftScroll, new LinearLayout.LayoutParams(navW, ViewGroup.LayoutParams.MATCH_PARENT));

            View vDiv = new View(this);
            vDiv.setBackgroundColor(isTv ? 0xFF2A2C33 : ContextCompat.getColor(this, R.color.cinema_divider));
            split.addView(vDiv, new LinearLayout.LayoutParams((int) Math.max(1, d), ViewGroup.LayoutParams.MATCH_PARENT));
            split.addView(detailScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            root.addView(split, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        } else {
            navContainer.setOrientation(LinearLayout.HORIZONTAL);
            navContainer.setPadding((int) (14 * d), (int) (12 * d), (int) (14 * d), (int) (6 * d));
            HorizontalScrollView hScroll = new HorizontalScrollView(this);
            hScroll.setHorizontalScrollBarEnabled(false);
            hScroll.addView(navContainer);
            root.addView(hScroll);
            root.addView(detailScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        renderRef[0].run();
        setContentView(root);
        if (isTv && !navItems.isEmpty()) {
            // Deterministic initial focus on the active group; RIGHT
            // moves into the detail rows, LEFT returns to the rail.
            for (TextView item : navItems) {
                if ((Integer) item.getTag() == activeGroup[0]) {
                    item.post(item::requestFocus);
                    break;
                }
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (isFinishing() && pendingOnChanged != null) {
            Runnable cb = pendingOnChanged;
            pendingOnChanged = null;
            cb.run();
        }
        super.onDestroy();
    }
}
