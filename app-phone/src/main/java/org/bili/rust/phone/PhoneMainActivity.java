package org.bili.rust.phone;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.GravityCompat;
import androidx.core.view.WindowCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;
import org.bili.rust.ui.AuthHubDialog;
import org.bili.rust.ui.DisplaySafeAreaHelper;
import org.bili.rust.ui.DynamicFeedAdapter;
import org.bili.rust.ui.ImageLoader;
import org.bili.rust.ui.LiveRoomAdapter;
import org.bili.rust.ui.RelationListDialog;
import org.bili.rust.ui.SearchHubDialog;
import org.bili.rust.ui.SettingsCenterDialog;
import org.bili.rust.ui.ThemeHelper;
import org.bili.rust.ui.TopBarInsetLogic;
import org.bili.rust.ui.UiPrefs;
import org.bili.rust.ui.VideoActionSheetHelper;
import org.bili.rust.ui.VideoCardAdapter;

import java.util.List;

public final class PhoneMainActivity extends AppCompatActivity {
    private DrawerLayout drawerLayout;
    private BiliRepository repo;
    private VideoCardAdapter videoAdapter;
    private LiveRoomAdapter liveAdapter;
    private DynamicFeedAdapter dynamicAdapter;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvVideos;
    private View searchBar;
    private View chipStrip;
    private View minePanel;
    private EditText etSearch;
    private TextView tvBrand;
    private TextView tvAccountInfo;
    private TextView tvCoreVersion;
    private TextView tvMineLevel;
    private com.google.android.material.progressindicator.LinearProgressIndicator pbMineExp;
    private View mineStatsRow;
    private TextView tvStatDynamic, tvStatFollowing, tvStatFollower;
    private View btnTopAvatar;
    private TextView tvTopAvatar;
    private ImageView ivTopAvatar;
    private TextView tvMineAvatar;
    private ImageView ivMineAvatar;
    private RecyclerView rvMineHistory;
    private View tvMineHistoryEmpty;
    private android.widget.LinearLayout mineLibraryContainer;
    private org.bili.rust.ui.MineLibraryHelper.HistoryStripAdapter mineHistoryAdapter;
    private TextView btnQrLogin;
    private TextView btnModeToggle;
    private View columnTipBar;
    private View statusBarScrim;
    private int safeInsetLeft, safeInsetTop, safeInsetRight, safeInsetBottom;
    private org.bili.rust.ui.GridSpacingDecoration feedSpacingDecoration;
    private int cardBaseTop, cardBaseBot, mineBodyBaseTop, mineBodyBaseBot;
    private int bottomNavBaseMinHeight;
    private int bottomNavBaseItemPadTop;
    private int bottomNavBaseItemPadBottom;

    private static final String STATE_CURRENT_TAB = "state_current_tab";
    private static final String STATE_HOME_FILTER = "state_home_filter";
    private static final String STATE_REGION_RID = "state_region_rid";

    private int currentTab = R.id.nav_home;
    private int homeFilter = 0; // 0=rcmd, 1=popular, 2=live, 3=region
    private int selectedRegionRid = 0;
    private int regionPage = 1;
    private int freshIdx = 1;
    private int popularPage = 1;
    private int livePage = 1;
    private String dynamicOffset = "";
    private boolean dynamicHasMore = true;
    private String dynamicFeedType = "all";
    private boolean loadingMore = false;
    private int consecutiveEmptyAppends = 0;
    private int loadMoreRetries = 0;
    private int currentColumns = 1;
    private int feedRequestGen = 0;
    private boolean viewingMineSublist = false;
    private int mineSublistKind = 0; // 0=none/watch_later, 1=history, 2=fav
    private long currentFavFolderId = 0L;
    private int favPage = 1;
    private boolean favHasMore = false;
    private long historyMax = 0L;
    private long historyViewAt = 0L;
    private boolean historyHasMore = false;
    private Runnable lastMineLoader;
    private final android.os.Handler badgeHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable badgeRefreshRunnable = this::refreshUnreadBadge;
    private final androidx.activity.result.ActivityResultLauncher<Intent> searchLauncher =
            registerForActivityResult(
                    new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                            String kw = result.getData().getStringExtra(org.bili.rust.ui.SearchActivity.EXTRA_QUERY);
                            String ord = result.getData().getStringExtra(org.bili.rust.ui.SearchActivity.EXTRA_ORDER);
                            if (kw != null && !kw.isEmpty()) {
                                performSearchOrdered(kw, ord != null ? ord : "totalrank");
                            }
                        }
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        org.bili.rust.ui.MotionHelper.applyActivityTransitions(this);
        if (savedInstanceState != null) {
            int savedTab = savedInstanceState.getInt(STATE_CURRENT_TAB, R.id.nav_home);
            if (savedTab == R.id.nav_home || savedTab == R.id.nav_dynamic
                    || savedTab == R.id.nav_live || savedTab == R.id.nav_mine) {
                currentTab = savedTab;
            }
            homeFilter = savedInstanceState.getInt(STATE_HOME_FILTER, 0);
            selectedRegionRid = savedInstanceState.getInt(STATE_REGION_RID, 0);
        }
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        org.bili.rust.ui.SmoothFeedHelper.requestHighRefreshRate(this);
        setContentView(R.layout.activity_phone_main);

        View root = findViewById(R.id.root_container);
        statusBarScrim = findViewById(R.id.status_bar_scrim);
        View drawerPanel = findViewById(R.id.drawer_panel);
        DisplaySafeAreaHelper.applySafePadding(drawerPanel, true, true, false, true);
        updateDrawerWidth(drawerPanel);

        BottomNavigationView bottomNavInit = findViewById(R.id.bottom_nav);
        float navDensity = getResources().getDisplayMetrics().density;
        bottomNavBaseMinHeight = org.bili.rust.ui.LandscapeLayoutLogic.resolveBottomNavMinHeightPx(
                false, bottomNavInit != null ? bottomNavInit.getMinimumHeight() : 0, navDensity);
        bottomNavBaseItemPadTop = bottomNavInit != null ? bottomNavInit.getItemPaddingTop() : 0;
        bottomNavBaseItemPadBottom = bottomNavInit != null ? bottomNavInit.getItemPaddingBottom() : 0;
        if (bottomNavInit != null) {
            final int navInitL = bottomNavInit.getPaddingLeft();
            final int navInitT = bottomNavInit.getPaddingTop();
            final int navInitR = bottomNavInit.getPaddingRight();
            final int navInitB = bottomNavInit.getPaddingBottom();
            DisplaySafeAreaHelper.listenSafeInsets(bottomNavInit, (l, t, r, b) -> {
                float d = Math.max(1f, getResources().getDisplayMetrics().density);
                int clampedBotPx = Math.round(
                        org.bili.rust.ui.LandscapeLayoutLogic.clampedBottomNavInsetDp(Math.round(b / d)) * d);
                int nl = navInitL + l;
                int nr = navInitR + r;
                int nb = navInitB + clampedBotPx;
                if (bottomNavInit.getPaddingLeft() != nl || bottomNavInit.getPaddingTop() != navInitT
                        || bottomNavInit.getPaddingRight() != nr || bottomNavInit.getPaddingBottom() != nb) {
                    bottomNavInit.setPadding(nl, navInitT, nr, nb);
                }
            });
        }

        final View appBarInset = findViewById(R.id.app_bar);
        final View topBarRowInset = findViewById(R.id.top_bar_row);
        final View searchBarInset = findViewById(R.id.search_bar);
        final View chipStripInset = findViewById(R.id.chip_strip);
        final View cardAccountInset = findViewById(R.id.card_account);
        final View mineBodyInset = findViewById(R.id.mine_body_container);
        final int topRowL = topBarRowInset != null ? topBarRowInset.getPaddingLeft() : 0;
        final int topRowT = topBarRowInset != null ? topBarRowInset.getPaddingTop() : 0;
        final int topRowR = topBarRowInset != null ? topBarRowInset.getPaddingRight() : 0;
        final int topRowB = topBarRowInset != null ? topBarRowInset.getPaddingBottom() : 0;
        final int searchL = searchBarInset != null ? searchBarInset.getPaddingLeft() : 0;
        final int searchT = searchBarInset != null ? searchBarInset.getPaddingTop() : 0;
        final int searchR = searchBarInset != null ? searchBarInset.getPaddingRight() : 0;
        final int searchB = searchBarInset != null ? searchBarInset.getPaddingBottom() : 0;
        final int chipL = chipStripInset != null ? chipStripInset.getPaddingLeft() : 0;
        final int chipT = chipStripInset != null ? chipStripInset.getPaddingTop() : 0;
        final int chipR = chipStripInset != null ? chipStripInset.getPaddingRight() : 0;
        final int chipB = chipStripInset != null ? chipStripInset.getPaddingBottom() : 0;
        final int cardT = cardAccountInset != null ? cardAccountInset.getPaddingTop() : 0;
        final int cardB = cardAccountInset != null ? cardAccountInset.getPaddingBottom() : 0;
        final int mineBodyT = mineBodyInset != null ? mineBodyInset.getPaddingTop() : 0;
        final int mineBodyB = mineBodyInset != null ? mineBodyInset.getPaddingBottom() : 0;
        cardBaseTop = cardT;
        cardBaseBot = cardB;
        mineBodyBaseTop = mineBodyT;
        mineBodyBaseBot = mineBodyB;
        DisplaySafeAreaHelper.listenSafeInsets(root, (l, t, r, b) -> {
            safeInsetLeft = l;
            safeInsetTop = t;
            safeInsetRight = r;
            safeInsetBottom = b;
            if (statusBarScrim != null) {
                int h = TopBarInsetLogic.scrimHeightPx(t);
                ViewGroup.LayoutParams lp = statusBarScrim.getLayoutParams();
                if (lp != null && lp.height != h) {
                    lp.height = h;
                    statusBarScrim.setLayoutParams(lp);
                }
            }
            if (appBarInset != null) appBarInset.setPadding(0, 0, 0, 0);
            if (topBarRowInset != null) topBarRowInset.setPadding(topRowL + l, topRowT, topRowR + r, topRowB);
            if (searchBarInset != null) searchBarInset.setPadding(searchL + l, searchT, searchR + r, searchB);
            if (chipStripInset != null) chipStripInset.setPadding(chipL + l, chipT, chipR + r, chipB);
            if (dynamicAdapter != null) {
                dynamicAdapter.setHeaderSafeInsets(l, TopBarInsetLogic.headerInsetTopPx(t, true), r);
            }
            applyBottomNavCompact();
            applyMineResponsiveLayout();
            applyFeedSafeInsets();
        });

        repo = BiliRepository.get(this);
        repo.setRoamingConfig(UiPrefs.get(this).buildRoamingConfigJson());
        drawerLayout = findViewById(R.id.drawer_layout);
        tvBrand = findViewById(R.id.tv_brand);
        swipeRefresh = findViewById(R.id.swipe_refresh);
        rvVideos = findViewById(R.id.rv_videos);
        rvVideos.setItemViewCacheSize(8);
        int gridPad = Math.round(5 * getResources().getDisplayMetrics().density);
        rvVideos.setPadding(gridPad, gridPad, gridPad, gridPad);
        rvVideos.setClipToPadding(false);
        feedSpacingDecoration = new org.bili.rust.ui.GridSpacingDecoration(gridPad);
        rvVideos.addItemDecoration(feedSpacingDecoration);
        swipeRefresh.setColorSchemeColors(ThemeHelper.accentColor(this));
        org.bili.rust.ui.SmoothFeedHelper.apply(rvVideos);
        org.bili.rust.ui.SmoothFeedHelper.applySwipeRefresh(swipeRefresh);
        swipeRefresh.setOnRefreshListener(this::advanceAndReload);
        searchBar = findViewById(R.id.search_bar);
        chipStrip = findViewById(R.id.chip_strip);
        minePanel = findViewById(R.id.mine_panel);
        etSearch = findViewById(R.id.et_search);
        tvAccountInfo = findViewById(R.id.tv_account_info);
        tvCoreVersion = findViewById(R.id.tv_core_version);
        tvMineLevel = findViewById(R.id.tv_mine_level);
        pbMineExp = findViewById(R.id.pb_mine_exp);
        mineStatsRow = findViewById(R.id.mine_stats_row);
        tvStatDynamic = findViewById(R.id.tv_stat_dynamic);
        tvStatFollowing = findViewById(R.id.tv_stat_following);
        tvStatFollower = findViewById(R.id.tv_stat_follower);
        View btnStatDyn = findViewById(R.id.btn_stat_dynamic);
        View btnStatFol = findViewById(R.id.btn_stat_following);
        View btnStatFan = findViewById(R.id.btn_stat_follower);
        if (btnStatDyn != null) {
            btnStatDyn.setOnClickListener(v -> {
                BottomNavigationView nav = findViewById(R.id.bottom_nav);
                if (nav != null) nav.setSelectedItemId(R.id.nav_dynamic);
            });
        }
        if (btnStatFol != null) {
            btnStatFol.setOnClickListener(v -> {
                BiliModels.AccountSession s = repo.getSavedSession();
                if (s != null && s.mid > 0) {
                    org.bili.rust.ui.RelationListActivity.launch(this, false, PhonePlayerActivity.class);
                }
            });
        }
        if (btnStatFan != null) {
            btnStatFan.setOnClickListener(v -> {
                BiliModels.AccountSession s = repo.getSavedSession();
                if (s != null && s.mid > 0) {
                    org.bili.rust.ui.RelationListActivity.launch(this, true, PhonePlayerActivity.class);
                }
            });
        }
        btnTopAvatar = findViewById(R.id.btn_top_avatar);
        tvTopAvatar = findViewById(R.id.tv_top_avatar);
        ivTopAvatar = findViewById(R.id.iv_top_avatar);
        tvMineAvatar = findViewById(R.id.tv_mine_avatar);
        ivMineAvatar = findViewById(R.id.iv_mine_avatar);
        rvMineHistory = findViewById(R.id.rv_mine_history);
        tvMineHistoryEmpty = findViewById(R.id.tv_mine_history_empty);
        mineLibraryContainer = findViewById(R.id.mine_library_container);
        if (rvMineHistory != null) {
            mineHistoryAdapter = org.bili.rust.ui.MineLibraryHelper.setupHorizontalHistory(rvMineHistory, this::openPlayer);
        }
        btnQrLogin = findViewById(R.id.btn_qr_login);
        btnModeToggle = findViewById(R.id.btn_mode_toggle);
        columnTipBar = findViewById(R.id.column_tip_bar);
        View btnDismissTip = findViewById(R.id.btn_dismiss_column_tip);
        if (btnDismissTip != null) {
            btnDismissTip.setOnClickListener(v -> {
                UiPrefs.get(this).setHasSeenColumnTip(true);
                if (columnTipBar != null) columnTipBar.setVisibility(View.GONE);
            });
        }
        if (columnTipBar != null) {
            columnTipBar.setOnClickListener(v -> {
                UiPrefs.get(this).setHasSeenColumnTip(true);
                columnTipBar.setVisibility(View.GONE);
                showColumnPickerDialog(currentTabGridKey(), tvBrand.getText().toString());
            });
        }

        liveAdapter = new LiveRoomAdapter(this::openLivePlayer, false);
        dynamicAdapter = new DynamicFeedAdapter(this::openPlayer,
                (roomId, title, uname) -> {
                    BiliModels.LiveRoomCard room = new BiliModels.LiveRoomCard();
                    room.roomId = roomId;
                    room.title = title != null ? title : "";
                    room.uname = uname != null ? uname : "";
                    openLivePlayer(room);
                },
                item -> org.bili.rust.ui.UpSpaceDialog.show(
                        this, item.authorMid, item.authorName, item.authorFace, this::openPlayer));
        dynamicAdapter.setOnFeedTabListener(tab -> {
            dynamicFeedType = tab;
            dynamicOffset = "";
            dynamicHasMore = true;
            reloadCurrentTab(false);
        });
        dynamicAdapter.setOnLiveListListener(() -> {
            BottomNavigationView nav2 = findViewById(R.id.bottom_nav);
            if (nav2 != null) nav2.setSelectedItemId(R.id.nav_live);
        });
        dynamicAdapter.setOnUnfollowListener((item, done) ->
                repo.modifyRelation(item.authorMid, 2, new BiliRepository.Callback<Boolean>() {
                    @Override public void onSuccess(Boolean data) {
                        org.bili.rust.ui.M3Feedback.snackbar(PhoneMainActivity.this, "已取消关注", Toast.LENGTH_SHORT).show();
                        done.run();
                    }
                    @Override public void onError(String message) {
                        org.bili.rust.ui.M3Feedback.snackbar(PhoneMainActivity.this, "取消关注失败: " + message, Toast.LENGTH_SHORT).show();
                    }
                }));
        dynamicAdapter.setOnTopicListener(keyword -> performSearchOrdered(keyword, lastSearchOrder));
        dynamicAdapter.setOnDetailClickListener(item -> {
            if (item.isArticle) {
                org.bili.rust.ui.ArticleReaderActivity.launch(this, item);
                return;
            }
            org.bili.rust.ui.DynamicDetailActivity.launch(this, item, this::openPlayer,
                        (roomId, title, uname) -> {
                            BiliModels.LiveRoomCard room = new BiliModels.LiveRoomCard();
                            room.roomId = roomId;
                            room.title = title != null ? title : "";
                            room.uname = uname != null ? uname : "";
                            openLivePlayer(room);
                        });
        });
        dynamicAdapter.setOnCommentClickListener(item -> {
            if (item.isArticle) {
                org.bili.rust.ui.ArticleReaderActivity.launch(this, item, true);
                return;
            }
            if (item.video != null && item.video.bvid != null && !item.video.bvid.isEmpty()
                    && item.forward == null) {
                openPlayer(item.video, true);
                return;
            }
            org.bili.rust.ui.DynamicDetailActivity.launch(this, item, this::openPlayer,
                    (roomId, title, uname) -> {
                        BiliModels.LiveRoomCard room = new BiliModels.LiveRoomCard();
                        room.roomId = roomId;
                        room.title = title != null ? title : "";
                        room.uname = uname != null ? uname : "";
                        openLivePlayer(room);
                    }, true);
        });
        applyResponsiveFeedLayout(null);
        rvVideos.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (dy > 0) maybeLoadMore(rv);
            }
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int state) {
                // Settled at the bottom after an empty append: still
                // check, so the feed never stalls waiting for a fling.
                if (state == RecyclerView.SCROLL_STATE_IDLE) maybeLoadMore(rv);
            }
        });

        setupTopAndDrawer();
        setupChips();
        setupMinePanel();

        BottomNavigationView nav = findViewById(R.id.bottom_nav);
        nav.setOnItemSelectedListener(item -> {
            cancelHomeSwipeAnimations();
            restoreSwipeRefreshAfterHomeSwipe();
            if (swipeRefresh != null) swipeRefresh.setTranslationX(0f);
            hideHomePreview();
            org.bili.rust.ui.MotionHelper.reset(rvVideos);
            currentTab = item.getItemId();
            syncNavFillIcons(nav);
            viewingMineSublist = false;
            searchBar.setVisibility(View.GONE);
            updateTabVisibility();
            applyResponsiveFeedLayout(cachedVideos);
            reloadCurrentTab();
            return true;
        });
        syncBottomNavSelection(nav);
        nav.post(() -> {
            bindLongPressColumnPicker(nav.findViewById(R.id.nav_home), "phone_home", "首页推荐");
            bindLongPressColumnPicker(nav.findViewById(R.id.nav_dynamic), "phone_dynamic", "关注动态");
            bindLongPressColumnPicker(nav.findViewById(R.id.nav_live), "phone_live", "热门直播");
        });
        tvBrand.setOnLongClickListener(v -> {
            showColumnPickerDialog(currentTabGridKey(), tvBrand.getText().toString());
            return true;
        });

        updateTabVisibility();
        updateModeToggleUi();
        applyBottomNavCompact();
        applyMineResponsiveLayout();
        View appBar = findViewById(R.id.app_bar);
        ThemeHelper.applyActivityChrome(this, appBar, swipeRefresh, nav, null);
        applyHomeHeaderTheme();
        applyMineHeaderTheme();
        syncStatusBarForCurrentTab();
        if (dynamicAdapter != null) {
            dynamicAdapter.setHeaderSafeInsets(safeInsetLeft, TopBarInsetLogic.headerInsetTopPx(safeInsetTop, true), safeInsetRight);
        }
        applyFeedSafeInsets();
        reloadCurrentTab();
        autoRefreshProfile();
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
                org.bili.rust.ui.LinkRouter.openDynamic(PhoneMainActivity.this, idStr,
                        PhoneMainActivity.this::openPlayer,
                        (roomId, title, uname) -> {
                            BiliModels.LiveRoomCard r = new BiliModels.LiveRoomCard();
                            r.roomId = roomId;
                            r.title = title;
                            r.uname = uname;
                            openLivePlayer(r);
                        });
            }
            @Override public void onSpace(long mid) {
                org.bili.rust.ui.UpSpaceDialog.show(PhoneMainActivity.this, mid, "", "",
                        PhoneMainActivity.this::openPlayer);
            }
        };
    }

    private boolean isWideFeed = false;
    private List<BiliModels.VideoCard> cachedVideos;
    private VideoActionSheetHelper.ContextMode currentListMode = VideoActionSheetHelper.ContextMode.FEED;
    private boolean viewingSearch = false;
    private int searchPage = 1;
    private String lastSearchQuery = "";
    private String lastSearchOrder = "totalrank";

    private List<BiliModels.VideoCard> filterBlocked(List<BiliModels.VideoCard> raw) {
        if (raw == null || raw.isEmpty()) return raw;
        UiPrefs prefs = UiPrefs.get(this);
        java.util.Set<Long> blocked = prefs.getBlockedMids();
        boolean filterCommerce = prefs.isFilterCommerceEnabled();
        boolean showPaid = prefs.isShowPaidContent();
        if (blocked.isEmpty() && !filterCommerce && showPaid) return raw;
        java.util.List<BiliModels.VideoCard> out = new java.util.ArrayList<>(raw.size());
        for (BiliModels.VideoCard c : raw) {
            if (c == null) continue;
            if (c.ownerMid > 0 && blocked.contains(c.ownerMid)) continue;
            if (c.isPaid && !showPaid) continue;
            if (filterCommerce && isCommerceCard(c)) continue;
            out.add(c);
        }
        return out;
    }

    private static boolean isCommerceCard(BiliModels.VideoCard c) {
        if (c.bvid == null || c.bvid.isEmpty()) return true;
        String t = c.title != null ? c.title : "";
        return t.contains("【广告】") || t.contains("[广告]") || t.contains("领券立减") || t.contains("限时特惠");
    }

    private void attachVideoLongClick(VideoCardAdapter adapter) {
        if (adapter == null) return;
        adapter.setOnVideoLongClickListener((card, pos) ->
                VideoActionSheetHelper.show(this, card, currentListMode, this::openPlayer,
                        new VideoActionSheetHelper.OnMutated() {
                            @Override public void onRemoveBvid(String bvid) {
                                adapter.removeByBvid(bvid);
                                cachedVideos = adapter.snapshotItems();
                                invalidateHomeTabCache();
                            }
                            @Override public void onBlockMid(long mid) {
                                adapter.removeByMid(mid);
                                cachedVideos = adapter.snapshotItems();
                                invalidateHomeTabCache();
                            }
                        }));
    }

    private void updateDrawerWidth(View drawerPanel) {
        updateDrawerWidth(drawerPanel, windowWidthDp());
    }

    private void updateDrawerWidth(View drawerPanel, float widthDp) {
        if (drawerPanel == null) return;
        float d = getResources().getDisplayMetrics().density;
        float screenWPx = widthDp > 0f
                ? widthDp * d
                : getResources().getDisplayMetrics().widthPixels;
        ViewGroup.LayoutParams lp = drawerPanel.getLayoutParams();
        if (lp != null) {
            int targetW = Math.min((int) (280 * d), (int) (screenWPx * 0.82f));
            if (lp.width != targetW) {
                lp.width = targetW;
                drawerPanel.setLayoutParams(lp);
            }
        }
    }

    private String currentTabGridKey() {
        if (currentTab == R.id.nav_dynamic) return "phone_dynamic";
        if (currentTab == R.id.nav_live) return "phone_live";
        if (currentTab == R.id.nav_home) {
            if (homeFilter == 1) return "phone_popular";
            if (homeFilter == 2) return "phone_live";
            return "phone_home";
        }
        return "phone_home";
    }

    private void bindLongPressColumnPicker(View target, String tabKey, String tabLabel) {
        if (target == null) return;
        androidx.appcompat.widget.TooltipCompat.setTooltipText(target, null);
        target.setLongClickable(true);
        target.setOnLongClickListener(v -> {
            showColumnPickerDialog(tabKey, tabLabel);
            return true;
        });
    }

    private void showColumnPickerDialog(String tabKey, String tabLabel) {
        if (tabKey != null && tabKey.endsWith("_dynamic")) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "关注动态为图文单列流", Toast.LENGTH_SHORT).show();
            return;
        }
        UiPrefs prefs = UiPrefs.get(this);
        // Unset defaults to single column; explicit picks (incl. auto) kept.
        int cur = prefs.hasTabColumns(tabKey) ? prefs.getTabColumns(tabKey) : 1;
        String[] labels = {"自动适配", "1 列（大图单列）", "2 列（双列瀑布）", "3 列（三列紧凑）", "4 列（四列大屏）", "5 列（五列极客）"};
        int checked = Math.max(0, Math.min(5, cur));
        org.bili.rust.ui.ChoiceSheetDialog.show(this, tabLabel + " · 网格列数", labels, checked, which -> {
                    // Exact choice, never clamped by screen width;
                    // card components shrink to fit instead.
                    int applied = org.bili.rust.ui.CompactLayoutLogic.userColumns(which);
                    prefs.setTabColumns(tabKey, applied);
                    applyResponsiveFeedLayout(cachedVideos);
                    String msg = which == 0 ? tabLabel + "已恢复自动适配"
                            : tabLabel + "已设为 " + applied + " 列";
                    org.bili.rust.ui.M3Feedback.snackbar(this, msg, Toast.LENGTH_SHORT).show();
                });
    }

    private void maybeLoadMore(RecyclerView rv) {
        if (loadingMore) return;
        if (viewingMineSublist && mineSublistKind == 0) return;
        RecyclerView.LayoutManager lm = rv.getLayoutManager();
        if (lm == null) return;
        int lastVisible;
        if (lm instanceof androidx.recyclerview.widget.StaggeredGridLayoutManager) {
            lastVisible = org.bili.rust.ui.FeedPagingLogic.lastVisibleFromSpans(
                    ((androidx.recyclerview.widget.StaggeredGridLayoutManager) lm)
                            .findLastVisibleItemPositions(null));
        } else if (lm instanceof LinearLayoutManager) {
            lastVisible = ((LinearLayoutManager) lm).findLastVisibleItemPosition();
        } else {
            return;
        }
        if (org.bili.rust.ui.FeedPagingLogic.shouldLoadMore(
                lastVisible, lm.getItemCount(), currentColumns)) {
            loadMoreCurrentTab();
        }
    }

    /** Crowded top bar/tab row: shrink icons, text and padding with
     *  available width; every control stays visible and >=40dp. */
    private void applyCompactTopBar(float widthDp) {
        applyCompactTopBar(widthDp, windowHeightDp());
    }

    private void applyCompactTopBar(float widthDp, float heightDp) {
        float scale = org.bili.rust.ui.CompactLayoutLogic.crowdScale(widthDp);
        float density = getResources().getDisplayMetrics().density;
        boolean shortLand = org.bili.rust.ui.LandscapeLayoutLogic.isShortLandscape(
                widthDp, heightDp);
        int touch = shortLand
                ? Math.round(40f * density)
                : Math.round(org.bili.rust.ui.CompactLayoutLogic.touchTargetDp(44f, widthDp) * density);
        for (int id : new int[]{R.id.btn_menu, R.id.btn_top_bell, R.id.btn_top_avatar, R.id.btn_top_action}) {
            View v = findViewById(id);
            if (v == null) continue;
            android.view.ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp.width != touch || lp.height != touch) {
                lp.width = touch;
                lp.height = touch;
                v.setLayoutParams(lp);
            }
        }
        View topBarRow = findViewById(R.id.top_bar_row);
        if (topBarRow != null) {
            int minH = Math.round((shortLand ? 44f : 54f) * density);
            if (topBarRow.getMinimumHeight() != minH) topBarRow.setMinimumHeight(minH);
        }
        View searchPill = findViewById(R.id.btn_top_search);
        if (searchPill != null) {
            int minH = Math.round((shortLand ? 34f : 38f) * density);
            if (searchPill.getMinimumHeight() != minH) searchPill.setMinimumHeight(minH);
        }
        if (homeTabLayout != null && homeTabLayout.getParent() instanceof View) {
            View tabWrap = (View) homeTabLayout.getParent();
            ViewGroup.LayoutParams tlp = tabWrap.getLayoutParams();
            int targetH = Math.round((shortLand ? 38f : 44f) * density);
            if (tlp != null && tlp.height != targetH) {
                tlp.height = targetH;
                tabWrap.setLayoutParams(tlp);
            }
        }
        View chipManage = findViewById(R.id.chip_manage);
        if (chipManage != null) {
            ViewGroup.LayoutParams clp = chipManage.getLayoutParams();
            int targetH = Math.round((shortLand ? 38f : 44f) * density);
            if (clp != null && clp.height != targetH) {
                clp.height = targetH;
                chipManage.setLayoutParams(clp);
            }
        }
        android.widget.TextView hint = findViewById(R.id.tv_search_hint);
        if (hint != null) hint.setTextSize(13.5f * scale);
        // Home TabLayout is scrollable: tabs stay full-size and reachable
        // in crowded widths instead of shrinking below readability.
    }

    private void applyBottomNavCompact() {
        applyBottomNavCompact(windowWidthDp(), windowHeightDp());
    }

    private void applyBottomNavCompact(float widthDp, float heightDp) {
        BottomNavigationView nav = findViewById(R.id.bottom_nav);
        if (nav == null) return;
        boolean shortLand = org.bili.rust.ui.LandscapeLayoutLogic.isShortLandscape(
                widthDp, heightDp);
        float density = getResources().getDisplayMetrics().density;
        int targetLabelMode = shortLand
                ? com.google.android.material.navigation.NavigationBarView.LABEL_VISIBILITY_UNLABELED
                : com.google.android.material.navigation.NavigationBarView.LABEL_VISIBILITY_LABELED;
        int targetMinH = org.bili.rust.ui.LandscapeLayoutLogic.resolveBottomNavMinHeightPx(
                shortLand, bottomNavBaseMinHeight, density);
        int targetPadTop = shortLand ? 0 : bottomNavBaseItemPadTop;
        int targetPadBot = shortLand ? 0 : bottomNavBaseItemPadBottom;

        if (nav.getLabelVisibilityMode() != targetLabelMode) {
            nav.setLabelVisibilityMode(targetLabelMode);
        }
        if (nav.getMinimumHeight() != targetMinH) {
            nav.setMinimumHeight(targetMinH);
        }
        if (nav.getItemPaddingTop() != targetPadTop) {
            nav.setItemPaddingTop(targetPadTop);
        }
        if (nav.getItemPaddingBottom() != targetPadBot) {
            nav.setItemPaddingBottom(targetPadBot);
        }
        ViewGroup.LayoutParams lp = nav.getLayoutParams();
        if (lp != null && lp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            nav.setLayoutParams(lp);
        }
    }

    private void applyMineLibraryColumns() {
        applyMineLibraryColumns(windowWidthDp());
    }

    private void applyMineLibraryColumns(float widthDp) {
        if (mineLibraryContainer == null) return;
        float density = getResources().getDisplayMetrics().density;
        float availDp = Math.max(0f, widthDp - (safeInsetLeft + safeInsetRight) / Math.max(1f, density));
        int cols = org.bili.rust.ui.LandscapeLayoutLogic.mineLibraryColumns(availDp);
        org.bili.rust.ui.MineLibraryHelper.relayoutLibraryColumns(mineLibraryContainer, cols);
    }

    private void applyMineResponsiveLayout() {
        applyMineResponsiveLayout(null);
    }

    private void applyMineResponsiveLayout(Configuration config) {
        float wDp = org.bili.rust.ui.WideLayoutHelper.windowWidthDp(this, config);
        float hDp = org.bili.rust.ui.WideLayoutHelper.windowHeightDp(this, config);
        View cardAccount = findViewById(R.id.card_account);
        if (cardAccount != null) {
            cardAccount.setPadding(cardAccount.getPaddingLeft(),
                    TopBarInsetLogic.childTopPaddingPx(cardBaseTop, safeInsetTop, true),
                    cardAccount.getPaddingRight(), cardBaseBot);
            org.bili.rust.ui.WideLayoutHelper.applyCenteredMaxWidthWithInsets(
                    cardAccount, org.bili.rust.ui.LandscapeLayoutLogic.MINE_MAX_WIDTH_DP,
                    16, safeInsetLeft, safeInsetRight, config);
        }
        View mineBody = findViewById(R.id.mine_body_container);
        if (mineBody != null) {
            mineBody.setPadding(mineBody.getPaddingLeft(), mineBodyBaseTop,
                    mineBody.getPaddingRight(), mineBodyBaseBot);
            org.bili.rust.ui.WideLayoutHelper.applyCenteredMaxWidthWithInsets(
                    mineBody, org.bili.rust.ui.LandscapeLayoutLogic.MINE_MAX_WIDTH_DP,
                    16, safeInsetLeft, safeInsetRight, config);
        }
        View mineMenu = findViewById(R.id.mine_menu_container);
        if (mineMenu != null) {
            int baseSide = org.bili.rust.ui.LandscapeLayoutLogic.isShortLandscape(wDp, hDp) ? 16 : 0;
            org.bili.rust.ui.WideLayoutHelper.applyCenteredMaxWidthWithInsets(
                    mineMenu, org.bili.rust.ui.LandscapeLayoutLogic.MINE_MAX_WIDTH_DP,
                    baseSide, safeInsetLeft, safeInsetRight, config);
        }
        applyMineLibraryColumns(wDp);
    }

    /** Window width in dp (fold/split aware), not physical screen. */
    private float windowWidthDp() {
        return org.bili.rust.ui.WideLayoutHelper.windowWidthDp(this);
    }

    private float windowHeightDp() {
        return org.bili.rust.ui.WideLayoutHelper.windowHeightDp(this);
    }

    private void applyResponsiveFeedLayout(List<BiliModels.VideoCard> preserveItems) {
        applyResponsiveFeedLayout(preserveItems, windowWidthDp(), windowHeightDp());
    }

    private void applyResponsiveFeedLayout(List<BiliModels.VideoCard> preserveItems,
                                           float widthDp, float heightDp) {
        float density = getResources().getDisplayMetrics().density;
        if (tvBrand != null) {
            tvBrand.setTextSize(widthDp < 320f ? 15f : 18f);
        }
        applyCompactTopBar(widthDp, heightDp);
        // Dynamic tab: single-column in portrait, multi-column waterfall in wide landscape (e.g. 800dp -> 2).
        if (currentTab == R.id.nav_dynamic && !viewingSearch && !viewingMineSublist) {
            float contentDp = Math.max(0f, widthDp - (safeInsetLeft + safeInsetRight) / Math.max(1f, density));
            int dynCols = org.bili.rust.ui.CompactLayoutLogic.dynamicColumns(contentDp);
            currentColumns = dynCols;
            if (feedSpacingDecoration != null) {
                int sp = Math.round((dynCols >= 2 ? 6f : 5f) * density);
                feedSpacingDecoration.setSpacingPx(sp, sp);
            }
            applyFeedSafeInsets();
            RecyclerView.LayoutManager lm = rvVideos.getLayoutManager();
            int anchorPos = RecyclerView.NO_POSITION;
            int anchorOffset = 0;
            if (lm instanceof androidx.recyclerview.widget.StaggeredGridLayoutManager) {
                int[] first = ((androidx.recyclerview.widget.StaggeredGridLayoutManager) lm)
                        .findFirstVisibleItemPositions(null);
                if (first != null) for (int p : first)
                    if (p != RecyclerView.NO_POSITION
                            && (anchorPos == RecyclerView.NO_POSITION || p < anchorPos)) anchorPos = p;
            } else if (lm instanceof LinearLayoutManager) {
                anchorPos = ((LinearLayoutManager) lm).findFirstVisibleItemPosition();
            }
            if (anchorPos != RecyclerView.NO_POSITION && lm != null) {
                View anchorView = lm.findViewByPosition(anchorPos);
                if (anchorView != null) anchorOffset = anchorView.getTop() - rvVideos.getPaddingTop();
            }
            boolean managerSwapped = false;
            if (dynCols >= 2) {
                if (lm instanceof androidx.recyclerview.widget.StaggeredGridLayoutManager) {
                    androidx.recyclerview.widget.StaggeredGridLayoutManager sglm =
                            (androidx.recyclerview.widget.StaggeredGridLayoutManager) lm;
                    if (sglm.getSpanCount() != dynCols) sglm.setSpanCount(dynCols);
                } else {
                    androidx.recyclerview.widget.StaggeredGridLayoutManager sglm =
                            new androidx.recyclerview.widget.StaggeredGridLayoutManager(
                                    dynCols, androidx.recyclerview.widget.StaggeredGridLayoutManager.VERTICAL);
                    sglm.setGapStrategy(androidx.recyclerview.widget.StaggeredGridLayoutManager.GAP_HANDLING_MOVE_ITEMS_BETWEEN_SPANS);
                    rvVideos.setLayoutManager(sglm);
                    managerSwapped = true;
                }
            } else if (!(lm instanceof LinearLayoutManager)
                    || lm instanceof androidx.recyclerview.widget.StaggeredGridLayoutManager) {
                rvVideos.setLayoutManager(new org.bili.rust.ui.SmoothFeedHelper.SmoothLinearLayoutManager(this));
                managerSwapped = true;
            }
            if (dynamicAdapter != null) {
                dynamicAdapter.setColumns(dynCols, contentDp);
                if (rvVideos.getAdapter() != dynamicAdapter) {
                    rvVideos.setAdapter(dynamicAdapter);
                }
            }
            if (managerSwapped && anchorPos != RecyclerView.NO_POSITION) {
                final int pos = anchorPos, off = anchorOffset;
                rvVideos.post(() -> {
                    RecyclerView.LayoutManager nlm = rvVideos.getLayoutManager();
                    if (nlm instanceof LinearLayoutManager) {
                        ((LinearLayoutManager) nlm).scrollToPositionWithOffset(pos, off);
                    } else if (nlm != null) {
                        nlm.scrollToPosition(pos);
                    }
                });
            }
            return;
        }
        UiPrefs prefs = UiPrefs.get(this);
        String gridKey = currentTabGridKey();
        // Go default is 1 column in portrait and 2..4 columns in wide landscape;
        // explicit picks (1..5 or auto) are honoured accurately.
        int cols = org.bili.rust.ui.LandscapeLayoutLogic.resolvePhoneFeedColumns(
                prefs.getTabColumns(gridKey), prefs.hasTabColumns(gridKey),
                widthDp - 10f, widthDp, heightDp);
        currentColumns = cols;
        boolean wide = cols >= 2;
        if (feedSpacingDecoration != null) {
            int sp = Math.round((wide ? 6f : 5f) * density);
            feedSpacingDecoration.setSpacingPx(sp, sp);
        }
        applyFeedSafeInsets();
        boolean showingLive = (rvVideos.getAdapter() == liveAdapter);

        if (videoAdapter == null || wide != isWideFeed) {
            isWideFeed = wide;
            videoAdapter = new VideoCardAdapter(this::openPlayer,
                    wide ? VideoCardAdapter.CardStyle.TABLET_BORDERLESS : VideoCardAdapter.CardStyle.PHONE_FULL_BLEED);
            attachVideoLongClick(videoAdapter);
            if (preserveItems != null) {
                videoAdapter.setItems(preserveItems);
            }
        }
        videoAdapter.setColumns(cols, widthDp - 10f);
        videoAdapter.setShowAvatar(cols == 1);
        // Fold/split: reuse the LayoutManager (setSpanCount) and keep
        // the scroll anchor; only a 1<->multi switch swaps manager
        // type, and even then the first visible item is restored.
        RecyclerView.LayoutManager lm = rvVideos.getLayoutManager();
        int anchorPos = RecyclerView.NO_POSITION;
        int anchorOffset = 0;
        if (lm instanceof androidx.recyclerview.widget.StaggeredGridLayoutManager) {
            int[] first = ((androidx.recyclerview.widget.StaggeredGridLayoutManager) lm)
                    .findFirstVisibleItemPositions(null);
            if (first != null) for (int p : first)
                if (p != RecyclerView.NO_POSITION
                        && (anchorPos == RecyclerView.NO_POSITION || p < anchorPos)) anchorPos = p;
        } else if (lm instanceof LinearLayoutManager) {
            anchorPos = ((LinearLayoutManager) lm).findFirstVisibleItemPosition();
        }
        if (anchorPos != RecyclerView.NO_POSITION && lm != null) {
            View anchorView = lm.findViewByPosition(anchorPos);
            if (anchorView != null) anchorOffset = anchorView.getTop() - rvVideos.getPaddingTop();
        }
        boolean managerSwapped = false;
        if (cols >= 2) {
            if (lm instanceof androidx.recyclerview.widget.GridLayoutManager) {
                rvVideos.setLayoutManager(new androidx.recyclerview.widget.StaggeredGridLayoutManager(
                        cols, androidx.recyclerview.widget.StaggeredGridLayoutManager.VERTICAL));
                managerSwapped = true;
            } else if (lm instanceof androidx.recyclerview.widget.StaggeredGridLayoutManager) {
                ((androidx.recyclerview.widget.StaggeredGridLayoutManager) lm).setSpanCount(cols);
            } else {
                rvVideos.setLayoutManager(new androidx.recyclerview.widget.StaggeredGridLayoutManager(
                        cols, androidx.recyclerview.widget.StaggeredGridLayoutManager.VERTICAL));
                managerSwapped = true;
            }
        } else if (!(lm instanceof LinearLayoutManager)
                || lm instanceof androidx.recyclerview.widget.StaggeredGridLayoutManager
                || lm instanceof androidx.recyclerview.widget.GridLayoutManager) {
            rvVideos.setLayoutManager(new org.bili.rust.ui.SmoothFeedHelper.SmoothLinearLayoutManager(this));
            managerSwapped = true;
        }
        RecyclerView.Adapter<?> wantAdapter = showingLive ? liveAdapter : videoAdapter;
        if (rvVideos.getAdapter() != wantAdapter) rvVideos.setAdapter(wantAdapter);
        if (managerSwapped && anchorPos != RecyclerView.NO_POSITION) {
            final int pos = anchorPos, off = anchorOffset;
            rvVideos.post(() -> {
                RecyclerView.LayoutManager nlm = rvVideos.getLayoutManager();
                if (nlm instanceof LinearLayoutManager) {
                    ((LinearLayoutManager) nlm).scrollToPositionWithOffset(pos, off);
                } else if (nlm != null) {
                    nlm.scrollToPosition(pos);
                }
            });
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        float wDp = org.bili.rust.ui.WideLayoutHelper.windowWidthDp(this, newConfig);
        float hDp = org.bili.rust.ui.WideLayoutHelper.windowHeightDp(this, newConfig);
        updateDrawerWidth(findViewById(R.id.drawer_panel), wDp);
        applyBottomNavCompact(wDp, hDp);
        applyMineResponsiveLayout(newConfig);
        if (bangumiLayoutManager != null) {
            int span = computeBangumiSpan(wDp);
            if (bangumiLayoutManager.getSpanCount() != span) {
                bangumiLayoutManager.setSpanCount(span);
                if (bangumiAdapter != null) bangumiAdapter.notifyDataSetChanged();
            }
        }
        applyResponsiveFeedLayout(cachedVideos, wDp, hDp);
        if (homeTabLayout != null && !homeTabs.isEmpty()) {
            homeTabLayout.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    syncHomeTabStripForPosition(currentHomeTabIndex());
                }
            });
        }
    }

    private void autoRefreshProfile() {
        BiliModels.AccountSession saved = repo.getSavedSession();
        if (saved != null && saved.sessdata != null && !saved.sessdata.isEmpty()) {
            repo.refreshProfile(new BiliRepository.Callback<BiliModels.AccountSession>() {
                @Override public void onSuccess(BiliModels.AccountSession data) {
                    if (isFinishing() || isDestroyed()) return;
                    refreshAccountUi();
                }
                @Override public void onError(String message) {}
            });
        }
    }

    private void updateModeToggleUi() {
        boolean anon = repo.isIncognito();
        btnModeToggle.setVisibility(View.GONE);
        btnModeToggle.setText(anon ? "无痕" : "有痕");
        btnModeToggle.setBackgroundResource(anon
                ? org.bili.rust.ui.R.drawable.bg_ghost_pill_active
                : org.bili.rust.ui.R.drawable.bg_ghost_pill);
        btnModeToggle.setTextColor(anon ? ThemeHelper.accentColor(this) : ThemeHelper.textSecondary(this));
    }

    private void openAuthHub() {
        AuthHubDialog.showPhoneAuth(this, s -> {
            invalidateHomeTabCache();
            refreshAccountUi();
            updateModeToggleUi();
            reloadCurrentTab();
        });
    }

    private void setupTopAndDrawer() {
        View bell = findViewById(R.id.btn_top_bell);
        if (bell != null) bell.setOnClickListener(v ->
                org.bili.rust.ui.MessageCenterActivity.launch(this, PhonePlayerActivity.class));
        repo.getHotSearch(new BiliRepository.Callback<java.util.List<BiliModels.HotSearchItem>>() {
            @Override public void onSuccess(java.util.List<BiliModels.HotSearchItem> data) {
                if (isFinishing() || isDestroyed() || data == null || data.isEmpty()) return;
                TextView hint = findViewById(R.id.tv_search_hint);
                if (hint != null) hint.setText(data.get(0).showName);
            }
            @Override public void onError(String message) {}
        });
        findViewById(R.id.btn_menu).setOnClickListener(v -> {
            if (viewingSearch || viewingMineSublist) {
                viewingSearch = false;
                viewingMineSublist = false;
                updateTabVisibility();
                applyResponsiveFeedLayout(cachedVideos);
                reloadCurrentTab();
            } else {
                drawerLayout.openDrawer(GravityCompat.START);
            }
        });
        View topAction = findViewById(R.id.btn_top_action);
        if (topAction != null) topAction.setOnClickListener(v -> advanceAndReload());
        btnModeToggle.setOnClickListener(v -> {
            boolean next = !repo.isIncognito();
            repo.setIncognito(next);
            invalidateHomeTabCache();
            updateModeToggleUi();
            org.bili.rust.ui.M3Feedback.snackbar(this, next ? "已切为无痕模式（不影响推荐）" : "已切为有痕模式（正常个性推荐）", Toast.LENGTH_SHORT).show();
            reloadCurrentTab();
        });
        findViewById(R.id.btn_top_search).setOnClickListener(v ->
                searchLauncher.launch(org.bili.rust.ui.SearchActivity.createIntent(
                        this, lastSearchQuery, lastSearchOrder)));
        findViewById(R.id.btn_top_settings).setOnClickListener(v ->
                org.bili.rust.ui.SettingsActivity.launch(this,
                        () -> { invalidateHomeTabCache(); refreshAccountUi(); updateModeToggleUi(); rebuildChips(); updateColumnTipUi(); }, false));
        btnTopAvatar.setOnClickListener(v -> openAuthHub());

        findViewById(R.id.btn_do_search).setOnClickListener(v -> performSearch());
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                performSearch();
                return true;
            }
            return false;
        });

        // Sidebar nav rows mirror the bottom bar.
        int[][] drawerNav = {{R.id.drawer_nav_home, R.id.nav_home},
                {R.id.drawer_nav_dynamic, R.id.nav_dynamic},
                {R.id.drawer_nav_live, R.id.nav_live},
                {R.id.drawer_nav_mine, R.id.nav_mine}};
        for (int[] pair : drawerNav) {
            View rowView = findViewById(pair[0]);
            if (rowView != null) rowView.setOnClickListener(v -> {
                drawerLayout.closeDrawers();
                com.google.android.material.bottomnavigation.BottomNavigationView nav =
                        findViewById(R.id.bottom_nav);
                if (nav != null) nav.setSelectedItemId(pair[1]);
            });
        }
        View drawerMessages = findViewById(R.id.drawer_messages);
        if (drawerMessages != null) drawerMessages.setOnClickListener(v -> {
            drawerLayout.closeDrawers();
            View bellBtn = findViewById(R.id.btn_top_bell);
            if (bellBtn != null) bellBtn.performClick();
        });
        View drawerCast = findViewById(R.id.drawer_cast);
        if (drawerCast != null) drawerCast.setVisibility(View.GONE);
        View drawerQuality = findViewById(R.id.drawer_quality);
        if (drawerQuality != null) drawerQuality.setOnClickListener(v -> {
            drawerLayout.closeDrawers();
            org.bili.rust.ui.SettingsActivity.launch(this,
                    () -> { invalidateHomeTabCache(); refreshAccountUi(); updateModeToggleUi(); rebuildChips(); }, false);
        });
        View drawerAccount = findViewById(R.id.drawer_account);
        if (drawerAccount != null) drawerAccount.setOnClickListener(v -> {
            drawerLayout.closeDrawers();
            openAuthHub();
        });
        View drawerIncognito = findViewById(R.id.drawer_incognito);
        if (drawerIncognito != null) drawerIncognito.setOnClickListener(v -> {
            boolean next = !repo.isIncognito();
            repo.setIncognito(next);
            invalidateHomeTabCache();
            updateModeToggleUi();
            refreshDrawerAccount();
            org.bili.rust.ui.M3Feedback.snackbar(this, next ? "已开启无痕浏览" : "已关闭无痕浏览",
                    Toast.LENGTH_SHORT).show();
            reloadCurrentTab();
        });
        refreshDrawerAccount();
        findViewById(R.id.drawer_history).setOnClickListener(v -> {
            drawerLayout.closeDrawers();
            currentListMode = VideoActionSheetHelper.ContextMode.HISTORY;
            openMineSublist("观看历史", this::loadHistory);
        });
        findViewById(R.id.drawer_toview).setOnClickListener(v -> {
            drawerLayout.closeDrawers();
            currentListMode = VideoActionSheetHelper.ContextMode.WATCH_LATER;
            openMineSublist("稍后再看", this::loadWatchLater);
        });
        findViewById(R.id.drawer_fav).setOnClickListener(v -> {
            drawerLayout.closeDrawers();
            loadFavFoldersAndOpen();
        });
        findViewById(R.id.drawer_qr).setOnClickListener(v -> {
            drawerLayout.closeDrawers();
            openAuthHub();
        });
        findViewById(R.id.drawer_settings).setOnClickListener(v -> {
            drawerLayout.closeDrawers();
            org.bili.rust.ui.SettingsActivity.launch(this,
                    () -> { refreshAccountUi(); updateModeToggleUi(); rebuildChips(); updateColumnTipUi(); }, false);
        });
    }

    private void refreshDrawerAccount() {
        TextView name = findViewById(R.id.tv_drawer_name);
        TextView sub = findViewById(R.id.tv_drawer_sub);
        TextView avatarText = findViewById(R.id.tv_drawer_avatar);
        android.widget.ImageView avatarImg = findViewById(R.id.iv_drawer_avatar);
        BiliModels.AccountSession sess = repo.getSavedSession();
        boolean loggedIn = sess != null && sess.mid > 0;
        if (name != null) name.setText(loggedIn
                ? (sess.uname != null && !sess.uname.isEmpty() ? sess.uname : "已登录")
                : "未登录");
        if (sub != null) sub.setText(loggedIn
                ? ("LV" + sess.level + (repo.isIncognito() ? " · 无痕浏览中" : ""))
                : "点击登录账号");
        if (avatarText != null) {
            avatarText.setText(loggedIn && sess.uname != null && !sess.uname.isEmpty()
                    ? sess.uname.substring(0, 1) : "游");
        }
        if (avatarImg != null) {
            if (loggedIn && sess.face != null && !sess.face.isEmpty()) {
                avatarImg.setVisibility(View.VISIBLE);
                org.bili.rust.ui.ImageLoader.loadCircle(avatarImg, sess.face);
            } else {
                avatarImg.setVisibility(View.GONE);
            }
        }
    }

    // Home tabs in swipe order: 直播 / 推荐 / 热门 / 分区 / 番剧 / 影视 / 自定义分区…
    private static final class HomeTab {
        final String label; final int filter; final int rid;
        final String gridKey; final String gridLabel; final boolean picker;
        HomeTab(String label, int filter, int rid, String gridKey, String gridLabel, boolean picker) {
            this.label = label; this.filter = filter; this.rid = rid;
            this.gridKey = gridKey; this.gridLabel = gridLabel; this.picker = picker;
        }
    }
    private final java.util.List<HomeTab> homeTabs = new java.util.ArrayList<>();
    private com.google.android.material.tabs.TabLayout homeTabLayout;
    private View homeTabIndicator;
    private float homeTabVisualPos = -1f;
    private android.animation.ValueAnimator homeTabClickAnimator;
    private final float[] homeIndBoundsScratch = new float[2];
    private boolean syncingHomeTabStrip = false;
    private boolean suppressHomeTabCallback = false;
    private final java.util.Map<String, java.util.List<BiliModels.VideoCard>> homeTabCache = new java.util.HashMap<>();
    private java.util.List<BiliModels.LiveRoomCard> liveTabCache;
    private java.util.List<BiliModels.BangumiSection> bangumiSectionsCache;
    private final java.util.Set<String> homePreloading = new java.util.HashSet<>();
    private int homeTabCacheGen = 0;
    private int homeSwipeAnimGen = 0;
    private android.animation.ValueAnimator homeSwipeAnimator;
    private float homeSwipeLastIndicatorPos = -1f;
    private org.bili.rust.ui.BangumiAdapter bangumiAdapter;
    private androidx.recyclerview.widget.GridLayoutManager bangumiLayoutManager;
    private int bangumiSubTab = 0;
    private int bangumiPage = 1;
    private boolean bangumiHasMore = true;

    private int computeBangumiSpan() {
        return computeBangumiSpan(windowWidthDp());
    }

    private int computeBangumiSpan(float widthDp) {
        return Math.max(2, Math.min(6, Math.round(widthDp / 120f)));
    }

    private static boolean isBangumiTab(HomeTab t) {
        return t != null && t.filter == 3 && t.rid == 13;
    }

    private void invalidateHomeTabCache() {
        homeTabCacheGen++;
        homeTabCache.clear();
        liveTabCache = null;
        bangumiSectionsCache = null;
        homePreloading.clear();
    }

    private void cancelHomeSwipeAnimations() {
        homeSwipeAnimGen++;
        if (homeSwipeAnimator != null) {
            homeSwipeAnimator.cancel();
            homeSwipeAnimator = null;
        }
        if (homeTabClickAnimator != null) {
            homeTabClickAnimator.cancel();
            homeTabClickAnimator = null;
        }
        if (swipeRefresh != null) swipeRefresh.animate().cancel();
        if (homePreviewRv != null) homePreviewRv.animate().cancel();
    }

    /** Keep BottomNavigationView selection and fill icons strictly aligned with currentTab. */
    private void syncBottomNavSelection(BottomNavigationView nav) {
        if (nav == null) return;
        android.view.MenuItem target = nav.getMenu().findItem(currentTab);
        if (target != null && !target.isChecked()) {
            target.setChecked(true);
        }
        syncNavFillIcons(nav);
    }

    private void applyFeedSafeInsets() {
        if (rvVideos == null) return;
        float density = getResources().getDisplayMetrics().density;
        boolean isDynamic = currentTab == R.id.nav_dynamic && !viewingSearch && !viewingMineSublist;
        if (isDynamic) {
            if (rvVideos.getPaddingLeft() != 0 || rvVideos.getPaddingTop() != 0
                    || rvVideos.getPaddingRight() != 0 || rvVideos.getPaddingBottom() != 0) {
                rvVideos.setPadding(0, 0, 0, 0);
            }
            if (swipeRefresh != null) {
                swipeRefresh.setProgressViewOffset(false,
                        TopBarInsetLogic.refreshStartOffsetPx(safeInsetTop, true),
                        TopBarInsetLogic.refreshEndOffsetPx(safeInsetTop, Math.round(48 * density), true));
            }
        } else {
            int gridPad = Math.round(5 * density);
            int padL = gridPad + safeInsetLeft;
            int padR = gridPad + safeInsetRight;
            if (rvVideos.getPaddingLeft() != padL || rvVideos.getPaddingTop() != gridPad
                    || rvVideos.getPaddingRight() != padR || rvVideos.getPaddingBottom() != gridPad) {
                rvVideos.setPadding(padL, gridPad, padR, gridPad);
            }
            if (homePreviewRv != null
                    && (homePreviewRv.getPaddingLeft() != padL || homePreviewRv.getPaddingTop() != gridPad
                    || homePreviewRv.getPaddingRight() != padR || homePreviewRv.getPaddingBottom() != gridPad)) {
                homePreviewRv.setPadding(padL, gridPad, padR, gridPad);
            }
            if (swipeRefresh != null) {
                swipeRefresh.setProgressViewOffset(false, 0, Math.round(48 * density));
            }
        }
    }

    private void syncStatusBarForCurrentTab() {
        boolean showingMineTop = currentTab == R.id.nav_mine && !viewingMineSublist && !viewingSearch;
        int topBg = showingMineTop
                ? ThemeHelper.mineCardTopColor(this)
                : ThemeHelper.effectiveTopBarBg(this);
        if (statusBarScrim != null) statusBarScrim.setBackgroundColor(topBg);
        ThemeHelper.applySystemBars(this, topBg);
    }

    private void applyMineHeaderTheme() {
        ThemeHelper.applyMineCardTheme(this, findViewById(R.id.card_account), pbMineExp);
        TextView[] primaryTexts = new TextView[]{
                tvAccountInfo, tvStatDynamic, tvStatFollowing, tvStatFollower
        };
        TextView[] secondaryTexts = new TextView[]{
                tvCoreVersion, btnQrLogin,
                findViewById(R.id.tv_stat_dynamic_label),
                findViewById(R.id.tv_stat_following_label),
                findViewById(R.id.tv_stat_follower_label)
        };
        ImageView ivCast = findViewById(R.id.btn_mine_cast);
        ImageView ivScan = findViewById(R.id.btn_mine_scan);
        ImageView ivTheme = findViewById(R.id.btn_mine_theme);
        ImageView ivNight = findViewById(R.id.btn_mine_night);
        ImageView ivEdit = findViewById(R.id.btn_mine_edit);
        ThemeHelper.applyMineCardTint(this, primaryTexts, secondaryTexts,
                ivCast, ivScan, ivTheme, ivNight, ivEdit);
    }

    /** Ensure top bar, tabs, +分区 button, end fade scrim, icons, and tip banner meet contrast. */
    private void applyHomeHeaderTheme() {
        ThemeHelper.Palette p = ThemeHelper.currentPalette(this);
        boolean colored = !p.isDark && p.id != 0;
        int effectiveBg = ThemeHelper.effectiveTopBarBg(this);
        View appBar = findViewById(R.id.app_bar);
        if (appBar != null) {
            appBar.setBackgroundColor(effectiveBg);
        }
        View topRow = findViewById(R.id.top_bar_row);
        if (topRow != null) {
            topRow.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        }
        ImageView ivMenu = findViewById(R.id.btn_menu) instanceof ImageView ? findViewById(R.id.btn_menu) : null;
        ImageView ivBell = findViewById(R.id.iv_top_bell);
        ImageView ivAction = findViewById(R.id.btn_top_action) instanceof ImageView ? findViewById(R.id.btn_top_action) : null;
        ThemeHelper.applyHeaderTint(this, tvBrand, ivMenu, ivBell, ivAction);

        int tabSel = colored ? ThemeHelper.effectiveTopBarFg(this)
                : (p.isDark ? p.accentColor
                : androidx.core.content.ContextCompat.getColor(this, org.bili.rust.ui.R.color.bili_pink));
        int tabNorm = colored ? ThemeHelper.secondaryOnColor(effectiveBg) : ThemeHelper.textSecondary(this);
        if (homeTabLayout != null) {
            homeTabLayout.setTabTextColors(tabNorm, tabSel);
            homeTabLayout.setSelectedTabIndicatorColor(tabSel);
        }
        TextView chipManage = findViewById(R.id.chip_manage);
        if (chipManage != null) {
            chipManage.setTextColor(tabSel);
        }
        View fadeStart = findViewById(R.id.home_tabs_fade_start);
        if (fadeStart != null) {
            android.graphics.drawable.GradientDrawable fadeS = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{effectiveBg, effectiveBg & 0x00FFFFFF});
            fadeStart.setBackground(fadeS);
        }
        if (homeTabIndicator != null) {
            float d = getResources().getDisplayMetrics().density;
            android.graphics.drawable.GradientDrawable indBg = new android.graphics.drawable.GradientDrawable();
            indBg.setColor(tabSel);
            indBg.setCornerRadius(1.5f * d);
            homeTabIndicator.setBackground(indBg);
        }
        if (homeTabLayout != null) {
            if (fadeStart != null) {
                fadeStart.setVisibility(homeTabLayout.getScrollX() > 0 ? View.VISIBLE : View.GONE);
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                homeTabLayout.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
                    if (fadeStart != null) {
                        fadeStart.setVisibility(scrollX > 0 ? View.VISIBLE : View.GONE);
                    }
                    if (!syncingHomeTabStrip && homeTabVisualPos >= 0f) {
                        updateHomeTabIndicatorForCurrentScroll(homeTabVisualPos);
                    }
                });
            }
        }
        View fadeEnd = findViewById(R.id.home_tabs_fade_end);
        if (fadeEnd != null) {
            android.graphics.drawable.GradientDrawable fade = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{effectiveBg & 0x00FFFFFF, effectiveBg});
            fadeEnd.setBackground(fade);
        }
        if (columnTipBar != null) {
            float d = getResources().getDisplayMetrics().density;
            android.graphics.drawable.GradientDrawable tipBg = new android.graphics.drawable.GradientDrawable();
            tipBg.setCornerRadius(999f * d);
            int tipTextColor;
            int tipActionColor;
            if (colored) {
                int fg = ThemeHelper.effectiveTopBarFg(this);
                tipBg.setColor((fg & 0x00FFFFFF) | 0x22000000);
                tipBg.setStroke((int) Math.max(1f, d), (fg & 0x00FFFFFF) | 0x44000000);
                tipTextColor = fg;
                tipActionColor = fg;
            } else {
                tipBg.setColor(androidx.core.content.ContextCompat.getColor(
                        this, org.bili.rust.ui.R.color.cinema_surface_2));
                tipBg.setStroke((int) Math.max(1f, d), androidx.core.content.ContextCompat.getColor(
                        this, org.bili.rust.ui.R.color.cinema_pill_border));
                tipTextColor = ThemeHelper.textPrimary(this);
                tipActionColor = p.accentColor;
            }
            columnTipBar.setBackground(tipBg);
            TextView tvTip = findViewById(R.id.tv_column_tip);
            if (tvTip != null) tvTip.setTextColor(tipTextColor);
            TextView btnDismiss = findViewById(R.id.btn_dismiss_column_tip);
            if (btnDismiss != null) btnDismiss.setTextColor(tipActionColor);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_CURRENT_TAB, currentTab);
        outState.putInt(STATE_HOME_FILTER, homeFilter);
        outState.putInt(STATE_REGION_RID, selectedRegionRid);
    }

    @Override
    protected void onRestoreInstanceState(@NonNull Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        syncBottomNavSelection(findViewById(R.id.bottom_nav));
    }

    /** Selected bottom-nav item uses the Material Symbols Fill variant. */
    private void syncNavFillIcons(com.google.android.material.bottomnavigation.BottomNavigationView nav) {
        int[][] icons = {
                {R.id.nav_home, org.bili.rust.ui.R.drawable.ic_bili_home,
                        org.bili.rust.ui.R.drawable.ic_bili_home_fill},
                {R.id.nav_dynamic, org.bili.rust.ui.R.drawable.ic_bili_dynamic,
                        org.bili.rust.ui.R.drawable.ic_bili_dynamic_fill},
                {R.id.nav_live, org.bili.rust.ui.R.drawable.ic_bili_live,
                        org.bili.rust.ui.R.drawable.ic_bili_live_fill},
                {R.id.nav_mine, org.bili.rust.ui.R.drawable.ic_bili_person,
                        org.bili.rust.ui.R.drawable.ic_bili_person_fill}};
        for (int[] row : icons) {
            android.view.MenuItem item = nav.getMenu().findItem(row[0]);
            if (item != null) item.setIcon(currentTab == row[0] ? row[2] : row[1]);
        }
    }

    private void setupChips() {
        homeTabLayout = findViewById(R.id.home_tabs);
        homeTabIndicator = findViewById(R.id.home_tab_indicator);
        if (homeTabLayout != null) {
            homeTabLayout.addOnTabSelectedListener(
                    new com.google.android.material.tabs.TabLayout.OnTabSelectedListener() {
                @Override public void onTabSelected(
                        com.google.android.material.tabs.TabLayout.Tab tab) {
                    if (suppressHomeTabCallback) return;
                    int idx = tab.getPosition();
                    if (idx < 0 || idx >= homeTabs.size()) return;
                    HomeTab t = homeTabs.get(idx);
                    if (t.picker) {
                        // 分区 tab opens the region picker; selection stays
                        // on the current tab until a region is chosen.
                        styleChips();
                        org.bili.rust.ui.BiliRegions.showPickerDialog(
                                PhoneMainActivity.this, () -> {
                                    rebuildChips();
                                    reloadCurrentTab();
                                });
                        return;
                    }
                    applyHomeTab(t);
                }
                @Override public void onTabUnselected(
                        com.google.android.material.tabs.TabLayout.Tab tab) {}
                @Override public void onTabReselected(
                        com.google.android.material.tabs.TabLayout.Tab tab) {
                    if (suppressHomeTabCallback) return;
                    int idx = tab.getPosition();
                    if (idx >= 0 && idx < homeTabs.size() && homeTabs.get(idx).picker) {
                        org.bili.rust.ui.BiliRegions.showPickerDialog(
                                PhoneMainActivity.this, () -> {
                                    rebuildChips();
                                    reloadCurrentTab();
                                });
                    }
                }
            });
        }
        View manage = findViewById(R.id.chip_manage);
        if (manage != null) manage.setOnClickListener(v ->
                org.bili.rust.ui.BiliRegions.showPickerDialog(this, () -> {
                    rebuildChips();
                    reloadCurrentTab();
                }));
        rebuildChips();
    }

    private void applyHomeTab(HomeTab t) {
        applyHomeTab(t, false);
    }

    private void applyHomeTab(HomeTab t, boolean fromSwipe) {
        cancelHomeSwipeAnimations();
        restoreSwipeRefreshAfterHomeSwipe();
        if (!fromSwipe) {
            if (swipeRefresh != null) swipeRefresh.setTranslationX(0f);
            hideHomePreview();
        }
        if (rvVideos != null) {
            rvVideos.animate().cancel();
            rvVideos.setAlpha(1f);
        }
        boolean wasAlreadyHome = currentTab == R.id.nav_home && !viewingSearch && !viewingMineSublist;
        viewingSearch = false;
        homeFilter = t.filter;
        selectedRegionRid = t.rid;
        if (t.filter == 3) regionPage = 1;
        if (fromSwipe) styleChipsImmediate();
        else styleChips();
        if (!isBangumiTab(t)) {
            applyResponsiveFeedLayout(cachedVideos);
        }
        if (!(fromSwipe && wasAlreadyHome)) {
            updateTabVisibility();
        } else {
            updateColumnTipUi();
        }
        if (isBangumiTab(t)) {
            if (fromSwipe && bangumiSubTab == 0 && bangumiSectionsCache != null && !bangumiSectionsCache.isEmpty()) {
                ensureBangumiAdapterAttached();
                bangumiAdapter.setSections(bangumiSectionsCache);
                rvVideos.scrollToPosition(0);
                if (swipeRefresh != null) {
                    swipeRefresh.setRefreshing(false);
                    swipeRefresh.setTranslationX(0f);
                }
                hideHomePreview();
                feedRequestGen++;
                preloadAdjacentHomeTabs();
                return;
            }
        } else if (t.filter == 2) {
            if (fromSwipe && liveTabCache != null && !liveTabCache.isEmpty()) {
                rvVideos.setAdapter(liveAdapter);
                liveAdapter.setItems(liveTabCache);
                rvVideos.scrollToPosition(0);
                if (swipeRefresh != null) {
                    swipeRefresh.setRefreshing(false);
                    swipeRefresh.setTranslationX(0f);
                }
                hideHomePreview();
                feedRequestGen++;
                preloadAdjacentHomeTabs();
                return;
            }
        } else {
            java.util.List<BiliModels.VideoCard> hit = homeTabCache.get(homeTabKey(t));
            if (hit != null && !hit.isEmpty()) {
                cachedVideos = hit;
                rvVideos.setAdapter(videoAdapter);
                videoAdapter.setItems(hit);
                if (fromSwipe) {
                    rvVideos.scrollToPosition(0);
                    if (swipeRefresh != null) {
                        swipeRefresh.setRefreshing(false);
                        swipeRefresh.setTranslationX(0f);
                    }
                    hideHomePreview();
                    feedRequestGen++;
                    preloadAdjacentHomeTabs();
                    return;
                }
            }
        }
        if (fromSwipe) {
            if (swipeRefresh != null) swipeRefresh.setTranslationX(0f);
            hideHomePreview();
        }
        reloadCurrentTab(!fromSwipe);
    }

    private String homeTabKey(HomeTab t) { return t.filter + ":" + t.rid; }

    private void prefetchVideoCovers(List<BiliModels.VideoCard> list, String gridKey) {
        if (list == null || list.isEmpty()) return;
        UiPrefs prefs = UiPrefs.get(this);
        float widthDp = windowWidthDp();
        int cols = org.bili.rust.ui.LandscapeLayoutLogic.resolvePhoneFeedColumns(
                prefs.getTabColumns(gridKey), prefs.hasTabColumns(gridKey),
                widthDp - 10f, widthDp, windowHeightDp());
        float density = getResources().getDisplayMetrics().density;
        float cardDp = (widthDp - 10f) / cols;
        int coverPx = Math.round(cardDp * density);
        int coverH = Math.round(coverPx * 9f / 16f);
        int count = Math.min(list.size(), Math.max(4, cols * 3));
        for (int i = 0; i < count; i++) {
            BiliModels.VideoCard c = list.get(i);
            if (c == null) continue;
            ImageLoader.prefetch(this, c.pic, coverPx, coverH);
            if (cols == 1) {
                ImageLoader.prefetchCircle(this, c.ownerFace);
            }
        }
    }

    private void prefetchLiveCovers(List<BiliModels.LiveRoomCard> list) {
        if (list == null || list.isEmpty()) return;
        float density = getResources().getDisplayMetrics().density;
        int coverPx = Math.round(300f * density);
        int coverH = Math.round(coverPx * 9f / 16f);
        int count = Math.min(list.size(), 6);
        for (int i = 0; i < count; i++) {
            BiliModels.LiveRoomCard r = list.get(i);
            if (r == null) continue;
            ImageLoader.prefetch(this, r.cover, coverPx, coverH);
            ImageLoader.prefetchCircle(this, r.face);
        }
    }

    private void prefetchBangumiCovers(List<BiliModels.BangumiSection> sections) {
        if (sections == null || sections.isEmpty()) return;
        int w = org.bili.rust.ui.IconHelper.dp(this, 240);
        int h = org.bili.rust.ui.IconHelper.dp(this, 320);
        int prefetched = 0;
        for (BiliModels.BangumiSection s : sections) {
            if (s == null || s.items == null) continue;
            for (BiliModels.BangumiItem item : s.items) {
                if (item == null || item.cover == null || item.cover.isEmpty()) continue;
                ImageLoader.prefetch(this, item.cover, w, h);
                if (++prefetched >= 9) return;
            }
        }
    }

    /** Preload neighbouring tabs (data + covers) so swiping lands on rendered content. */
    private void preloadAdjacentHomeTabs() {
        if (ImageLoader.isPlaybackActive()) return;
        int idx = currentHomeTabIndex();
        final int cacheGen = homeTabCacheGen;
        for (int i = idx - 1; i <= idx + 1; i += 2) {
            if (i < 0 || i >= homeTabs.size()) continue;
            final HomeTab t = homeTabs.get(i);
            final String key = homeTabKey(t);
            if (t.filter == 2) {
                if (liveTabCache != null || !homePreloading.add(key)) continue;
                repo.getLiveRooms(1, 24, new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
                    @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                        if (cacheGen == homeTabCacheGen) homePreloading.remove(key);
                        if (isFinishing() || isDestroyed() || cacheGen != homeTabCacheGen) return;
                        if (data != null && !data.isEmpty()) {
                            liveTabCache = data;
                            prefetchLiveCovers(data);
                        }
                    }
                    @Override public void onError(String message) {
                        if (cacheGen == homeTabCacheGen) homePreloading.remove(key);
                    }
                });
                continue;
            }
            if (isBangumiTab(t)) {
                if (bangumiSectionsCache != null || !homePreloading.add(key)) continue;
                repo.getBangumiSections(1, new BiliRepository.Callback<List<BiliModels.BangumiSection>>() {
                    @Override public void onSuccess(List<BiliModels.BangumiSection> data) {
                        if (cacheGen == homeTabCacheGen) homePreloading.remove(key);
                        if (isFinishing() || isDestroyed() || cacheGen != homeTabCacheGen) return;
                        if (data != null && !data.isEmpty()) {
                            bangumiSectionsCache = data;
                            prefetchBangumiCovers(data);
                        }
                    }
                    @Override public void onError(String message) {
                        if (cacheGen == homeTabCacheGen) homePreloading.remove(key);
                    }
                });
                continue;
            }
            if (homeTabCache.containsKey(key) || !homePreloading.add(key)) continue;
            BiliRepository.Callback<java.util.List<BiliModels.VideoCard>> cb =
                    new BiliRepository.Callback<java.util.List<BiliModels.VideoCard>>() {
                @Override public void onSuccess(java.util.List<BiliModels.VideoCard> data) {
                    if (cacheGen == homeTabCacheGen) homePreloading.remove(key);
                    if (isFinishing() || isDestroyed() || cacheGen != homeTabCacheGen) return;
                    if (data != null && !data.isEmpty()) {
                        List<BiliModels.VideoCard> filtered = filterBlocked(data);
                        homeTabCache.put(key, filtered);
                        prefetchVideoCovers(filtered, t.gridKey);
                    }
                }
                @Override public void onError(String message) {
                    if (cacheGen == homeTabCacheGen) homePreloading.remove(key);
                }
            };
            if (t.filter == 1) repo.getPopular(1, 20, cb);
            else if (t.filter == 3 && t.rid > 0) repo.getRegionFeed(t.rid, 1, 20, cb);
            else repo.getHomeFeed(0, 20, cb);
        }
    }

    private int currentHomeTabIndex() {
        for (int i = 0; i < homeTabs.size(); i++) {
            HomeTab t = homeTabs.get(i);
            if (t.picker) continue;
            if (t.filter == homeFilter && t.rid == selectedRegionRid) return i;
        }
        // Custom region not in the strip: the 分区 tab represents it.
        if (homeFilter == 3) {
            for (int i = 0; i < homeTabs.size(); i++) {
                if (homeTabs.get(i).picker) return i;
            }
        }
        return 1; // 推荐
    }

    private void rebuildChips() {
        if (homeTabLayout == null) return;
        homeTabs.clear();
        homeTabs.add(new HomeTab("直播", 2, 0, "phone_live", "直播", false));
        homeTabs.add(new HomeTab("推荐", 0, 0, "phone_home", "首页推荐", false));
        homeTabs.add(new HomeTab("热门", 1, 0, "phone_popular", "热门", false));
        homeTabs.add(new HomeTab("番剧", 3, 13, "phone_home", "番剧分区", false));
        homeTabs.add(new HomeTab("影视", 3, 181, "phone_home", "影视分区", false));
        boolean selectedStillExists = homeFilter != 3
                || selectedRegionRid == 13 || selectedRegionRid == 181;
        for (org.bili.rust.ui.BiliRegions.Region r
                : org.bili.rust.ui.BiliRegions.getEnabledRegions(this)) {
            if (homeFilter == 3 && selectedRegionRid == r.rid) selectedStillExists = true;
            if (r.rid == 13 || r.rid == 181) continue; // 番剧/影视 already pinned
            homeTabs.add(new HomeTab(r.name, 3, r.rid, "phone_home", r.name + "分区", false));
        }
        if (!selectedStillExists) {
            homeFilter = 0;
            selectedRegionRid = 0;
        }
        suppressHomeTabCallback = true;
        homeTabLayout.removeAllTabs();
        for (HomeTab t : homeTabs) {
            homeTabLayout.addTab(homeTabLayout.newTab().setText(t.label), false);
        }
        suppressHomeTabCallback = false;
        for (int i = 0; i < homeTabs.size(); i++) {
            final int tabIdx = i;
            com.google.android.material.tabs.TabLayout.Tab tab = homeTabLayout.getTabAt(i);
            if (tab != null && tab.view != null) {
                HomeTab t = homeTabs.get(i);
                bindLongPressColumnPicker(tab.view, t.gridKey, t.gridLabel);
                // Intercept click directly so Material TabLayout's internal 300ms animateToTab()
                // never fights our single-clock homeTabClickAnimator.
                tab.view.setOnClickListener(v -> {
                    if (tabIdx < 0 || tabIdx >= homeTabs.size()) return;
                    HomeTab clicked = homeTabs.get(tabIdx);
                    if (clicked.picker) {
                        org.bili.rust.ui.BiliRegions.showPickerDialog(
                                PhoneMainActivity.this, () -> {
                                    rebuildChips();
                                    reloadCurrentTab();
                                });
                        return;
                    }
                    if (tabIdx == currentHomeTabIndex()) return;
                    applyHomeTab(clicked);
                });
            }
        }
        styleChips();
    }

    /** Keep TabLayout tab view selected states aligned without triggering animateToTab(). */
    private void syncHomeTabSelectedViews(int idx) {
        if (homeTabLayout == null || homeTabs.isEmpty()) return;
        int tabCount = homeTabLayout.getTabCount();
        for (int i = 0; i < tabCount; i++) {
            com.google.android.material.tabs.TabLayout.Tab t = homeTabLayout.getTabAt(i);
            if (t != null && t.view != null) {
                t.view.setSelected(i == idx);
            }
        }
        com.google.android.material.tabs.TabLayout.Tab target = homeTabLayout.getTabAt(idx);
        if (target != null && homeTabLayout.getSelectedTabPosition() != idx) {
            suppressHomeTabCallback = true;
            homeTabLayout.selectTab(target, false);
            suppressHomeTabCallback = false;
        }
    }

    /** Sync TabLayout selection/indicator to homeFilter without reloading. */
    private void styleChips() {
        if (homeTabLayout == null || homeTabs.isEmpty()) return;
        final int idx = currentHomeTabIndex();
        syncHomeTabSelectedViews(idx);
        if (homeTabClickAnimator != null) {
            homeTabClickAnimator.cancel();
            homeTabClickAnimator = null;
        }
        if (homeTabVisualPos >= 0f && Math.abs(homeTabVisualPos - idx) > 0.01f
                && org.bili.rust.ui.MotionHelper.enabled(this)
                && homeTabLayout.getWidth() > 0) {
            final float startPos = homeTabVisualPos;
            final android.animation.ValueAnimator anim =
                    android.animation.ValueAnimator.ofFloat(startPos, idx);
            anim.setDuration(org.bili.rust.ui.MotionHelper.DURATION_SHORT_MS);
            anim.setInterpolator(org.bili.rust.ui.MotionHelper.EMPHASIZED_DECELERATE);
            anim.addUpdateListener(va -> {
                if (isFinishing() || isDestroyed()) return;
                syncHomeTabStripForPosition((float) va.getAnimatedValue());
            });
            anim.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    if (homeTabClickAnimator == anim) homeTabClickAnimator = null;
                }
            });
            homeTabClickAnimator = anim;
            anim.start();
        } else if (homeTabLayout.getWidth() > 0) {
            syncHomeTabStripForPosition(idx);
        } else {
            homeTabLayout.post(() -> {
                if (!isFinishing() && !isDestroyed() && homeTabVisualPos < 0f) {
                    syncHomeTabStripForPosition(currentHomeTabIndex());
                } else if (!isFinishing() && !isDestroyed()) {
                    syncHomeTabStripForPosition(idx);
                }
            });
        }
    }

    private void updateHomeTabIndicatorForCurrentScroll(float pos) {
        if (homeTabLayout == null || homeTabIndicator == null || homeTabs.isEmpty()) return;
        if (homeTabLayout.getChildCount() == 0) return;
        View strip = homeTabLayout.getChildAt(0);
        if (!(strip instanceof ViewGroup)) return;
        ViewGroup stripGroup = (ViewGroup) strip;
        int count = stripGroup.getChildCount();
        if (count == 0) return;
        int[] lefts = new int[count];
        int[] widths = new int[count];
        for (int i = 0; i < count; i++) {
            View child = stripGroup.getChildAt(i);
            lefts[i] = child.getLeft();
            widths[i] = child.getWidth();
        }
        if (widths[0] <= 0) return;
        float d = getResources().getDisplayMetrics().density;
        org.bili.rust.ui.SwipeNavLogic.interpolateIndicatorBounds(
                pos, lefts, widths, 0.55f, 18f * d, 28f * d, homeIndBoundsScratch);
        float exactScroll = homeTabLayout.getScrollX() - stripGroup.getTranslationX();
        homeTabIndicator.setVisibility(View.VISIBLE);
        homeTabIndicator.setPivotX(0f);
        float baseW = homeTabIndicator.getWidth() > 0
                ? homeTabIndicator.getWidth()
                : Math.max(1f, 24f * d);
        homeTabIndicator.setScaleX(homeIndBoundsScratch[1] / baseW);
        homeTabIndicator.setTranslationX(homeIndBoundsScratch[0] - exactScroll);
    }

    /** Sync TabLayout strip scroll and custom indicator strictly from a single float position. */
    private void syncHomeTabStripForPosition(float pos) {
        if (homeTabLayout == null || homeTabs.isEmpty()) return;
        int stripW = homeTabLayout.getWidth();
        if (stripW <= 0 || homeTabLayout.getChildCount() == 0) return;
        View strip = homeTabLayout.getChildAt(0);
        if (!(strip instanceof ViewGroup)) return;
        ViewGroup stripGroup = (ViewGroup) strip;
        int contentW = stripGroup.getWidth();
        int count = stripGroup.getChildCount();
        if (count == 0) return;
        int[] lefts = new int[count];
        int[] widths = new int[count];
        for (int i = 0; i < count; i++) {
            View child = stripGroup.getChildAt(i);
            lefts[i] = child.getLeft();
            widths[i] = child.getWidth();
        }
        if (widths[0] <= 0) return;
        float clamped = Math.max(0f, Math.min(count - 1f, pos));
        float exactScroll = org.bili.rust.ui.SwipeNavLogic.interpolateStripScrollX(
                clamped, lefts, widths, stripW, contentW);
        syncingHomeTabStrip = true;
        homeTabLayout.scrollTo(org.bili.rust.ui.SwipeNavLogic.splitScrollInt(exactScroll), 0);
        stripGroup.setTranslationX(-org.bili.rust.ui.SwipeNavLogic.splitScrollFrac(exactScroll));
        syncingHomeTabStrip = false;
        if (homeTabIndicator != null) {
            float d = getResources().getDisplayMetrics().density;
            org.bili.rust.ui.SwipeNavLogic.interpolateIndicatorBounds(
                    clamped, lefts, widths, 0.55f, 18f * d, 28f * d, homeIndBoundsScratch);
            homeTabIndicator.setVisibility(View.VISIBLE);
            homeTabIndicator.setPivotX(0f);
            float baseW = homeTabIndicator.getWidth() > 0
                    ? homeTabIndicator.getWidth()
                    : Math.max(1f, 24f * d);
            homeTabIndicator.setScaleX(homeIndBoundsScratch[1] / baseW);
            homeTabIndicator.setTranslationX(homeIndBoundsScratch[0] - exactScroll);
        }
        View fadeStart = findViewById(R.id.home_tabs_fade_start);
        if (fadeStart != null) {
            fadeStart.setVisibility(exactScroll > 0.5f ? View.VISIBLE : View.GONE);
        }
        homeTabVisualPos = clamped;
    }

    /** Jump TabLayout text color and underline indicator directly without lag/rebound. */
    private void styleChipsImmediate() {
        if (homeTabLayout == null || homeTabs.isEmpty()) return;
        final int idx = currentHomeTabIndex();
        syncHomeTabSelectedViews(idx);
        if (homeTabLayout.getWidth() > 0) {
            syncHomeTabStripForPosition(idx);
        } else {
            homeTabLayout.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    syncHomeTabStripForPosition(idx);
                }
            });
        }
    }

    private void updateColumnTipUi() {
        if (columnTipBar == null) return;
        boolean show = currentTab == R.id.nav_home && !viewingMineSublist && !UiPrefs.get(this).hasSeenColumnTip();
        columnTipBar.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    // ---- Home tab swipe: follow-hand paging between tabs ----
    private float homeSwipeDownX, homeSwipeDownY, homeSwipeStartX;
    // Adjacent-tab preview page rendered beside the feed while swiping,
    // so the incoming tab follows the finger instead of showing blank.
    private RecyclerView homePreviewRv;
    private VideoCardAdapter homePreviewVideoAdapter;
    private LiveRoomAdapter homePreviewLiveAdapter;
    private org.bili.rust.ui.BangumiAdapter homePreviewBangumiAdapter;
    private int homePreviewTabIndex = -1;
    private int homeSwipeClaim = 0; // 0 none, 1 horizontal, 2 vertical
    private int homeSwipePointerId = android.view.MotionEvent.INVALID_POINTER_ID;
    private boolean homeSwipeDisabledRefresh = false;
    private boolean homeSwipeExceededTapSlop = false;
    private android.view.VelocityTracker homeSwipeVelocity;

    private void disableSwipeRefreshForHomeSwipe() {
        if (swipeRefresh != null) {
            swipeRefresh.setRefreshing(false);
            swipeRefresh.setEnabled(false);
            homeSwipeDisabledRefresh = true;
        }
    }

    private void restoreSwipeRefreshAfterHomeSwipe() {
        if (homeSwipeDisabledRefresh) {
            homeSwipeDisabledRefresh = false;
            if (swipeRefresh != null) swipeRefresh.setEnabled(true);
        }
    }

    private void clearHomeSwipeTracking() {
        homeSwipeClaim = 0;
        homeSwipePointerId = android.view.MotionEvent.INVALID_POINTER_ID;
        homeSwipeExceededTapSlop = false;
        if (homeSwipeVelocity != null) {
            homeSwipeVelocity.recycle();
            homeSwipeVelocity = null;
        }
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        boolean eligible = currentTab == R.id.nav_home && !viewingSearch
                && !viewingMineSublist && chipStrip != null
                && chipStrip.getVisibility() == View.VISIBLE
                && (drawerLayout == null || !drawerLayout.isDrawerOpen(
                        androidx.core.view.GravityCompat.START));
        if (!eligible) {
            if (homeSwipeClaim != 0 || homeSwipeVelocity != null || homeSwipeDisabledRefresh) {
                clearHomeSwipeTracking();
                restoreSwipeRefreshAfterHomeSwipe();
            }
            return super.dispatchTouchEvent(ev);
        }
        float d = getResources().getDisplayMetrics().density;
        int width = getWindow().getDecorView().getWidth();
        switch (ev.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN: {
                cancelHomeSwipeAnimations();
                restoreSwipeRefreshAfterHomeSwipe();
                if (swipeRefresh != null && swipeRefresh.getTranslationX() != 0f) {
                    swipeRefresh.setTranslationX(0f);
                    hideHomePreview();
                }
                homeSwipeLastIndicatorPos = -1f;
                homeSwipeDownX = ev.getX();
                homeSwipeDownY = ev.getY();
                homeSwipeStartX = homeSwipeDownX;
                homeSwipePointerId = ev.getPointerId(0);
                homeSwipeClaim = 0;
                homeSwipeExceededTapSlop = false;
                boolean inChipStrip = false;
                if (chipStrip != null) {
                    int[] loc = new int[2];
                    chipStrip.getLocationInWindow(loc);
                    inChipStrip = ev.getY() >= loc[1]
                            && ev.getY() < loc[1] + chipStrip.getHeight();
                }
                if (inChipStrip || org.bili.rust.ui.SwipeNavLogic.startsInEdgeZone(
                        ev.getX(), width, 24f * d)) {
                    // System back-gesture zone: never claim, no double-fire.
                    homeSwipeClaim = 2;
                }
                if (homeSwipeVelocity != null) homeSwipeVelocity.recycle();
                homeSwipeVelocity = android.view.VelocityTracker.obtain();
                homeSwipeVelocity.addMovement(ev);
                break;
            }
            case android.view.MotionEvent.ACTION_POINTER_DOWN: {
                if (homeSwipeClaim == 0) {
                    homeSwipeClaim = 2;
                    break;
                }
                if (homeSwipeClaim == 1) {
                    return true;
                }
                break;
            }
            case android.view.MotionEvent.ACTION_POINTER_UP: {
                if (homeSwipeClaim == 1) {
                    int actionIdx = ev.getActionIndex();
                    if (ev.getPointerId(actionIdx) == homeSwipePointerId
                            && ev.getPointerCount() > 1) {
                        int newIdx = actionIdx == 0 ? 1 : 0;
                        float prevDx = ev.getX(actionIdx) - homeSwipeDownX;
                        float prevDragDx = ev.getX(actionIdx) - homeSwipeStartX;
                        homeSwipePointerId = ev.getPointerId(newIdx);
                        homeSwipeDownX = ev.getX(newIdx) - prevDx;
                        homeSwipeStartX = ev.getX(newIdx) - prevDragDx;
                    }
                    return true;
                }
                break;
            }
            case android.view.MotionEvent.ACTION_MOVE: {
                if (homeSwipeVelocity != null) homeSwipeVelocity.addMovement(ev);
                if (homeSwipeClaim == 2) break;
                int ptrIdx = ev.findPointerIndex(homeSwipePointerId);
                float curX = ptrIdx >= 0 ? ev.getX(ptrIdx) : ev.getX();
                float curY = ptrIdx >= 0 ? ev.getY(ptrIdx) : ev.getY();
                float dx = curX - homeSwipeDownX;
                float dy = curY - homeSwipeDownY;
                if (homeSwipeClaim == 0) {
                    org.bili.rust.ui.SwipeNavLogic.Claim hClaim =
                            org.bili.rust.ui.SwipeNavLogic.claim(dx, dy, 18f * d);
                    if (hClaim == org.bili.rust.ui.SwipeNavLogic.Claim.HORIZONTAL) {
                        homeSwipeClaim = 1;
                        homeSwipeStartX = curX;
                        disableSwipeRefreshForHomeSwipe();
                        // Cancel the child's pressed state cleanly.
                        android.view.MotionEvent cancel = android.view.MotionEvent.obtain(ev);
                        cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                    } else if (org.bili.rust.ui.SwipeNavLogic.claim(dx, dy, 12f * d)
                            == org.bili.rust.ui.SwipeNavLogic.Claim.VERTICAL
                            || (Math.abs(dy) > 36f * d && Math.abs(dy) >= Math.abs(dx))) {
                        homeSwipeClaim = 2;
                        break;
                    } else {
                        // Suppress undecided moves so SwipeRefreshLayout cannot
                        // intercept downward drift before horizontal claim fires.
                        float tapSlop = 12f * d;
                        if (dx * dx + dy * dy > tapSlop * tapSlop) {
                            homeSwipeExceededTapSlop = true;
                        }
                        return true;
                    }
                }
                float dragDx = curX - homeSwipeStartX;
                int idx = currentHomeTabIndex();
                float offset = org.bili.rust.ui.SwipeNavLogic.tabFollowOffset(
                        dragDx, idx, homeTabs.size());
                if (swipeRefresh != null) swipeRefresh.setTranslationX(offset);
                updateHomePreview(offset, width, idx);
                if (homeTabLayout != null) {
                    float pos = org.bili.rust.ui.SwipeNavLogic.indicatorPosition(
                            offset, width, idx, homeTabs.size());
                    syncHomeTabStripForPosition(pos);
                    homeSwipeLastIndicatorPos = pos;
                }
                return true;
            }
            case android.view.MotionEvent.ACTION_UP:
            case android.view.MotionEvent.ACTION_CANCEL: {
                if (homeSwipeClaim == 1) {
                    int ptrIdx = ev.findPointerIndex(homeSwipePointerId);
                    float curX = ptrIdx >= 0 ? ev.getX(ptrIdx) : ev.getX();
                    float dx = curX - homeSwipeStartX;
                    float vx = 0f;
                    if (homeSwipeVelocity != null) {
                        homeSwipeVelocity.addMovement(ev);
                        homeSwipeVelocity.computeCurrentVelocity(1000);
                        vx = homeSwipeVelocity.getXVelocity();
                    }
                    int idx = currentHomeTabIndex();
                    int target = ev.getActionMasked()
                            == android.view.MotionEvent.ACTION_CANCEL ? -1
                            : org.bili.rust.ui.SwipeNavLogic.tabCommitTarget(
                                    dx, vx, width, idx, homeTabs.size());
                    finishHomeSwipe(target, dx, vx);
                    clearHomeSwipeTracking();
                    return true;
                }
                if (ev.getActionMasked() == android.view.MotionEvent.ACTION_UP
                        && homeSwipeClaim == 0
                        && homeSwipePointerId != android.view.MotionEvent.INVALID_POINTER_ID) {
                    int ptrIdx = ev.findPointerIndex(homeSwipePointerId);
                    float curX = ptrIdx >= 0 ? ev.getX(ptrIdx) : ev.getX();
                    float curY = ptrIdx >= 0 ? ev.getY(ptrIdx) : ev.getY();
                    float dx = curX - homeSwipeDownX;
                    float dy = curY - homeSwipeDownY;
                    float tapSlop = 12f * d;
                    if (homeSwipeExceededTapSlop
                            || dx * dx + dy * dy > tapSlop * tapSlop) {
                        clearHomeSwipeTracking();
                        android.view.MotionEvent cancel = android.view.MotionEvent.obtain(ev);
                        cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                        return true;
                    }
                }
                clearHomeSwipeTracking();
                break;
            }
            default:
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    private void finishHomeSwipe(int target, float dx, float vx) {
        cancelHomeSwipeAnimations();
        final int animGen = homeSwipeAnimGen;
        final View feed = swipeRefresh;
        final int width = getWindow().getDecorView().getWidth();
        final int startIdx = currentHomeTabIndex();
        final boolean commit = target >= 0 && target < homeTabs.size();
        final float startFeedX = feed != null ? feed.getTranslationX() : 0f;
        final float endFeedX = commit ? (target > startIdx ? -width : width) : 0f;
        final boolean hasPreview = homePreviewRv != null
                && homePreviewRv.getVisibility() == View.VISIBLE
                && (!commit || homePreviewTabIndex == target);
        if (!hasPreview && commit) {
            hideHomePreview();
        }
        final float startPreviewX = hasPreview ? homePreviewRv.getTranslationX() : 0f;
        final float endPreviewX = commit ? 0f : (startPreviewX >= 0f ? width : -width);
        final float startIndPos = homeSwipeLastIndicatorPos >= 0f
                ? homeSwipeLastIndicatorPos : startIdx;
        final float endIndPos = commit ? target : startIdx;

        if (!commit && feed == null && !hasPreview) {
            homeSwipeLastIndicatorPos = -1f;
            styleChipsImmediate();
            restoreSwipeRefreshAfterHomeSwipe();
            hideHomePreview();
            return;
        }
        if (commit && feed == null) {
            homeSwipeLastIndicatorPos = -1f;
            hideHomePreview();
            HomeTab t = homeTabs.get(target);
            if (t.picker) selectHomeTabForSwipe(target);
            else applyHomeTab(t, true);
            restoreSwipeRefreshAfterHomeSwipe();
            return;
        }

        final float remainingPx = Math.abs(endFeedX - startFeedX);
        final long durationMs = org.bili.rust.ui.SwipeNavLogic.settleDurationMs(
                remainingPx, width, vx);
        final android.animation.ValueAnimator animator =
                android.animation.ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(durationMs);
        animator.setInterpolator(org.bili.rust.ui.MotionHelper.EMPHASIZED_DECELERATE);
        final boolean[] cancelled = {false};
        animator.addUpdateListener(va -> {
            if (isFinishing() || isDestroyed() || animGen != homeSwipeAnimGen) return;
            float f = (float) va.getAnimatedValue();
            float p = startIndPos + (endIndPos - startIndPos) * f;
            if (commit) {
                if (feed != null) {
                    feed.setTranslationX(org.bili.rust.ui.SwipeNavLogic.feedTranslationXForPosition(
                            p, startIdx, width));
                }
                if (hasPreview && homePreviewRv != null) {
                    homePreviewRv.setTranslationX(
                            org.bili.rust.ui.SwipeNavLogic.previewTranslationXForPosition(
                                    p, target, width));
                }
            } else {
                if (feed != null) {
                    feed.setTranslationX(startFeedX * (1f - f));
                }
                if (hasPreview && homePreviewRv != null) {
                    homePreviewRv.setTranslationX(startPreviewX + (endPreviewX - startPreviewX) * f);
                }
            }
            if (homeTabLayout != null) {
                syncHomeTabStripForPosition(p);
            }
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationCancel(android.animation.Animator animation) {
                cancelled[0] = true;
            }
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (homeSwipeAnimator == animator) homeSwipeAnimator = null;
                if (cancelled[0] || isFinishing() || isDestroyed() || animGen != homeSwipeAnimGen) {
                    return;
                }
                homeSwipeLastIndicatorPos = -1f;
                if (commit) {
                    HomeTab t = homeTabs.get(target);
                    if (t.picker) {
                        HomeTab land = firstRegionTab();
                        if (land != null) applyHomeTab(land, true);
                        else styleChipsImmediate();
                    } else {
                        applyHomeTab(t, true);
                    }
                    restoreSwipeRefreshAfterHomeSwipe();
                    if (feed != null) feed.setTranslationX(0f);
                    hideHomePreview();
                } else {
                    styleChipsImmediate();
                    restoreSwipeRefreshAfterHomeSwipe();
                    if (feed != null) feed.setTranslationX(0f);
                    hideHomePreview();
                }
            }
        });
        homeSwipeAnimator = animator;
        animator.start();
    }

    private void ensureHomePreview() {
        if (homePreviewRv != null || swipeRefresh == null) return;
        android.view.ViewParent parent = swipeRefresh.getParent();
        if (!(parent instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) parent;
        homePreviewRv = new RecyclerView(this);
        homePreviewRv.setVisibility(View.GONE);
        int gridPad = Math.round(5 * getResources().getDisplayMetrics().density);
        homePreviewRv.setPadding(gridPad + safeInsetLeft, gridPad, gridPad + safeInsetRight, gridPad);
        homePreviewRv.setClipToPadding(false);
        homePreviewRv.addItemDecoration(new org.bili.rust.ui.GridSpacingDecoration(gridPad));
        homePreviewRv.setItemViewCacheSize(8);
        if (swipeRefresh.getBackground() instanceof android.graphics.drawable.ColorDrawable) {
            homePreviewRv.setBackgroundColor(
                    ((android.graphics.drawable.ColorDrawable) swipeRefresh.getBackground()).getColor());
        } else {
            homePreviewRv.setBackgroundColor(
                    androidx.core.content.ContextCompat.getColor(
                            this, org.bili.rust.ui.R.color.yt_surface_root));
        }
        org.bili.rust.ui.SmoothFeedHelper.apply(homePreviewRv);
        ViewGroup.LayoutParams lp;
        if (group instanceof androidx.coordinatorlayout.widget.CoordinatorLayout) {
            androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams clp =
                    new androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT);
            clp.setBehavior(new com.google.android.material.appbar.AppBarLayout
                    .ScrollingViewBehavior());
            lp = clp;
        } else {
            lp = new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        }
        group.addView(homePreviewRv, group.indexOfChild(swipeRefresh), lp);
    }

    private void hideHomePreview() {
        homePreviewTabIndex = -1;
        if (homePreviewRv != null) {
            homePreviewRv.animate().cancel();
            homePreviewRv.setVisibility(View.GONE);
            homePreviewRv.setTranslationX(0f);
        }
    }

    /** Render the neighbouring tab beside the feed, following the finger. */
    private void updateHomePreview(float offset, int width, int idx) {
        if (offset == 0f || width <= 0) { hideHomePreview(); return; }
        int neighbor = offset < 0 ? idx + 1 : idx - 1;
        if (neighbor < 0 || neighbor >= homeTabs.size()) {
            hideHomePreview();
            return;
        }
        HomeTab neighborTab = homeTabs.get(neighbor);
        ensureHomePreview();
        if (homePreviewRv == null) return;
        if (neighbor != homePreviewTabIndex) {
            homePreviewTabIndex = neighbor;
            populateHomePreview(neighborTab, neighbor);
        }
        homePreviewRv.setVisibility(View.VISIBLE);
        if (swipeRefresh != null) {
            if (homePreviewRv.getHeight() > 0) {
                homePreviewRv.setTranslationY(swipeRefresh.getTop() - homePreviewRv.getTop());
            } else {
                homePreviewRv.getViewTreeObserver().addOnPreDrawListener(
                        new android.view.ViewTreeObserver.OnPreDrawListener() {
                    @Override public boolean onPreDraw() {
                        if (homePreviewRv != null) {
                            homePreviewRv.getViewTreeObserver().removeOnPreDrawListener(this);
                            if (swipeRefresh != null) {
                                homePreviewRv.setTranslationY(
                                        swipeRefresh.getTop() - homePreviewRv.getTop());
                            }
                        }
                        return true;
                    }
                });
            }
        }
        homePreviewRv.setTranslationX(offset + (offset < 0 ? width : -width));
    }

    private void populateHomePreview(HomeTab t, int neighbor) {
        final int cacheGen = homeTabCacheGen;
        if (isBangumiTab(t)) {
            if (homePreviewBangumiAdapter == null) {
                homePreviewBangumiAdapter = new org.bili.rust.ui.BangumiAdapter(null);
            }
            homePreviewBangumiAdapter.setSubTab(bangumiSubTab);
            final int prevSpan = computeBangumiSpan();
            androidx.recyclerview.widget.GridLayoutManager glm =
                    new androidx.recyclerview.widget.GridLayoutManager(this, prevSpan);
            glm.setSpanSizeLookup(new androidx.recyclerview.widget.GridLayoutManager.SpanSizeLookup() {
                @Override public int getSpanSize(int position) {
                    return homePreviewBangumiAdapter.isFullSpan(position) ? prevSpan : 1;
                }
            });
            homePreviewRv.setLayoutManager(glm);
            homePreviewRv.setAdapter(homePreviewBangumiAdapter);
            homePreviewRv.scrollToPosition(0);
            if (bangumiSubTab == 0 && bangumiSectionsCache != null && !bangumiSectionsCache.isEmpty()) {
                homePreviewBangumiAdapter.setSections(bangumiSectionsCache);
                prefetchBangumiCovers(bangumiSectionsCache);
                return;
            }
            int seasonType = bangumiSubTab == 1 ? 4 : 1;
            repo.getBangumiSections(seasonType,
                    new BiliRepository.Callback<List<BiliModels.BangumiSection>>() {
                @Override public void onSuccess(List<BiliModels.BangumiSection> data) {
                    if (isFinishing() || isDestroyed() || cacheGen != homeTabCacheGen) return;
                    if (data == null || data.isEmpty()) return;
                    if (seasonType == 1) bangumiSectionsCache = data;
                    prefetchBangumiCovers(data);
                    if (homePreviewTabIndex == neighbor && homePreviewBangumiAdapter != null) {
                        homePreviewBangumiAdapter.setSections(data);
                    }
                }
                @Override public void onError(String message) {}
            });
            return;
        }
        float widthDp = windowWidthDp();
        UiPrefs prefs = UiPrefs.get(this);
        int cols = org.bili.rust.ui.LandscapeLayoutLogic.resolvePhoneFeedColumns(
                prefs.getTabColumns(t.gridKey), prefs.hasTabColumns(t.gridKey),
                widthDp - 10f, widthDp, windowHeightDp());
        if (cols >= 2) {
            homePreviewRv.setLayoutManager(
                    new androidx.recyclerview.widget.StaggeredGridLayoutManager(
                            cols, androidx.recyclerview.widget.StaggeredGridLayoutManager.VERTICAL));
        } else {
            homePreviewRv.setLayoutManager(
                    new org.bili.rust.ui.SmoothFeedHelper.SmoothLinearLayoutManager(this));
        }
        if (t.filter == 2) {
            if (homePreviewLiveAdapter == null) {
                homePreviewLiveAdapter = new LiveRoomAdapter(this::openLivePlayer, false);
            }
            homePreviewRv.setAdapter(homePreviewLiveAdapter);
            homePreviewRv.scrollToPosition(0);
            if (liveTabCache != null && !liveTabCache.isEmpty()) {
                homePreviewLiveAdapter.setItems(liveTabCache);
                prefetchLiveCovers(liveTabCache);
                return;
            }
            repo.getLiveRooms(1, 24, new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
                @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                    if (isFinishing() || isDestroyed() || cacheGen != homeTabCacheGen) return;
                    if (data == null || data.isEmpty()) return;
                    liveTabCache = data;
                    prefetchLiveCovers(data);
                    if (homePreviewTabIndex == neighbor && homePreviewLiveAdapter != null) {
                        homePreviewLiveAdapter.setItems(data);
                    }
                }
                @Override public void onError(String message) {}
            });
            return;
        }
        boolean wide = cols >= 2;
        homePreviewVideoAdapter = new VideoCardAdapter(this::openPlayer,
                wide ? VideoCardAdapter.CardStyle.TABLET_BORDERLESS
                        : VideoCardAdapter.CardStyle.PHONE_FULL_BLEED);
        homePreviewVideoAdapter.setColumns(cols, widthDp - 10f);
        homePreviewVideoAdapter.setShowAvatar(cols == 1);
        homePreviewRv.setAdapter(homePreviewVideoAdapter);
        homePreviewRv.scrollToPosition(0);
        String key = homeTabKey(t);
        List<BiliModels.VideoCard> hit = homeTabCache.get(key);
        if (hit != null && !hit.isEmpty()) {
            homePreviewVideoAdapter.setItems(hit);
            prefetchVideoCovers(hit, t.gridKey);
            return;
        }
        // Cache miss: fetch now and fill the preview when it lands, so a
        // held swipe still gets content instead of staying blank.
        BiliRepository.Callback<List<BiliModels.VideoCard>> cb =
                new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                if (isFinishing() || isDestroyed() || cacheGen != homeTabCacheGen) return;
                if (data == null || data.isEmpty()) return;
                List<BiliModels.VideoCard> filtered = filterBlocked(data);
                homeTabCache.put(key, filtered);
                prefetchVideoCovers(filtered, t.gridKey);
                if (homePreviewTabIndex == neighbor && homePreviewVideoAdapter != null) {
                    homePreviewVideoAdapter.setItems(filtered);
                }
            }
            @Override public void onError(String message) {}
        };
        if (t.filter == 1) repo.getPopular(1, 20, cb);
        else if (t.filter == 3 && t.rid > 0) repo.getRegionFeed(t.rid, 1, 20, cb);
        else repo.getHomeFeed(0, 20, cb);
    }

    private HomeTab firstRegionTab() {
        for (HomeTab t : homeTabs) {
            if (!t.picker && t.filter == 3 && t.rid != 13 && t.rid != 181) return t;
        }
        return null;
    }

    private void selectHomeTabForSwipe(int target) {
        HomeTab land = firstRegionTab();
        if (land != null) applyHomeTab(land, true);
        else styleChipsImmediate();
    }

    private void setupMinePanel() {
        btnQrLogin.setOnClickListener(v -> {
            BiliModels.AccountSession sess = repo.getSavedSession();
            if (sess != null && sess.mid > 0) {
                org.bili.rust.ui.UpSpaceDialog.show(this, sess.mid, sess.uname, sess.face,
                        card -> openPlayer(card));
            } else {
                openAuthHub();
            }
        });
        View mineCast = findViewById(R.id.btn_mine_cast);
        if (mineCast != null) mineCast.setVisibility(View.GONE);
        View mineScan = findViewById(R.id.btn_mine_scan);
        if (mineScan != null) mineScan.setOnClickListener(v ->
                org.bili.rust.ui.ScanQrActivity.launch(this));
        View mineTheme = findViewById(R.id.btn_mine_theme);
        if (mineTheme != null) mineTheme.setOnClickListener(v ->
                org.bili.rust.ui.ThemeCenterActivity.launch(this, this::recreate));
        View mineNight = findViewById(R.id.btn_mine_night);
        if (mineNight != null) mineNight.setOnClickListener(v -> {
            UiPrefs prefs = UiPrefs.get(this);
            int next = prefs.getThemeMode() == ThemeHelper.MODE_NIGHT
                    ? ThemeHelper.MODE_DAYLIGHT : ThemeHelper.MODE_NIGHT;
            prefs.setThemeMode(next);
            ThemeHelper.applyMode(next);
            org.bili.rust.ui.M3Feedback.snackbar(this, next == ThemeHelper.MODE_NIGHT
                    ? "已开启夜间模式" : "已关闭夜间模式", Toast.LENGTH_SHORT).show();
        });
        View mineEdit = findViewById(R.id.btn_mine_edit);
        if (mineEdit != null) mineEdit.setOnClickListener(v -> openAuthHub());
        findViewById(R.id.card_account).setOnClickListener(v -> openAuthHub());
        findViewById(R.id.btn_open_settings).setOnClickListener(v ->
                org.bili.rust.ui.SettingsActivity.launch(this,
                        () -> { invalidateHomeTabCache(); refreshAccountUi(); updateModeToggleUi(); rebuildChips(); updateColumnTipUi(); }, false));
        findViewById(R.id.btn_logout).setOnClickListener(v -> {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("退出登录")
                    .setMessage("确定要退出当前账号吗？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("确定退出", (di, w) -> {
                        repo.clearSession();
                        invalidateHomeTabCache();
                        refreshAccountUi();
                        org.bili.rust.ui.M3Feedback.snackbar(this, "已退出登录", Toast.LENGTH_SHORT).show();
                    }).show();
        });
        findViewById(R.id.btn_history).setOnClickListener(v -> {
            currentListMode = VideoActionSheetHelper.ContextMode.HISTORY;
            openMineSublist("观看历史", this::loadHistory);
        });
        findViewById(R.id.btn_toview).setOnClickListener(v -> {
            currentListMode = VideoActionSheetHelper.ContextMode.WATCH_LATER;
            openMineSublist("稍后再看", this::loadWatchLater);
        });
        findViewById(R.id.btn_favorites).setOnClickListener(v -> {
            currentListMode = VideoActionSheetHelper.ContextMode.FEED;
            loadFavFoldersAndOpen();
        });
        View btnMessages = findViewById(R.id.btn_messages);
        if (btnMessages != null) {
            btnMessages.setOnClickListener(v ->
                    org.bili.rust.ui.MessageCenterActivity.launch(this, PhonePlayerActivity.class));
            View btnRelations = findViewById(R.id.btn_relations);
            if (btnRelations != null) btnRelations.setOnClickListener(v -> org.bili.rust.ui.RelationListActivity.launch(this, false, PhonePlayerActivity.class));
        }

        refreshAccountUi();
        refreshUnreadBadge();
        refreshMineLibrary();
    }

    private void refreshMineLibrary() {
        if (mineLibraryContainer == null) return;
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            if (rvMineHistory != null) rvMineHistory.setVisibility(View.GONE);
            if (tvMineHistoryEmpty != null) tvMineHistoryEmpty.setVisibility(View.VISIBLE);
            mineLibraryContainer.removeAllViews();
            org.bili.rust.ui.MineLibraryHelper.addStackedLibraryRow(
                    this, mineLibraryContainer, "稍后观看", "登录后同步稍后再看列表", "", "稍后",
                    () -> openMineSublist("稍后再看", this::loadWatchLater));
            org.bili.rust.ui.MineLibraryHelper.addStackedLibraryRow(
                    this, mineLibraryContainer, "我的收藏夹", "登录后查看全部收藏夹", "", "收藏",
                    this::loadFavFoldersAndOpen);
            applyMineLibraryColumns();
            return;
        }
        repo.getHistory(15, new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override
            public void onSuccess(List<BiliModels.VideoCard> data) {
                if (isFinishing() || isDestroyed() || mineHistoryAdapter == null) return;
                if (data != null && !data.isEmpty()) {
                    mineHistoryAdapter.setItems(data);
                    if (rvMineHistory != null) rvMineHistory.setVisibility(View.VISIBLE);
                    if (tvMineHistoryEmpty != null) tvMineHistoryEmpty.setVisibility(View.GONE);
                } else {
                    if (rvMineHistory != null) rvMineHistory.setVisibility(View.GONE);
                    if (tvMineHistoryEmpty != null) tvMineHistoryEmpty.setVisibility(View.VISIBLE);
                }
            }
            @Override public void onError(String message) {}
        });

        mineLibraryContainer.removeAllViews();
        repo.getWatchLater(new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override
            public void onSuccess(List<BiliModels.VideoCard> wl) {
                if (isFinishing() || isDestroyed() || mineLibraryContainer == null) return;
                String cover = (wl != null && !wl.isEmpty()) ? wl.get(0).pic : "";
                int cnt = wl != null ? wl.size() : 0;
                org.bili.rust.ui.MineLibraryHelper.addStackedLibraryRow(
                        PhoneMainActivity.this, mineLibraryContainer,
                        "稍后观看", cnt + " 个视频 · 私享", cover, "稍后",
                        () -> openMineSublist("稍后再看", PhoneMainActivity.this::loadWatchLater));
                applyMineLibraryColumns();
            }
            @Override public void onError(String message) {}
        });

        repo.getFavFolders(s.mid, new BiliRepository.Callback<List<BiliModels.FavFolder>>() {
            @Override
            public void onSuccess(List<BiliModels.FavFolder> folders) {
                if (isFinishing() || isDestroyed() || mineLibraryContainer == null || folders == null) return;
                int limit = Math.min(folders.size(), 6);
                for (int i = 0; i < limit; i++) {
                    final BiliModels.FavFolder f = folders.get(i);
                    repo.getFavResources(f.id, 1, 1, new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
                        @Override
                        public void onSuccess(List<BiliModels.VideoCard> res) {
                            if (isFinishing() || isDestroyed() || mineLibraryContainer == null) return;
                            String cov = (res != null && !res.isEmpty()) ? res.get(0).pic : "";
                            org.bili.rust.ui.MineLibraryHelper.addStackedLibraryRow(
                                    PhoneMainActivity.this, mineLibraryContainer,
                                    f.title, f.mediaCount + " 个视频 · 收藏夹", cov, "收藏",
                                    () -> openFavFolder(f));
                            applyMineLibraryColumns();
                        }
                        @Override
                        public void onError(String message) {
                            if (isFinishing() || isDestroyed() || mineLibraryContainer == null) return;
                            org.bili.rust.ui.MineLibraryHelper.addStackedLibraryRow(
                                    PhoneMainActivity.this, mineLibraryContainer,
                                    f.title, f.mediaCount + " 个视频 · 收藏夹", "", "收藏",
                                    () -> openFavFolder(f));
                            applyMineLibraryColumns();
                        }
                    });
                }
                if (folders.size() > limit) {
                    org.bili.rust.ui.MineLibraryHelper.addStackedLibraryRow(
                            PhoneMainActivity.this, mineLibraryContainer,
                            "查看全部收藏夹 (" + folders.size() + ")", "点击选择更多收藏夹", "", "全部",
                            PhoneMainActivity.this::loadFavFoldersAndOpen);
                    applyMineLibraryColumns();
                }
            }
            @Override public void onError(String message) {}
        });
    }

    @Override protected void onResume() {
        super.onResume();
        syncStatusBarForCurrentTab();
        refreshUnreadBadge();
        // Returning from the message center: server-side mark-read can lag
        // a beat, so re-pull once shortly after to sync the bell badge
        // (true count / hidden at 0 / capped 99+) with the message dots.
        badgeHandler.removeCallbacks(badgeRefreshRunnable);
        badgeHandler.postDelayed(badgeRefreshRunnable, 1800);
    }

    private long lastBadgeRetryMs;
    private void refreshUnreadBadge() {
        if (isFinishing() || isDestroyed()) return;
        View bellBadge = findViewById(R.id.tv_bell_badge);
        View v = findViewById(R.id.tv_messages_label);
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            if (v instanceof TextView) ((TextView) v).setText("消息中心");
            if (bellBadge != null) bellBadge.setVisibility(View.GONE);
            View drawerBadge = findViewById(R.id.tv_drawer_msg_badge);
            if (drawerBadge != null) drawerBadge.setVisibility(View.GONE);
            return;
        }
        repo.getUnreadCount(new BiliRepository.Callback<BiliModels.UnreadCount>() {
            @Override
            public void onSuccess(BiliModels.UnreadCount data) {
                if (isFinishing() || isDestroyed()) return;
                long shown = data != null ? org.bili.rust.ui.UnreadBadgeLogic.displayCount(
                        PhoneMainActivity.this, s.mid, data.total) : 0;
                if (shown > 0) {
                    String badge = org.bili.rust.ui.UnreadBadgeLogic.badgeText(shown);
                    if (bellBadge instanceof TextView) {
                        ((TextView) bellBadge).setText(badge);
                        bellBadge.setVisibility(View.VISIBLE);
                    }
                    View drawerBadge = findViewById(R.id.tv_drawer_msg_badge);
                    if (drawerBadge instanceof TextView) {
                        ((TextView) drawerBadge).setText(badge);
                        drawerBadge.setVisibility(View.VISIBLE);
                    }
                    if (v instanceof TextView) ((TextView) v).setText("消息中心 (" + badge + ")");
                } else {
                    if (v instanceof TextView) ((TextView) v).setText("消息中心");
                    if (bellBadge != null) bellBadge.setVisibility(View.GONE);
                    View drawerBadge = findViewById(R.id.tv_drawer_msg_badge);
                    if (drawerBadge != null) drawerBadge.setVisibility(View.GONE);
                }
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                long now = System.currentTimeMillis();
                if (now - lastBadgeRetryMs > 10000) {
                    lastBadgeRetryMs = now;
                    badgeHandler.removeCallbacks(badgeRefreshRunnable);
                    badgeHandler.postDelayed(badgeRefreshRunnable, 2000);
                }
            }
        });
    }

    private void openMineSublist(String title, Runnable loader) {
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先登录后查看" + title, Toast.LENGTH_SHORT).show();
            AuthHubDialog.showPhoneAuth(this, ns -> {
                refreshAccountUi();
                updateModeToggleUi();
                if (ns != null && ns.mid > 0) openMineSublist(title, loader);
            });
            return;
        }
        viewingSearch = false;
        viewingMineSublist = true;
        mineSublistKind = "观看历史".equals(title) ? 1 : (title != null && title.startsWith("收藏 · ") ? 2 : 0);
        lastMineLoader = loader;
        tvBrand.setText(title);
        applyTopBarForPage();
        minePanel.setVisibility(View.GONE);
        chipStrip.setVisibility(View.GONE);
        swipeRefresh.setVisibility(View.VISIBLE);
        applyResponsiveFeedLayout(cachedVideos);
        rvVideos.setAdapter(videoAdapter);
        loader.run();
    }

    private void loadHistory() {
        mineSublistKind = 1;
        historyMax = 0L;
        historyViewAt = 0L;
        historyHasMore = true;
        final int gen = feedRequestGen;
        repo.getHistoryPaged(0L, 0L, 24, new BiliRepository.Callback<BiliModels.HistoryPage>() {
            @Override public void onSuccess(BiliModels.HistoryPage page) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (page != null) {
                    historyMax = page.nextMax;
                    historyViewAt = page.nextViewAt;
                    historyHasMore = page.hasMore && historyMax > 0L;
                    videoCallback.onSuccess(page.items);
                } else {
                    historyHasMore = false;
                    videoCallback.onSuccess(java.util.Collections.emptyList());
                }
            }
            @Override public void onError(String message) {
                if (feedRequestGen == gen) videoCallback.onError(message);
            }
        });
    }

    private void openFavFolder(BiliModels.FavFolder f) {
        currentFavFolderId = f.id;
        favPage = 1;
        favHasMore = true;
        openMineSublist("收藏 · " + f.title, () -> {
            mineSublistKind = 2;
            favPage = 1;
            favHasMore = true;
            repo.getFavResources(currentFavFolderId, 1, 20, new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
                @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                    favHasMore = data != null && data.size() >= 20;
                    videoCallback.onSuccess(data);
                }
                @Override public void onError(String message) {
                    videoCallback.onError(message);
                }
            });
        });
    }

    private void loadWatchLater() {
        mineSublistKind = 0;
        repo.getWatchLater(videoCallback);
    }

    private void loadFavFoldersAndOpen() {
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先登录后查看我的收藏", Toast.LENGTH_SHORT).show();
            AuthHubDialog.showPhoneAuth(this, ns -> {
                refreshAccountUi();
                updateModeToggleUi();
                if (ns != null && ns.mid > 0) loadFavFoldersAndOpen();
            });
            return;
        }
        repo.getFavFolders(s.mid, new BiliRepository.Callback<List<BiliModels.FavFolder>>() {
            @Override
            public void onSuccess(List<BiliModels.FavFolder> folders) {
                if (isFinishing() || isDestroyed()) return;
                if (folders == null || folders.isEmpty()) {
                    org.bili.rust.ui.M3Feedback.snackbar(PhoneMainActivity.this, "暂无收藏夹", Toast.LENGTH_SHORT).show();
                    return;
                }
                String[] names = new String[folders.size()];
                for (int i = 0; i < folders.size(); i++) {
                    names[i] = folders.get(i).title + " (" + folders.get(i).mediaCount + ")";
                }
                new MaterialAlertDialogBuilder(PhoneMainActivity.this)
                        .setTitle("选择收藏夹")
                        .setItems(names, (d, which) -> {
                            BiliModels.FavFolder f = folders.get(which);
                            openFavFolder(f);
                        }).show();
            }

            @Override
            public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(PhoneMainActivity.this, "获取收藏夹失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void refreshAccountUi() {
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s != null && s.mid > 0) {
            String name = (s.uname != null && !s.uname.isEmpty()) ? s.uname : "已登录";
            tvAccountInfo.setText(name);
            if (tvMineLevel != null) {
                tvMineLevel.setVisibility(View.VISIBLE);
                tvMineLevel.setText("LV" + s.level);
                int lvColor = s.level >= 6 ? 0xFFE53935 : (s.level >= 4 ? 0xFFFF6D00 : (s.level >= 2 ? 0xFF43A047 : 0xFF888888));
                tvMineLevel.setTextColor(lvColor);
            }
            View senior = findViewById(R.id.tv_mine_senior);
            if (senior != null) senior.setVisibility(s.seniorMember ? View.VISIBLE : View.GONE);
            if (repo.isIncognito()) {
                tvCoreVersion.setText("无痕浏览已开启 · B币 " + formatCoins(s.bcoin)
                        + " · 硬币 " + formatCoins(s.coins));
            } else {
                tvCoreVersion.setText("B币 " + formatCoins(s.bcoin)
                        + "   硬币 " + formatCoins(s.coins));
            }
            if (pbMineExp != null) {
                pbMineExp.setVisibility(View.VISIBLE);
                long denom = s.nextExp > 0 ? s.nextExp : Math.max(1L, s.currentExp);
                int prog = (s.level >= 6 || s.currentExp >= denom) ? 1000 : (int) Math.max(20L, Math.min(1000L, (s.currentExp * 1000L) / denom));
                pbMineExp.setProgress(prog);
            }
            if (mineStatsRow != null) mineStatsRow.setVisibility(View.VISIBLE);
            if (tvStatDynamic != null) tvStatDynamic.setText(String.valueOf(s.dynamicCount));
            if (tvStatFollowing != null) tvStatFollowing.setText(String.valueOf(s.following));
            if (tvStatFollower != null) tvStatFollower.setText(String.valueOf(s.follower));
            btnQrLogin.setText("空间");
            org.bili.rust.ui.IconHelper.compoundEnd(btnQrLogin, org.bili.rust.ui.R.drawable.ic_line_chevron_right,
                    ThemeHelper.secondaryOnColor(ThemeHelper.mineCardTopColor(this)), 16);
            if (s.face != null && !s.face.isEmpty()) {
                ivTopAvatar.setVisibility(View.VISIBLE);
                tvTopAvatar.setVisibility(View.GONE);
                ImageLoader.loadCircle(ivTopAvatar, s.face);

                ivMineAvatar.setVisibility(View.VISIBLE);
                tvMineAvatar.setVisibility(View.GONE);
                ImageLoader.loadCircle(ivMineAvatar, s.face);
            } else {
                String first = name.substring(0, 1);
                ivTopAvatar.setVisibility(View.GONE);
                tvTopAvatar.setVisibility(View.VISIBLE);
                tvTopAvatar.setText(first);
                ivMineAvatar.setVisibility(View.GONE);
                tvMineAvatar.setVisibility(View.VISIBLE);
                tvMineAvatar.setText(first);
            }
        } else {
            tvAccountInfo.setText("未登录");
            tvCoreVersion.setText("登录后同步收藏与观看历史");
            if (tvMineLevel != null) tvMineLevel.setVisibility(View.GONE);
            View tvMineSeniorOut = findViewById(R.id.tv_mine_senior);
            if (tvMineSeniorOut != null) tvMineSeniorOut.setVisibility(View.GONE);
            if (pbMineExp != null) pbMineExp.setVisibility(View.GONE);
            if (mineStatsRow != null) mineStatsRow.setVisibility(View.GONE);
            btnQrLogin.setText("登录");
            org.bili.rust.ui.IconHelper.clearCompound(btnQrLogin);
            ivTopAvatar.setVisibility(View.GONE);
            tvTopAvatar.setVisibility(View.VISIBLE);
            tvTopAvatar.setText("游");
            ivMineAvatar.setVisibility(View.GONE);
            tvMineAvatar.setVisibility(View.VISIBLE);
            tvMineAvatar.setText("B");
        }
    }

    private static String formatCoins(double coins) {
        if (Math.abs(coins - Math.rint(coins)) < 0.05) {
            return String.valueOf((long) Math.rint(coins));
        }
        return String.format(java.util.Locale.US, "%.1f", coins);
    }

    /**
     * Differentiated top bar per page (search box only on home):
     * home = menu + search + bell + avatar (+ category chips);
     * dynamic = menu + 关注 + refresh; live = menu + 直播 + refresh;
     * mine = no shared bar at all (its own icon row starts the page);
     * search results / mine sublists = back + title.
     * Bar height stays 54dp where present, so content start never shifts
     * between home/dynamic/live; mine reclaims the bar height.
     */
    private void applyTopBarForPage() {
        View appBar = findViewById(R.id.app_bar);
        View menu = findViewById(R.id.btn_menu);
        View search = findViewById(R.id.btn_top_search);
        View bell = findViewById(R.id.btn_top_bell);
        View action = findViewById(R.id.btn_top_action);
        // Final per-page top bars: home=search+chips, dynamic=category
        // tabs+plus (feed header is the top), live=title only,
        // mine=icon row + account block. No shared search bar squeezing
        // the dynamic/mine pages down.
        boolean ownTop = (currentTab == R.id.nav_mine || currentTab == R.id.nav_dynamic)
                && !viewingMineSublist && !viewingSearch;
        if (appBar != null) appBar.setVisibility(ownTop ? View.GONE : View.VISIBLE);
        // AppBarLayout.ScrollingViewBehavior keeps a top offset equal to
        // the bar height even when the bar is GONE, leaving a blank band
        // above mine/dynamic. Clear it on own-top pages, restore else.
        for (int id : new int[]{R.id.swipe_refresh, R.id.mine_panel}) {
            View v = findViewById(id);
            if (v == null) continue;
            androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams lp =
                    (androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams) v.getLayoutParams();
            boolean changed = false;
            if (ownTop) {
                if (lp.getBehavior() != null) {
                    lp.setBehavior(null);
                    changed = true;
                }
                if (lp.topMargin != 0) {
                    lp.topMargin = 0;
                    changed = true;
                }
            } else if (lp.getBehavior() == null) {
                lp.setBehavior(new com.google.android.material.appbar.AppBarLayout.ScrollingViewBehavior());
                changed = true;
            }
            if (changed) v.setLayoutParams(lp);
        }
        if (ownTop) {
            applyFeedSafeInsets();
            syncStatusBarForCurrentTab();
            return;
        }
        boolean home = currentTab == R.id.nav_home && !viewingSearch && !viewingMineSublist;
        boolean titled = !home;
        if (tvBrand != null) tvBrand.setVisibility(titled ? View.VISIBLE : View.GONE);
        if (search != null) search.setVisibility(home ? View.VISIBLE : View.GONE);
        if (bell != null) bell.setVisibility(home ? View.VISIBLE : View.GONE);
        if (btnTopAvatar != null) btnTopAvatar.setVisibility(home ? View.VISIBLE : View.GONE);
        if (action != null) action.setVisibility(View.GONE);
        if (menu instanceof ImageView) {
            boolean back = viewingSearch || viewingMineSublist;
            ((ImageView) menu).setImageResource(back
                    ? org.bili.rust.ui.R.drawable.ic_line_chevron_left
                    : org.bili.rust.ui.R.drawable.ic_bili_menu);
            ImageView ivBell = findViewById(R.id.iv_top_bell);
            ImageView ivAction = action instanceof ImageView ? (ImageView) action : null;
            ThemeHelper.applyHeaderTint(this, tvBrand, (ImageView) menu, ivBell, ivAction);
            menu.setContentDescription(back ? "返回" : "打开菜单");
        }
        applyFeedSafeInsets();
        syncStatusBarForCurrentTab();
    }

    private void updateTabVisibility() {
        viewingSearch = false;
        if (currentTab == R.id.nav_mine && !viewingMineSublist) {
            org.bili.rust.ui.MotionHelper.reset(rvVideos);
            boolean wasHidden = minePanel.getVisibility() != View.VISIBLE;
            minePanel.setVisibility(View.VISIBLE);
            if (wasHidden) org.bili.rust.ui.MotionHelper.softReveal(minePanel);
            swipeRefresh.setVisibility(View.GONE);
            chipStrip.setVisibility(View.GONE);
            tvBrand.setText("我的");
            refreshMineLibrary();
        } else {
            minePanel.setVisibility(View.GONE);
            swipeRefresh.setVisibility(View.VISIBLE);
            chipStrip.setVisibility(currentTab == R.id.nav_home ? View.VISIBLE : View.GONE);
            if (currentTab == R.id.nav_home) tvBrand.setText("发现");
            else if (currentTab == R.id.nav_dynamic) tvBrand.setText("关注");
            else if (currentTab == R.id.nav_live) tvBrand.setText("直播");
        }
        applyTopBarForPage();
        updateColumnTipUi();
    }

    private void advanceAndReload() {
        if (currentTab == R.id.nav_home) {
            if (homeFilter == 2) livePage = (livePage % 10) + 1;
            else if (homeFilter == 1) popularPage = (popularPage % 15) + 1;
            else if (homeFilter == 3 && selectedRegionRid == 13) {
                bangumiPage = (bangumiPage % 8) + 1;
                bangumiSectionsCache = null;
            }
            else if (homeFilter == 3) regionPage = (regionPage % 15) + 1;
            else freshIdx++;
        } else if (currentTab == R.id.nav_live) {
            livePage = (livePage % 10) + 1;
        }
        reloadCurrentTab();
    }

    private void reloadCurrentTab() {
        reloadCurrentTab(true);
    }

    private void reloadCurrentTab(boolean animateFade) {
        loadingMore = false;
        consecutiveEmptyAppends = 0;
        loadMoreRetries = 0;
        if (animateFade && currentTab != R.id.nav_dynamic) {
            org.bili.rust.ui.MotionHelper.softReveal(rvVideos);
        } else if (rvVideos != null) {
            rvVideos.animate().cancel();
            rvVideos.setAlpha(1f);
        }
        final int gen = ++feedRequestGen;
        if (viewingSearch && lastSearchQuery != null && !lastSearchQuery.isEmpty()) {
            searchPage = 1;
            currentListMode = VideoActionSheetHelper.ContextMode.FEED;
            if (rvVideos.getAdapter() != videoAdapter) rvVideos.setAdapter(videoAdapter);
            repo.searchVideosOrdered(lastSearchQuery, 1, lastSearchOrder, newVideoCallback(gen));
            return;
        }
        if (!viewingMineSublist) {
            currentListMode = VideoActionSheetHelper.ContextMode.FEED;
        }
        if (currentTab == R.id.nav_home) {
            if (homeFilter == 2) {
                if (rvVideos.getAdapter() != liveAdapter) rvVideos.setAdapter(liveAdapter);
                repo.getLiveRooms(livePage, 24, newLiveCallback(gen));
            } else if (homeFilter == 3 && selectedRegionRid == 13) {
                loadBangumiPage(gen);
            } else {
                if (rvVideos.getAdapter() != videoAdapter) rvVideos.setAdapter(videoAdapter);
                if (homeFilter == 1) {
                    repo.getPopular(popularPage, 20, newVideoCallback(gen));
                } else if (homeFilter == 3 && selectedRegionRid > 0) {
                    repo.getRegionFeed(selectedRegionRid, regionPage, 20, newVideoCallback(gen));
                } else {
                    repo.getHomeFeed(freshIdx, 20, newVideoCallback(gen));
                }
            }
        } else if (currentTab == R.id.nav_dynamic) {
            BiliModels.AccountSession sess = repo.getSavedSession();
            if (sess == null || sess.mid <= 0) {
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                if (!(rvVideos.getLayoutManager() instanceof org.bili.rust.ui.SmoothFeedHelper.SmoothLinearLayoutManager)) {
                    rvVideos.setLayoutManager(new org.bili.rust.ui.SmoothFeedHelper.SmoothLinearLayoutManager(this));
                }
                if (rvVideos.getAdapter() != dynamicAdapter) rvVideos.setAdapter(dynamicAdapter);
                dynamicAdapter.setGuestPrompt(true, this::openAuthHub);
                return;
            }
            dynamicAdapter.setGuestPrompt(false, null);
            dynamicOffset = "";
            dynamicHasMore = true;
            if (!(rvVideos.getLayoutManager() instanceof org.bili.rust.ui.SmoothFeedHelper.SmoothLinearLayoutManager)) {
                rvVideos.setLayoutManager(new org.bili.rust.ui.SmoothFeedHelper.SmoothLinearLayoutManager(this));
            }
            if (rvVideos.getAdapter() != dynamicAdapter) rvVideos.setAdapter(dynamicAdapter);
            repo.getDynamicFeed("", org.bili.rust.ui.DynamicFeedLogic.serverTypeForTab(dynamicFeedType), new BiliRepository.Callback<BiliModels.DynamicFeedPage>() {
                @Override public void onSuccess(BiliModels.DynamicFeedPage data) {
                    if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                    dynamicOffset = data.offset != null ? data.offset : "";
                    dynamicHasMore = data.hasMore && !dynamicOffset.isEmpty();
                    cachedVideos = data.items;
                    dynamicAdapter.setData(data.upList, data.liveUpCount, data.dynamics);
                    if (data.dynamics.isEmpty()) {
                        org.bili.rust.ui.M3Feedback.snackbar(PhoneMainActivity.this, "暂无关注动态，下拉刷新试试", Toast.LENGTH_SHORT).show();
                    }
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                    org.bili.rust.ui.M3Feedback.snackbar(PhoneMainActivity.this, "动态加载失败: " + message, Toast.LENGTH_SHORT).show();
                }
            });
        } else if (currentTab == R.id.nav_live) {
            if (rvVideos.getAdapter() != liveAdapter) rvVideos.setAdapter(liveAdapter);
            repo.getLiveRooms(livePage, 24, newLiveCallback(gen));
        } else if (viewingMineSublist && lastMineLoader != null) {
            lastMineLoader.run();
        }
    }


    private void ensureBangumiAdapterAttached() {
        if (bangumiAdapter == null) {
            bangumiAdapter = new org.bili.rust.ui.BangumiAdapter(
                    new org.bili.rust.ui.BangumiAdapter.Listener() {
                @Override public void onSubTab(int index) {
                    bangumiSubTab = index;
                    bangumiPage = 1;
                    bangumiAdapter.setSubTab(index);
                    loadBangumiPage(++feedRequestGen);
                }
                @Override public void onEntry(String label) {
                    String target = null;
                    if ("热门榜".equals(label)) target = "正在热播";
                    else if ("本周推荐".equals(label)) target = "大家都说好";
                    else if ("时间表".equals(label)) target = "更新时间表";
                    if (target != null) {
                        int pos = bangumiAdapter.sectionPosition(target);
                        if (pos >= 0) { rvVideos.smoothScrollToPosition(pos); return; }
                    }
                    org.bili.rust.ui.M3Feedback.snackbar(PhoneMainActivity.this,
                            label + "：暂无数据", Toast.LENGTH_SHORT).show();
                }
                @Override public void onItem(BiliModels.BangumiItem item) {
                    if (item.epId <= 0 && item.score != null && item.score.startsWith("BV")) {
                        BiliModels.VideoCard c = new BiliModels.VideoCard();
                        c.bvid = item.score; c.title = item.title; c.pic = item.cover;
                        openPlayer(c);
                        return;
                    }
                    org.bili.rust.ui.BangumiDetailDialog.show(PhoneMainActivity.this, item,
                            c -> openPlayer(c));
                }
            });
        }
        java.util.List<org.bili.rust.ui.RoamingRuntimeHelper.ExtraBangumiTab> extraTabs =
                org.bili.rust.ui.RoamingRuntimeHelper.getEnabledBangumiTabs(UiPrefs.get(this));
        java.util.List<String> extraLabels = new java.util.ArrayList<>();
        for (org.bili.rust.ui.RoamingRuntimeHelper.ExtraBangumiTab et : extraTabs) extraLabels.add(et.label);
        bangumiAdapter.setExtraTabs(extraLabels);
        bangumiAdapter.setSubTab(bangumiSubTab);
        final int bSpan = computeBangumiSpan();
        if (bangumiLayoutManager == null) {
            bangumiLayoutManager = new androidx.recyclerview.widget.GridLayoutManager(this, bSpan);
            bangumiLayoutManager.setSpanSizeLookup(new androidx.recyclerview.widget.GridLayoutManager.SpanSizeLookup() {
                @Override public int getSpanSize(int position) {
                    return bangumiAdapter.isFullSpan(position) ? bangumiLayoutManager.getSpanCount() : 1;
                }
            });
        } else if (bangumiLayoutManager.getSpanCount() != bSpan) {
            bangumiLayoutManager.setSpanCount(bSpan);
        }
        if (rvVideos.getLayoutManager() != bangumiLayoutManager) {
            rvVideos.setLayoutManager(bangumiLayoutManager);
        }
        if (rvVideos.getAdapter() != bangumiAdapter) {
            rvVideos.setAdapter(bangumiAdapter);
        }
    }

    /** Official-style bangumi page (real PGC sections with pagination on pull-to-refresh). */
    private void loadBangumiPage(final int gen) {
        ensureBangumiAdapterAttached();
        bangumiHasMore = true;
        if (bangumiSubTab == 2 || bangumiSubTab == 3) {
            if (bangumiSubTab == 3) { repo.searchVideosOrdered(org.bili.rust.ui.BiliRegions.KIDS_FALLBACK_QUERY, bangumiPage, "totalrank", upCallback(gen)); return; }
            repo.getRegionFeed(1, bangumiPage, 24, upCallback(gen));
            return;
        }
        java.util.List<org.bili.rust.ui.RoamingRuntimeHelper.ExtraBangumiTab> extraTabs =
                org.bili.rust.ui.RoamingRuntimeHelper.getEnabledBangumiTabs(UiPrefs.get(this));
        if (bangumiSubTab >= 4 && bangumiSubTab - 4 < extraTabs.size()) {
            org.bili.rust.ui.RoamingRuntimeHelper.ExtraBangumiTab et = extraTabs.get(bangumiSubTab - 4);
            repo.getRoamingBangumiSections(et.area, et.seasonType, bangumiPage,
                    new BiliRepository.Callback<java.util.List<BiliModels.BangumiSection>>() {
                @Override public void onSuccess(java.util.List<BiliModels.BangumiSection> data) {
                    if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                    bangumiAdapter.setSections(data);
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                    org.bili.rust.ui.M3Feedback.snackbar(PhoneMainActivity.this,
                            et.label + "加载失败: " + message, Toast.LENGTH_SHORT).show();
                }
            });
            return;
        }
        int seasonType = bangumiSubTab == 1 ? 4 : 1;
        repo.getBangumiSections(seasonType, bangumiPage,
                new BiliRepository.Callback<java.util.List<BiliModels.BangumiSection>>() {
            @Override public void onSuccess(java.util.List<BiliModels.BangumiSection> data) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                if (bangumiSubTab == 0 && data != null && !data.isEmpty()) {
                    bangumiSectionsCache = data;
                }
                bangumiAdapter.setSections(data);
                preloadAdjacentHomeTabs();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                org.bili.rust.ui.M3Feedback.snackbar(PhoneMainActivity.this,
                        "番剧加载失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }


    private BiliRepository.Callback<java.util.List<BiliModels.VideoCard>> upCallback(final int gen) {
        return new BiliRepository.Callback<java.util.List<BiliModels.VideoCard>>() {
                @Override public void onSuccess(java.util.List<BiliModels.VideoCard> data) {
                    if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                    BiliModels.BangumiSection s = new BiliModels.BangumiSection();
                    s.title = bangumiSubTab == 3 ? "少儿" : "UP动画";
                    for (BiliModels.VideoCard v : data) {
                        BiliModels.BangumiItem b = new BiliModels.BangumiItem();
                        b.title = v.title; b.cover = v.pic; b.stat = v.ownerName;
                        b.indexShow = ""; b.epId = 0; b.seasonId = 0;
                        // Carry bvid in badge-free field via title click path:
                        b.score = v.bvid;
                        s.items.add(b);
                    }
                    bangumiAdapter.setSections(java.util.Collections.singletonList(s));
                }
                @Override public void onError(String message) {
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                }
                    };
    }

    private void loadMoreCurrentTab() {
        if (loadingMore) return;
        if (viewingMineSublist) {
            final int gen = feedRequestGen;
            if (mineSublistKind == 1) {
                if (!historyHasMore || historyMax <= 0L) return;
                loadingMore = true;
                repo.getHistoryPaged(historyMax, historyViewAt, 24, new BiliRepository.Callback<BiliModels.HistoryPage>() {
                    @Override public void onSuccess(BiliModels.HistoryPage page) {
                        if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                        loadingMore = false;
                        if (page != null) {
                            historyMax = page.nextMax;
                            historyViewAt = page.nextViewAt;
                            historyHasMore = page.hasMore && historyMax > 0L;
                            if (page.items != null && !page.items.isEmpty()) {
                                cachedVideos.addAll(page.items);
                                videoAdapter.appendItems(page.items);
                            }
                        } else {
                            historyHasMore = false;
                        }
                    }
                    @Override public void onError(String message) {
                        if (feedRequestGen == gen) loadingMore = false;
                    }
                });
            } else if (mineSublistKind == 2) {
                if (!favHasMore || currentFavFolderId <= 0L) return;
                loadingMore = true;
                final int nextFav = favPage + 1;
                repo.getFavResources(currentFavFolderId, nextFav, 20, newVideoAppendCallback(gen, () -> favPage = nextFav));
            }
            return;
        }
        if (!viewingSearch && currentTab == R.id.nav_home && homeFilter == 3 && selectedRegionRid == 13) {
            if (bangumiSubTab != 2 && bangumiSubTab != 3) return;
            if (!bangumiHasMore) return;
            loadingMore = true;
            final int gen = feedRequestGen;
            final int nextPage = bangumiPage + 1;
            BiliRepository.Callback<java.util.List<BiliModels.VideoCard>> cb =
                    new BiliRepository.Callback<java.util.List<BiliModels.VideoCard>>() {
                @Override public void onSuccess(java.util.List<BiliModels.VideoCard> data) {
                    if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                    loadingMore = false;
                    if (data == null || data.isEmpty()) { bangumiHasMore = false; return; }
                    bangumiPage = nextPage;
                    java.util.List<BiliModels.BangumiItem> more = new java.util.ArrayList<>();
                    for (BiliModels.VideoCard v : data) {
                        BiliModels.BangumiItem b = new BiliModels.BangumiItem();
                        b.title = v.title; b.cover = v.pic; b.stat = v.ownerName;
                        b.indexShow = ""; b.epId = 0; b.seasonId = 0; b.score = v.bvid;
                        more.add(b);
                    }
                    bangumiAdapter.appendItemsToLastSection(more);
                }
                @Override public void onError(String message) {
                    if (feedRequestGen == gen) loadingMore = false;
                }
            };
            if (bangumiSubTab == 3) repo.searchVideosOrdered(org.bili.rust.ui.BiliRegions.KIDS_FALLBACK_QUERY, nextPage, "totalrank", cb);
            else repo.getRegionFeed(1, nextPage, 24, cb);
            return;
        }
        loadingMore = true;
        final int gen = feedRequestGen;
        // Cursor commits only on success: a failed page is retried
        // with the same cursor instead of being silently skipped.
        if (viewingSearch && lastSearchQuery != null && !lastSearchQuery.isEmpty()) {
            final int next = searchPage + 1;
            repo.searchVideosOrdered(lastSearchQuery, next, lastSearchOrder,
                    newVideoAppendCallback(gen, () -> searchPage = next));
            return;
        }
        if (currentTab == R.id.nav_home) {
            if (homeFilter == 2) {
                final int next = livePage + 1;
                repo.getLiveRooms(next, 24, newLiveAppendCallback(gen, () -> livePage = next));
            } else if (homeFilter == 1) {
                final int next = popularPage + 1;
                repo.getPopular(next, 20, newVideoAppendCallback(gen, () -> popularPage = next));
            } else if (homeFilter == 3 && selectedRegionRid > 0) {
                final int next = regionPage + 1;
                repo.getRegionFeed(selectedRegionRid, next, 20,
                        newVideoAppendCallback(gen, () -> regionPage = next));
            } else {
                final int next = freshIdx + 1;
                repo.getHomeFeed(next, 20, newVideoAppendCallback(gen, () -> freshIdx = next));
            }
        } else if (currentTab == R.id.nav_dynamic) {
            if (!dynamicHasMore || dynamicOffset.isEmpty()) {
                loadingMore = false;
                return;
            }
            repo.getDynamicFeed(dynamicOffset, org.bili.rust.ui.DynamicFeedLogic.serverTypeForTab(dynamicFeedType), new BiliRepository.Callback<BiliModels.DynamicFeedPage>() {
                @Override public void onSuccess(BiliModels.DynamicFeedPage data) {
                    if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                    loadingMore = false;
                    loadMoreRetries = 0;
                    dynamicOffset = data.offset != null ? data.offset : "";
                    dynamicHasMore = data.hasMore && !dynamicOffset.isEmpty();
                    int added = dynamicAdapter.appendItems(data.dynamics);
                    afterAppend(gen, added);
                }
                @Override public void onError(String message) {
                    onAppendError(gen);
                }
            });
        } else if (currentTab == R.id.nav_live) {
            final int next = livePage + 1;
            repo.getLiveRooms(next, 24, newLiveAppendCallback(gen, () -> livePage = next));
        } else {
            loadingMore = false;
        }
    }

    /** Empty append (duplicate page / all filtered): chain to the next
     *  cursor a bounded number of times instead of stalling. */
    private void afterAppend(int gen, int added) {
        if (added > 0) {
            consecutiveEmptyAppends = 0;
            return;
        }
        consecutiveEmptyAppends++;
        if (org.bili.rust.ui.FeedPagingLogic.shouldChainAfterEmptyAppend(
                added, consecutiveEmptyAppends - 1) && feedRequestGen == gen) {
            rvVideos.post(this::loadMoreCurrentTab);
        }
    }

    /** Failure: retry the same uncommitted cursor with backoff,
     *  bounded; afterwards the next scroll can try again. */
    private void onAppendError(int gen) {
        if (feedRequestGen != gen) return;
        if (org.bili.rust.ui.FeedPagingLogic.shouldRetryAfterError(loadMoreRetries)) {
            long delay = org.bili.rust.ui.FeedPagingLogic.retryDelayMs(loadMoreRetries);
            loadMoreRetries++;
            rvVideos.postDelayed(() -> {
                if (feedRequestGen != gen) { loadingMore = false; return; }
                loadingMore = false;
                loadMoreCurrentTab();
            }, delay);
        } else {
            loadingMore = false;
            loadMoreRetries = 0;
        }
    }

    private void performSearch() {
        String kw = etSearch.getText().toString().trim();
        performSearchOrdered(kw, lastSearchOrder);
    }

    private void performSearchOrdered(String kw, String order) {
        if (kw == null || kw.trim().isEmpty()) return;
        kw = kw.trim();
        lastSearchQuery = kw;
        lastSearchOrder = order != null ? order : "totalrank";
        viewingSearch = true;
        viewingMineSublist = false;
        searchPage = 1;
        currentListMode = VideoActionSheetHelper.ContextMode.FEED;
        searchBar.setVisibility(View.GONE);
        swipeRefresh.setVisibility(View.VISIBLE);
        rvVideos.setVisibility(View.VISIBLE);
        minePanel.setVisibility(View.GONE);
        applyResponsiveFeedLayout(cachedVideos);
        rvVideos.setAdapter(videoAdapter);
        tvBrand.setText("搜索 · " + kw);
        chipStrip.setVisibility(View.GONE);
        applyTopBarForPage();
        if (kw.startsWith("BV") && kw.length() >= 10) {
            BiliModels.VideoCard direct = new BiliModels.VideoCard();
            direct.bvid = kw;
            direct.title = kw;
            openPlayer(direct);
            return;
        }
        final int gen = ++feedRequestGen;
        repo.searchVideosOrdered(kw, 1, lastSearchOrder, newVideoCallback(gen));
    }

    private BiliRepository.Callback<List<BiliModels.VideoCard>> newVideoCallback(int gen) {
        return new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                List<BiliModels.VideoCard> filtered = currentListMode == VideoActionSheetHelper.ContextMode.FEED
                        ? filterBlocked(data) : data;
                cachedVideos = filtered;
                videoAdapter.setItems(filtered);
                if (currentTab == R.id.nav_home && !filtered.isEmpty()
                        && !(homeFilter == 3 && selectedRegionRid == 13)) {
                    homeTabCache.put(homeFilter + ":" + selectedRegionRid, filtered);
                    preloadAdjacentHomeTabs();
                }
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                org.bili.rust.ui.M3Feedback.snackbar(PhoneMainActivity.this, "加载失败: " + message, Toast.LENGTH_SHORT).show();
            }
        };
    }

    private BiliRepository.Callback<List<BiliModels.LiveRoomCard>> newLiveCallback(int gen) {
        return new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
            @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                liveAdapter.setItems(data);
                if (currentTab == R.id.nav_home && data != null && !data.isEmpty()) {
                    if (livePage == 1) liveTabCache = data;
                    preloadAdjacentHomeTabs();
                }
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                org.bili.rust.ui.M3Feedback.snackbar(PhoneMainActivity.this, "直播加载失败: " + message, Toast.LENGTH_SHORT).show();
            }
        };
    }

    private BiliRepository.Callback<List<BiliModels.VideoCard>> newVideoAppendCallback(int gen, Runnable commitCursor) {
        return new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                loadingMore = false;
                loadMoreRetries = 0;
                if (commitCursor != null) commitCursor.run();
                List<BiliModels.VideoCard> filtered = currentListMode == VideoActionSheetHelper.ContextMode.FEED
                        ? filterBlocked(data) : data;
                int added = videoAdapter.appendItems(filtered);
                cachedVideos = videoAdapter.snapshotItems();
                afterAppend(gen, added);
            }
            @Override public void onError(String message) {
                onAppendError(gen);
            }
        };
    }

    private BiliRepository.Callback<List<BiliModels.LiveRoomCard>> newLiveAppendCallback(int gen, Runnable commitCursor) {
        return new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
            @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                loadingMore = false;
                loadMoreRetries = 0;
                if (commitCursor != null) commitCursor.run();
                int added = liveAdapter.appendItems(data);
                afterAppend(gen, added);
            }
            @Override public void onError(String message) {
                onAppendError(gen);
            }
        };
    }

    private final BiliRepository.Callback<List<BiliModels.VideoCard>> videoCallback =
            new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
                @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                    if (isFinishing() || isDestroyed()) return;
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                    List<BiliModels.VideoCard> filtered = currentListMode == VideoActionSheetHelper.ContextMode.FEED
                            ? filterBlocked(data) : data;
                    cachedVideos = filtered;
                    videoAdapter.setItems(filtered);
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed()) return;
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                    org.bili.rust.ui.M3Feedback.snackbar(PhoneMainActivity.this, "加载失败: " + message, Toast.LENGTH_SHORT).show();
                }
            };

    private final BiliRepository.Callback<List<BiliModels.LiveRoomCard>> liveCallback =
            new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
                @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                    if (isFinishing() || isDestroyed()) return;
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                    liveAdapter.setItems(data);
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed()) return;
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                    org.bili.rust.ui.M3Feedback.snackbar(PhoneMainActivity.this, "直播加载失败: " + message, Toast.LENGTH_SHORT).show();
                }
            };

    private final BiliRepository.Callback<List<BiliModels.VideoCard>> videoAppendCallback =
            new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
                @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                    if (isFinishing() || isDestroyed()) return;
                    loadingMore = false;
                    List<BiliModels.VideoCard> filtered = currentListMode == VideoActionSheetHelper.ContextMode.FEED
                            ? filterBlocked(data) : data;
                    videoAdapter.appendItems(filtered);
                    cachedVideos = videoAdapter.snapshotItems();
                }
                @Override public void onError(String message) { loadingMore = false; }
            };

    private final BiliRepository.Callback<List<BiliModels.LiveRoomCard>> liveAppendCallback =
            new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
                @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                    if (isFinishing() || isDestroyed()) return;
                    loadingMore = false;
                    liveAdapter.appendItems(data);
                }
                @Override public void onError(String message) { loadingMore = false; }
            };

    private void openPlayer(BiliModels.VideoCard card) {
        openPlayer(card, false);
    }

    private void openPlayer(BiliModels.VideoCard card, boolean openComments) {
        Intent i = new Intent(this, PhonePlayerActivity.class);
        i.putExtra("bvid", card.bvid);
        i.putExtra("title", card.title);
        if (card.startMs > 0) i.putExtra("pos_ms", card.startMs);
        if (card.seasonId > 0) i.putExtra("season_id", card.seasonId);
        if (card.epId > 0) i.putExtra("ep_id", card.epId);
        if (openComments) i.putExtra("open_comments", true);
        org.bili.rust.ui.MotionHelper.startWithSlide(this, i);
    }

    private void openLivePlayer(BiliModels.LiveRoomCard room) {
        Intent i = new Intent(this, PhonePlayerActivity.class);
        i.putExtra("live_room_id", room.roomId);
        i.putExtra("title", room.title);
        i.putExtra("live_uname", room.uname);
        org.bili.rust.ui.MotionHelper.startWithSlide(this, i);
    }

    @Override
    public void onBackPressed() {
        if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
            drawerLayout.closeDrawers();
            return;
        }
        if (viewingSearch) {
            viewingSearch = false;
            updateTabVisibility();
            reloadCurrentTab();
            return;
        }
        if (viewingMineSublist) {
            viewingMineSublist = false;
            updateTabVisibility();
            applyResponsiveFeedLayout(cachedVideos);
            if (currentTab == R.id.nav_dynamic) reloadCurrentTab();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        badgeHandler.removeCallbacksAndMessages(null);
        cancelHomeSwipeAnimations();
        super.onDestroy();
    }
}
