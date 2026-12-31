package org.bili.rust.ui;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Followed-users dynamic feed (图文/视频/转发/专栏/直播推荐) for Phone & Tablet,
 * aligned with the official follow page: 全部/视频 tabs, 最常访问 strip
 * (unread row + live row), author pendant/verify, action line, bottom-sheet
 * menu, rich topic/link nodes, forward quote card, cover info overlay.
 * Commerce is silently filtered: paid/charge hidden unless 设置「显示付费内容」
 * is on, ads always hidden, goods degrade to plain text, no VIP badge/pink
 * name, and no "filtered N items" banner is ever shown.
 */
public final class DynamicFeedAdapter extends RecyclerView.Adapter<DynamicFeedAdapter.Holder> {

    public interface OnVideoClickListener { void onVideoClick(BiliModels.VideoCard card); }
    public interface OnLiveClickListener { void onLiveClick(long roomId, String title, String uname); }
    public interface OnAuthorClickListener { void onAuthorClick(BiliModels.DynamicItem item); }
    public interface OnDetailClickListener { void onDetailClick(BiliModels.DynamicItem item); }
    public interface OnCommentClickListener { void onCommentClick(BiliModels.DynamicItem item); }
    /** Tab key: all/video/pgc/article/up; host refetches the feed. */
    public interface OnFeedTabListener { void onFeedTab(String tab); }
    public interface OnLiveListListener { void onLiveList(); }
    /** Host runs the unfollow API; call done.run() on success to drop the UP. */
    public interface OnUnfollowListener { void onUnfollow(BiliModels.DynamicItem item, Runnable done); }
    public interface OnTopicListener { void onTopic(String keyword); }

    private OnDetailClickListener detailListener;
    private OnCommentClickListener commentListener;
    private OnFeedTabListener tabListener;
    private OnLiveListListener liveListListener;
    private OnUnfollowListener unfollowListener;
    private OnTopicListener topicListener;

    public void setOnDetailClickListener(OnDetailClickListener l) { this.detailListener = l; }
    public void setOnCommentClickListener(OnCommentClickListener l) { this.commentListener = l; }
    public void setOnFeedTabListener(OnFeedTabListener l) { this.tabListener = l; }
    public void setOnLiveListListener(OnLiveListListener l) { this.liveListListener = l; }
    public void setOnUnfollowListener(OnUnfollowListener l) { this.unfollowListener = l; }
    public void setOnTopicListener(OnTopicListener l) { this.topicListener = l; }

    private final List<BiliModels.DynamicItem> items = new ArrayList<>();
    private final List<BiliModels.DynamicUp> upList = new ArrayList<>();
    private final Set<String> likedBvids = new HashSet<>();
    private final Set<String> likingBvids = new HashSet<>();
    private boolean upExpanded;
    private String feedTab = "all";
    private long liveUpCount;
    private boolean guestPrompt = false;
    private Runnable onGuestLoginClick;
    private int headerInsetLeft, headerInsetTop, headerInsetRight;
    private int columns = 1;
    private float contentWidthDp = 0f;

    public void setColumns(int cols, float contentWidthDp) {
        int nextCols = Math.max(1, cols);
        if (nextCols != columns || Math.abs(contentWidthDp - this.contentWidthDp) > 1f) {
            columns = nextCols;
            this.contentWidthDp = contentWidthDp;
            notifyDataSetChanged();
        }
    }

    public void setHeaderSafeInsets(int left, int top, int right) {
        if (headerInsetLeft == left && headerInsetTop == top && headerInsetRight == right) return;
        headerInsetLeft = left;
        headerInsetTop = top;
        headerInsetRight = right;
        notifyItemChanged(0);
    }

    public void setGuestPrompt(boolean enabled, Runnable onLoginClick) {
        boolean changed = (this.guestPrompt != enabled) || (this.onGuestLoginClick != onLoginClick);
        this.guestPrompt = enabled;
        this.onGuestLoginClick = onLoginClick;
        if (enabled) {
            items.clear();
            upList.clear();
            liveUpCount = 0;
        }
        if (changed) notifyDataSetChanged();
    }

    private final OnVideoClickListener videoListener;
    private final OnLiveClickListener liveListener;
    private final OnAuthorClickListener authorListener;

    public DynamicFeedAdapter(OnVideoClickListener videoListener,
                              OnLiveClickListener liveListener,
                              OnAuthorClickListener authorListener) {
        this.videoListener = videoListener;
        this.liveListener = liveListener;
        this.authorListener = authorListener;
    }

    public String getFeedTab() { return feedTab; }

    /** Sync tab UI without firing the listener (host-driven switch). */
    public void setFeedTab(String tab) {
        String next = tab != null ? tab : "all";
        if (!next.equals(feedTab)) {
            feedTab = next;
            notifyItemChanged(0);
        }
    }

    public void setUpList(List<BiliModels.DynamicUp> list) { setUpList(list, 0); }

    public void setUpList(List<BiliModels.DynamicUp> list, long liveCount) {
        upList.clear();
        if (list != null) upList.addAll(list);
        liveUpCount = liveCount > 0 ? liveCount
                : upList.stream().filter(u -> u.liveStatus == 1).count();
        notifyDataSetChanged();
    }

    /** Silent commerce/block filtering; never surfaces a count or banner. */
    private List<BiliModels.DynamicItem> visible(Context ctx, List<BiliModels.DynamicItem> raw) {
        List<BiliModels.DynamicItem> out = new ArrayList<>();
        if (raw == null) return out;
        UiPrefs prefs = ctx != null ? UiPrefs.get(ctx) : null;
        boolean showPaid = prefs != null && prefs.isShowPaidContent();
        Set<Long> blocked = prefs != null ? prefs.getBlockedMids() : new HashSet<>();
        for (BiliModels.DynamicItem d : raw) {
            if (DynamicFeedLogic.isVisible(d, showPaid, blocked)
                    && DynamicFeedLogic.matchesTab(d, feedTab)) out.add(d);
        }
        return out;
    }

    private Context lastContext;

    public void setItems(List<BiliModels.DynamicItem> list) {
        items.clear();
        items.addAll(visible(lastContext, list));
        notifyDataSetChanged();
    }

    /** Atomically replace UP strip + dynamic items with a single notifyDataSetChanged(). */
    public void setData(List<BiliModels.DynamicUp> ups, long liveCount,
                        List<BiliModels.DynamicItem> list) {
        upList.clear();
        if (ups != null) upList.addAll(ups);
        liveUpCount = liveCount > 0 ? liveCount
                : upList.stream().filter(u -> u.liveStatus == 1).count();
        items.clear();
        items.addAll(visible(lastContext, list));
        notifyDataSetChanged();
    }

    public int appendItems(List<BiliModels.DynamicItem> list) {
        if (list == null || list.isEmpty()) return 0;
        HashSet<String> seen = new HashSet<>();
        for (BiliModels.DynamicItem d : items) {
            if (d.idStr != null && !d.idStr.isEmpty()) seen.add(d.idStr);
        }
        List<BiliModels.DynamicItem> vis = visible(lastContext, list);
        int start = items.size() + 1;
        int added = 0;
        for (BiliModels.DynamicItem d : vis) {
            if (d.idStr != null && !d.idStr.isEmpty() && !seen.add(d.idStr)) continue;
            items.add(d);
            added++;
        }
        if (added > 0) notifyItemRangeInserted(start, added);
        return added;
    }

    public void removeByMid(long mid) {
        int beforeItems = items.size();
        int beforeUps = upList.size();
        items.removeIf(d -> d.authorMid == mid);
        upList.removeIf(u -> u.mid == mid);
        boolean upsChanged = upList.size() != beforeUps;
        if (upsChanged) {
            liveUpCount = upList.stream().filter(u -> u.liveStatus == 1).count();
        }
        if (items.size() != beforeItems || upsChanged) notifyDataSetChanged();
    }

    @Override
    public int getItemCount() {
        if (guestPrompt && items.isEmpty()) return 2;
        return items.size() + 1;
    }

    @Override
    public int getItemViewType(int position) {
        if (position == 0) return 0;
        if (guestPrompt && items.isEmpty()) return 2;
        return 1;
    }

    @Override
    public void onViewAttachedToWindow(@NonNull Holder holder) {
        super.onViewAttachedToWindow(holder);
        applyStaggeredFullSpan(holder.itemView, holder.getItemViewType());
    }

    private static void applyStaggeredFullSpan(View itemView, int viewType) {
        ViewGroup.LayoutParams lp = itemView.getLayoutParams();
        if (lp instanceof StaggeredGridLayoutManager.LayoutParams) {
            ((StaggeredGridLayoutManager.LayoutParams) lp)
                    .setFullSpan(viewType == 0 || viewType == 2);
        }
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Context ctx = parent.getContext();
        lastContext = ctx;
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (viewType == 1) {
            root.setBackgroundResource(R.drawable.bg_dialog_card);
            root.setPadding(dp(ctx, 12), dp(ctx, 12), dp(ctx, 12), dp(ctx, 10));
            if (columns >= 2) {
                lp.setMarginStart(0);
                lp.setMarginEnd(0);
                lp.topMargin = 0;
                lp.bottomMargin = 0;
            } else {
                float widthDp = ctx.getResources().getDisplayMetrics().widthPixels
                        / Math.max(1f, ctx.getResources().getDisplayMetrics().density);
                int side = dp(ctx, widthDp >= 600f ? 4 : 3);
                lp.setMarginStart(side);
                lp.setMarginEnd(side);
                lp.topMargin = dp(ctx, 2);
                lp.bottomMargin = dp(ctx, 2);
            }
        }
        root.setLayoutParams(lp);
        return new Holder(root);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        Context ctx = holder.itemView.getContext();
        lastContext = ctx;
        int viewType = getItemViewType(position);
        applyStaggeredFullSpan(holder.itemView, viewType);
        LinearLayout root = (LinearLayout) holder.itemView;
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.removeAllViews();
        if (viewType == 1) {
            root.setBackgroundResource(R.drawable.bg_dialog_card);
            root.setPadding(dp(ctx, 12), dp(ctx, 12), dp(ctx, 12), dp(ctx, 10));
            if (root.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) root.getLayoutParams();
                if (columns >= 2) {
                    mlp.setMarginStart(0);
                    mlp.setMarginEnd(0);
                    mlp.topMargin = 0;
                    mlp.bottomMargin = 0;
                } else {
                    float widthDp = ctx.getResources().getDisplayMetrics().widthPixels
                            / Math.max(1f, ctx.getResources().getDisplayMetrics().density);
                    int side = dp(ctx, widthDp >= 600f ? 4 : 3);
                    mlp.setMarginStart(side);
                    mlp.setMarginEnd(side);
                    mlp.topMargin = dp(ctx, 2);
                    mlp.bottomMargin = dp(ctx, 2);
                }
                root.setLayoutParams(mlp);
            }
        }
        if (position == 0) {
            buildHeader(ctx, root);
            return;
        }
        if (viewType == 2) {
            buildGuestEmptyCard(ctx, root);
            return;
        }
        BiliModels.DynamicItem item = items.get(position - 1);
        buildAuthorRow(ctx, root, item, false);
        buildBody(ctx, root, item, false);
        root.setOnClickListener(v -> openItem(item));
        root.setLongClickable(true);
        root.setOnLongClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            showMenuSheet(ctx, item);
            return true;
        });
        root.addView(buildStatRow(ctx, item));
    }

    private void buildGuestEmptyCard(Context ctx, LinearLayout root) {
        root.setOnClickListener(null);
        root.setOnLongClickListener(null);
        root.setLongClickable(false);
        root.setBackground(null);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(ctx, 24), dp(ctx, 56), dp(ctx, 24), dp(ctx, 48));

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(ContextCompat.getColor(ctx, R.color.cinema_surface_2));
        cardBg.setCornerRadius(dp(ctx, 18));
        cardBg.setStroke(Math.max(1, dp(ctx, 1)), ContextCompat.getColor(ctx, R.color.cinema_pill_border));
        card.setBackground(cardBg);
        card.setPadding(dp(ctx, 24), dp(ctx, 28), dp(ctx, 24), dp(ctx, 28));

        int accent = ThemeHelper.accentColor(ctx);
        FrameLayout iconWrap = new FrameLayout(ctx);
        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setShape(GradientDrawable.OVAL);
        iconBg.setColor((accent & 0x00FFFFFF) | 0x20000000);
        iconWrap.setBackground(iconBg);
        ImageView icon = IconHelper.iconView(ctx, R.drawable.ic_bili_dynamic, accent, 24);
        icon.setContentDescription(null);
        FrameLayout.LayoutParams iLp = new FrameLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24));
        iLp.gravity = Gravity.CENTER;
        iconWrap.addView(icon, iLp);
        card.addView(iconWrap, new LinearLayout.LayoutParams(dp(ctx, 52), dp(ctx, 52)));

        TextView title = new TextView(ctx);
        title.setText("登录后查看关注 UP 主动态");
        title.setTextColor(ThemeHelper.textPrimary(ctx));
        title.setTextSize(16f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(ctx, 16);
        card.addView(title, tLp);

        TextView sub = new TextView(ctx);
        sub.setText("第一时间获取关注 UP 主的投稿、图文与直播更新");
        sub.setTextColor(ThemeHelper.textSecondary(ctx));
        sub.setTextSize(13f);
        sub.setGravity(Gravity.CENTER);
        sub.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(ctx, 6);
        card.addView(sub, sLp);

        TextView btnLogin = new TextView(ctx);
        btnLogin.setText("立即登录");
        btnLogin.setTextColor(ThemeHelper.contrastOnColor(accent));
        btnLogin.setTextSize(14f);
        btnLogin.setTypeface(null, android.graphics.Typeface.BOLD);
        btnLogin.setGravity(Gravity.CENTER);
        btnLogin.setMinHeight(dp(ctx, 44));
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(accent);
        btnBg.setCornerRadius(999f * ctx.getResources().getDisplayMetrics().density);
        btnLogin.setBackground(btnBg);
        MotionHelper.addRipple(btnLogin);
        btnLogin.setPadding(dp(ctx, 32), dp(ctx, 10), dp(ctx, 32), dp(ctx, 10));
        btnLogin.setOnClickListener(v -> {
            if (onGuestLoginClick != null) onGuestLoginClick.run();
        });
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(ctx, 20);
        card.addView(btnLogin, bLp);

        root.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** Video/live dynamics go straight to the player; 图文/专栏 to detail. */
    private void openItem(BiliModels.DynamicItem item) {
        if (item.video != null && videoListener != null) {
            videoListener.onVideoClick(item.video);
        } else if (item.liveRoomId > 0 && liveListener != null) {
            liveListener.onLiveClick(item.liveRoomId, item.title, item.authorName);
        } else if (item.forward != null && item.forward.video != null && videoListener != null) {
            videoListener.onVideoClick(item.forward.video);
        } else {
            openDetail(item);
        }
    }

    private void openDetail(BiliModels.DynamicItem item) {
        if (detailListener != null) detailListener.onDetailClick(item);
    }

    // ---- header: tabs + 最常访问 strip ----

    private void buildHeader(Context ctx, LinearLayout root) {
        root.setPadding(0, 0, 0, 0);
        ThemeHelper.Palette p = ThemeHelper.currentPalette(ctx);
        boolean colored = !p.isDark && p.id != 0;
        int headerBg = ThemeHelper.effectiveTopBarBg(ctx);

        LinearLayout topBar = new LinearLayout(ctx);
        topBar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(headerBg);
        int hPad = columns >= 2 ? dp(ctx, 6) : dp(ctx, 12);
        topBar.setPadding(
                hPad + headerInsetLeft,
                dp(ctx, 8) + headerInsetTop,
                hPad + headerInsetRight,
                dp(ctx, 8));
        topBar.addView(buildTab(ctx, "全部", "all", colored, headerBg));
        topBar.addView(buildTab(ctx, "投稿", "video", colored, headerBg));
        topBar.addView(buildTab(ctx, "番剧", "pgc", colored, headerBg));
        topBar.addView(buildTab(ctx, "专栏", "article", colored, headerBg));
        topBar.addView(buildTab(ctx, "UP", "up", colored, headerBg));
        View spacer = new View(ctx);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(
                0, 1, 1f));
        topBar.addView(spacer);
        topBar.addView(buildPublishButton(ctx, colored, headerBg));
        root.addView(topBar);

        if (!upList.isEmpty() && "all".equals(feedTab)) {
            LinearLayout upWrap = new LinearLayout(ctx);
            upWrap.setOrientation(LinearLayout.VERTICAL);
            upWrap.setPadding(
                    hPad + headerInsetLeft,
                    0,
                    hPad + headerInsetRight,
                    dp(ctx, 4));
            buildUpStrip(ctx, upWrap);
            root.addView(upWrap, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    /** Circular + at the right end of the tab row: publish a dynamic. */
    private View buildPublishButton(Context ctx, boolean colored, int headerBg) {
        android.widget.ImageView btn = new android.widget.ImageView(ctx);
        int size = dp(ctx, 40); // >=40dp touch target
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.gravity = Gravity.CENTER_VERTICAL;
        btn.setLayoutParams(lp);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        int iconColor;
        if (colored) {
            int fg = ThemeHelper.contrastOnColor(headerBg);
            bg.setColor((fg & 0x00FFFFFF) | 0x26000000);
            iconColor = fg;
        } else {
            int accent = ThemeHelper.brandPink(ctx);
            bg.setColor(accent);
            iconColor = ThemeHelper.contrastOnColor(accent);
        }
        btn.setBackground(bg);
        btn.setImageResource(R.drawable.ic_line_plus);
        btn.setImageTintList(android.content.res.ColorStateList.valueOf(iconColor));
        btn.setPadding(dp(ctx, 11), dp(ctx, 11), dp(ctx, 11), dp(ctx, 11));
        MotionHelper.addRipple(btn);
        btn.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        btn.setClickable(true);
        btn.setContentDescription("发布动态");
        btn.setOnClickListener(v -> MotionHelper.startWithSlide(ctx,
                new android.content.Intent(ctx, PublishDynamicActivity.class)));
        return btn;
    }

    private View buildTab(Context ctx, String label, String tabKey, boolean colored, int headerBg) {
        boolean selected = tabKey.equals(feedTab);
        LinearLayout tab = new LinearLayout(ctx);
        tab.setOrientation(LinearLayout.VERTICAL);
        tab.setGravity(Gravity.CENTER_HORIZONTAL);
        float widthDp = ctx.getResources().getDisplayMetrics().widthPixels
                / ctx.getResources().getDisplayMetrics().density;
        float scale = CompactLayoutLogic.crowdScale(widthDp);
        tab.setPadding(dp(ctx, 9 * scale), dp(ctx, 8), dp(ctx, 9 * scale), dp(ctx, 2));
        tab.setMinimumHeight(dp(ctx, 40));
        tab.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tab.setMinimumWidth(dp(ctx, widthDp < 360f ? 44 : 52));
        int selColor = colored ? ThemeHelper.contrastOnColor(headerBg) : primary(ctx);
        int normColor = colored ? ThemeHelper.secondaryOnColor(headerBg) : secondary(ctx);
        int barColor = colored ? ThemeHelper.contrastOnColor(headerBg) : ThemeHelper.brandPink(ctx);
        TextView tv = text(ctx, label, 15.5f * scale,
                selected ? selColor : normColor, true);
        tv.setSingleLine(true);
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tab.addView(tv);
        View bar = new View(ctx);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(selected ? barColor : Color.TRANSPARENT);
        bg.setCornerRadius(dp(ctx, 999));
        bar.setBackground(bg);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(ctx, 22), dp(ctx, 3));
        barLp.topMargin = dp(ctx, 4);
        bar.setLayoutParams(barLp);
        tab.addView(bar);
        tab.setClickable(true);
        MotionHelper.addRipple(tab);
        tab.setContentDescription(label + "动态");
        tab.setOnClickListener(v -> {
            if (tabKey.equals(feedTab)) return;
            feedTab = tabKey;
            notifyItemChanged(0);
            if (tabListener != null) tabListener.onFeedTab(tabKey);
        });
        return tab;
    }

    private void buildUpStrip(Context ctx, LinearLayout root) {
        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams titleLp = wrapLp();
        titleLp.topMargin = dp(ctx, 8);
        titleRow.setLayoutParams(titleLp);
        TextView title = text(ctx, "最常访问", 14f, primary(ctx), true);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(title);
        if (liveUpCount > 0) {
            TextView live = text(ctx, liveUpCount + "人直播中", 12.5f,
                    ThemeHelper.brandPink(ctx), false);
            live.setPadding(dp(ctx, 8), dp(ctx, 8), dp(ctx, 2), dp(ctx, 8));
            live.setClickable(true);
            live.setContentDescription("查看直播列表");
            live.setOnClickListener(v -> {
                if (liveListListener != null) liveListListener.onLiveList();
            });
            titleRow.addView(live);
        }
        TextView more = text(ctx, upExpanded ? "收起" : "更多", 12.5f, secondary(ctx), false);
        IconHelper.compoundEnd(more, upExpanded ? R.drawable.ic_line_chevron_up
                : R.drawable.ic_line_chevron_right, secondary(ctx), 14);
        more.setGravity(Gravity.CENTER_VERTICAL);
        more.setMinHeight(dp(ctx, 40));
        more.setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 2), dp(ctx, 6));
        more.setClickable(true);
        more.setOnClickListener(v -> {
            upExpanded = !upExpanded;
            notifyItemChanged(0);
        });
        titleRow.addView(more);
        root.addView(titleRow);

        if (upExpanded) {
            int perRow = columns >= 2
                    ? Math.max(5, (int) (Math.max(360f, contentWidthDp) / 76f))
                    : 5;
            LinearLayout row = null;
            for (int i = 0; i < upList.size(); i++) {
                if (i % perRow == 0) {
                    row = new LinearLayout(ctx);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    root.addView(row);
                }
                View cell = buildUpCell(ctx, upList.get(i));
                cell.setLayoutParams(new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(cell);
            }
            return;
        }
        List<BiliModels.DynamicUp> unread = new ArrayList<>();
        List<BiliModels.DynamicUp> live = new ArrayList<>();
        List<BiliModels.DynamicUp> rest = new ArrayList<>();
        for (BiliModels.DynamicUp up : upList) {
            if (up.hasUpdate) unread.add(up);
            if (up.liveStatus == 1 && up.liveRoomId > 0) live.add(up);
            if (!up.hasUpdate && up.liveStatus != 1) rest.add(up);
        }
        // Row 1: unread (fallback rest/all), row 2: live. Each scrolls alone.
        List<BiliModels.DynamicUp> row1 = !unread.isEmpty() ? unread
                : (!live.isEmpty() ? rest : upList);
        if (!row1.isEmpty()) root.addView(buildUpRow(ctx, row1));
        if (!live.isEmpty()) root.addView(buildUpRow(ctx, live));
    }

    private View buildUpRow(Context ctx, List<BiliModels.DynamicUp> ups) {
        HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setClipChildren(false);
        hsv.setClipToPadding(false);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        for (BiliModels.DynamicUp up : ups) row.addView(buildUpCell(ctx, up));
        hsv.addView(row);
        return hsv;
    }

    private View buildUpCell(Context ctx, BiliModels.DynamicUp up) {
        boolean isLive = up.liveStatus == 1 && up.liveRoomId > 0;
        LinearLayout cell = new LinearLayout(ctx);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setClipChildren(false);
        cell.setClipToPadding(false);
        cell.setPadding(dp(ctx, 4), dp(ctx, 6), dp(ctx, 4), dp(ctx, 4));
        LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(
                dp(ctx, 68), ViewGroup.LayoutParams.WRAP_CONTENT);
        cellLp.setMarginEnd(dp(ctx, 8));
        cell.setLayoutParams(cellLp);
        cell.addView(buildAvatar(ctx, up.face, up.pendant, up.officialType, 50, isLive, up.hasUpdate));
        if (isLive) {
            LiveBadgeView badge = new LiveBadgeView(ctx, 10f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(ctx, -9);
            badge.setLayoutParams(lp);
            badge.setClickable(true);
            badge.setContentDescription("进入直播间");
            badge.setOnClickListener(v -> {
                if (liveListener != null) liveListener.onLiveClick(up.liveRoomId, "", up.name);
            });
            cell.addView(badge);
        }
        TextView name = text(ctx, up.name != null ? up.name : "", 11f, primary(ctx), false);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nameLp = wrapLp();
        nameLp.topMargin = dp(ctx, isLive ? 2 : 4);
        name.setLayoutParams(nameLp);
        cell.addView(name);
        cell.setClickable(true);
        cell.setOnClickListener(v -> {
            if (isLive && liveListener != null) {
                liveListener.onLiveClick(up.liveRoomId, "", up.name);
            } else if (authorListener != null) {
                BiliModels.DynamicItem synthetic = new BiliModels.DynamicItem();
                synthetic.authorMid = up.mid;
                synthetic.authorName = up.name;
                synthetic.authorFace = up.face;
                synthetic.authorPendant = up.pendant;
                synthetic.authorOfficialType = up.officialType;
                authorListener.onAuthorClick(synthetic);
            }
        });
        return cell;
    }

    /** Avatar + pendant frame overlay + official bolt badge; no VIP badge. */
    private View buildAvatar(Context ctx, String face, String pendant, int officialType,
                             int sizeDp, boolean liveRing, boolean unreadDot) {
        FrameLayout wrap = new FrameLayout(ctx);
        wrap.setClipChildren(false);
        wrap.setClipToPadding(false);
        int wrapSize = dp(ctx, sizeDp + 8);
        wrap.setLayoutParams(new LinearLayout.LayoutParams(wrapSize, wrapSize));
        if (liveRing) {
            View ring = new View(ctx);
            GradientDrawable ringBg = new GradientDrawable();
            ringBg.setShape(GradientDrawable.OVAL);
            ringBg.setColor(Color.TRANSPARENT);
            ringBg.setStroke(dp(ctx, 2), ThemeHelper.brandPink(ctx));
            ring.setBackground(ringBg);
            FrameLayout.LayoutParams ringLp = new FrameLayout.LayoutParams(
                    dp(ctx, sizeDp + 4), dp(ctx, sizeDp + 4));
            ringLp.gravity = Gravity.CENTER;
            wrap.addView(ring, ringLp);
        }
        ImageView avatar = new ImageView(ctx);
        avatar.setBackgroundResource(R.drawable.bg_circle_avatar);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        FrameLayout.LayoutParams avatarLp = new FrameLayout.LayoutParams(
                dp(ctx, sizeDp), dp(ctx, sizeDp));
        avatarLp.gravity = Gravity.CENTER;
        avatar.setLayoutParams(avatarLp);
        if (face != null && !face.isEmpty()) {
            ImageLoader.loadCircle(avatar, face);
        } else {
            avatar.setImageResource(R.drawable.ic_bili_person);
            avatar.setImageTintList(android.content.res.ColorStateList.valueOf(
                    ThemeHelper.textSecondary(ctx)));
            int pad = dp(ctx, sizeDp / 4);
            avatar.setPadding(pad, pad, pad, pad);
        }
        wrap.addView(avatar);
        if (pendant != null && !pendant.isEmpty()) {
            ImageView frame = new ImageView(ctx);
            frame.setScaleType(ImageView.ScaleType.FIT_CENTER);
            FrameLayout.LayoutParams frameLp = new FrameLayout.LayoutParams(
                    dp(ctx, sizeDp + 18), dp(ctx, sizeDp + 18));
            frameLp.gravity = Gravity.CENTER;
            frame.setLayoutParams(frameLp);
            ImageLoader.load(frame, pendant);
            frame.setElevation(dp(ctx, 4));
            wrap.addView(frame);
            frame.bringToFront();
        }
        if (officialType >= 0) {
            ImageView badge = IconHelper.iconView(ctx, R.drawable.ic_line_bolt, 0xFFFFFFFF, 10);
            badge.setPadding(dp(ctx, 3), dp(ctx, 3), dp(ctx, 3), dp(ctx, 3));
            badge.setContentDescription("认证");
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            // Personal verify amber, institution blue (official convention).
            bg.setColor(officialType == 1 ? 0xFF00AEEC : 0xFFF5A623);
            badge.setBackground(bg);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(ctx, 16), dp(ctx, 16));
            lp.gravity = Gravity.BOTTOM | Gravity.END;
            wrap.addView(badge, lp);
        }
        if (unreadDot) {
            View dot = new View(ctx);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(ThemeHelper.brandPink(ctx));
            dotBg.setStroke(Math.max(1, dp(ctx, 1.5f)),
                    ContextCompat.getColor(ctx, R.color.yt_surface_root));
            dot.setBackground(dotBg);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(ctx, 9), dp(ctx, 9));
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.topMargin = dp(ctx, 4);
            lp.setMarginEnd(dp(ctx, 4));
            wrap.addView(dot, lp);
        }
        return wrap;
    }

    // ---- author row + menu ----

    private void buildAuthorRow(Context ctx, LinearLayout parent,
                                BiliModels.DynamicItem item, boolean embedded) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.addView(buildAvatar(ctx, item.authorFace, item.authorPendant,
                item.authorOfficialType, embedded ? 28 : 36, false, false));

        LinearLayout nameCol = new LinearLayout(ctx);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.setMarginStart(dp(ctx, 8));
        nameCol.setLayoutParams(nameLp);
        // Normal name colour always: VIP pink is not rendered.
        TextView name = text(ctx,
                item.authorName != null ? item.authorName : "",
                embedded ? 13.5f : 15f, primary(ctx), true);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameCol.addView(name);
        String when = timeLabel(item);
        String action = item.actionText != null ? item.actionText.trim() : "";
        String sub = when.isEmpty() ? action
                : (action.isEmpty() ? when : when + " · " + action);
        if (!sub.isEmpty()) nameCol.addView(text(ctx, sub, 11.5f, secondary(ctx), false));
        row.addView(nameCol);

        if (!embedded && item.decorationUrl != null && !item.decorationUrl.isEmpty()) {
            float screenWDp = ctx.getResources().getDisplayMetrics().widthPixels
                    / ctx.getResources().getDisplayMetrics().density;
            if (screenWDp >= 340f) {
                int decorW = Math.min(120, Math.round(screenWDp * 0.28f));
                ImageView decor = new ImageView(ctx);
                decor.setScaleType(ImageView.ScaleType.FIT_END);
                LinearLayout.LayoutParams decorLp =
                        new LinearLayout.LayoutParams(dp(ctx, decorW), dp(ctx, Math.round(decorW * 0.45f)));
                decorLp.setMarginStart(dp(ctx, 6));
                decor.setLayoutParams(decorLp);
                decor.setElevation(dp(ctx, 4));
                ImageLoader.load(decor, item.decorationUrl);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                row.addView(decor);
                decor.bringToFront();
            }
        }
        if (item.liveRoomId > 0 && item.liveStatus != 0 && !embedded) {
            LiveBadgeView chip = new LiveBadgeView(ctx, 11f);
            chip.setClickable(true);
            chip.setContentDescription("进入直播间");
            chip.setOnClickListener(v -> {
                if (liveListener != null) {
                    liveListener.onLiveClick(item.liveRoomId, item.title, item.authorName);
                }
            });
            row.addView(chip);
        }
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child instanceof ImageView && child.getElevation() >= dp(ctx, 4)) {
                child.bringToFront();
            }
        }
        if (authorListener != null && item.authorMid > 0) {
            row.setClickable(true);
            row.setOnClickListener(v -> authorListener.onAuthorClick(item));
        }
        if (!embedded) {
            row.setLongClickable(true);
            row.setOnLongClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                showMenuSheet(ctx, item);
                return true;
            });
        }
        parent.addView(row);
    }

    private static String dynamicLink(BiliModels.DynamicItem item) {
        if (item.video != null && item.video.bvid != null && !item.video.bvid.isEmpty()) {
            return "https://www.bilibili.com/video/" + item.video.bvid;
        }
        return "https://t.bilibili.com/" + (item.idStr != null ? item.idStr : "");
    }

    /** Official-style bottom sheet: icon + label rows + cancel. */
    private void showMenuSheet(Context ctx, BiliModels.DynamicItem item) {
        Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout sheet = new LinearLayout(ctx);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundResource(R.drawable.bg_dialog_card);
        sheet.setPadding(0, dp(ctx, 10), 0, dp(ctx, 10));

        boolean isVideo = item.video != null && item.video.bvid != null
                && !item.video.bvid.isEmpty();
        if (isVideo) {
            sheet.addView(menuRow(ctx, R.drawable.ic_line_clock, "稍后再看", () -> {
                dialog.dismiss();
                BiliRepository.get(ctx).addWatchLater(item.video.bvid,
                        new BiliRepository.Callback<Boolean>() {
                            @Override public void onSuccess(Boolean data) {
                                M3Feedback.snackbar(ctx, "已加入稍后再看", Toast.LENGTH_SHORT).show();
                            }
                            @Override public void onError(String message) {
                                M3Feedback.snackbar(ctx, "加入失败: " + message, Toast.LENGTH_SHORT).show();
                            }
                        });
            }));
            boolean autoplay = UiPrefs.get(ctx).isAutoplayEnabled();
            sheet.addView(menuRow(ctx, R.drawable.ic_line_play, autoplay ? "自动播放已开启" : "前往开启自动播放", () -> {
                dialog.dismiss();
                SettingsCenterDialog.show(ctx, null);
            }));
        }
        sheet.addView(menuRow(ctx, R.drawable.ic_line_share, "分享", () -> {
            dialog.dismiss();
            String title = item.video != null && item.video.title != null
                    && !item.video.title.isEmpty() ? item.video.title
                    : (item.title != null && !item.title.isEmpty() ? item.title
                    : (item.text != null ? item.text : "哔哩哔哩动态"));
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, title);
            send.putExtra(Intent.EXTRA_TEXT, title + "\n" + dynamicLink(item));
            try {
                ctx.startActivity(Intent.createChooser(send, "分享"));
            } catch (Exception e) {
                copyText(ctx, dynamicLink(item), "链接已复制");
            }
        }));
        if (item.authorMid > 0) {
            sheet.addView(menuRow(ctx, R.drawable.ic_line_unfollow, "取消关注", () -> {
                dialog.dismiss();
                confirmUnfollow(ctx, item);
            }));
        }
        sheet.addView(menuRow(ctx, R.drawable.ic_line_flag, "举报", () -> {
            dialog.dismiss();
            // No verified report API: degrade to the official dynamic page,
            // where the report entry lives. Never fake a submission.
            M3Feedback.snackbar(ctx, "将在官方动态页打开，可在页面内举报", Toast.LENGTH_SHORT).show();
            openUrl(ctx, "https://t.bilibili.com/" + (item.idStr != null ? item.idStr : ""));
        }));
        // Secondary (kept from earlier spec, below the official five).
        if (item.authorMid > 0) {
            sheet.addView(menuRow(ctx, R.drawable.ic_line_ban, "不看TA", () -> {
                dialog.dismiss();
                UiPrefs.get(ctx).blockMid(item.authorMid);
                removeByMid(item.authorMid);
                M3Feedback.snackbar(ctx, "已屏蔽该UP主的动态", Toast.LENGTH_SHORT).show();
            }));
        }
        sheet.addView(menuRow(ctx, R.drawable.ic_line_link, "复制链接", () -> {
            dialog.dismiss();
            copyText(ctx, dynamicLink(item), "链接已复制");
        }));

        TextView cancel = text(ctx, "取消", 15f, primary(ctx), false);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dp(ctx, 14), 0, dp(ctx, 10));
        cancel.setClickable(true);
        cancel.setOnClickListener(v -> dialog.dismiss());
        sheet.addView(cancel);

        dialog.setContentView(sheet);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        MotionHelper.applySheetAnimation(dialog);
        dialog.show();
    }

    private View menuRow(Context ctx, int icon, String label, Runnable action) {
        return IconHelper.menuRow(ctx, icon, label, false, false, v -> action.run());
    }

    private void confirmUnfollow(Context ctx, BiliModels.DynamicItem item) {
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("取消关注")
                .setMessage("确定取消关注「" + item.authorName + "」吗？其动态将不再出现在关注流中。")
                .setNegativeButton("再想想", null)
                .setPositiveButton("取消关注", (d, w) -> {
                    if (unfollowListener != null) {
                        unfollowListener.onUnfollow(item, () -> removeByMid(item.authorMid));
                    } else {
                        M3Feedback.snackbar(ctx, "当前页面不支持取消关注", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private static void copyText(Context ctx, String text, String toast) {
        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("bilibili", text));
        M3Feedback.snackbar(ctx, toast, Toast.LENGTH_SHORT).show();
    }

    private static void openUrl(Context ctx, String url) {
        if (url == null || url.isEmpty()) return;
        try {
            ctx.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            copyText(ctx, url, "链接已复制");
        }
    }

    // ---- body ----

    private void buildBody(Context ctx, LinearLayout parent,
                           BiliModels.DynamicItem item, boolean embedded) {
        if (item.isArticle) {
            parent.addView(buildArticleCard(ctx, item));
            return;
        }
        DynamicFeedLogic.BodyPlan plan = DynamicFeedLogic.planBody(
                item.title, item.text, item.images.size());
        if (plan.showTitle && item.video == null && item.liveRoomId <= 0
                && item.forward == null) {
            TextView title = text(ctx, item.title.trim(), 15.5f, primary(ctx), true);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = wrapLp();
            lp.topMargin = dp(ctx, 8);
            title.setLayoutParams(lp);
            parent.addView(title);
        }
        if (plan.showBody) {
            TextView body = text(ctx, "", 14.5f, primary(ctx), false);
            RichTextHelper.apply(body, item.segments, item.text.trim(),
                    seg -> onSegmentClick(ctx, seg));
            body.setLineSpacing(0, 1.3f);
            body.setMaxLines(DynamicFeedLogic.bodyMaxLines(columns, embedded));
            body.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = wrapLp();
            lp.topMargin = dp(ctx, 8);
            body.setLayoutParams(lp);
            parent.addView(body);
            if (DynamicFeedLogic.needsFullText(item.text, columns)) {
                TextView full = text(ctx, "全文", 14f, ThemeHelper.accentColor(ctx), false);
                full.setPadding(0, dp(ctx, 2), dp(ctx, 16), dp(ctx, 2));
                full.setClickable(true);
                full.setOnClickListener(v -> openDetail(item));
                parent.addView(full);
            }
        }
        if (item.video != null) {
            parent.addView(embedded ? buildVideoSmallCard(ctx, item.video)
                    : buildVideoCard(ctx, item.video));
        } else if (item.liveRoomId > 0) {
            parent.addView(buildLiveCard(ctx, item));
        } else if (!item.images.isEmpty()) {
            parent.addView(buildImageGrid(ctx, item));
        }
        // Goods degrade to one plain-text line; no card, no purchase entry.
        if (item.goodsTitle != null && !item.goodsTitle.trim().isEmpty()
                && (item.text == null || !item.text.contains(item.goodsTitle.trim()))) {
            TextView goods = text(ctx, "商品：" + item.goodsTitle.trim(),
                    12.5f, secondary(ctx), false);
            goods.setMaxLines(1);
            goods.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = wrapLp();
            lp.topMargin = dp(ctx, 8);
            goods.setLayoutParams(lp);
            parent.addView(goods);
        }
        if (item.forward != null) parent.addView(buildForwardCard(ctx, item.forward));
    }

    private void onSegmentClick(Context ctx, BiliModels.RichSegment seg) {
        if ("topic".equals(seg.kind)) {
            String keyword = DynamicFeedLogic.topicKeyword(seg.text);
            if (topicListener != null && !keyword.isEmpty()) {
                topicListener.onTopic(keyword);
            } else {
                M3Feedback.snackbar(ctx, seg.text, Toast.LENGTH_SHORT).show();
            }
        } else if ("at".equals(seg.kind) && seg.rid > 0 && authorListener != null) {
            BiliModels.DynamicItem synthetic = new BiliModels.DynamicItem();
            synthetic.authorMid = seg.rid;
            synthetic.authorName = seg.text != null ? seg.text.replace("@", "") : "";
            authorListener.onAuthorClick(synthetic);
        } else if ("web".equals(seg.kind)) {
            String url = seg.jumpUrl != null && !seg.jumpUrl.isEmpty() ? seg.jumpUrl : seg.text;
            LinkRouter.dispatch(ctx, url, new LinkRouter.Host() {
                @Override public void onVideo(BiliModels.VideoCard card) {
                    if (videoListener != null) videoListener.onVideoClick(card);
                }
                @Override public void onLive(long roomId) {
                    if (liveListener != null) liveListener.onLiveClick(roomId, "", "");
                }
                @Override public void onDynamic(String idStr) {
                    LinkRouter.openDynamic(ctx, idStr,
                            card -> { if (videoListener != null) videoListener.onVideoClick(card); },
                            (roomId, title, uname) -> {
                                if (liveListener != null) liveListener.onLiveClick(roomId, title, uname);
                            });
                }
                @Override public void onSpace(long mid) {
                    if (authorListener != null) {
                        BiliModels.DynamicItem synthetic = new BiliModels.DynamicItem();
                        synthetic.authorMid = mid;
                        authorListener.onAuthorClick(synthetic);
                    }
                }
            });
        }
    }

    /** Forwarded original as a quote card (video/article/image/text). */
    private View buildForwardCard(Context ctx, BiliModels.DynamicItem fwd) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(ContextCompat.getColor(ctx, R.color.cinema_surface_2));
        bg.setCornerRadius(dp(ctx, 12));
        box.setBackground(bg);
        box.setPadding(dp(ctx, 10), dp(ctx, 10), dp(ctx, 10), dp(ctx, 10));
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(ctx, 8);
        box.setLayoutParams(lp);
        buildAuthorRow(ctx, box, fwd, true);
        // Nested forward inside the original: text summary only, no recursion.
        BiliModels.DynamicItem shallow = fwd;
        if (fwd.forward != null) {
            shallow = copyShallow(fwd);
            shallow.forward = null;
            if ((shallow.text == null || shallow.text.isEmpty())
                    && fwd.forward.text != null) {
                shallow.text = fwd.forward.text;
                shallow.segments.clear();
                shallow.segments.addAll(fwd.forward.segments);
            }
        }
        buildBody(ctx, box, shallow, true);
        box.setClickable(true);
        box.setOnClickListener(v -> openItem(fwd));
        return box;
    }

    private static BiliModels.DynamicItem copyShallow(BiliModels.DynamicItem src) {
        BiliModels.DynamicItem d = new BiliModels.DynamicItem();
        d.idStr = src.idStr; d.kind = src.kind; d.authorName = src.authorName;
        d.authorMid = src.authorMid; d.authorFace = src.authorFace;
        d.authorPendant = src.authorPendant; d.authorOfficialType = src.authorOfficialType;
        d.pubTs = src.pubTs; d.pubTime = src.pubTime; d.actionText = src.actionText;
        d.text = src.text; d.segments.addAll(src.segments); d.title = src.title;
        d.images.addAll(src.images); d.imageMetas.addAll(src.imageMetas);
        d.video = src.video; d.liveRoomId = src.liveRoomId; d.liveStatus = src.liveStatus;
        d.liveOnline = src.liveOnline; d.isArticle = src.isArticle;
        d.articleId = src.articleId; d.articleSummary = src.articleSummary;
        d.articleCover = src.articleCover; d.articleView = src.articleView;
        d.goodsTitle = src.goodsTitle;
        return d;
    }

    private void onStatClick(Context ctx, BiliModels.DynamicItem item, int idx, TextView tv) {
        if (idx == 1) { // 评论 -> detail comments
            if (commentListener != null) commentListener.onCommentClick(item);
            else openDetail(item);
            return;
        }
        if (idx == 0) { // 转发 -> system share
            String link = item.video != null && item.video.bvid != null && !item.video.bvid.isEmpty()
                    ? "https://www.bilibili.com/video/" + item.video.bvid
                    : "https://t.bilibili.com/" + item.idStr;
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, (item.title != null ? item.title + " " : "") + link);
            try { ctx.startActivity(Intent.createChooser(send, "转发")); }
            catch (Exception e) { copyText(ctx, link, "链接已复制"); }
            return;
        }
        // 点赞: video dynamics like the video; others open detail.
        if (item.video != null && item.video.bvid != null && !item.video.bvid.isEmpty()) {
            final String bvid = item.video.bvid;
            if (!likingBvids.add(bvid)) return;
            final boolean wasLiked = likedBvids.contains(bvid);
            org.bili.rust.bridge.BiliRepository.get(ctx).likeVideo(bvid, !wasLiked,
                new org.bili.rust.bridge.BiliRepository.Callback<Boolean>() {
                    @Override public void onSuccess(Boolean ok) {
                        likingBvids.remove(bvid);
                        if (wasLiked) likedBvids.remove(bvid);
                        else likedBvids.add(bvid);
                        long n = Math.max(0, item.likeCount + (wasLiked ? -1 : 1));
                        item.likeCount = n;
                        int color = wasLiked ? secondary(ctx) : ThemeHelper.brandPink(ctx);
                        int icon = wasLiked ? R.drawable.ic_line_heart : R.drawable.ic_line_heart_fill;
                        tv.setText(DynamicFeedLogic.statLabel("点赞", n));
                        tv.setTextColor(color);
                        IconHelper.compoundStart(tv, icon, color, 16);
                    }
                    @Override public void onError(String m) {
                        likingBvids.remove(bvid);
                        M3Feedback.snackbar(ctx, "点赞失败: " + m, Toast.LENGTH_SHORT).show();
                    }
                });
        } else {
            openDetail(item);
        }
    }

    private View buildStatRow(Context ctx, BiliModels.DynamicItem item) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(ctx, 10);
        row.setLayoutParams(lp);
        // Blank area of the stat row follows the card: video dynamics go
        // straight to the player instead of the unplayable detail page.
        row.setClickable(true);
        row.setOnClickListener(v -> openItem(item));
        boolean isLiked = item.video != null && item.video.bvid != null
                && !item.video.bvid.isEmpty() && likedBvids.contains(item.video.bvid);
        int[] icons = {R.drawable.ic_line_share, R.drawable.ic_line_chat,
                isLiked ? R.drawable.ic_line_heart_fill : R.drawable.ic_line_heart};
        String[] labels = {
                DynamicFeedLogic.statLabel("转发", item.forwardCount),
                DynamicFeedLogic.statLabel("评论", item.commentCount),
                DynamicFeedLogic.statLabel("点赞", item.likeCount)};
        for (int i = 0; i < labels.length; i++) {
            int color = (i == 2 && isLiked) ? ThemeHelper.brandPink(ctx) : secondary(ctx);
            TextView tv = text(ctx, labels[i], 12.5f, color, false);
            IconHelper.compoundStart(tv, icons[i], color, 16);
            tv.setGravity(Gravity.CENTER);
            tv.setMinHeight(dp(ctx, 40));
            tv.setPadding(dp(ctx, 4), dp(ctx, 10), dp(ctx, 4), dp(ctx, 10));
            tv.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tv.setClickable(true);
            MotionHelper.addRipple(tv);
            final int idx = i;
            tv.setOnClickListener(v -> onStatClick(ctx, item, idx, tv));
            row.addView(tv);
        }
        return row;
    }

    // ---- media cards ----

    /** Non-commerce manuscript labels only （付费/充电 labels never shown). */
    private static List<String> displayLabels(BiliModels.VideoCard card) {
        List<String> out = new ArrayList<>();
        if (card.labels != null) {
            for (String l : card.labels) {
                if (l != null && !l.contains("付费") && !l.contains("充电")) out.add(l);
            }
        }
        return out;
    }

    private View buildArticleCard(Context ctx, BiliModels.DynamicItem item) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(ctx, 8);
        box.setLayoutParams(lp);
        String cover = item.articleCover != null && !item.articleCover.isEmpty()
                ? item.articleCover
                : (!item.images.isEmpty() ? item.images.get(0) : "");
        if (!cover.isEmpty()) {
            FrameLayout coverWrap = coverFrame(ctx, 180);
            ImageView iv = coverImage(ctx, cover);
            coverWrap.addView(iv);
            coverWrap.addView(chipAt(ctx, "专栏", ThemeHelper.brandPink(ctx),
                    Gravity.TOP | Gravity.START));
            box.addView(coverWrap);
        }
        if (item.title != null && !item.title.trim().isEmpty()) {
            TextView title = text(ctx, item.title.trim(), 16f, primary(ctx), true);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tLp = wrapLp();
            tLp.topMargin = dp(ctx, 8);
            title.setLayoutParams(tLp);
            box.addView(title);
        }
        if (item.articleSummary != null && !item.articleSummary.trim().isEmpty()) {
            TextView summary = text(ctx, item.articleSummary.trim(), 13.5f, secondary(ctx), false);
            summary.setMaxLines(3);
            summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
            summary.setLineSpacing(0, 1.3f);
            LinearLayout.LayoutParams sLp = wrapLp();
            sLp.topMargin = dp(ctx, 4);
            summary.setLayoutParams(sLp);
            box.addView(summary);
        }
        if (item.articleView > 0) {
            TextView view = text(ctx, FormatUtils.formatCount(item.articleView) + "阅读",
                    12f, secondary(ctx), false);
            LinearLayout.LayoutParams vLp = wrapLp();
            vLp.topMargin = dp(ctx, 4);
            view.setLayoutParams(vLp);
            box.addView(view);
        }
        box.setClickable(true);
        box.setOnClickListener(v -> openDetail(item));
        return box;
    }

    private FrameLayout coverFrame(Context ctx, int _unusedHeightDp) {
        AspectRatioFrameLayout wrap = new AspectRatioFrameLayout(ctx);
        wrap.setAspectRatio(16f / 9f);
        wrap.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    private ImageView coverImage(Context ctx, String url) {
        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        roundCorners(iv, dp(ctx, 12));
        ImageLoader.load(iv, url);
        return iv;
    }

    private TextView chipAt(Context ctx, String label, int color, int gravity) {
        TextView chip = pill(ctx, label, color, 11f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = gravity;
        lp.setMarginStart(dp(ctx, 8));
        lp.setMarginEnd(dp(ctx, 8));
        lp.topMargin = dp(ctx, 8);
        lp.bottomMargin = dp(ctx, 8);
        chip.setLayoutParams(lp);
        return chip;
    }

    private TextView pill(Context ctx, String label, int color, float sizeSp) {
        TextView tv = text(ctx, label, sizeSp, 0xFFFFFFFF, true);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(color);
        bg.setCornerRadius(dp(ctx, 999));
        tv.setBackground(bg);
        tv.setPadding(dp(ctx, 8), dp(ctx, 3), dp(ctx, 8), dp(ctx, 3));
        return tv;
    }

    private TextView overlayText(Context ctx, CharSequence label, int gravity) {
        TextView tv = text(ctx, null, 11.5f, 0xFFFFFFFF, true);
        tv.setText(label);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(0x80000000);
        bg.setCornerRadius(dp(ctx, 6));
        tv.setBackground(bg);
        tv.setGravity(Gravity.CENTER);
        tv.setIncludeFontPadding(false);
        tv.setPadding(dp(ctx, 7), dp(ctx, 3), dp(ctx, 7), dp(ctx, 3));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = gravity;
        lp.setMarginStart(dp(ctx, 8));
        lp.setMarginEnd(dp(ctx, 8));
        lp.topMargin = dp(ctx, 8);
        lp.bottomMargin = dp(ctx, 8);
        tv.setLayoutParams(lp);
        return tv;
    }

    /** Cover info layer: play/danmaku counts bottom-start, duration + play mark bottom-end. */
    private void addVideoOverlay(Context ctx, FrameLayout coverWrap, BiliModels.VideoCard card) {
        java.util.List<Object> stats = new ArrayList<>();
        if (card.view > 0) {
            stats.add(R.drawable.ic_line_play);
            stats.add(" " + FormatUtils.formatCount(card.view));
        }
        if (card.danmaku > 0) {
            if (!stats.isEmpty()) stats.add("  ");
            stats.add(R.drawable.ic_line_danmaku);
            stats.add(" " + FormatUtils.formatCount(card.danmaku));
        }
        if (!stats.isEmpty()) {
            coverWrap.addView(overlayText(ctx,
                    IconHelper.inline(ctx, 0xFFFFFFFF, 12.5f, stats.toArray()),
                    Gravity.BOTTOM | Gravity.START));
        }
        LinearLayout endRow = new LinearLayout(ctx);
        endRow.setOrientation(LinearLayout.HORIZONTAL);
        endRow.setGravity(Gravity.CENTER_VERTICAL);
        if (card.duration > 0) {
            TextView dur = overlayText(ctx, FormatUtils.formatDuration(card.duration),
                    Gravity.BOTTOM | Gravity.END);
            FrameLayout.LayoutParams durLp = (FrameLayout.LayoutParams) dur.getLayoutParams();
            durLp.setMarginEnd(dp(ctx, 4));
            durLp.bottomMargin = 0;
            durLp.topMargin = 0;
            endRow.addView(dur);
        }
        ImageView play = IconHelper.iconView(ctx, R.drawable.ic_line_play, 0xFFFFFFFF, 14);
        play.setPadding(dp(ctx, 7), dp(ctx, 7), dp(ctx, 7), dp(ctx, 7));
        play.setContentDescription("播放");
        GradientDrawable playBg = new GradientDrawable();
        playBg.setShape(GradientDrawable.OVAL);
        playBg.setColor(0x66000000);
        play.setBackground(playBg);
        play.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, 28), dp(ctx, 28)));
        endRow.addView(play);
        FrameLayout.LayoutParams rowLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.gravity = Gravity.BOTTOM | Gravity.END;
        rowLp.setMarginEnd(dp(ctx, 8));
        rowLp.bottomMargin = dp(ctx, 8);
        endRow.setLayoutParams(rowLp);
        coverWrap.addView(endRow);
        List<String> labels = displayLabels(card);
        if (!labels.isEmpty()) {
            coverWrap.addView(chipAt(ctx, String.join(" · ", labels),
                    ThemeHelper.brandPink(ctx), Gravity.TOP | Gravity.START));
        }
    }

    private View buildVideoCard(Context ctx, BiliModels.VideoCard card) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(ctx, 8);
        box.setLayoutParams(lp);
        FrameLayout coverWrap = coverFrame(ctx, 190);
        coverWrap.addView(coverImage(ctx, card.pic));
        addVideoOverlay(ctx, coverWrap, card);
        box.addView(coverWrap);
        TextView title = text(ctx, card.title != null ? card.title : "", 15f, primary(ctx), true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tLp = wrapLp();
        tLp.topMargin = dp(ctx, 8);
        title.setLayoutParams(tLp);
        box.addView(title);
        box.setClickable(true);
        box.setOnClickListener(v -> {
            if (videoListener != null) videoListener.onVideoClick(card);
        });
        return box;
    }

    /** Forward quote video: small cover + title + duration/play/danmaku. */
    private View buildVideoSmallCard(Context ctx, BiliModels.VideoCard card) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(ctx, 8);
        row.setLayoutParams(lp);
        FrameLayout coverWrap = new FrameLayout(ctx);
        coverWrap.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, 128), dp(ctx, 72)));
        ImageView cover = coverImage(ctx, card.pic);
        roundCorners(cover, dp(ctx, 8));
        coverWrap.addView(cover);
        if (card.duration > 0) {
            coverWrap.addView(overlayText(ctx, FormatUtils.formatDuration(card.duration),
                    Gravity.BOTTOM | Gravity.END));
        }
        row.addView(coverWrap);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colLp.setMarginStart(dp(ctx, 10));
        col.setLayoutParams(colLp);
        TextView title = text(ctx, card.title != null ? card.title : "", 14f, primary(ctx), true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(title);
        java.util.List<Object> meta = new ArrayList<>();
        if (card.view > 0) {
            meta.add(R.drawable.ic_line_play);
            meta.add(" " + FormatUtils.formatCount(card.view));
        }
        if (card.danmaku > 0) {
            if (!meta.isEmpty()) meta.add("  ");
            meta.add(R.drawable.ic_line_danmaku);
            meta.add(" " + FormatUtils.formatCount(card.danmaku));
        }
        List<String> labels = displayLabels(card);
        if (!labels.isEmpty()) {
            if (!meta.isEmpty()) meta.add(" · ");
            meta.add(String.join(" · ", labels));
        }
        if (!meta.isEmpty()) {
            TextView metaTv = text(ctx, null, 11.5f, secondary(ctx), false);
            metaTv.setText(IconHelper.inline(ctx, secondary(ctx), 12, meta.toArray()));
            LinearLayout.LayoutParams mLp = wrapLp();
            mLp.topMargin = dp(ctx, 4);
            metaTv.setLayoutParams(mLp);
            col.addView(metaTv);
        }
        row.addView(col);
        row.setClickable(true);
        row.setOnClickListener(v -> {
            if (videoListener != null) videoListener.onVideoClick(card);
        });
        return row;
    }

    private View buildLiveCard(Context ctx, BiliModels.DynamicItem item) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(ctx, 8);
        box.setLayoutParams(lp);
        FrameLayout coverWrap = coverFrame(ctx, 190);
        coverWrap.addView(coverImage(ctx, item.images.isEmpty() ? "" : item.images.get(0)));
        LiveBadgeView badge = new LiveBadgeView(ctx, 11f);
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.gravity = Gravity.TOP | Gravity.START;
        badgeLp.setMargins(dp(ctx, 8), dp(ctx, 8), 0, 0);
        badge.setLayoutParams(badgeLp);
        badge.setClickable(true);
        badge.setContentDescription("进入直播间");
        badge.setOnClickListener(v -> {
            if (liveListener != null) {
                liveListener.onLiveClick(item.liveRoomId, item.title, item.authorName);
            }
        });
        coverWrap.addView(badge);
        if (item.liveOnline > 0) {
            coverWrap.addView(overlayText(ctx,
                    FormatUtils.formatCount(item.liveOnline) + "人看过",
                    Gravity.TOP | Gravity.END));
        }
        box.addView(coverWrap);
        if (item.title != null && !item.title.isEmpty()) {
            TextView title = text(ctx, item.title, 15f, primary(ctx), true);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tLp = wrapLp();
            tLp.topMargin = dp(ctx, 8);
            title.setLayoutParams(tLp);
            box.addView(title);
        }
        box.setClickable(true);
        box.setOnClickListener(v -> {
            if (liveListener != null) {
                liveListener.onLiveClick(item.liveRoomId, item.title, item.authorName);
            }
        });
        return box;
    }

    private View buildImageGrid(Context ctx, BiliModels.DynamicItem item) {
        List<String> images = item.images;
        int count = Math.min(images.size(), 9);
        if (count == 1) {
            BiliModels.DynamicImage meta = item.imageMetas.isEmpty() ? null : item.imageMetas.get(0);
            boolean isLong = meta != null && meta.isLong();
            FrameLayout wrap = new FrameLayout(ctx);
            ImageView iv = new ImageView(ctx);
            if (columns >= 2) {
                int estCardW = contentWidthDp > 0f
                        ? Math.max(120, Math.round((contentWidthDp - 12f * (columns + 1)) / columns - 24f))
                        : 260;
                int heightDp = DynamicFeedLogic.singleImageHeightDp(
                        estCardW, meta != null ? meta.width : 0, meta != null ? meta.height : 0, columns);
                LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, heightDp));
                wrapLp.topMargin = dp(ctx, 8);
                wrap.setLayoutParams(wrapLp);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setLayoutParams(new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                roundCorners(iv, dp(ctx, 12));
                ImageLoader.loadSized(iv, images.get(0), dp(ctx, estCardW), dp(ctx, heightDp));
            } else {
                float widthDp = ctx.getResources().getDisplayMetrics().widthPixels
                        / Math.max(1f, ctx.getResources().getDisplayMetrics().density);
                int cardWidthDp = (int) Math.min(widthDp - 40, 560);
                int heightDp = meta != null
                        ? DynamicFeedLogic.singleImageHeightDp(cardWidthDp, meta.width, meta.height)
                        : 230;
                boolean portrait0 = meta != null && meta.width > 0 && meta.height > meta.width;
                int displayWidthDp = portrait0 && !isLong
                        ? Math.min(cardWidthDp, Math.round(heightDp * (float) meta.width / meta.height))
                        : cardWidthDp;
                LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(
                        dp(ctx, displayWidthDp), dp(ctx, heightDp));
                wrapLp.topMargin = dp(ctx, 8);
                wrap.setLayoutParams(wrapLp);
                boolean portrait = meta != null && meta.width > 0 && meta.height > meta.width;
                // Portrait: whole image visible (FIT_CENTER), never landscape-cropped.
                iv.setScaleType(portrait && !isLong
                        ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
                iv.setLayoutParams(new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                roundCorners(iv, dp(ctx, 12));
                // Sized to the aspect box: plain load() crops to 720x405 landscape,
                // which left portrait 图文 as a strip in a tall blank box.
                ImageLoader.loadSized(iv, images.get(0),
                        dp(ctx, displayWidthDp), dp(ctx, heightDp));
            }
            iv.setOnClickListener(v -> ImageViewerDialog.show(ctx, images, 0));
            wrap.addView(iv);
            if (isLong) {
                wrap.addView(overlayText(ctx, "长图", Gravity.BOTTOM | Gravity.END));
            }
            return wrap;
        }
        int cols = count == 4 ? 2 : Math.min(3, count);
        GridLayout grid = new GridLayout(ctx);
        grid.setColumnCount(cols);
        LinearLayout.LayoutParams gridLp = wrapLp();
        gridLp.topMargin = dp(ctx, 8);
        grid.setLayoutParams(gridLp);
        for (int i = 0; i < count; i++) {
            AspectRatioFrameLayout cellWrap = new AspectRatioFrameLayout(ctx);
            cellWrap.setAspectRatio(1f);
            GridLayout.LayoutParams cellLp = new GridLayout.LayoutParams(
                    GridLayout.spec(i / cols), GridLayout.spec(i % cols, 1f));
            cellLp.width = 0;
            cellLp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            cellLp.setMargins(dp(ctx, 2), dp(ctx, 2), dp(ctx, 2), dp(ctx, 2));
            cellWrap.setLayoutParams(cellLp);
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            roundCorners(iv, dp(ctx, 12));
            cellWrap.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ImageLoader.loadSized(iv, images.get(i), dp(ctx, 140), dp(ctx, 140));
            final int idx = i;
            iv.setOnClickListener(v -> ImageViewerDialog.show(ctx, images, idx));
            grid.addView(cellWrap);
        }
        return grid;
    }

    private static void roundCorners(View v, final int radiusPx) {
        v.setClipToOutline(true);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
    }

    private static String timeLabel(BiliModels.DynamicItem item) {
        if (item.pubTime != null && !item.pubTime.isEmpty()) return item.pubTime;
        if (item.pubTs <= 0) return "";
        long diffSec = System.currentTimeMillis() / 1000L - item.pubTs;
        if (diffSec < 60) return "刚刚";
        if (diffSec < 3600) return (diffSec / 60) + "分钟前";
        if (diffSec < 86400) return (diffSec / 3600) + "小时前";
        if (diffSec < 86400L * 30) return (diffSec / 86400) + "天前";
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(item.pubTs * 1000L));
    }

    private static int primary(Context ctx) { return ThemeHelper.textPrimary(ctx); }
    private static int secondary(Context ctx) { return ThemeHelper.textSecondary(ctx); }

    private static TextView text(Context ctx, String s, float sizeSp, int color, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(s != null ? s : "");
        tv.setTextSize(sizeSp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(null, android.graphics.Typeface.BOLD);
        return tv;
    }

    private static LinearLayout.LayoutParams wrapLp() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static int dp(Context ctx, float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    static final class Holder extends RecyclerView.ViewHolder {
        Holder(@NonNull View itemView) { super(itemView); }
    }
}
