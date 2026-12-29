package org.bili.rust.tv;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;
import org.bili.rust.cast.TvCastReceiverController;
import org.bili.rust.ui.BiliRegions;
import org.bili.rust.ui.DisplaySafeAreaHelper;
import org.bili.rust.ui.FormatUtils;
import org.bili.rust.ui.ImageLoader;
import org.bili.rust.ui.LiveRoomAdapter;
import org.bili.rust.ui.QrLoginDialog;
import org.bili.rust.ui.SettingsCenterDialog;
import org.bili.rust.ui.VideoCardAdapter;

import java.util.ArrayList;
import java.util.List;

/**
 * BiliRust TV main screen (10-foot / remote-first):
 * - Top nav: EVERY item (search/home/popular/dynamic/live/history/toview/favorites
 *   AND settings/incognito/login) is in the D-Pad focus chain with a visible
 *   focus ring; the bar auto-scrolls so the focused item is always on screen.
 * - Home: slim hero + vertical stack of horizontal swimlane rows:
 *   为你推荐 -> 正在直播 -> region rows (动画/番剧/舞蹈/...). No region tab on top;
 *   a region row's "更多" opens that region as a grid waterfall.
 * - Dynamic/live/history/toview/favorites/popular/region: grid waterfall with
 *   D-Pad focus movement and load-more pagination; empty / not-logged-in states
 *   expose focusable login / back-home actions.
 * - Search is a dedicated remote-driven screen (TvSearchActivity), never a
 *   touch dialog.
 */
public final class TvMainActivity extends AppCompatActivity {

    private enum Tab { HOME, POPULAR, DYNAMIC, LIVE, BANGUMI, HISTORY, TOVIEW, FAV }
    private enum GridKind { POPULAR, DYNAMIC, LIVE, HISTORY, TOVIEW, FAV, REGION }

    private static final class Row {
        String title;
        int regionRid; // >0 for region rows, -1 live, 0 recommend
        RecyclerView rv;
        View moreView;
        VideoCardAdapter videoAdapter;
        LiveRoomAdapter liveAdapter;
        int page = 1;
        boolean loading;
    }

    private BiliRepository repo;
    private TvCastReceiverController castReceiver;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private HorizontalScrollView topBarScroll;
    private android.animation.ValueAnimator tvTopBarScrollAnimator;
    private TextView navSearch, navSettings, navMode, navLogin;
    private final List<TextView> allNavItems = new ArrayList<>();
    private final List<TextView> tabNavItems = new ArrayList<>(); // parallel to Tab.values()
    private Tab activeTab = Tab.HOME;
    private int lastHomeCol = 0;

    private ScrollView homeScroll;
    private android.animation.ValueAnimator homeScrollAnimator;
    private LinearLayout rowsContainer;
    private View heroContainer;
    private BiliModels.VideoCard heroVideo;
    private BiliModels.LiveRoomCard heroLive;
    private LinearLayout favRows;
    private long lastBackMs;
    private ImageView ivHeroBg;
    private TextView tvHeroTitle, tvHeroMeta, tvCastStatus;
    private final List<Row> homeRows = new ArrayList<>();
    private int homeFreshIdx = 1;
    private boolean homeLoaded;

    private View gridContainer;
    private android.view.ViewStub stubGridContainer;
    private boolean gridInflated;
    private TextView tvGridTitle, tvGridEmptyMsg;
    private View gridEmpty;
    private TextView btnGridLogin, btnGridHome;
    private RecyclerView rvGrid, rvLiveGrid;
    private final RecyclerView.RecycledViewPool sharedVideoRowPool = new RecyclerView.RecycledViewPool();
    private final RecyclerView.RecycledViewPool sharedLiveRowPool = new RecyclerView.RecycledViewPool();
    private VideoCardAdapter gridAdapter;
    private LiveRoomAdapter liveGridAdapter;
    private final List<BiliRegions.Region> pendingRegionRows = new ArrayList<>();
    private boolean pendingLiveRow = true;
    private boolean earlyHomeFeedInFlight = false;
    private boolean earlyHomeFeedFailed = false;
    private List<BiliModels.VideoCard> earlyHomeFeedData;
    private int gridSpan = 4;
    private GridKind gridKind = GridKind.POPULAR;
    private int gridPage = 1;
    private boolean gridLoading;
    private boolean gridHasMore = true;
    private String dynamicOffset = "";
    private long historyMax = 0L;
    private long historyViewAt = 0L;
    private long favFolderId;
    private int gridRegionRid;
    private String gridRegionName = "";
    private int gridLoadGen = 0;
    private int favFoldersGen = 0;
    private int bangumiLoadGen = 0;

    private final TvCastReceiverController.CommandListener castListener =
            new TvCastReceiverController.CommandListener() {
                @Override public void onStarted(int port) {
                    if (isFinishing() || isDestroyed()) return;
                    if (tvCastStatus != null) {
                        tvCastStatus.setText("手机投屏已就绪");
                    }
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed()) return;
                    if (tvCastStatus != null) {
                        tvCastStatus.setText("手机投屏不可用");
                    }
                }
                @Override public void onCommand(BiliModels.CastCommand cmd) {
                    if (isFinishing() || isDestroyed() || cmd == null) return;
                    if ("play".equals(cmd.cmd) && cmd.bvid != null && !cmd.bvid.isEmpty()) {
                        Intent intent = new Intent(TvMainActivity.this, TvPlayerActivity.class);
                        intent.putExtra("bvid", cmd.bvid);
                        intent.putExtra("cid", cmd.cid);
                        intent.putExtra("title", cmd.title);
                        intent.putExtra("pos_ms", cmd.posMs);
                        intent.putExtra("qn", cmd.qn);
                        intent.putExtra("danmaku", cmd.danmaku);
                        org.bili.rust.ui.MotionHelper.startTv(TvMainActivity.this, intent);
                    }
                }
            };

    // Focus memory: where the user was inside the content area.
    private int contentRow = 0;   // home row index; -1 when in grid
    private int contentPos = 0;   // adapter position; -2 = row header "更多"
    private long lastStickMoveMs = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Low-RAM TV mode + early Rust home-feed prefetch BEFORE setContentView,
        // overlapping System.loadLibrary/Tokio/TLS/HTTP2 with XML layout inflation.
        ImageLoader.setLowRamMode(true);
        repo = BiliRepository.get(this);
        repo.setRoamingConfig(org.bili.rust.ui.UiPrefs.get(this).buildRoamingConfigJson());
        earlyHomeFeedInFlight = true;
        final int earlyFresh = homeFreshIdx++;
        repo.getHomeFeed(earlyFresh, 12, new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                earlyHomeFeedInFlight = false;
                if (isFinishing() || isDestroyed()) return;
                if (!homeRows.isEmpty()) {
                    rowVideoCallback(homeRows.get(0), false).onSuccess(data);
                } else {
                    earlyHomeFeedData = data;
                }
            }
            @Override public void onError(String message) {
                earlyHomeFeedInFlight = false;
                earlyHomeFeedFailed = true;
                if (isFinishing() || isDestroyed()) return;
                if (!homeRows.isEmpty()) {
                    Row first = homeRows.get(0);
                    first.loading = false;
                    if (first.videoAdapter == null || first.videoAdapter.getItemCount() == 0) {
                        homeLoaded = false;
                    }
                } else {
                    homeLoaded = false;
                }
                Toast.makeText(TvMainActivity.this,
                        "首页推荐加载失败，切回首页或按「换一批」重试", Toast.LENGTH_SHORT).show();
            }
        });

        super.onCreate(savedInstanceState);
        org.bili.rust.ui.MotionHelper.applyTvActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_tv_main);
        androidx.core.view.WindowInsetsControllerCompat sysCtrl =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (sysCtrl != null) {
            sysCtrl.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            sysCtrl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        }

        sharedVideoRowPool.setMaxRecycledViews(0, 16);
        sharedLiveRowPool.setMaxRecycledViews(0, 8);
        topBarScroll = findViewById(R.id.tv_top_bar_scroll);
        navSearch = findViewById(R.id.tv_nav_search);
        navSettings = findViewById(R.id.tv_nav_settings);
        navMode = findViewById(R.id.tv_nav_mode);
        navLogin = findViewById(R.id.tv_nav_login);
        tabNavItems.add(findViewById(R.id.tv_nav_home));
        tabNavItems.add(findViewById(R.id.tv_nav_popular));
        tabNavItems.add(findViewById(R.id.tv_nav_dynamic));
        tabNavItems.add(findViewById(R.id.tv_nav_live));
        tabNavItems.add(findViewById(R.id.tv_nav_bangumi));
        tabNavItems.add(findViewById(R.id.tv_nav_history));
        tabNavItems.add(findViewById(R.id.tv_nav_toview));
        tabNavItems.add(findViewById(R.id.tv_nav_favorites));
        allNavItems.add(navSearch);
        allNavItems.addAll(tabNavItems);
        allNavItems.add(navSettings);
        allNavItems.add(navMode);
        allNavItems.add(navLogin);

        View tvRoot = findViewById(R.id.tv_root);
        DisplaySafeAreaHelper.listenSafeInsets(tvRoot, (l, t, r, b) ->
                tvRoot.setPadding(l, t, r, b));

        heroContainer = findViewById(R.id.hero_container);
        heroContainer.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) { contentRow = -2; contentPos = 0; }
        });
        heroContainer.setOnClickListener(v -> {
            if (heroLive != null) openLivePlayer(heroLive);
            else if (heroVideo != null) openPlayer(heroVideo);
        });
        homeScroll = findViewById(R.id.home_scroll);
        rowsContainer = findViewById(R.id.rows_container);
        ivHeroBg = findViewById(R.id.iv_hero_bg);
        tvHeroTitle = findViewById(R.id.tv_hero_title);
        tvHeroMeta = findViewById(R.id.tv_hero_meta);
        tvCastStatus = findViewById(R.id.tv_cast_status);
        stubGridContainer = findViewById(R.id.stub_grid_container);

        setupNav();
        buildHomeRows();
        applyTvAccentTheme();
        refreshAccountUi();
        updateModeUi();
        activeTab = Tab.HOME;
        Tab[] tabs = Tab.values();
        for (int i = 0; i < tabs.length; i++) {
            boolean sel = tabs[i] == Tab.HOME;
            tabNavItems.get(i).setSelected(sel);
            tabNavItems.get(i).setTextColor(sel ? tvAccent() : 0xFFD4D4D8);
        }
        showHome();
        if (earlyHomeFeedData != null) {
            homeLoaded = true;
            List<BiliModels.VideoCard> ready = earlyHomeFeedData;
            earlyHomeFeedData = null;
            rowVideoCallback(homeRows.get(0), false).onSuccess(ready);
        } else if (earlyHomeFeedInFlight) {
            homeLoaded = true;
            homeRows.get(0).loading = true;
        } else if (earlyHomeFeedFailed) {
            homeLoaded = false;
            loadRecommendRow(homeRows.get(0));
        } else {
            homeLoaded = true;
            loadRecommendRow(homeRows.get(0));
        }
        // Deterministic initial focus: 首页 in the top nav.
        tabNavItems.get(Tab.HOME.ordinal()).post(() ->
                tabNavItems.get(Tab.HOME.ordinal()).requestFocus());
        // Phase 2 after first frame: hydrate remaining rows & non-critical background services.
        getWindow().getDecorView().post(this::scheduleDeferredBoot);
        org.bili.rust.ui.SplashOverlayHelper.showIfConfigured(this, splashLinkHost());
    }

    private org.bili.rust.ui.LinkRouter.Host splashLinkHost() {
        return new org.bili.rust.ui.LinkRouter.Host() {
            @Override public void onVideo(BiliModels.VideoCard card) {
                if (card != null) openPlayer(card);
            }
            @Override public void onLive(long roomId) {
                BiliModels.LiveRoomCard r = new BiliModels.LiveRoomCard();
                r.roomId = roomId;
                openLivePlayer(r);
            }
            @Override public void onDynamic(String idStr) {
                org.bili.rust.ui.LinkRouter.openDynamic(TvMainActivity.this, idStr,
                        TvMainActivity.this::openPlayer,
                        (roomId, title, uname) -> {
                            BiliModels.LiveRoomCard r = new BiliModels.LiveRoomCard();
                            r.roomId = roomId;
                            r.title = title;
                            r.uname = uname;
                            openLivePlayer(r);
                        });
            }
            @Override public void onSpace(long mid) {
                org.bili.rust.ui.UpSpaceDialog.show(TvMainActivity.this, mid, "", "",
                        TvMainActivity.this::openPlayer);
            }
        };
    }

    private void scheduleDeferredBoot() {
        handler.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed()) ensureNextRows(true, 0);
        }, 250L);
        handler.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed()) ensureNextRows(false, 2);
        }, 1000L);
        handler.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed()) ensureNextRows(false, 2);
        }, 2200L);
        handler.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed()) startCastReceiver();
        }, 2800L);
        handler.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed()) autoRefreshProfile();
        }, 3200L);
    }

    private void ensureGridInflated() {
        if (gridInflated) return;
        gridInflated = true;
        gridContainer = stubGridContainer != null ? stubGridContainer.inflate() : findViewById(R.id.grid_container);
        favRows = gridContainer.findViewById(R.id.fav_rows);
        tvGridTitle = gridContainer.findViewById(R.id.tv_grid_title);
        tvGridEmptyMsg = gridContainer.findViewById(R.id.tv_grid_empty_msg);
        gridEmpty = gridContainer.findViewById(R.id.grid_empty);
        btnGridLogin = gridContainer.findViewById(R.id.btn_grid_login);
        btnGridHome = gridContainer.findViewById(R.id.btn_grid_home);
        rvGrid = gridContainer.findViewById(R.id.rv_tv_grid);
        rvLiveGrid = gridContainer.findViewById(R.id.rv_tv_live_grid);
        btnGridLogin.setOnClickListener(v -> QrLoginDialog.show(this, ns -> {
            refreshAccountUi();
            if (ns != null && ns.mid > 0) selectTab(activeTab);
        }));
        btnGridHome.setOnClickListener(v -> {
            selectTab(Tab.HOME);
            tabNavItems.get(Tab.HOME.ordinal()).requestFocus();
        });
        setupGrid();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ------------------------------------------------------------------ nav

    private void setupNav() {
        for (TextView item : allNavItems) {
            item.setFocusable(true);
            item.setOnFocusChangeListener((v, hasFocus) -> {
                org.bili.rust.ui.MotionHelper.animateTvFocus(v, hasFocus, 1.04f);
                if (hasFocus) scrollTopBarTo(v);
            });
            item.setOnKeyListener((v, keyCode, event) -> {
                if (event.getAction() == KeyEvent.ACTION_DOWN
                        && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    return focusContent();
                }
                return false;
            });
        }
        navSearch.setOnClickListener(v ->
                org.bili.rust.ui.MotionHelper.startTv(this, new Intent(this, TvSearchActivity.class)));
        Tab[] tabs = Tab.values();
        for (int i = 0; i < tabs.length; i++) {
            final Tab tab = tabs[i];
            tabNavItems.get(i).setOnClickListener(v -> selectTab(tab));
        }
        navSettings.setOnClickListener(v -> SettingsCenterDialog.showForTv(this, () -> {
            refreshAccountUi();
            updateModeUi();
            reloadActiveContent();
        }));
        navMode.setOnClickListener(v -> {
            boolean next = !repo.isIncognito();
            repo.setIncognito(next);
            updateModeUi();
            org.bili.rust.ui.M3Feedback.snackbar(this, next ? "已切为无痕模式（不影响推荐）" : "已切为有痕模式（正常个性推荐）",
                    Toast.LENGTH_SHORT).show();
            reloadActiveContent();
        });
        navLogin.setOnClickListener(v -> onLoginNavClicked());
    }

    private void scrollTopBarTo(View item) {
        if (topBarScroll == null || item == null) return;
        topBarScroll.post(() -> {
            if (isFinishing() || isDestroyed() || topBarScroll == null) return;
            View child = topBarScroll.getChildCount() > 0 ? topBarScroll.getChildAt(0) : null;
            float exactCur = topBarScroll.getScrollX() - (child != null ? child.getTranslationX() : 0f);
            int curX = Math.round(exactCur);
            int viewportW = topBarScroll.getWidth()
                    - topBarScroll.getPaddingLeft() - topBarScroll.getPaddingRight();
            int target = org.bili.rust.ui.SwipeNavLogic.tvNavScrollTarget(
                    curX, Math.max(0, viewportW), item.getLeft(), item.getRight(), dp(48));
            if (Math.abs(target - exactCur) >= 0.5f) {
                tvTopBarScrollAnimator = org.bili.rust.ui.MotionHelper.animateHorizontalScroll(
                        topBarScroll, target, org.bili.rust.ui.MotionHelper.DURATION_SHORT_MS,
                        tvTopBarScrollAnimator);
            } else if (tvTopBarScrollAnimator != null) {
                tvTopBarScrollAnimator.cancel();
                tvTopBarScrollAnimator = null;
            }
        });
    }

    private boolean isNavView(View v) {
        return v != null && allNavItems.contains(v);
    }

    private void selectTab(Tab tab) {
        final Tab prevTab = activeTab;
        activeTab = tab;
        Tab[] tabs = Tab.values();
        for (int i = 0; i < tabs.length; i++) {
            boolean sel = tabs[i] == tab;
            tabNavItems.get(i).setSelected(sel);
            tabNavItems.get(i).setTextColor(sel ? tvAccent() : 0xFFD4D4D8);
        }
        contentPos = 0;
        switch (tab) {
            case HOME:
                showHome();
                if (!homeLoaded) loadHomeRows();
                break;
            case POPULAR:
                showGrid(GridKind.POPULAR, "全站热门");
                loadGridFirstPage();
                break;
            case DYNAMIC:
                if (!requireLogin(GridKind.DYNAMIC, "关注动态", "登录后才能看关注 UP 的动态")) break;
                showGrid(GridKind.DYNAMIC, "关注动态");
                loadGridFirstPage();
                break;
            case LIVE:
                showGrid(GridKind.LIVE, "正在直播");
                loadGridFirstPage();
                break;
            case BANGUMI:
                if (prevTab == Tab.BANGUMI) {
                    bangumiPage++;
                } else {
                    bangumiPage = 1;
                }
                bangumiHasMore = true;
                bangumiLoadingMore = false;
                showBangumiTv(prevTab == Tab.BANGUMI);
                break;
            case HISTORY:
                if (!requireLogin(GridKind.HISTORY, "观看历史", "登录后才能看观看历史")) break;
                showGrid(GridKind.HISTORY, "观看历史");
                loadGridFirstPage();
                break;
            case TOVIEW:
                if (!requireLogin(GridKind.TOVIEW, "稍后再看", "登录后才能看稍后再看")) break;
                showGrid(GridKind.TOVIEW, "稍后再看");
                loadGridFirstPage();
                break;
            case FAV:
                if (!requireLogin(GridKind.FAV, "我的收藏", "登录后才能看收藏夹")) break;
                openFavorites();
                break;
        }
    }


    private TvBangumiAdapter bangumiAdapter;
    private GridLayoutManager bangumiLayoutManager;
    private int bangumiSubTab = 0;
    private int bangumiPage = 1;
    private boolean bangumiHasMore = true;
    private boolean bangumiLoadingMore = false;
    private int bangumiFocusedPos = -1;
    private LinearLayout bangumiSubTabRow;
    private final java.util.List<TextView> bangumiSubTabPills = new java.util.ArrayList<>();
    private String lastBangumiTabsSig = "";
    private View activeBangumiSubTabView;
    private int bangumiSpan = 5;

    private int computeBangumiSpan() {
        float widthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
        return Math.max(3, Math.min(6, Math.round(widthDp / 190f)));
    }

    private void buildBangumiSubTabs() {
        if (favRows == null) return;
        favRows.setVisibility(View.VISIBLE);
        int accent = tvAccent();
        java.util.List<org.bili.rust.ui.RoamingRuntimeHelper.ExtraBangumiTab> extraTabs =
                org.bili.rust.ui.RoamingRuntimeHelper.getEnabledBangumiTabs(org.bili.rust.ui.UiPrefs.get(this));
        StringBuilder sigSb = new StringBuilder("base");
        for (org.bili.rust.ui.RoamingRuntimeHelper.ExtraBangumiTab et : extraTabs) {
            sigSb.append('|').append(et.label);
        }
        String sig = sigSb.toString();
        if (bangumiSubTabRow == null || bangumiSubTabRow.getParent() != favRows || !sig.equals(lastBangumiTabsSig)) {
            lastBangumiTabsSig = sig;
            favRows.removeAllViews();
            bangumiSubTabPills.clear();
            bangumiSubTabRow = new LinearLayout(this);
            bangumiSubTabRow.setOrientation(LinearLayout.HORIZONTAL);
            bangumiSubTabRow.setGravity(Gravity.CENTER_VERTICAL);
            bangumiSubTabRow.setPadding(0, dp(6), 0, dp(6));
            java.util.List<String> labels = new java.util.ArrayList<>(
                    java.util.Arrays.asList("番剧", "国创", "UP动画", "少儿"));
            for (org.bili.rust.ui.RoamingRuntimeHelper.ExtraBangumiTab et : extraTabs) {
                labels.add(et.label);
            }
            for (int i = 0; i < labels.size(); i++) {
                final int idx = i;
                TextView pill = new TextView(this);
                pill.setText(labels.get(i));
                pill.setTextSize(14f);
                pill.setTypeface(null, android.graphics.Typeface.BOLD);
                pill.setGravity(Gravity.CENTER);
                pill.setPadding(dp(20), dp(9), dp(20), dp(9));
                pill.setFocusable(true);
                pill.setClickable(true);
                pill.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_tv_pill_focus);
                pill.setOnFocusChangeListener((v, hasFocus) ->
                        org.bili.rust.ui.MotionHelper.animateTvFocus(v, hasFocus, 1.04f));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMarginEnd(dp(12));
                pill.setOnKeyListener((v, keyCode, event) -> {
                    if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
                    if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                        tabNavItems.get(Tab.BANGUMI.ordinal()).requestFocus();
                        return true;
                    }
                    if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                        if (bangumiAdapter != null) {
                            int first = bangumiAdapter.firstPosterPosition();
                            if (first >= 0) focusGridItem(first);
                        }
                        return true;
                    }
                    return false;
                });
                pill.setOnClickListener(v -> {
                    if (bangumiSubTab == idx) return;
                    bangumiSubTab = idx;
                    bangumiPage = 1;
                    showBangumiTv(false);
                });
                bangumiSubTabPills.add(pill);
                bangumiSubTabRow.addView(pill, lp);
            }
            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.addView(bangumiSubTabRow);
            favRows.addView(hsv);
        }
        activeBangumiSubTabView = null;
        for (int i = 0; i < bangumiSubTabPills.size(); i++) {
            TextView pill = bangumiSubTabPills.get(i);
            if (pill == null) continue;
            boolean sel = i == bangumiSubTab;
            pill.setTextColor(sel ? accent : 0xFFE7E9EB);
            pill.setSelected(sel);
            if (sel) activeBangumiSubTabView = pill;
        }
    }

    private void showBangumiTv(boolean keepFocus) {
        ensureGridInflated();
        ++gridLoadGen;
        ++favFoldersGen;
        gridLoading = false;
        final int bGen = ++bangumiLoadGen;
        final int expectedSubTab = bangumiSubTab;
        homeScroll.setVisibility(View.GONE);
        gridContainer.setVisibility(View.VISIBLE);
        tvGridTitle.setText("番剧");
        gridEmpty.setVisibility(View.GONE);
        rvLiveGrid.setVisibility(View.GONE);
        rvGrid.setVisibility(View.VISIBLE);
        contentRow = -1;
        contentPos = 0;
        if (!keepFocus) bangumiFocusedPos = -1;
        buildBangumiSubTabs();

        if (bangumiAdapter == null) {
            bangumiAdapter = new TvBangumiAdapter(item -> {
                if (item.epId <= 0 && item.seasonId <= 0
                        && item.score != null && item.score.startsWith("BV")) {
                    BiliModels.VideoCard c = new BiliModels.VideoCard();
                    c.bvid = item.score;
                    c.title = item.title;
                    c.pic = item.cover;
                    openPlayer(c);
                    return;
                }
                TvBangumiDetailDialog.show(TvMainActivity.this, item, this::openPlayer);
            });
            bangumiAdapter.setOnItemFocusListener((item, pos) -> {
                contentRow = -1;
                contentPos = pos;
                bangumiFocusedPos = pos;
                if (bangumiHasMore && !bangumiLoadingMore
                        && pos >= bangumiAdapter.getItemCount() - bangumiSpan * 2) {
                    loadMoreBangumiTv();
                }
            });
        }
        bangumiSpan = computeBangumiSpan();
        if (bangumiLayoutManager == null) {
            bangumiLayoutManager = new GridLayoutManager(this, bangumiSpan);
            bangumiLayoutManager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
                @Override public int getSpanSize(int position) {
                    return bangumiAdapter.isFullSpan(position) ? bangumiSpan : 1;
                }
            });
        } else if (bangumiLayoutManager.getSpanCount() != bangumiSpan) {
            bangumiLayoutManager.setSpanCount(bangumiSpan);
        }
        if (rvGrid.getLayoutManager() != bangumiLayoutManager) {
            rvGrid.setLayoutManager(bangumiLayoutManager);
        }
        if (rvGrid.getAdapter() != bangumiAdapter) {
            rvGrid.setAdapter(bangumiAdapter);
        }

        if (expectedSubTab == 2 || expectedSubTab == 3) {
            BiliRepository.Callback<List<BiliModels.VideoCard>> cb =
                    new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
                @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                    if (isFinishing() || isDestroyed() || bGen != bangumiLoadGen
                            || activeTab != Tab.BANGUMI || bangumiSubTab != expectedSubTab) return;
                    gridEmpty.setVisibility(View.GONE);
                    BiliModels.BangumiSection sec = new BiliModels.BangumiSection();
                    sec.title = expectedSubTab == 3 ? "少儿" : "UP动画";
                    if (data != null) for (BiliModels.VideoCard v : data) {
                        BiliModels.BangumiItem b = new BiliModels.BangumiItem();
                        b.title = v.title; b.cover = v.pic; b.stat = v.ownerName; b.score = v.bvid;
                        sec.items.add(b);
                    }
                    bangumiAdapter.setSections(java.util.Collections.singletonList(sec));
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed() || bGen != bangumiLoadGen
                            || activeTab != Tab.BANGUMI || bangumiSubTab != expectedSubTab) return;
                    bangumiAdapter.setSections(java.util.Collections.emptyList());
                    showGridEmpty("加载失败: " + message, false);
                }
            };
            if (expectedSubTab == 3) repo.searchVideosOrdered(BiliRegions.KIDS_FALLBACK_QUERY, bangumiPage, "totalrank", cb);
            else repo.getRegionFeed(1, bangumiPage, 24, cb);
            return;
        }
        java.util.List<org.bili.rust.ui.RoamingRuntimeHelper.ExtraBangumiTab> extraTabs =
                org.bili.rust.ui.RoamingRuntimeHelper.getEnabledBangumiTabs(org.bili.rust.ui.UiPrefs.get(this));
        if (expectedSubTab >= 4 && expectedSubTab - 4 < extraTabs.size()) {
            org.bili.rust.ui.RoamingRuntimeHelper.ExtraBangumiTab et = extraTabs.get(expectedSubTab - 4);
            repo.getRoamingBangumiSections(et.area, et.seasonType, bangumiPage,
                    new BiliRepository.Callback<List<BiliModels.BangumiSection>>() {
                @Override public void onSuccess(List<BiliModels.BangumiSection> data) {
                    if (isFinishing() || isDestroyed() || bGen != bangumiLoadGen
                            || activeTab != Tab.BANGUMI || bangumiSubTab != expectedSubTab) return;
                    gridEmpty.setVisibility(View.GONE);
                    bangumiHasMore = data != null && !data.isEmpty();
                    bangumiAdapter.setSections(data);
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed() || bGen != bangumiLoadGen
                            || activeTab != Tab.BANGUMI || bangumiSubTab != expectedSubTab) return;
                    bangumiAdapter.setSections(java.util.Collections.emptyList());
                    showGridEmpty(et.label + "加载失败: " + message, false);
                }
            });
            return;
        }
        repo.getBangumiSections(expectedSubTab == 1 ? 4 : 1, bangumiPage,
                new BiliRepository.Callback<List<BiliModels.BangumiSection>>() {
            @Override public void onSuccess(List<BiliModels.BangumiSection> data) {
                if (isFinishing() || isDestroyed() || bGen != bangumiLoadGen
                        || activeTab != Tab.BANGUMI || bangumiSubTab != expectedSubTab) return;
                gridEmpty.setVisibility(View.GONE);
                bangumiHasMore = data != null && !data.isEmpty();
                bangumiAdapter.setSections(data);
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed() || bGen != bangumiLoadGen
                        || activeTab != Tab.BANGUMI || bangumiSubTab != expectedSubTab) return;
                org.bili.rust.ui.M3Feedback.snackbar(TvMainActivity.this,
                        "番剧加载失败: " + message, Toast.LENGTH_SHORT).show();
                if (bangumiAdapter.getItemCount() == 0) {
                    showGridEmpty("番剧加载失败: " + message, false);
                }
            }
        });
    }

    private void loadMoreBangumiTv() {
        if (bangumiLoadingMore || !bangumiHasMore || activeTab != Tab.BANGUMI) return;
        bangumiLoadingMore = true;
        final int bGen = bangumiLoadGen;
        final int expectedSubTab = bangumiSubTab;
        final int nextPage = bangumiPage + 1;
        if (expectedSubTab == 2 || expectedSubTab == 3) {
            BiliRepository.Callback<List<BiliModels.VideoCard>> cb =
                    new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
                @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                    if (isFinishing() || isDestroyed() || bGen != bangumiLoadGen
                            || activeTab != Tab.BANGUMI || bangumiSubTab != expectedSubTab) return;
                    bangumiLoadingMore = false;
                    if (data == null || data.isEmpty()) { bangumiHasMore = false; return; }
                    bangumiPage = nextPage;
                    List<BiliModels.BangumiItem> more = new ArrayList<>();
                    for (BiliModels.VideoCard v : data) {
                        BiliModels.BangumiItem b = new BiliModels.BangumiItem();
                        b.title = v.title; b.cover = v.pic; b.stat = v.ownerName; b.score = v.bvid;
                        more.add(b);
                    }
                    bangumiAdapter.appendItemsToLastSection(more);
                }
                @Override public void onError(String message) {
                    if (bGen == bangumiLoadGen) bangumiLoadingMore = false;
                }
            };
            if (expectedSubTab == 3) repo.searchVideosOrdered(BiliRegions.KIDS_FALLBACK_QUERY, nextPage, "totalrank", cb);
            else repo.getRegionFeed(1, nextPage, 24, cb);
            return;
        }
        repo.getBangumiSections(expectedSubTab == 1 ? 4 : 1, nextPage,
                new BiliRepository.Callback<List<BiliModels.BangumiSection>>() {
            @Override public void onSuccess(List<BiliModels.BangumiSection> data) {
                if (isFinishing() || isDestroyed() || bGen != bangumiLoadGen
                        || activeTab != Tab.BANGUMI || bangumiSubTab != expectedSubTab) return;
                bangumiLoadingMore = false;
                List<BiliModels.BangumiItem> more = new ArrayList<>();
                if (data != null) {
                    for (BiliModels.BangumiSection s : data) {
                        if (s != null && s.items != null) more.addAll(s.items);
                    }
                }
                if (more.isEmpty()) { bangumiHasMore = false; return; }
                bangumiPage = nextPage;
                bangumiAdapter.appendItemsToLastSection(more);
            }
            @Override public void onError(String message) {
                if (bGen == bangumiLoadGen) bangumiLoadingMore = false;
            }
        });
    }

    private boolean requireLogin(GridKind kind, String title, String msg) {
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s != null && s.mid > 0) return true;
        showGrid(kind, title);
        gridAdapter.setItems(null);
        liveGridAdapter.setItems(null);
        showGridEmpty(msg, true);
        return false;
    }

    private void reloadActiveContent() {
        if (activeTab == Tab.HOME) {
            homeLoaded = false;
            loadHomeRows();
        } else {
            selectTab(activeTab);
        }
    }

    private void onLoginNavClicked() {
        // Independent TV mine page (remote focus), not a touch dialog.
        org.bili.rust.ui.MotionHelper.startTv(this, new Intent(this, TvMineActivity.class));
    }

    private int tvAccent() {
        return org.bili.rust.ui.ThemeHelper.paletteById(
                org.bili.rust.ui.UiPrefs.get(this).getThemePalette()).accentColor;
    }

    private void applyTvAccentTheme() {
        org.bili.rust.ui.ThemeHelper.applySystemBars(this, 0xFF141519);
        int accent = tvAccent();
        if (tvHeroMeta != null) tvHeroMeta.setTextColor(accent);
        if (tvCastStatus != null) tvCastStatus.setTextColor(accent);
        Tab[] tabs = Tab.values();
        for (int i = 0; i < tabs.length && i < tabNavItems.size(); i++) {
            boolean sel = tabs[i] == activeTab;
            tabNavItems.get(i).setSelected(sel);
            tabNavItems.get(i).setTextColor(sel ? accent : 0xFFD4D4D8);
        }
    }

    private void refreshAccountUi() {
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s != null && s.mid > 0) {
            navLogin.setText(s.uname != null && !s.uname.isEmpty() ? s.uname : "已登录");
            navLogin.setTextColor(0xFFFFFFFF);
        } else {
            navLogin.setText("登录");
            navLogin.setTextColor(tvAccent());
        }
    }

    private void updateModeUi() {
        boolean anon = repo.isIncognito();
        navMode.setText(anon ? "无痕" : "有痕");
        navMode.setTextColor(anon ? tvAccent() : 0xFFD4D4D8);
    }

    private void autoRefreshProfile() {
        BiliModels.AccountSession saved = repo.getSavedSession();
        if (saved != null && saved.sessdata != null && !saved.sessdata.isEmpty()) {
            repo.refreshProfile(new BiliRepository.Callback<BiliModels.AccountSession>() {
                @Override public void onSuccess(BiliModels.AccountSession data) {
                    if (!isFinishing() && !isDestroyed()) refreshAccountUi();
                }
                @Override public void onError(String message) {}
            });
        }
    }

    // ----------------------------------------------------------------- home

    private void showHome() {
        ++gridLoadGen;
        ++favFoldersGen;
        ++bangumiLoadGen;
        gridLoading = false;
        homeScroll.setVisibility(View.VISIBLE);
        if (gridContainer != null) gridContainer.setVisibility(View.GONE);
        if (contentRow < 0) contentRow = 0;
    }

    private List<BiliRegions.Region> homeRegions() {
        List<BiliRegions.Region> enabled = BiliRegions.getEnabledRegions(this);
        if (enabled.size() >= 3) return enabled;
        List<BiliRegions.Region> defaults = new ArrayList<>();
        int[] rids = {1, 13, 129, 4, 36, 160, 211, 181}; // 动画 番剧 舞蹈 游戏 知识 生活 美食 影视
        for (int rid : rids) {
            for (BiliRegions.Region r : BiliRegions.ALL_SELECTABLE) {
                if (r.rid == rid) defaults.add(r);
            }
        }
        return defaults;
    }

    private void buildHomeRows() {
        rowsContainer.removeAllViews();
        homeRows.clear();
        pendingRegionRows.clear();
        pendingLiveRow = true;
        // Phase 1: build ONLY Row 0 (为你推荐) synchronously for minimal cold-start inflate & RAM.
        Row rec = makeRow("为你推荐", 0, "换一批", v -> {
            if (!homeRows.isEmpty()) loadRecommendRow(homeRows.get(0));
        });
        homeRows.add(rec);
        attachRowFocusListener(0, rec);
        pendingRegionRows.addAll(homeRegions());
    }

    private void attachRowFocusListener(final int rowIdx, Row row) {
        if (row.videoAdapter != null) {
            row.videoAdapter.setOnVideoFocusListener((card, pos) -> {
                contentRow = rowIdx;
                contentPos = pos;
                updateHeroVideo(card);
                if (rowIdx >= homeRows.size() - 2) {
                    ensureNextRows(false, 2);
                }
                if (row.regionRid == 0 && !row.loading
                        && pos >= row.videoAdapter.getItemCount() - 4) {
                    loadMoreRecommendRow(row);
                }
            });
        }
        if (row.liveAdapter != null) {
            row.liveAdapter.setOnLiveFocusListener((room, pos) -> {
                contentRow = rowIdx;
                contentPos = pos;
                updateHeroLive(room);
                if (rowIdx >= homeRows.size() - 2) {
                    ensureNextRows(false, 2);
                }
                if (!row.loading && pos >= row.liveAdapter.getItemCount() - 4) {
                    loadMoreLiveRow(row);
                }
            });
        }
    }

    private void ensureNextRows(boolean includeLive, int regionCount) {
        if (includeLive && pendingLiveRow) {
            pendingLiveRow = false;
            int idx = homeRows.size();
            Row liveRow = makeRow("正在直播", -1, "全部直播", v -> {
                selectTab(Tab.LIVE);
                tabNavItems.get(Tab.LIVE.ordinal()).requestFocus();
            });
            homeRows.add(liveRow);
            attachRowFocusListener(idx, liveRow);
            loadLiveRow(liveRow);
        }
        for (int i = 0; i < regionCount && !pendingRegionRows.isEmpty(); i++) {
            final BiliRegions.Region r = pendingRegionRows.remove(0);
            int idx = homeRows.size();
            Row row = makeRow(r.name, r.rid, "更多", v -> openRegionGrid(r));
            homeRows.add(row);
            attachRowFocusListener(idx, row);
            row.loading = true;
            repo.getRegionFeed(r.rid, 1, 20, rowVideoCallback(row, false));
        }
    }

    private Row makeRow(String title, int regionRid, String moreLabel, View.OnClickListener moreClick) {
        Row row = new Row();
        row.title = title;
        row.regionRid = regionRid;
        final int rowIdx = homeRows.size();

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(42), dp(16), dp(42), dp(2));
        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(0xFFFFFFFF);
        titleView.setTextSize(17f);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(titleView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView more = new TextView(this);
        more.setText(moreLabel);
        more.setTextColor(0xFFD4D4D8);
        more.setTextSize(13f);
        more.setTypeface(null, android.graphics.Typeface.BOLD);
        more.setGravity(Gravity.CENTER);
        more.setPadding(dp(14), dp(6), dp(14), dp(6));
        more.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_tv_pill_focus);
        more.setFocusable(true);
        more.setClickable(true);
        more.setOnFocusChangeListener((v, hasFocus) -> {
            org.bili.rust.ui.MotionHelper.animateTvFocus(v, hasFocus, 1.04f);
            if (hasFocus) {
                contentRow = rowIdx;
                contentPos = -2;
            }
        });
        if (regionRid != 0) org.bili.rust.ui.IconHelper.compoundEnd(more,
                org.bili.rust.ui.R.drawable.ic_line_chevron_right, 0xFFD4D4D8, 16);
        more.setOnClickListener(moreClick);
        row.moreView = more;
        header.addView(more, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rowsContainer.addView(header);

        RecyclerView rv = new RecyclerView(this);
        LinearLayoutManager rowLm = new org.bili.rust.ui.SmoothFeedHelper.TvSmoothLinearLayoutManager(
                this, LinearLayoutManager.HORIZONTAL, false);
        rowLm.setInitialPrefetchItemCount(5);
        rv.setLayoutManager(rowLm);
        rv.setItemAnimator(null);
        rv.setHasFixedSize(true);
        rv.setItemViewCacheSize(6);
        rv.setRecycledViewPool(regionRid == -1 ? sharedLiveRowPool : sharedVideoRowPool);
        rv.setClipToPadding(false);
        rv.setClipChildren(false);
        rv.setPadding(dp(38), dp(8), dp(38), dp(10));
        rv.setFocusable(false);
        if (regionRid == -1) {
            row.liveAdapter = new LiveRoomAdapter(this::openLivePlayer, true);
            row.liveAdapter.setImagePriority(
                    org.bili.rust.ui.ImageLoadLogic.PRIORITY_FIRST_SCREEN);
            rv.setAdapter(row.liveAdapter);
        } else {
            row.videoAdapter = new VideoCardAdapter(this::openPlayer, VideoCardAdapter.CardStyle.TV_SWIMLANE);
            row.videoAdapter.setColumns(4);
            row.videoAdapter.setOnVideoLongClickListener((card, pos) ->
                    org.bili.rust.ui.VideoActionSheetHelper.show(this, card,
                            org.bili.rust.ui.VideoActionSheetHelper.ContextMode.FEED,
                            this::openPlayer, null));
            row.videoAdapter.setImagePriority(regionRid == 0
                    ? org.bili.rust.ui.ImageLoadLogic.PRIORITY_FIRST_SCREEN
                    : org.bili.rust.ui.ImageLoadLogic.PRIORITY_BELOW_FOLD);
            rv.setAdapter(row.videoAdapter);
        }
        row.rv = rv;
        rowsContainer.addView(rv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void loadHomeRows() {
        homeLoaded = true;
        for (int i = 0; i < homeRows.size(); i++) {
            final Row row = homeRows.get(i);
            handler.postDelayed(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (row.regionRid == 0) loadRecommendRow(row);
                else if (row.regionRid == -1) loadLiveRow(row);
                else repo.getRegionFeed(row.regionRid, 1, 20, rowVideoCallback(row, false));
            }, i < 2 ? i * 80L : 500L + (i - 2) * 350L);
        }
    }

    private BiliRepository.Callback<List<BiliModels.VideoCard>> rowVideoCallback(Row row, boolean append) {
        return new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                row.loading = false;
                if (isFinishing() || isDestroyed()) return;
                List<BiliModels.VideoCard> filtered = filterBlocked(data);
                if (append) row.videoAdapter.appendItems(filtered);
                else {
                    row.videoAdapter.setItems(filtered);
                    if (row.regionRid == 0 && filtered != null && !filtered.isEmpty()) {
                        homeLoaded = true;
                        updateHeroVideo(filtered.get(0));
                    }
                }
            }
            @Override public void onError(String message) {
                row.loading = false;
                if (!append && row.regionRid == 0 && row.videoAdapter != null
                        && row.videoAdapter.getItemCount() == 0) {
                    homeLoaded = false;
                }
            }
        };
    }

    private void loadRecommendRow(Row row) {
        row.loading = true;
        repo.getHomeFeed(homeFreshIdx++, 20, rowVideoCallback(row, false));
    }

    private void loadMoreRecommendRow(Row row) {
        row.loading = true;
        repo.getHomeFeed(homeFreshIdx++, 20, rowVideoCallback(row, true));
    }

    private void loadLiveRow(Row row) {
        row.loading = true;
        row.page = 1;
        repo.getLiveRooms(1, 16, liveRowCallback(row, false));
    }

    private void loadMoreLiveRow(Row row) {
        row.loading = true;
        final int nextPage = row.page + 1;
        repo.getLiveRooms(nextPage, 16, new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
            @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                row.page = nextPage;
                liveRowCallback(row, true).onSuccess(data);
            }
            @Override public void onError(String message) {
                liveRowCallback(row, true).onError(message);
            }
        });
    }

    private BiliRepository.Callback<List<BiliModels.LiveRoomCard>> liveRowCallback(Row row, boolean append) {
        return new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
            @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                row.loading = false;
                if (isFinishing() || isDestroyed()) return;
                if (append) row.liveAdapter.appendItems(data);
                else row.liveAdapter.setItems(data);
            }
            @Override public void onError(String message) { row.loading = false; }
        };
    }

    private void updateHeroVideo(BiliModels.VideoCard card) {
        if (card == null) return;
        heroVideo = card;
        heroLive = null;
        tvHeroTitle.setText(card.title != null ? card.title : "");
        String owner = card.ownerName != null ? card.ownerName : "";
        tvHeroMeta.setText("精选推荐 · " + owner + " · " + FormatUtils.formatCount(card.view)
                + "次观看 · " + FormatUtils.formatDuration(card.duration));
        ImageLoader.loadSized(ivHeroBg, card.pic, 960, 270,
                org.bili.rust.ui.ImageLoadLogic.PRIORITY_FIRST_SCREEN);
    }

    private void updateHeroLive(BiliModels.LiveRoomCard room) {
        if (room == null) return;
        heroLive = room;
        heroVideo = null;
        tvHeroTitle.setText(room.title != null ? room.title : "");
        tvHeroMeta.setText("LIVE 正在直播 · " + room.uname + " · "
                + FormatUtils.formatCount(room.online) + "人气");
        ImageLoader.loadSized(ivHeroBg, room.cover, 960, 270,
                org.bili.rust.ui.ImageLoadLogic.PRIORITY_FIRST_SCREEN);
    }

    // ----------------------------------------------------------------- grid

    private void setupGrid() {
        float widthDp = getResources().getDisplayMetrics().widthPixels
                / Math.max(1f, getResources().getDisplayMetrics().density);
        gridSpan = Math.max(3, Math.min(6, Math.round(widthDp / 270f)));
        rvGrid.setLayoutManager(new GridLayoutManager(this, gridSpan));
        rvGrid.setItemAnimator(null);
        rvGrid.setFocusable(false);
        gridAdapter = new VideoCardAdapter(this::openPlayer, VideoCardAdapter.CardStyle.TV_GRID);
        gridAdapter.setColumns(gridSpan);
        gridAdapter.setOnVideoLongClickListener((card, pos) ->
                org.bili.rust.ui.VideoActionSheetHelper.show(this, card,
                        org.bili.rust.ui.VideoActionSheetHelper.ContextMode.FEED,
                        this::openPlayer, null));
        gridAdapter.setOnVideoFocusListener((card, pos) -> {
            contentRow = -1;
            contentPos = pos;
            if (!gridLoading && gridHasMore && pos >= gridAdapter.getItemCount() - gridSpan * 2) {
                loadGridMore();
            }
        });
        rvGrid.setAdapter(gridAdapter);

        rvLiveGrid.setLayoutManager(new GridLayoutManager(this, gridSpan));
        rvLiveGrid.setItemAnimator(null);
        rvLiveGrid.setFocusable(false);
        liveGridAdapter = new LiveRoomAdapter(this::openLivePlayer, true);
        liveGridAdapter.setGridMode(true);
        liveGridAdapter.setOnLiveFocusListener((room, pos) -> {
            contentRow = -1;
            contentPos = pos;
            if (!gridLoading && gridHasMore && pos >= liveGridAdapter.getItemCount() - gridSpan * 2) {
                loadGridMore();
            }
        });
        rvLiveGrid.setAdapter(liveGridAdapter);
    }

    private void showGrid(GridKind kind, String title) {
        ensureGridInflated();
        ++gridLoadGen;
        ++favFoldersGen;
        ++bangumiLoadGen;
        gridLoading = false;
        gridKind = kind;
        homeScroll.setVisibility(View.GONE);
        gridContainer.setVisibility(View.VISIBLE);
        tvGridTitle.setText(title);
        boolean live = kind == GridKind.LIVE;
        rvGrid.setVisibility(live ? View.GONE : View.VISIBLE);
        rvLiveGrid.setVisibility(live ? View.VISIBLE : View.GONE);
        if (!live && rvGrid.getAdapter() != gridAdapter) {
            rvGrid.setLayoutManager(new GridLayoutManager(this, gridSpan));
            rvGrid.setAdapter(gridAdapter);
        }
        gridEmpty.setVisibility(View.GONE);
        if (favRows != null) {
            favRows.setVisibility(kind == GridKind.FAV ? View.VISIBLE : View.GONE);
        }
        contentRow = -1;
        contentPos = 0;
    }

    private void showGridEmpty(String msg, boolean showLogin) {
        tvGridEmptyMsg.setText(msg);
        btnGridLogin.setVisibility(showLogin ? View.VISIBLE : View.GONE);
        gridEmpty.setVisibility(View.VISIBLE);
        // If focus was inside the (now empty) grid, park it on a reachable action.
        View focus = getCurrentFocus();
        if (focus != null && !isNavView(focus)) {
            (showLogin ? btnGridLogin : btnGridHome).requestFocus();
        }
    }

    private void openRegionGrid(BiliRegions.Region region) {
        gridRegionRid = region.rid;
        gridRegionName = region.name;
        showGrid(GridKind.REGION, region.name + "分区");
        loadGridFirstPage();
        rvGrid.post(() -> focusGridItem(0));
    }

    private void openFavorites() {
        showGrid(GridKind.FAV, "我的收藏");
        gridAdapter.setItems(null);
        final int fGen = ++favFoldersGen;
        BiliModels.AccountSession s = repo.getSavedSession();
        repo.getFavFolders(s.mid, new BiliRepository.Callback<List<BiliModels.FavFolder>>() {
            @Override public void onSuccess(List<BiliModels.FavFolder> folders) {
                if (isFinishing() || isDestroyed() || fGen != favFoldersGen
                        || activeTab != Tab.FAV || gridKind != GridKind.FAV) return;
                if (folders == null || folders.isEmpty()) {
                    showGridEmpty("还没有收藏夹", false);
                    return;
                }
                buildFavRows(folders);
                // Default folder loads immediately; no dialog gate.
                selectFavFolder(folders.get(0));
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed() || fGen != favFoldersGen
                        || activeTab != Tab.FAV || gridKind != GridKind.FAV) return;
                showGridEmpty("收藏夹加载失败: " + message, false);
            }
        });
    }

    /**
     * Favorites as two remote rows, not a touch dialog:
     * row 1 = 默认收藏夹， row 2 = 自定义收藏夹 (real custom names).
     * D-Pad left/right along a row, up/down between rows and grid.
     */
    private void buildFavRows(List<BiliModels.FavFolder> folders) {
        favRows.removeAllViews();
        favRows.setVisibility(View.VISIBLE);
        LinearLayout rowDefault = favRow("默认收藏夹");
        rowDefault.addView(favChip(folders.get(0), true));
        favRows.addView(rowDefault);
        if (folders.size() > 1) {
            LinearLayout rowCustom = favRow("自定义收藏夹");
            HorizontalScrollView scroll = new HorizontalScrollView(this);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setClipChildren(false);
            scroll.setClipToPadding(false);
            LinearLayout chips = new LinearLayout(this);
            chips.setClipChildren(false);
            chips.setClipToPadding(false);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 1; i < folders.size(); i++) {
                chips.addView(favChip(folders.get(i), false));
            }
            scroll.addView(chips);
            rowCustom.addView(scroll, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            favRows.addView(rowCustom);
        }
    }

    private LinearLayout favRow(String label) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(0xFF9AA0A6);
        tv.setTextSize(13f);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setMinWidth(dp(96));
        tv.setPadding(0, 0, dp(8), 0);
        row.addView(tv);
        return row;
    }

    private TextView favChip(BiliModels.FavFolder folder, boolean isDefault) {
        TextView chip = new TextView(this);
        String name = folder.title != null && !folder.title.isEmpty()
                ? folder.title : (isDefault ? "默认收藏夹" : "收藏夹");
        chip.setText(name + " (" + folder.mediaCount + ")");
        chip.setTextColor(0xFFE7E9EB);
        chip.setTextSize(14f);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(18), dp(9), dp(18), dp(9));
        chip.setFocusable(true);
        chip.setClickable(true);
        chip.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_tv_pill_focus);
        chip.setOnFocusChangeListener((v, hasFocus) ->
                org.bili.rust.ui.MotionHelper.animateTvFocus(v, hasFocus, 1.04f));
        chip.setTag(folder.id);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(10));
        chip.setLayoutParams(lp);
        chip.setOnClickListener(v -> selectFavFolder(folder));
        return chip;
    }

    private void selectFavFolder(BiliModels.FavFolder folder) {
        favFolderId = folder.id;
        tvGridTitle.setText("我的收藏 · " + folder.title);
        markFavChipSelected(folder.id);
        loadGridFirstPage();
    }

    private void markFavChipSelected(long folderId) {
        markFavChipSelectedIn(favRows, folderId);
    }

    private void markFavChipSelectedIn(View view, long folderId) {
        if (view instanceof TextView && view.getTag() instanceof Long) {
            boolean sel = (Long) view.getTag() == folderId;
            ((TextView) view).setTextColor(sel ? tvAccent() : 0xFFE7E9EB);
            ((TextView) view).setTypeface(null, android.graphics.Typeface.BOLD);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                markFavChipSelectedIn(group.getChildAt(i), folderId);
            }
        }
    }

    private void loadGridFirstPage() {
        final int gen = ++gridLoadGen;
        final GridKind expectedKind = gridKind;
        final long expectedFavId = favFolderId;
        final int expectedRid = gridRegionRid;
        gridPage = 1;
        gridHasMore = true;
        dynamicOffset = "";
        gridLoading = true;
        gridEmpty.setVisibility(View.GONE);
        switch (expectedKind) {
            case POPULAR:
                repo.getPopular(gridPage, 24, gridVideoCallback(false, gen, expectedKind, expectedFavId, expectedRid));
                break;
            case DYNAMIC:
                repo.getDynamicFeed("", dynamicCallback(false, gen, expectedKind, expectedFavId, expectedRid));
                break;
            case LIVE:
                repo.getLiveRooms(gridPage, 24, gridLiveCallback(false, gen, expectedKind, expectedFavId, expectedRid));
                break;
            case HISTORY:
                historyMax = 0L;
                historyViewAt = 0L;
                gridHasMore = true;
                repo.getHistoryPaged(0L, 0L, 30, historyCallback(false, gen, expectedKind, expectedFavId, expectedRid));
                break;
            case TOVIEW:
                gridHasMore = false;
                repo.getWatchLater(gridVideoCallback(false, gen, expectedKind, expectedFavId, expectedRid));
                break;
            case FAV:
                repo.getFavResources(expectedFavId, gridPage, 24, gridVideoCallback(false, gen, expectedKind, expectedFavId, expectedRid));
                break;
            case REGION:
                repo.getRegionFeed(expectedRid, gridPage, 24, gridVideoCallback(false, gen, expectedKind, expectedFavId, expectedRid));
                break;
        }
    }

    private void loadGridMore() {
        if (gridLoading || !gridHasMore) return;
        final int gen = gridLoadGen;
        final GridKind expectedKind = gridKind;
        final long expectedFavId = favFolderId;
        final int expectedRid = gridRegionRid;
        gridLoading = true;
        switch (expectedKind) {
            case POPULAR: {
                final int nextPage = gridPage + 1;
                repo.getPopular(nextPage, 24, commitPageVideoCallback(nextPage, gen, expectedKind, expectedFavId, expectedRid));
                break;
            }
            case DYNAMIC:
                if (dynamicOffset.isEmpty()) { gridLoading = false; gridHasMore = false; return; }
                repo.getDynamicFeed(dynamicOffset, dynamicCallback(true, gen, expectedKind, expectedFavId, expectedRid));
                break;
            case LIVE: {
                final int nextPage = gridPage + 1;
                repo.getLiveRooms(nextPage, 24, new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
                    @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                        if (!isGridRequestStale(gen, expectedKind, expectedFavId, expectedRid)) {
                            gridPage = nextPage;
                        }
                        gridLiveCallback(true, gen, expectedKind, expectedFavId, expectedRid).onSuccess(data);
                    }
                    @Override public void onError(String message) {
                        gridLiveCallback(true, gen, expectedKind, expectedFavId, expectedRid).onError(message);
                    }
                });
                break;
            }
            case HISTORY:
                if (historyMax <= 0L) { gridLoading = false; gridHasMore = false; return; }
                repo.getHistoryPaged(historyMax, historyViewAt, 30,
                        historyCallback(true, gen, expectedKind, expectedFavId, expectedRid));
                break;
            case FAV: {
                final int nextPage = gridPage + 1;
                repo.getFavResources(expectedFavId, nextPage, 24,
                        commitPageVideoCallback(nextPage, gen, expectedKind, expectedFavId, expectedRid));
                break;
            }
            case REGION: {
                final int nextPage = gridPage + 1;
                repo.getRegionFeed(expectedRid, nextPage, 24,
                        commitPageVideoCallback(nextPage, gen, expectedKind, expectedFavId, expectedRid));
                break;
            }
            default:
                gridLoading = false;
                gridHasMore = false;
        }
    }

    private BiliRepository.Callback<List<BiliModels.VideoCard>> commitPageVideoCallback(
            int nextPage, int gen, GridKind expectedKind, long expectedFavId, int expectedRid) {
        BiliRepository.Callback<List<BiliModels.VideoCard>> base =
                gridVideoCallback(true, gen, expectedKind, expectedFavId, expectedRid);
        return new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                if (!isGridRequestStale(gen, expectedKind, expectedFavId, expectedRid)) {
                    gridPage = nextPage;
                }
                base.onSuccess(data);
            }
            @Override public void onError(String message) {
                base.onError(message);
            }
        };
    }

    private BiliRepository.Callback<BiliModels.HistoryPage> historyCallback(
            boolean append, int gen, GridKind expectedKind, long expectedFavId, int expectedRid) {
        BiliRepository.Callback<List<BiliModels.VideoCard>> base =
                gridVideoCallback(append, gen, expectedKind, expectedFavId, expectedRid);
        return new BiliRepository.Callback<BiliModels.HistoryPage>() {
            @Override public void onSuccess(BiliModels.HistoryPage page) {
                if (isGridRequestStale(gen, expectedKind, expectedFavId, expectedRid)) return;
                if (page != null) {
                    historyMax = page.nextMax;
                    historyViewAt = page.nextViewAt;
                    base.onSuccess(page.items);
                    gridHasMore = page.hasMore && historyMax > 0L;
                } else {
                    gridHasMore = false;
                    base.onSuccess(java.util.Collections.emptyList());
                }
            }
            @Override public void onError(String message) {
                base.onError(message);
            }
        };
    }

    private boolean isGridRequestStale(int gen, GridKind expectedKind, long expectedFavId, int expectedRid) {
        return isFinishing() || isDestroyed() || gen != gridLoadGen || gridKind != expectedKind
                || (expectedKind == GridKind.FAV && favFolderId != expectedFavId)
                || (expectedKind == GridKind.REGION && gridRegionRid != expectedRid);
    }

    private BiliRepository.Callback<List<BiliModels.VideoCard>> gridVideoCallback(
            boolean append, int gen, GridKind expectedKind, long expectedFavId, int expectedRid) {
        return new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                if (isGridRequestStale(gen, expectedKind, expectedFavId, expectedRid)) return;
                gridLoading = false;
                List<BiliModels.VideoCard> filtered = filterBlocked(data);
                if (append) {
                    if (gridAdapter.appendItems(filtered) == 0) gridHasMore = false;
                } else {
                    gridAdapter.setItems(filtered);
                    if (filtered == null || filtered.isEmpty()) {
                        gridHasMore = false;
                        showGridEmpty(emptyMessageForKind(), false);
                    }
                }
            }
            @Override public void onError(String message) {
                if (isGridRequestStale(gen, expectedKind, expectedFavId, expectedRid)) return;
                gridLoading = false;
                if (!append && gridAdapter.getItemCount() == 0) {
                    showGridEmpty("加载失败: " + message, false);
                } else {
                    org.bili.rust.ui.M3Feedback.snackbar(TvMainActivity.this, "加载失败: " + message, Toast.LENGTH_SHORT).show();
                }
            }
        };
    }

    private BiliRepository.Callback<BiliModels.DynamicFeedPage> dynamicCallback(
            boolean append, int gen, GridKind expectedKind, long expectedFavId, int expectedRid) {
        return new BiliRepository.Callback<BiliModels.DynamicFeedPage>() {
            @Override public void onSuccess(BiliModels.DynamicFeedPage data) {
                if (isGridRequestStale(gen, expectedKind, expectedFavId, expectedRid)) return;
                dynamicOffset = data.offset != null ? data.offset : "";
                gridHasMore = data.hasMore && !dynamicOffset.isEmpty();
                gridVideoCallback(append, gen, expectedKind, expectedFavId, expectedRid).onSuccess(data.items);
            }
            @Override public void onError(String message) {
                if (isGridRequestStale(gen, expectedKind, expectedFavId, expectedRid)) return;
                gridVideoCallback(append, gen, expectedKind, expectedFavId, expectedRid).onError(message);
            }
        };
    }

    private BiliRepository.Callback<List<BiliModels.LiveRoomCard>> gridLiveCallback(
            boolean append, int gen, GridKind expectedKind, long expectedFavId, int expectedRid) {
        return new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
            @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                if (isGridRequestStale(gen, expectedKind, expectedFavId, expectedRid)) return;
                gridLoading = false;
                if (append) {
                    if (liveGridAdapter.appendItems(data) == 0) gridHasMore = false;
                } else {
                    liveGridAdapter.setItems(data);
                    if (data == null || data.isEmpty()) {
                        gridHasMore = false;
                        showGridEmpty("现在没有正在直播的房间", false);
                    }
                }
            }
            @Override public void onError(String message) {
                if (isGridRequestStale(gen, expectedKind, expectedFavId, expectedRid)) return;
                gridLoading = false;
                if (!append) {
                    showGridEmpty("直播加载失败: " + message, false);
                }
            }
        };
    }

    private String emptyMessageForKind() {
        switch (gridKind) {
            case DYNAMIC: return "关注的 UP 还没有新动态";
            case HISTORY: return "还没有观看历史";
            case TOVIEW: return "稍后再看是空的";
            case FAV: return "这个收藏夹是空的";
            case REGION: return gridRegionName + "分区暂时没有内容";
            default: return "这里还没有内容";
        }
    }

    private List<BiliModels.VideoCard> filterBlocked(List<BiliModels.VideoCard> raw) {
        if (raw == null || raw.isEmpty()) return raw;
        org.bili.rust.ui.UiPrefs prefs = org.bili.rust.ui.UiPrefs.get(this);
        java.util.Set<Long> blocked = prefs.getBlockedMids();
        boolean showPaid = prefs.isShowPaidContent();
        if (blocked.isEmpty() && showPaid) return raw;
        List<BiliModels.VideoCard> out = new ArrayList<>(raw.size());
        for (BiliModels.VideoCard c : raw) {
            if (c == null) continue;
            if (c.isPaid && !showPaid) continue;
            if (c.ownerMid <= 0 || !blocked.contains(c.ownerMid)) out.add(c);
        }
        return out;
    }

    // ---------------------------------------------------------------- focus

    /** DPAD_DOWN from the top nav: enter content, restoring the remembered spot. */
    private boolean focusContent() {
        if (homeScroll.getVisibility() == View.VISIBLE) {
            if (contentRow <= 0 && heroContainer != null
                    && (heroVideo != null || heroLive != null)) {
                heroContainer.requestFocus();
                scrollHomeToY(0);
                return true;
            }
            int startRow = Math.max(0, Math.min(contentRow, homeRows.size() - 1));
            for (int i = startRow; i < homeRows.size(); i++) {
                if (focusRowItem(i, i == startRow ? contentPos : 0)) return true;
            }
            for (int i = 0; i < startRow; i++) {
                if (focusRowItem(i, 0)) return true;
            }
            return true; // content still loading; keep focus on nav instead of losing it
        }
        if (gridEmpty.getVisibility() == View.VISIBLE) {
            (btnGridLogin.getVisibility() == View.VISIBLE ? btnGridLogin : btnGridHome).requestFocus();
            return true;
        }
        if (activeTab == Tab.BANGUMI && activeBangumiSubTabView != null) {
            activeBangumiSubTabView.requestFocus();
            return true;
        }
        if (focusGridItem(Math.max(0, contentPos))) return true;
        return true; // grid still loading; keep focus on nav
    }

    private boolean focusRowItem(int rowIdx, int pos) {
        if (rowIdx < 0 || rowIdx >= homeRows.size()) return false;
        Row row = homeRows.get(rowIdx);
        int count = row.videoAdapter != null ? row.videoAdapter.getItemCount()
                : row.liveAdapter.getItemCount();
        if (count == 0) return false;
        int target = Math.max(0, Math.min(pos, count - 1));
        RecyclerView.ViewHolder existing = row.rv.findViewHolderForAdapterPosition(target);
        if (existing != null) {
            existing.itemView.requestFocus();
            scrollHomeToRow(rowIdx);
            return true;
        }
        RecyclerView.LayoutManager lm = row.rv.getLayoutManager();
        boolean closeMove = false;
        if (lm instanceof LinearLayoutManager) {
            LinearLayoutManager llm = (LinearLayoutManager) lm;
            int first = llm.findFirstVisibleItemPosition();
            int last = llm.findLastVisibleItemPosition();
            closeMove = first != RecyclerView.NO_POSITION
                    && target >= first - 3 && target <= last + 3;
        }
        if (closeMove) row.rv.smoothScrollToPosition(target);
        else row.rv.scrollToPosition(target);
        row.rv.post(() -> {
            RecyclerView.ViewHolder holder = row.rv.findViewHolderForAdapterPosition(target);
            if (holder != null) {
                holder.itemView.requestFocus();
                scrollHomeToRow(rowIdx);
            } else row.rv.post(() -> {
                RecyclerView.ViewHolder h2 = row.rv.findViewHolderForAdapterPosition(target);
                if (h2 != null) {
                    h2.itemView.requestFocus();
                    scrollHomeToRow(rowIdx);
                }
            });
        });
        return true;
    }

    private boolean focusGridItem(int pos) {
        if (activeTab == Tab.BANGUMI && bangumiAdapter != null) {
            int count = bangumiAdapter.getItemCount();
            if (count == 0) return false;
            int target = Math.max(0, Math.min(pos, count - 1));
            if (bangumiAdapter.isFullSpan(target)) {
                int first = bangumiAdapter.firstPosterPosition();
                if (first < 0) return false;
                target = first;
            }
            final int finalTarget = target;
            RecyclerView.ViewHolder existing = rvGrid.findViewHolderForAdapterPosition(finalTarget);
            if (existing != null) {
                existing.itemView.requestFocus();
                return true;
            }
            scrollGridTarget(rvGrid, finalTarget, bangumiSpan);
            rvGrid.post(() -> {
                RecyclerView.ViewHolder holder = rvGrid.findViewHolderForAdapterPosition(finalTarget);
                if (holder != null) holder.itemView.requestFocus();
                else rvGrid.post(() -> {
                    RecyclerView.ViewHolder h2 = rvGrid.findViewHolderForAdapterPosition(finalTarget);
                    if (h2 != null) h2.itemView.requestFocus();
                });
            });
            return true;
        }
        boolean live = gridKind == GridKind.LIVE;
        RecyclerView rv = live ? rvLiveGrid : rvGrid;
        int count = live ? liveGridAdapter.getItemCount() : gridAdapter.getItemCount();
        if (count == 0) return false;
        int target = Math.max(0, Math.min(pos, count - 1));
        RecyclerView.ViewHolder existing = rv.findViewHolderForAdapterPosition(target);
        if (existing != null) {
            existing.itemView.requestFocus();
            return true;
        }
        scrollGridTarget(rv, target, gridSpan);
        rv.post(() -> {
            RecyclerView.ViewHolder holder = rv.findViewHolderForAdapterPosition(target);
            if (holder != null) holder.itemView.requestFocus();
        });
        return true;
    }

    private void scrollGridTarget(RecyclerView rv, int target, int span) {
        RecyclerView.LayoutManager lm = rv.getLayoutManager();
        if (lm instanceof LinearLayoutManager) {
            LinearLayoutManager llm = (LinearLayoutManager) lm;
            int first = llm.findFirstVisibleItemPosition();
            int last = llm.findLastVisibleItemPosition();
            int slack = Math.max(3, span);
            if (first != RecyclerView.NO_POSITION && target >= first - slack && target <= last + slack) {
                rv.smoothScrollToPosition(target);
                return;
            }
        }
        rv.scrollToPosition(target);
    }


    private boolean isDpad(int key) {
        return key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
                || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    private int rowCount(Row row) {
        if (row == null) return 0;
        return row.videoAdapter != null ? row.videoAdapter.getItemCount()
                : row.liveAdapter != null ? row.liveAdapter.getItemCount() : 0;
    }

    private void focusNextHeader(int rowIdx) {
        if (rowIdx >= homeRows.size()) {
            ensureNextRows(true, 2);
        }
        if (rowIdx < 0 || rowIdx >= homeRows.size()) return; // bottom: stay
        homeRows.get(rowIdx).moreView.requestFocus();
        scrollHomeToRow(rowIdx);
    }

    private void scrollHomeToY(int targetY) {
        homeScrollAnimator = org.bili.rust.ui.MotionHelper.animateVerticalScroll(
                homeScroll, targetY, org.bili.rust.ui.MotionHelper.DURATION_SHORT_MS,
                homeScrollAnimator);
    }

    private void scrollHomeToRow(int rowIdx) {
        if (rowIdx < 0 || rowIdx >= homeRows.size()) return;
        Row row = homeRows.get(rowIdx);
        View more = row.moreView;
        if (more == null) return;
        more.post(() -> {
            if (isFinishing() || isDestroyed() || homeScroll == null) return;
            View header = more.getParent() instanceof View ? (View) more.getParent() : more;
            int bandTop = relativeTopInHomeScroll(header);
            int bandBottom = bandTop + header.getHeight();
            if (row.rv != null && row.rv.getHeight() > 0) {
                int rvBottom = relativeTopInHomeScroll(row.rv) + row.rv.getHeight();
                if (rvBottom > bandBottom) bandBottom = rvBottom;
            }
            int viewportH = Math.max(0, homeScroll.getHeight()
                    - homeScroll.getPaddingTop() - homeScroll.getPaddingBottom());
            int curY = homeScroll.getScrollY();
            int targetY = org.bili.rust.ui.SwipeNavLogic.tvNavScrollTarget(
                    curY, viewportH, bandTop, bandBottom, dp(24));
            if (Math.abs(targetY - curY) >= 2) {
                scrollHomeToY(targetY);
            } else if (homeScrollAnimator != null) {
                homeScrollAnimator.cancel();
                homeScrollAnimator = null;
            }
        });
    }

    private int relativeTopInHomeScroll(View view) {
        int y = 0;
        View v = view;
        while (v != null && v != homeScroll) {
            y += v.getTop();
            android.view.ViewParent parent = v.getParent();
            v = parent instanceof View ? (View) parent : null;
        }
        return y;
    }

    private static boolean isDescendantOf(View child, View ancestor) {
        if (child == null || ancestor == null) return false;
        View cur = child;
        while (cur != null) {
            if (cur == ancestor) return true;
            android.view.ViewParent p = cur.getParent();
            cur = p instanceof View ? (View) p : null;
        }
        return false;
    }

    private boolean contentFocusAtTop() {
        View focus = getCurrentFocus();
        if (focus == btnGridLogin || focus == btnGridHome) return true;
        if (homeScroll.getVisibility() == View.VISIBLE) return contentRow < 0;
        boolean favHeaderVisible = favRows != null
                && favRows.getVisibility() == View.VISIBLE
                && favRows.getChildCount() > 0;
        if (activeTab == Tab.BANGUMI && bangumiAdapter != null) {
            if (favHeaderVisible) {
                return isDescendantOf(focus, favRows);
            }
            int first = bangumiAdapter.firstPosterPosition();
            return first >= 0 && bangumiFocusedPos >= first && bangumiFocusedPos < first + bangumiSpan;
        }
        if (favHeaderVisible) {
            if (isDescendantOf(focus, favRows)) {
                return isDescendantOf(focus, favRows.getChildAt(0));
            }
            return false;
        }
        return contentPos >= 0 && contentPos < gridSpan;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            View focus = getCurrentFocus();
            int key = event.getKeyCode();
            if (focus == null && (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
                    || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                // Focus must never be lost on a TV.
                tabNavItems.get(activeTab.ordinal()).requestFocus();
                return true;
            }
            if (homeScroll.getVisibility() == View.VISIBLE && focus != null
                    && !isNavView(focus) && isDpad(key)) {
                // Predictable home focus: strict visual row/column chain
                // nav -> Banner -> row0 header（换一批）-> row0 cards ->
                // row1 header -> row1 cards ... L/R move one column in
                // the same row only; U/D move one visual row only,
                // keeping the column where possible. No geometric
                // focus search ever runs on the home page.
                if (focus == heroContainer) {
                    if (key == KeyEvent.KEYCODE_DPAD_UP) {
                        tabNavItems.get(activeTab.ordinal()).requestFocus();
                    } else if (key == KeyEvent.KEYCODE_DPAD_DOWN && !homeRows.isEmpty()) {
                        homeRows.get(0).moreView.requestFocus();
                        scrollHomeToRow(0);
                    }
                    return true;
                }
                if (contentRow < 0 || contentRow >= homeRows.size()) {
                    tabNavItems.get(activeTab.ordinal()).requestFocus();
                    return true;
                }
                Row row = homeRows.get(contentRow);
                int count = rowCount(row);
                if (contentPos == -2) { // row header
                    if (key == KeyEvent.KEYCODE_DPAD_DOWN || key == KeyEvent.KEYCODE_DPAD_LEFT) {
                        if (!focusRowItem(contentRow, Math.max(0, lastHomeCol))) {
                            focusNextHeader(contentRow + 1);
                        }
                    } else if (key == KeyEvent.KEYCODE_DPAD_UP) {
                        if (contentRow == 0) {
                            heroContainer.requestFocus();
                            scrollHomeToY(0);
                        } else if (!focusRowItem(contentRow - 1, Math.max(0, lastHomeCol))) {
                            homeRows.get(contentRow - 1).moreView.requestFocus();
                            scrollHomeToRow(contentRow - 1);
                        } else {
                            scrollHomeToRow(contentRow - 1);
                        }
                    }
                    return true;
                }
                // card focus
                lastHomeCol = contentPos;
                if (key == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (contentPos > 0) focusRowItem(contentRow, contentPos - 1);
                } else if (key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (contentPos < count - 1) focusRowItem(contentRow, contentPos + 1);
                    else row.moreView.requestFocus();
                } else if (key == KeyEvent.KEYCODE_DPAD_UP) {
                    row.moreView.requestFocus();
                    scrollHomeToRow(contentRow);
                } else if (key == KeyEvent.KEYCODE_DPAD_DOWN) {
                    focusNextHeader(contentRow + 1);
                }
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_UP && focus != null && !isNavView(focus)
                    && contentFocusAtTop()) {
                tabNavItems.get(activeTab.ordinal()).requestFocus();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (activeTab != Tab.HOME || (gridContainer != null && gridContainer.getVisibility() == View.VISIBLE)) {
            selectTab(Tab.HOME);
            tabNavItems.get(Tab.HOME.ordinal()).requestFocus();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackMs < 2000L) {
            super.onBackPressed();
            return;
        }
        lastBackMs = now;
        Toast.makeText(this, "再按一次返回退出", Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------- playback

    private void openPlayer(BiliModels.VideoCard card) {
        Intent i = new Intent(this, TvPlayerActivity.class);
        i.putExtra("bvid", card.bvid);
        i.putExtra("title", card.title);
        i.putExtra("pic", card.pic);
        if (card.cid > 0) i.putExtra("cid", card.cid);
        if (card.seasonId > 0) i.putExtra("season_id", card.seasonId);
        if (card.epId > 0) i.putExtra("ep_id", card.epId);
        org.bili.rust.ui.MotionHelper.startTv(this, i);
    }

    private void openLivePlayer(BiliModels.LiveRoomCard room) {
        Intent i = new Intent(this, TvPlayerActivity.class);
        i.putExtra("live_room_id", room.roomId);
        i.putExtra("title", room.title);
        org.bili.rust.ui.MotionHelper.startTv(this, i);
    }

    private void startCastReceiver() {
        castReceiver = TvCastReceiverController.get(this);
        castReceiver.start(castListener);
    }

    // ------------------------------------------------------- remote/gamepad

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        Tab[] tabs = Tab.values();
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L1) {
            Tab next = tabs[(activeTab.ordinal() + tabs.length - 1) % tabs.length];
            selectTab(next);
            tabNavItems.get(next.ordinal()).requestFocus();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_R1) {
            Tab next = tabs[(activeTab.ordinal() + 1) % tabs.length];
            selectTab(next);
            tabNavItems.get(next.ordinal()).requestFocus();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            org.bili.rust.ui.MotionHelper.startTv(this, new Intent(this, TvSearchActivity.class));
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_X) {
            SettingsCenterDialog.showForTv(this, () -> {
                refreshAccountUi();
                updateModeUi();
                reloadActiveContent();
            });
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void dispatchSyntheticDpadKey(int keyCode) {
        long downTime = android.os.SystemClock.uptimeMillis();
        dispatchKeyEvent(new KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, keyCode, 0));
        dispatchKeyEvent(new KeyEvent(downTime, downTime + 1, KeyEvent.ACTION_UP, keyCode, 0));
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if ((event.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                && event.getAction() == MotionEvent.ACTION_MOVE) {
            long now = System.currentTimeMillis();
            if (now - lastStickMoveMs < 180) return true;
            float x = event.getAxisValue(MotionEvent.AXIS_X);
            float y = event.getAxisValue(MotionEvent.AXIS_Y);
            if (Math.abs(x) > 0.35f) {
                lastStickMoveMs = now;
                dispatchSyntheticDpadKey(
                        x > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT);
                return true;
            }
            if (Math.abs(y) > 0.35f) {
                lastStickMoveMs = now;
                dispatchSyntheticDpadKey(
                        y > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
                return true;
            }
        }
        return super.onGenericMotionEvent(event);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (castReceiver != null) castReceiver.attachListener(castListener);
        applyTvAccentTheme();
        refreshAccountUi();
        updateModeUi();
        if (getCurrentFocus() == null) {
            tabNavItems.get(activeTab.ordinal()).post(() ->
                    tabNavItems.get(activeTab.ordinal()).requestFocus());
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (castReceiver != null) castReceiver.detachListener(castListener);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // 与电视桌面/动态壁纸共存：系统内存吃紧时先放图片缓存，
        // 不跟桌面抢内存导致被杀/连环闪退。
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            org.bili.rust.ui.ImageLoader.trimMemory();
        }
    }

    @Override
    protected void onDestroy() {
        if (tvTopBarScrollAnimator != null) {
            tvTopBarScrollAnimator.cancel();
            tvTopBarScrollAnimator = null;
        }
        if (homeScrollAnimator != null) {
            homeScrollAnimator.cancel();
            homeScrollAnimator = null;
        }
        handler.removeCallbacksAndMessages(null);
        if (castReceiver != null) {
            castReceiver.stopIfCurrent(castListener);
            castReceiver.detachListener(castListener);
        }
        super.onDestroy();
    }
}
