package org.bili.rust.tablet;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.navigationrail.NavigationRailView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;
import org.bili.rust.ui.AuthHubDialog;
import org.bili.rust.ui.DisplaySafeAreaHelper;
import org.bili.rust.ui.DynamicFeedAdapter;
import org.bili.rust.ui.ImageLoader;
import org.bili.rust.ui.LiveRoomAdapter;
import org.bili.rust.ui.SettingsCenterDialog;
import org.bili.rust.ui.ThemeHelper;
import org.bili.rust.ui.TopBarInsetLogic;
import org.bili.rust.ui.UiPrefs;
import org.bili.rust.ui.VideoCardAdapter;

import java.util.List;

public final class TabletMainActivity extends AppCompatActivity {
    private BiliRepository repo;
    private VideoCardAdapter videoAdapter;
    private LiveRoomAdapter liveAdapter;
    private DynamicFeedAdapter dynamicAdapter;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvVideos;
    private org.bili.rust.ui.BangumiAdapter bangumiAdapter;
    private androidx.recyclerview.widget.GridLayoutManager bangumiLayoutManager;
    private int bangumiSubTab = 0;
    private int bangumiPage = 1;
    private boolean bangumiHasMore = true;

    private int computeBangumiSpan() {
        float w = contentWidthDp();
        return Math.max(2, Math.min(6, Math.round(w / 120f)));
    }
    private View minePanel;
    private TextView tvHeader;
    private TextView tvAccount;
    private TextView tvTabletLevel, tvTabletCoinsExp;
    private com.google.android.material.progressindicator.LinearProgressIndicator pbTabletExp;
    private View tabletStatsRow;
    private TextView tvTabletStatDynamic, tvTabletStatFollowing, tvTabletStatFollower;
    private TextView btnTabletMode;
    private View btnTabletQr;
    private TextView tvTabletQrLabel;
    private ImageView ivTabletAvatar;
    private ImageView ivTabletMineAvatar;
    private RecyclerView rvTabletHistory;
    private View tvTabletHistoryEmpty;
    private android.widget.LinearLayout tabletLibraryContainer;
    private org.bili.rust.ui.MineLibraryHelper.HistoryStripAdapter tabletHistoryAdapter;
    private EditText etSearch;
    private View tabletRegionStrip;
    private android.widget.LinearLayout tabletRegionContainer;
    private android.animation.ValueAnimator tabletRegionScrollAnimator;
    private View tabletColumnTipBar;
    private View tabletStatusBarScrim;
    private int safeInsetLeft, safeInsetTop, safeInsetRight, safeInsetBottom;

    private int currentTab = R.id.rail_home;
    private int selectedRegionRid = 0;
    private static final String STATE_TAB = "tablet_current_tab";
    private static final String STATE_REGION_RID = "tablet_region_rid";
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
    private int feedRequestGen = 0;
    private boolean viewingMineSublist = false;
    private int mineSublistKind = 0; // 0=none/watch_later, 1=history, 2=fav
    private long currentFavFolderId = 0L;
    private int favPage = 1;
    private boolean favHasMore = false;
    private long historyMax = 0L;
    private long historyViewAt = 0L;
    private boolean historyHasMore = false;
    private boolean viewingSearch = false;
    private int searchPage = 1;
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
        if (savedInstanceState != null) {
            currentTab = savedInstanceState.getInt(STATE_TAB, R.id.rail_home);
            selectedRegionRid = savedInstanceState.getInt(STATE_REGION_RID, 0);
        }
        org.bili.rust.ui.MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_tablet_main);
        applySidebarWidth();

        View root = findViewById(R.id.tablet_root);
        tabletStatusBarScrim = findViewById(R.id.tablet_status_bar_scrim);
        if (tabletStatusBarScrim != null) {
            int initTop = TopBarInsetLogic.scrimHeightPx(getStatusBarHeightFallbackPx());
            android.view.ViewGroup.LayoutParams scrimLp = tabletStatusBarScrim.getLayoutParams();
            if (scrimLp != null && initTop > 0) {
                scrimLp.height = initTop;
                tabletStatusBarScrim.setLayoutParams(scrimLp);
            }
            safeInsetTop = initTop;
        }
        final View sideInset = findViewById(R.id.tablet_sidebar);
        final View topBarInset = findViewById(R.id.tablet_top_bar);
        final View regionStripInset = findViewById(R.id.tablet_region_strip);
        final View cardAccountInset = findViewById(R.id.tablet_card_account);
        final View mineBodyInset = findViewById(R.id.tablet_mine_body);
        final View minePanelInset = findViewById(R.id.tablet_mine_panel);
        final int sideL = sideInset != null ? sideInset.getPaddingLeft() : 0;
        final int sideT = sideInset != null ? sideInset.getPaddingTop() : 0;
        final int sideR = sideInset != null ? sideInset.getPaddingRight() : 0;
        final int sideB = sideInset != null ? sideInset.getPaddingBottom() : 0;
        final int topL = topBarInset != null ? topBarInset.getPaddingLeft() : 0;
        final int topT = topBarInset != null ? topBarInset.getPaddingTop() : 0;
        final int topR = topBarInset != null ? topBarInset.getPaddingRight() : 0;
        final int topB = topBarInset != null ? topBarInset.getPaddingBottom() : 0;
        final int regL = regionStripInset != null ? regionStripInset.getPaddingLeft() : 0;
        final int regT = regionStripInset != null ? regionStripInset.getPaddingTop() : 0;
        final int regR = regionStripInset != null ? regionStripInset.getPaddingRight() : 0;
        final int regB = regionStripInset != null ? regionStripInset.getPaddingBottom() : 0;
        final int cardT = cardAccountInset != null ? cardAccountInset.getPaddingTop() : 0;
        final int cardB = cardAccountInset != null ? cardAccountInset.getPaddingBottom() : 0;
        final int bodyT = mineBodyInset != null ? mineBodyInset.getPaddingTop() : 0;
        final int bodyB = mineBodyInset != null ? mineBodyInset.getPaddingBottom() : 0;
        final int mineB = minePanelInset != null ? minePanelInset.getPaddingBottom() : 0;
        DisplaySafeAreaHelper.listenSafeInsets(root, (l, t, r, b) -> {
            int effectiveTop = TopBarInsetLogic.effectiveStatusBarInsetPx(t, getStatusBarHeightFallbackPx());
            safeInsetLeft = l;
            safeInsetTop = effectiveTop;
            safeInsetRight = r;
            safeInsetBottom = b;
            if (tabletStatusBarScrim != null) {
                int h = TopBarInsetLogic.scrimHeightPx(effectiveTop);
                android.view.ViewGroup.LayoutParams lp = tabletStatusBarScrim.getLayoutParams();
                if (lp != null && lp.height != h) {
                    lp.height = h;
                    tabletStatusBarScrim.setLayoutParams(lp);
                }
            }
            if (sideInset != null) sideInset.setPadding(sideL + l, TopBarInsetLogic.childTopPaddingPx(sideT, effectiveTop, false), sideR, sideB + b);
            if (topBarInset != null) topBarInset.setPadding(topL, TopBarInsetLogic.childTopPaddingPx(topT, effectiveTop, true), topR + r, topB);
            if (regionStripInset != null) regionStripInset.setPadding(regL, regT, regR + r, regB);
            if (minePanelInset != null) minePanelInset.setPadding(0, 0, 0, mineB + b);
            applyTabletMineSafePadding(cardT, cardB, bodyT, bodyB);
            applyTabletFeedSafeInsets();
            if (dynamicAdapter != null) dynamicAdapter.setHeaderSafeInsets(0, TopBarInsetLogic.headerInsetTopPx(effectiveTop, true), r);
        });

        repo = BiliRepository.get(this);
        repo.setRoamingConfig(UiPrefs.get(this).buildRoamingConfigJson());
        swipeRefresh = findViewById(R.id.swipe_refresh);
        rvVideos = findViewById(R.id.rv_videos);
        swipeRefresh.setColorSchemeColors(ThemeHelper.accentColor(this));
        org.bili.rust.ui.SmoothFeedHelper.requestHighRefreshRate(this);
        org.bili.rust.ui.SmoothFeedHelper.apply(rvVideos);
        org.bili.rust.ui.SmoothFeedHelper.applySwipeRefresh(swipeRefresh);
        swipeRefresh.setOnRefreshListener(this::advanceAndReload);
        minePanel = findViewById(R.id.tablet_mine_panel);
        tvHeader = findViewById(R.id.tv_tablet_header);
        tvAccount = findViewById(R.id.tv_tablet_account);
        tvTabletLevel = findViewById(R.id.tv_tablet_level);
        tvTabletCoinsExp = findViewById(R.id.tv_tablet_coins_exp);
        pbTabletExp = findViewById(R.id.pb_tablet_exp);
        tabletStatsRow = findViewById(R.id.tablet_stats_row);
        tvTabletStatDynamic = findViewById(R.id.tv_tablet_stat_dynamic);
        tvTabletStatFollowing = findViewById(R.id.tv_tablet_stat_following);
        tvTabletStatFollower = findViewById(R.id.tv_tablet_stat_follower);
        View btnTabDyn = findViewById(R.id.btn_tablet_stat_dynamic);
        View btnTabFol = findViewById(R.id.btn_tablet_stat_following);
        View btnTabFan = findViewById(R.id.btn_tablet_stat_follower);
        if (btnTabDyn != null) {
            btnTabDyn.setOnClickListener(v -> {
                com.google.android.material.navigationrail.NavigationRailView rail = findViewById(R.id.nav_rail);
                if (rail != null) rail.setSelectedItemId(R.id.rail_dynamic);
            });
        }
        if (btnTabFol != null) {
            btnTabFol.setOnClickListener(v -> {
                BiliModels.AccountSession s = repo.getSavedSession();
                if (s != null && s.mid > 0) {
                    org.bili.rust.ui.RelationListActivity.launch(this, false, TabletPlayerActivity.class);
                }
            });
        }
        if (btnTabFan != null) {
            btnTabFan.setOnClickListener(v -> {
                BiliModels.AccountSession s = repo.getSavedSession();
                if (s != null && s.mid > 0) {
                    org.bili.rust.ui.RelationListActivity.launch(this, true, TabletPlayerActivity.class);
                }
            });
        }
        btnTabletMode = findViewById(R.id.btn_tablet_mode);
        btnTabletQr = findViewById(R.id.btn_tablet_qr);
        tvTabletQrLabel = findViewById(R.id.tv_tablet_qr_label);
        ivTabletAvatar = findViewById(R.id.iv_tablet_avatar);
        ivTabletMineAvatar = findViewById(R.id.iv_tablet_mine_avatar);
        rvTabletHistory = findViewById(R.id.rv_tablet_history);
        tvTabletHistoryEmpty = findViewById(R.id.tv_tablet_history_empty);
        tabletLibraryContainer = findViewById(R.id.tablet_library_container);
        if (rvTabletHistory != null) {
            tabletHistoryAdapter = org.bili.rust.ui.MineLibraryHelper.setupHorizontalHistory(rvTabletHistory, this::openPlayer);
        }
        etSearch = findViewById(R.id.et_tablet_search);
        tabletRegionStrip = findViewById(R.id.tablet_region_strip);
        tabletRegionContainer = findViewById(R.id.tablet_region_container);
        tabletColumnTipBar = findViewById(R.id.tablet_column_tip_bar);
        View btnDismissTip = findViewById(R.id.btn_tablet_dismiss_tip);
        if (btnDismissTip != null) {
            btnDismissTip.setOnClickListener(v -> {
                UiPrefs.get(this).setHasSeenColumnTip(true);
                if (tabletColumnTipBar != null) tabletColumnTipBar.setVisibility(View.GONE);
            });
        }
        if (tabletColumnTipBar != null) {
            tabletColumnTipBar.setOnClickListener(v -> {
                UiPrefs.get(this).setHasSeenColumnTip(true);
                tabletColumnTipBar.setVisibility(View.GONE);
                showColumnPickerDialog(currentTabGridKey(), tvHeader.getText().toString());
            });
        }

        videoAdapter = new VideoCardAdapter(this::openPlayer, VideoCardAdapter.CardStyle.TABLET_BORDERLESS);
        videoAdapter.setOnVideoLongClickListener((card, pos) ->
                org.bili.rust.ui.VideoActionSheetHelper.show(this, card, currentListMode, this::openPlayer,
                        new org.bili.rust.ui.VideoActionSheetHelper.OnMutated() {
                            @Override public void onRemoveBvid(String bvid) { videoAdapter.removeByBvid(bvid); }
                            @Override public void onBlockMid(long mid) { videoAdapter.removeByMid(mid); }
                        }));
        liveAdapter = new LiveRoomAdapter(this::openLivePlayer, false);
        liveAdapter.setGridMode(true);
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
            reloadCurrent();
        });
        dynamicAdapter.setOnLiveListListener(() -> {
            NavigationRailView rail2 = findViewById(R.id.nav_rail);
            if (rail2 != null) rail2.setSelectedItemId(R.id.rail_live);
        });
        dynamicAdapter.setOnUnfollowListener((item, done) ->
                repo.modifyRelation(item.authorMid, 2, new BiliRepository.Callback<Boolean>() {
                    @Override public void onSuccess(Boolean data) {
                        org.bili.rust.ui.M3Feedback.snackbar(TabletMainActivity.this, "已取消关注", Toast.LENGTH_SHORT).show();
                        done.run();
                    }
                    @Override public void onError(String message) {
                        org.bili.rust.ui.M3Feedback.snackbar(TabletMainActivity.this, "取消关注失败: " + message, Toast.LENGTH_SHORT).show();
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
        applySidebarWidth();
        int initialCols = computeColumns();
        gridLayoutManager = new GridLayoutManager(this, initialCols);
        videoAdapter.setShowAvatar(initialCols == 1);
        videoAdapter.setColumns(initialCols, contentWidthDp());
        dynamicAdapter.setColumns(initialCols, contentWidthDp());
        rvVideos.setLayoutManager(gridLayoutManager);
        rvVideos.setItemViewCacheSize(8);
        gridSpacingDecoration = new org.bili.rust.ui.GridSpacingDecoration(
                Math.round(6 * getResources().getDisplayMetrics().density));
        rvVideos.addItemDecoration(gridSpacingDecoration);
        rvVideos.setAdapter(videoAdapter);
        rvVideos.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (dy <= 0 || loadingMore) return;
                if (viewingMineSublist && mineSublistKind == 0) return;
                RecyclerView.LayoutManager lm = rv.getLayoutManager();
                if (lm == null) return;
                int total = lm.getItemCount();
                int lastVisible = -1;
                int cols = 1;
                if (lm instanceof StaggeredGridLayoutManager) {
                    StaggeredGridLayoutManager slm = (StaggeredGridLayoutManager) lm;
                    cols = slm.getSpanCount();
                    lastVisible = org.bili.rust.ui.FeedPagingLogic.lastVisibleFromSpans(
                            slm.findLastVisibleItemPositions(null));
                } else if (lm instanceof GridLayoutManager) {
                    GridLayoutManager glm = (GridLayoutManager) lm;
                    cols = glm.getSpanCount();
                    lastVisible = glm.findLastVisibleItemPosition();
                } else if (lm instanceof LinearLayoutManager) {
                    lastVisible = ((LinearLayoutManager) lm).findLastVisibleItemPosition();
                }
                if (org.bili.rust.ui.FeedPagingLogic.shouldLoadMore(lastVisible, total, cols)) {
                    loadMoreCurrent();
                }
            }
        });

        findViewById(R.id.btn_rail_settings).setOnClickListener(v ->
                org.bili.rust.ui.SettingsActivity.launch(this,
                        () -> { refreshAccountUi(); updateModeUi(); rebuildTabletRegions(); updateTabletColumnTip(); }, false));
        findViewById(R.id.btn_tablet_settings).setOnClickListener(v ->
                org.bili.rust.ui.SettingsActivity.launch(this,
                        () -> { refreshAccountUi(); updateModeUi(); rebuildTabletRegions(); updateTabletColumnTip(); }, false));
        btnTabletMode.setOnClickListener(v -> {
            boolean next = !repo.isIncognito();
            repo.setIncognito(next);
            updateModeUi();
            org.bili.rust.ui.M3Feedback.snackbar(this, next ? "已切为无痕模式（不影响推荐）" : "已切为有痕模式（正常个性推荐）", Toast.LENGTH_SHORT).show();
            reloadCurrent();
        });
        // HD sidebar rows + top bell.
        View sideMessages = findViewById(R.id.side_messages);
        View.OnClickListener openMessages = v ->
                org.bili.rust.ui.MessageCenterActivity.launch(this, TabletPlayerActivity.class);
        if (sideMessages != null) sideMessages.setOnClickListener(openMessages);
        View tabletBell = findViewById(R.id.btn_tablet_bell);
        if (tabletBell != null) tabletBell.setOnClickListener(openMessages);
        View sideHistory = findViewById(R.id.side_history);
        if (sideHistory != null) sideHistory.setOnClickListener(v -> {
            currentListMode = org.bili.rust.ui.VideoActionSheetHelper.ContextMode.HISTORY;
            openMineSublist("观看历史", this::loadHistory);
        });
        View sideToview = findViewById(R.id.side_toview);
        if (sideToview != null) sideToview.setOnClickListener(v -> {
            currentListMode = org.bili.rust.ui.VideoActionSheetHelper.ContextMode.WATCH_LATER;
            openMineSublist("稍后再看", () -> repo.getWatchLater(videoCallback));
        });
        View sideFav = findViewById(R.id.side_fav);
        if (sideFav != null) sideFav.setOnClickListener(v -> openFavorites());
        View sideCast = findViewById(R.id.side_cast);
        if (sideCast != null) sideCast.setVisibility(View.GONE);
        View sideQuality = findViewById(R.id.side_quality);
        if (sideQuality != null) sideQuality.setOnClickListener(v ->
                org.bili.rust.ui.SettingsActivity.launch(this,
                        () -> { refreshAccountUi(); updateModeUi(); rebuildTabletRegions(); }, false));
        View sideAccount = findViewById(R.id.side_account);
        if (sideAccount != null) sideAccount.setOnClickListener(v ->
                AuthHubDialog.showTabletAuth(this, sess -> {
                    refreshAccountUi();
                    updateModeUi();
                    reloadCurrent();
                }));
        View sideIncognito = findViewById(R.id.side_incognito);
        if (sideIncognito != null) sideIncognito.setOnClickListener(v -> {
            boolean next = !repo.isIncognito();
            repo.setIncognito(next);
            updateModeUi();
            org.bili.rust.ui.M3Feedback.snackbar(this, next ? "已开启无痕浏览" : "已关闭无痕浏览",
                    Toast.LENGTH_SHORT).show();
            reloadCurrent();
        });
        repo.getHotSearch(new BiliRepository.Callback<java.util.List<BiliModels.HotSearchItem>>() {
            @Override public void onSuccess(java.util.List<BiliModels.HotSearchItem> data) {
                if (isFinishing() || isDestroyed() || data == null || data.isEmpty()) return;
                if (etSearch != null) etSearch.setHint(data.get(0).showName);
            }
            @Override public void onError(String message) {}
        });
        View tabletMineCast = findViewById(R.id.btn_tablet_mine_cast);
        if (tabletMineCast != null) tabletMineCast.setVisibility(View.GONE);
        View tabletMineEdit = findViewById(R.id.btn_tablet_mine_edit);
        if (tabletMineEdit != null) tabletMineEdit.setOnClickListener(v ->
                AuthHubDialog.showTabletAuth(this, sess -> {
                    refreshAccountUi();
                    updateModeUi();
                    reloadCurrent();
                }));
        View tabletMineTheme = findViewById(R.id.btn_tablet_mine_theme);
        if (tabletMineTheme != null) tabletMineTheme.setOnClickListener(v ->
                org.bili.rust.ui.ThemeCenterActivity.launch(this, this::recreate));
        View tabletMineNight = findViewById(R.id.btn_tablet_mine_night);
        if (tabletMineNight != null) tabletMineNight.setOnClickListener(v -> {
            org.bili.rust.ui.UiPrefs prefs = org.bili.rust.ui.UiPrefs.get(this);
            int next = prefs.getThemeMode() == ThemeHelper.MODE_NIGHT
                    ? ThemeHelper.MODE_DAYLIGHT : ThemeHelper.MODE_NIGHT;
            prefs.setThemeMode(next);
            ThemeHelper.applyMode(next);
            org.bili.rust.ui.M3Feedback.snackbar(this, next == ThemeHelper.MODE_NIGHT
                    ? "已开启夜间模式" : "已关闭夜间模式", Toast.LENGTH_SHORT).show();
        });
        View tabletSpace = findViewById(R.id.btn_tablet_space);
        if (tabletSpace instanceof TextView) org.bili.rust.ui.IconHelper.compoundEnd(
                (TextView) tabletSpace, org.bili.rust.ui.R.drawable.ic_line_chevron_right,
                ThemeHelper.secondaryOnColor(ThemeHelper.mineCardTopColor(this)), 16);
        if (tabletSpace != null) tabletSpace.setOnClickListener(v -> {
            BiliModels.AccountSession sess = repo.getSavedSession();
            if (sess != null && sess.mid > 0) {
                org.bili.rust.ui.UpSpaceDialog.show(this, sess.mid, sess.uname, sess.face,
                        card -> openPlayer(card));
            }
        });
        findViewById(R.id.btn_tablet_refresh).setOnClickListener(v -> advanceAndReload());
        btnTabletQr.setOnClickListener(v ->
                AuthHubDialog.showTabletAuth(this, s -> {
                    refreshAccountUi();
                    updateModeUi();
                    reloadCurrent();
                }));

        findViewById(R.id.btn_tablet_history).setOnClickListener(v -> {
            currentListMode = org.bili.rust.ui.VideoActionSheetHelper.ContextMode.HISTORY;
            openMineSublist("观看历史", this::loadHistory);
        });
        findViewById(R.id.btn_tablet_toview).setOnClickListener(v -> {
            currentListMode = org.bili.rust.ui.VideoActionSheetHelper.ContextMode.WATCH_LATER;
            openMineSublist("稍后再看", () -> repo.getWatchLater(videoCallback));
        });
        findViewById(R.id.btn_tablet_favorites).setOnClickListener(v -> {
            currentListMode = org.bili.rust.ui.VideoActionSheetHelper.ContextMode.FEED;
            openFavorites();
        });
        View btnTabletMessages = findViewById(R.id.btn_tablet_messages);
        if (btnTabletMessages != null) {
            btnTabletMessages.setOnClickListener(v ->
                    org.bili.rust.ui.MessageCenterActivity.launch(this, TabletPlayerActivity.class));
            View btnTabletRelations = findViewById(R.id.btn_tablet_relations);
            if (btnTabletRelations != null) btnTabletRelations.setOnClickListener(v -> org.bili.rust.ui.RelationListActivity.launch(this, false, TabletPlayerActivity.class));
            View btnTabletLogout = findViewById(R.id.btn_tablet_logout);
            if (btnTabletLogout != null) btnTabletLogout.setOnClickListener(v ->
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                            .setTitle("退出登录")
                            .setMessage("确定要退出当前账号吗？")
                            .setNegativeButton("取消", null)
                            .setPositiveButton("确定退出", (di, w) -> {
                                repo.clearSession();
                                refreshAccountUi();
                                org.bili.rust.ui.M3Feedback.snackbar(this, "已退出登录", Toast.LENGTH_SHORT).show();
                            }).show());
        }

        etSearch.setFocusable(false);
        etSearch.setOnClickListener(v ->
                searchLauncher.launch(org.bili.rust.ui.SearchActivity.createIntent(
                        this, lastSearchQuery, lastSearchOrder)));
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                performSearch();
                return true;
            }
            return false;
        });

        NavigationRailView rail = findViewById(R.id.nav_rail);
        rail.setOnItemReselectedListener(item -> advanceAndReload());
        rail.setOnItemSelectedListener(item -> {
            currentTab = item.getItemId();
            syncRailFillIcons(rail);
            viewingMineSublist = false;
            searchBarHideIfAny();
            updateVisibility();
            applyGridColumns();
            if (currentTab == R.id.rail_mine) {
                org.bili.rust.ui.MotionHelper.softReveal(minePanel);
            } else {
                if (rvVideos != null) rvVideos.scrollToPosition(0);
                if (currentTab != R.id.rail_dynamic) {
                    org.bili.rust.ui.MotionHelper.softReveal(rvVideos);
                } else if (rvVideos != null) {
                    rvVideos.animate().cancel();
                    rvVideos.setAlpha(1f);
                }
            }
            reloadCurrent();
            return true;
        });
        syncRailSelection(rail);
        rail.post(() -> {
            bindLongPressColumnPicker(rail.findViewById(R.id.rail_home), "tablet_home", "首页");
            bindLongPressColumnPicker(rail.findViewById(R.id.rail_dynamic), "tablet_dynamic", "动态");
            bindLongPressColumnPicker(rail.findViewById(R.id.rail_live), "tablet_live", "直播");
        });
        tvHeader.setOnLongClickListener(v -> {
            showColumnPickerDialog(currentTabGridKey(), tvHeader.getText().toString());
            return true;
        });

        refreshAccountUi();
        refreshUnreadBadge();
        refreshTabletMineLibrary();
        updateModeUi();
        rebuildTabletRegions();
        updateVisibility();
        ThemeHelper.applyActivityChrome(this, findViewById(R.id.tablet_top_bar), swipeRefresh, null, rail);
        ThemeHelper.applyHeaderTint(this, tvHeader, findViewById(R.id.iv_tablet_bell));
        applyTabletMineHeaderTheme();
        syncStatusBarForCurrentTab();
        if (dynamicAdapter != null) {
            dynamicAdapter.setHeaderSafeInsets(0, TopBarInsetLogic.headerInsetTopPx(safeInsetTop, true), safeInsetRight);
        }
        applyTabletFeedSafeInsets();
        reloadCurrent();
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
                org.bili.rust.ui.LinkRouter.openDynamic(TabletMainActivity.this, idStr,
                        TabletMainActivity.this::openPlayer,
                        (roomId, title, uname) -> {
                            BiliModels.LiveRoomCard r = new BiliModels.LiveRoomCard();
                            r.roomId = roomId;
                            r.title = title;
                            r.uname = uname;
                            openLivePlayer(r);
                        });
            }
            @Override public void onSpace(long mid) {
                org.bili.rust.ui.UpSpaceDialog.show(TabletMainActivity.this, mid, "", "",
                        TabletMainActivity.this::openPlayer);
            }
        };
    }

    private void refreshTabletMineLibrary() {
        if (tabletLibraryContainer == null) return;
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            if (rvTabletHistory != null) rvTabletHistory.setVisibility(View.GONE);
            if (tvTabletHistoryEmpty != null) tvTabletHistoryEmpty.setVisibility(View.VISIBLE);
            tabletLibraryContainer.removeAllViews();
            org.bili.rust.ui.MineLibraryHelper.addStackedLibraryRow(
                    this, tabletLibraryContainer, "稍后观看", "登录后同步稍后再看列表", "", "稍后",
                    () -> openMineSublist("稍后再看", () -> repo.getWatchLater(videoCallback)));
            org.bili.rust.ui.MineLibraryHelper.addStackedLibraryRow(
                    this, tabletLibraryContainer, "我的收藏夹", "登录后查看全部收藏夹", "", "收藏",
                    this::openFavorites);
            return;
        }
        repo.getHistory(15, new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override
            public void onSuccess(List<BiliModels.VideoCard> data) {
                if (isFinishing() || isDestroyed() || tabletHistoryAdapter == null) return;
                if (data != null && !data.isEmpty()) {
                    tabletHistoryAdapter.setItems(data);
                    if (rvTabletHistory != null) rvTabletHistory.setVisibility(View.VISIBLE);
                    if (tvTabletHistoryEmpty != null) tvTabletHistoryEmpty.setVisibility(View.GONE);
                } else {
                    if (rvTabletHistory != null) rvTabletHistory.setVisibility(View.GONE);
                    if (tvTabletHistoryEmpty != null) tvTabletHistoryEmpty.setVisibility(View.VISIBLE);
                }
            }
            @Override public void onError(String message) {}
        });

        tabletLibraryContainer.removeAllViews();
        repo.getWatchLater(new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override
            public void onSuccess(List<BiliModels.VideoCard> wl) {
                if (isFinishing() || isDestroyed() || tabletLibraryContainer == null) return;
                String cover = (wl != null && !wl.isEmpty()) ? wl.get(0).pic : "";
                int cnt = wl != null ? wl.size() : 0;
                        org.bili.rust.ui.MineLibraryHelper.addStackedLibraryRow(
                                TabletMainActivity.this, tabletLibraryContainer,
                                "稍后观看", cnt + " 个视频 · 私享", cover, "稍后",
                                () -> openMineSublist("稍后再看", () -> repo.getWatchLater(videoCallback)));
                        applyTabletMineLibraryColumns();
                    }
            @Override public void onError(String message) {}
        });

        repo.getFavFolders(s.mid, new BiliRepository.Callback<List<BiliModels.FavFolder>>() {
            @Override
            public void onSuccess(List<BiliModels.FavFolder> folders) {
                if (isFinishing() || isDestroyed() || tabletLibraryContainer == null || folders == null) return;
                int limit = Math.min(folders.size(), 6);
                for (int i = 0; i < limit; i++) {
                    final BiliModels.FavFolder f = folders.get(i);
                    repo.getFavResources(f.id, 1, 1, new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
                        @Override
                        public void onSuccess(List<BiliModels.VideoCard> res) {
                            if (isFinishing() || isDestroyed() || tabletLibraryContainer == null) return;
                            String cov = (res != null && !res.isEmpty()) ? res.get(0).pic : "";
                            org.bili.rust.ui.MineLibraryHelper.addStackedLibraryRow(
                                    TabletMainActivity.this, tabletLibraryContainer,
                                    f.title, f.mediaCount + " 个视频 · 收藏夹", cov, "收藏",
                                    () -> openFavFolder(f));
                            applyTabletMineLibraryColumns();
                        }
                        @Override
                        public void onError(String message) {
                            if (isFinishing() || isDestroyed() || tabletLibraryContainer == null) return;
                            org.bili.rust.ui.MineLibraryHelper.addStackedLibraryRow(
                                    TabletMainActivity.this, tabletLibraryContainer,
                                    f.title, f.mediaCount + " 个视频 · 收藏夹", "", "收藏",
                                    () -> openFavFolder(f));
                            applyTabletMineLibraryColumns();
                        }
                    });
                }
                if (folders.size() > limit) {
                    org.bili.rust.ui.MineLibraryHelper.addStackedLibraryRow(
                            TabletMainActivity.this, tabletLibraryContainer,
                            "查看全部收藏夹 (" + folders.size() + ")", "点击选择更多收藏夹", "", "全部",
                            TabletMainActivity.this::openFavorites);
                    applyTabletMineLibraryColumns();
                }
            }
            @Override public void onError(String message) {}
        });
    }

    private org.bili.rust.ui.VideoActionSheetHelper.ContextMode currentListMode =
            org.bili.rust.ui.VideoActionSheetHelper.ContextMode.FEED;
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
        View v = findViewById(R.id.tv_tablet_messages_label);
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            if (v instanceof TextView) ((TextView) v).setText("消息中心");
            for (int badgeId : new int[]{R.id.tv_tablet_bell_badge, R.id.tv_side_msg_badge}) {
                View b = findViewById(badgeId);
                if (b != null) b.setVisibility(View.GONE);
            }
            return;
        }
        repo.getUnreadCount(new BiliRepository.Callback<BiliModels.UnreadCount>() {
            @Override
            public void onSuccess(BiliModels.UnreadCount data) {
                if (isFinishing() || isDestroyed()) return;
                long shown = data != null ? org.bili.rust.ui.UnreadBadgeLogic.displayCount(
                        TabletMainActivity.this, s.mid, data.total) : 0;
                if (shown > 0) {
                    String badge = org.bili.rust.ui.UnreadBadgeLogic.badgeText(shown);
                    if (v instanceof TextView) ((TextView) v).setText("消息中心 (" + badge + ")");
                    for (int badgeId : new int[]{R.id.tv_tablet_bell_badge, R.id.tv_side_msg_badge}) {
                        View b = findViewById(badgeId);
                        if (b instanceof TextView) {
                            ((TextView) b).setText(badge);
                            b.setVisibility(View.VISIBLE);
                        }
                    }
                } else {
                    if (v instanceof TextView) ((TextView) v).setText("消息中心");
                    for (int badgeId : new int[]{R.id.tv_tablet_bell_badge, R.id.tv_side_msg_badge}) {
                        View b = findViewById(badgeId);
                        if (b != null) b.setVisibility(View.GONE);
                    }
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

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_TAB, currentTab);
        outState.putInt(STATE_REGION_RID, selectedRegionRid);
    }

    @Override
    protected void onRestoreInstanceState(@NonNull Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        syncRailSelection(findViewById(R.id.nav_rail));
    }

    private void syncRailSelection(NavigationRailView rail) {
        if (rail == null) return;
        android.view.MenuItem target = rail.getMenu().findItem(currentTab);
        if (target != null && !target.isChecked()) {
            target.setChecked(true);
        }
        syncRailFillIcons(rail);
    }

    private void searchBarHideIfAny() {
        // Placeholder no-op for clean symmetry with Go; HD search is inline in top bar.
    }

    /** Selected rail item uses the Material Symbols Fill variant. */
    private void syncRailFillIcons(com.google.android.material.navigationrail.NavigationRailView rail) {
        int[][] icons = {
                {R.id.rail_home, org.bili.rust.ui.R.drawable.ic_bili_home,
                        org.bili.rust.ui.R.drawable.ic_bili_home_fill},
                {R.id.rail_dynamic, org.bili.rust.ui.R.drawable.ic_bili_dynamic,
                        org.bili.rust.ui.R.drawable.ic_bili_dynamic_fill},
                {R.id.rail_live, org.bili.rust.ui.R.drawable.ic_bili_live,
                        org.bili.rust.ui.R.drawable.ic_bili_live_fill},
                {R.id.rail_mine, org.bili.rust.ui.R.drawable.ic_bili_person,
                        org.bili.rust.ui.R.drawable.ic_bili_person_fill}};
        for (int[] row : icons) {
            android.view.MenuItem item = rail.getMenu().findItem(row[0]);
            if (item != null) item.setIcon(currentTab == row[0] ? row[2] : row[1]);
        }
    }

    private void rebuildTabletRegions() {
        if (tabletRegionContainer == null) return;
        tabletRegionContainer.removeAllViews();
        float d = getResources().getDisplayMetrics().density;

        java.util.List<org.bili.rust.ui.BiliRegions.Region> all = new java.util.ArrayList<>();
        all.add(new org.bili.rust.ui.BiliRegions.Region(0, "全部推荐"));
        all.add(new org.bili.rust.ui.BiliRegions.Region(-2, "热门"));
        all.addAll(org.bili.rust.ui.BiliRegions.getEnabledRegions(this));

        boolean foundSelected = false;
        for (org.bili.rust.ui.BiliRegions.Region r : all) {
            if (r.rid == selectedRegionRid) { foundSelected = true; break; }
        }
        if (!foundSelected) selectedRegionRid = 0;

        String[] regionLabels = new String[all.size()];
        int checkedRegion = 0;
        for (int i = 0; i < all.size(); i++) {
            regionLabels[i] = all.get(i).name;
            if (all.get(i).rid == selectedRegionRid) checkedRegion = i;
        }
        final com.google.android.material.chip.ChipGroup chipGroup = org.bili.rust.ui.M3Chips.choiceGroupStable(
                this, regionLabels, checkedRegion, idx -> {
                    viewingSearch = false;
                    viewingMineSublist = false;
                    selectedRegionRid = all.get(idx).rid;
                    regionPage = 1;
                    scrollTabletRegionChipIntoView(idx);
                    if (rvVideos != null) {
                        rvVideos.scrollToPosition(0);
                        org.bili.rust.ui.MotionHelper.softReveal(rvVideos);
                    }
                    reloadCurrent();
                });
        tabletRegionContainer.addView(chipGroup);

        TextView btnManage = new TextView(this);
        btnManage.setText("+ 分区");
        btnManage.setGravity(android.view.Gravity.CENTER);
        btnManage.setTextSize(12f);
        btnManage.setTextColor(ThemeHelper.accentColor(this));
        btnManage.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_ghost_pill);
        btnManage.setPadding((int) (12 * d), 0, (int) (12 * d), 0);
        android.widget.LinearLayout.LayoutParams mlp = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, (int) (32 * d));
        mlp.setMarginStart((int) (8 * d));
        btnManage.setOnClickListener(v -> org.bili.rust.ui.BiliRegions.showPickerDialog(this, () -> {
            rebuildTabletRegions();
            reloadCurrent();
        }));
        tabletRegionContainer.addView(btnManage, mlp);
    }

    private void scrollTabletRegionChipIntoView(int idx) {
        if (!(tabletRegionStrip instanceof android.widget.HorizontalScrollView)
                || tabletRegionContainer == null || tabletRegionContainer.getChildCount() == 0) return;
        View first = tabletRegionContainer.getChildAt(0);
        if (!(first instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup group = (android.view.ViewGroup) first;
        if (idx < 0 || idx >= group.getChildCount()) return;
        final View chip = group.getChildAt(idx);
        final android.widget.HorizontalScrollView hsv =
                (android.widget.HorizontalScrollView) tabletRegionStrip;
        hsv.post(() -> {
            int margin = Math.round(24f * getResources().getDisplayMetrics().density);
            int curX = hsv.getScrollX();
            int targetX = org.bili.rust.ui.SwipeNavLogic.tvNavScrollTarget(
                    curX, hsv.getWidth(), chip.getLeft() + first.getLeft(),
                    chip.getRight() + first.getLeft(), margin);
            if (targetX != curX) {
                tabletRegionScrollAnimator = org.bili.rust.ui.MotionHelper.animateHorizontalScroll(
                        hsv, targetX, org.bili.rust.ui.MotionHelper.DURATION_SHORT_MS,
                        tabletRegionScrollAnimator);
            }
        });
    }

    private void updateTabletColumnTip() {
        if (tabletColumnTipBar == null) return;
        boolean show = currentTab == R.id.rail_home && !viewingMineSublist && !UiPrefs.get(this).hasSeenColumnTip();
        tabletColumnTipBar.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private GridLayoutManager gridLayoutManager;
    private StaggeredGridLayoutManager dynamicStaggeredLayoutManager;
    private org.bili.rust.ui.GridSpacingDecoration gridSpacingDecoration;

    private int getStatusBarHeightFallbackPx() {
        int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return resId > 0 ? getResources().getDimensionPixelSize(resId) : 0;
    }

    private String currentTabGridKey() {
        if (currentTab == R.id.rail_dynamic) return "tablet_dynamic";
        if (currentTab == R.id.rail_live) return "tablet_live";
        return "tablet_home";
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
        UiPrefs prefs = UiPrefs.get(this);
        int cur = prefs.getTabColumns(tabKey);
        String[] labels = {"自动适配（推荐）", "1 列（单列大图）", "2 列（双列舒适）", "3 列（三列标准）", "4 列（四列宽屏）", "5 列（五列极客）"};
        int checked = Math.max(0, Math.min(5, cur));
        org.bili.rust.ui.ChoiceSheetDialog.show(this, tabLabel + " · 网格列数", labels, checked, which -> {
                    int applied = org.bili.rust.ui.CompactLayoutLogic.userColumns(which);
                    prefs.setTabColumns(tabKey, applied);
                    applyGridColumns();
                    String msg = which == 0 ? tabLabel + "已恢复自动适配"
                            : tabLabel + "已设为 " + applied + " 列";
                    org.bili.rust.ui.M3Feedback.snackbar(this, msg, Toast.LENGTH_SHORT).show();
                });
    }

    /** Window width in dp (fold/split aware), not physical screen. */
    private float windowWidthDp() {
        int sw = getResources().getConfiguration().screenWidthDp;
        if (sw > 0) return sw;
        return getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
    }

    /** Content width = window minus the actual sidebar, never the
     *  whole window; drives auto columns and card component sizes. */
    private float contentWidthDp() {
        float widthDp = windowWidthDp();
        return widthDp - org.bili.rust.ui.CompactLayoutLogic.sidebarWidthDp(widthDp);
    }

    private void ensureDynamicStaggeredLayoutManager(int cols) {
        if (rvVideos == null) return;
        int targetCols = Math.max(1, cols);
        if (dynamicStaggeredLayoutManager == null) {
            dynamicStaggeredLayoutManager = new StaggeredGridLayoutManager(
                    targetCols, StaggeredGridLayoutManager.VERTICAL);
            dynamicStaggeredLayoutManager.setGapStrategy(
                    StaggeredGridLayoutManager.GAP_HANDLING_NONE);
        } else if (dynamicStaggeredLayoutManager.getSpanCount() != targetCols) {
            dynamicStaggeredLayoutManager.setSpanCount(targetCols);
            dynamicStaggeredLayoutManager.invalidateSpanAssignments();
        }
        if (rvVideos.getLayoutManager() != dynamicStaggeredLayoutManager) {
            rvVideos.setLayoutManager(dynamicStaggeredLayoutManager);
        }
    }

    /** Push current span + content width into grid/staggered and adapter
     *  (avatar only in single column). Safe before either exists. */
    private void applyGridColumns() {
        int cols = computeColumns();
        boolean dynamic = currentTab == R.id.rail_dynamic
                && !viewingSearch && !viewingMineSublist;
        if (dynamic) {
            ensureDynamicStaggeredLayoutManager(cols);
            if (dynamicAdapter != null) {
                dynamicAdapter.setColumns(cols, contentWidthDp());
            }
        } else if (gridLayoutManager != null) {
            if (gridLayoutManager.getSpanCount() != cols) {
                gridLayoutManager.setSpanCount(cols);
            }
            gridLayoutManager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
                @Override public int getSpanSize(int position) {
                    return 1;
                }
            });
        }
        // Mine page: centered readable column while header card background stays full-bleed.
        if (minePanel != null) {
            View card = findViewById(R.id.tablet_card_account);
            View body = findViewById(R.id.tablet_mine_body);
            float density = getResources().getDisplayMetrics().density;
            int cardPadV = Math.round(18 * density);
            int cardTop = card != null ? card.getPaddingTop() : cardPadV;
            int cardBot = card != null ? card.getPaddingBottom() : cardPadV;
            int bodyTop = body != null ? body.getPaddingTop() : 0;
            int bodyBot = body != null ? body.getPaddingBottom() : 0;
            applyTabletMineSafePadding(cardTop, cardBot, bodyTop, bodyBot);
            minePanel.setPadding(0, 0, 0, Math.round(48 * density) + safeInsetBottom);
        }
        applyTabletFeedSafeInsets();
        if (videoAdapter != null) {
            videoAdapter.setShowAvatar(cols == 1);
            videoAdapter.setColumns(cols, contentWidthDp());
        }
    }

    private void applyTabletMineLibraryColumns() {
        if (tabletLibraryContainer == null) return;
        int cols = org.bili.rust.ui.LandscapeLayoutLogic.mineLibraryColumns(contentWidthDp());
        org.bili.rust.ui.MineLibraryHelper.relayoutLibraryColumns(tabletLibraryContainer, cols);
    }

    private void applyTabletMineSafePadding(int baseCardTop, int baseCardBot,
                                            int baseBodyTop, int baseBodyBot) {
        float density = getResources().getDisplayMetrics().density;
        int sideDp = org.bili.rust.ui.LandscapeLayoutLogic.centeredSidePaddingDp(
                contentWidthDp(), org.bili.rust.ui.LandscapeLayoutLogic.MINE_MAX_WIDTH_DP, 24);
        int sidePx = Math.round(sideDp * density);
        View card = findViewById(R.id.tablet_card_account);
        if (card != null) {
            card.setPadding(sidePx, TopBarInsetLogic.childTopPaddingPx(baseCardTop, safeInsetTop, true),
                    sidePx + safeInsetRight, Math.max(0, baseCardBot));
        }
        View body = findViewById(R.id.tablet_mine_body);
        if (body != null) {
            body.setPadding(sidePx, Math.max(0, baseBodyTop),
                    sidePx + safeInsetRight, Math.max(0, baseBodyBot));
        }
        View menuContainer = findViewById(R.id.tablet_mine_menu_container);
        if (menuContainer != null) {
            int menuSide = Math.max(0, sidePx - Math.round(8 * density));
            menuContainer.setPadding(menuSide, menuContainer.getPaddingTop(),
                    menuSide + safeInsetRight, menuContainer.getPaddingBottom());
        }
        applyTabletMineLibraryColumns();
    }

    private void applyTabletFeedSafeInsets() {
        if (rvVideos == null) return;
        float density = getResources().getDisplayMetrics().density;
        boolean dynamic = currentTab == R.id.rail_dynamic && !viewingSearch && !viewingMineSublist;
        int circlePx = Math.round(48 * density);
        int hiddenStart = TopBarInsetLogic.refreshHiddenStartOffsetPx(safeInsetTop, circlePx, true);
        int pullEnd = TopBarInsetLogic.refreshEndOffsetPx(safeInsetTop, Math.round(64 * density), true);
        if (dynamic) {
            int gap = Math.round(12 * density);
            int halfGap = Math.round(6 * density);
            rvVideos.setPadding(halfGap, 0, halfGap + safeInsetRight, gap + safeInsetBottom);
            if (gridSpacingDecoration != null
                    && (gridSpacingDecoration.getSpacingHorizontalPx() != gap
                    || gridSpacingDecoration.getSpacingVerticalPx() != gap)) {
                gridSpacingDecoration.setSpacingPx(gap, gap);
                rvVideos.invalidateItemDecorations();
            }
        } else {
            // item_video_tablet already has 6dp start/end padding; 6dp rv + 6dp item = 12dp outer/gutter.
            int halfGap = Math.round(6 * density);
            rvVideos.setPadding(
                    halfGap,
                    Math.round(8 * density),
                    halfGap + safeInsetRight,
                    Math.round(12 * density) + safeInsetBottom);
            if (gridSpacingDecoration != null
                    && (gridSpacingDecoration.getSpacingHorizontalPx() != 0
                    || gridSpacingDecoration.getSpacingVerticalPx() != halfGap)) {
                gridSpacingDecoration.setSpacingPx(0, halfGap);
                rvVideos.invalidateItemDecorations();
            }
        }
        if (swipeRefresh != null) {
            swipeRefresh.setProgressViewOffset(false, hiddenStart, pullEnd);
        }
    }

    private void syncStatusBarForCurrentTab() {
        boolean showingMineTop = currentTab == R.id.rail_mine && !viewingMineSublist && !viewingSearch;
        int topBg = showingMineTop
                ? ThemeHelper.mineCardTopColor(this)
                : ThemeHelper.effectiveTopBarBg(this);
        if (tabletStatusBarScrim != null) tabletStatusBarScrim.setBackgroundColor(topBg);
        ThemeHelper.applySystemBars(this, topBg);
    }

    private void applyTabletMineHeaderTheme() {
        ThemeHelper.applyMineCardTheme(this, findViewById(R.id.tablet_card_account), pbTabletExp);
        TextView[] primaryTexts = new TextView[]{
                tvAccount, tvTabletStatDynamic, tvTabletStatFollowing, tvTabletStatFollower
        };
        TextView[] secondaryTexts = new TextView[]{
                tvTabletCoinsExp,
                findViewById(R.id.btn_tablet_space),
                findViewById(R.id.tv_tablet_stat_dynamic_label),
                findViewById(R.id.tv_tablet_stat_following_label),
                findViewById(R.id.tv_tablet_stat_follower_label)
        };
        ImageView ivCast = findViewById(R.id.btn_tablet_mine_cast);
        ImageView ivTheme = findViewById(R.id.btn_tablet_mine_theme);
        ImageView ivNight = findViewById(R.id.btn_tablet_mine_night);
        ImageView ivEdit = findViewById(R.id.btn_tablet_mine_edit);
        ThemeHelper.applyMineCardTint(this, primaryTexts, secondaryTexts,
                ivCast, ivTheme, ivNight, ivEdit);
    }

    /** Sidebar stays <=200dp and collapses to a 64dp icon rail when
     *  it would otherwise squeeze content below two readable columns. */
    private void applySidebarWidth() {
        View sidebar = findViewById(R.id.tablet_sidebar);
        if (sidebar == null) return;
        float widthDp = windowWidthDp();
        float density = getResources().getDisplayMetrics().density;
        android.view.ViewGroup.LayoutParams lp = sidebar.getLayoutParams();
        lp.width = Math.round(org.bili.rust.ui.CompactLayoutLogic.sidebarWidthDp(widthDp) * density);
        sidebar.setLayoutParams(lp);
        com.google.android.material.navigationrail.NavigationRailView rail =
                findViewById(R.id.nav_rail);
        if (rail != null) {
            rail.setLabelVisibilityMode(
                    com.google.android.material.navigation.NavigationBarView.LABEL_VISIBILITY_LABELED);
        }
    }

    private void setSidebarLabelsVisible(View view, boolean visible) {
        if (view instanceof android.widget.TextView
                && view.getId() != R.id.tv_side_msg_badge) {
            CharSequence t = ((android.widget.TextView) view).getText();
            if (t != null && t.length() > 1) {
                view.setVisibility(visible ? View.VISIBLE : View.GONE);
            }
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                setSidebarLabelsVisible(group.getChildAt(i), visible);
            }
        }
    }

    private int computeColumns() {
        float availDp = contentWidthDp();
        UiPrefs prefs = UiPrefs.get(this);
        String gridKey = currentTabGridKey();
        if (currentTab == R.id.rail_dynamic && !viewingSearch && !viewingMineSublist) {
            if (prefs.hasTabColumns(gridKey) && prefs.getTabColumns(gridKey) > 0) {
                return org.bili.rust.ui.CompactLayoutLogic.userColumns(prefs.getTabColumns(gridKey));
            }
            return org.bili.rust.ui.CompactLayoutLogic.dynamicColumns(availDp);
        }
        // HD unset = auto; explicit 1..5 honoured exactly at any
        // window size (components shrink), explicit auto stays auto.
        return org.bili.rust.ui.CompactLayoutLogic.resolveColumns(
                prefs.getTabColumns(gridKey), prefs.hasTabColumns(gridKey),
                0, availDp);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        View root = findViewById(R.id.tablet_root);
        if (root != null) ViewCompat.requestApplyInsets(root);
        // Fold/unfold/split: sidebar + span recomputed in place;
        // manager and adapter are reused so scroll position and
        // loaded items survive (no Activity rebuild).
        applySidebarWidth();
        if (bangumiLayoutManager != null) {
            int span = computeBangumiSpan();
            if (bangumiLayoutManager.getSpanCount() != span) {
                bangumiLayoutManager.setSpanCount(span);
                if (bangumiAdapter != null) bangumiAdapter.notifyDataSetChanged();
            }
        }
        applyGridColumns();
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

    private void updateModeUi() {
        boolean anon = repo.isIncognito();
        btnTabletMode.setVisibility(View.VISIBLE);
        btnTabletMode.setText(anon ? "无痕" : "有痕");
        btnTabletMode.setBackgroundResource(anon
                ? org.bili.rust.ui.R.drawable.bg_ghost_pill_active
                : org.bili.rust.ui.R.drawable.bg_ghost_pill);
        btnTabletMode.setTextColor(anon ? ThemeHelper.accentColor(this) : ThemeHelper.textSecondary(this));
    }

    private void refreshAccountUi() {
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s != null && s.mid > 0) {
            String name = (s.uname != null && !s.uname.isEmpty()) ? s.uname : "已登录";
            tvAccount.setText(name);
            if (tvTabletLevel != null) {
                tvTabletLevel.setVisibility(View.VISIBLE);
                tvTabletLevel.setText("LV" + s.level);
                int lvColor = s.level >= 6 ? 0xFFE53935 : (s.level >= 4 ? 0xFFFF6D00 : (s.level >= 2 ? 0xFF43A047 : 0xFF888888));
                tvTabletLevel.setTextColor(lvColor);
            }
            if (tvTabletCoinsExp != null) {
                long nextExp = s.nextExp > 0 ? s.nextExp : s.currentExp;
                String coinStr = (Math.abs(s.coins - Math.rint(s.coins)) < 0.05)
                        ? String.valueOf((long) Math.rint(s.coins))
                        : String.format(java.util.Locale.US, "%.1f", s.coins);
                View seniorBadge = findViewById(R.id.tv_tablet_senior);
                if (seniorBadge != null) seniorBadge.setVisibility(
                        s.seniorMember ? View.VISIBLE : View.GONE);
                tvTabletCoinsExp.setText("B币 " + s.bcoin + "   硬币 " + coinStr);
            }
            if (pbTabletExp != null) {
                pbTabletExp.setVisibility(View.VISIBLE);
                long denom = s.nextExp > 0 ? s.nextExp : Math.max(1L, s.currentExp);
                int prog = (s.level >= 6 || s.currentExp >= denom) ? 1000 : (int) Math.max(20L, Math.min(1000L, (s.currentExp * 1000L) / denom));
                pbTabletExp.setProgress(prog);
            }
            if (tabletStatsRow != null) tabletStatsRow.setVisibility(View.VISIBLE);
            if (tvTabletStatDynamic != null) tvTabletStatDynamic.setText(String.valueOf(s.dynamicCount));
            if (tvTabletStatFollowing != null) tvTabletStatFollowing.setText(String.valueOf(s.following));
            if (tvTabletStatFollower != null) tvTabletStatFollower.setText(String.valueOf(s.follower));
            // Top-right: avatar only once logged in (name lives in
            // the sidebar account + mine header, not three places).
            tvTabletQrLabel.setVisibility(
                    s.face != null && !s.face.isEmpty() ? View.GONE : View.VISIBLE);
            tvTabletQrLabel.setText(name);
            tvTabletQrLabel.setTextColor(ThemeHelper.textPrimary(this));
            btnTabletQr.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_ghost_pill);
            TextView sideName = findViewById(R.id.tv_side_name);
            if (sideName != null) sideName.setText(name);
            TextView sideSub = findViewById(R.id.tv_side_sub);
            if (sideSub != null) sideSub.setText(
                    s.level > 0 ? "LV" + s.level + " · 已登录" : "已登录");
            TextView sideAvatar = findViewById(R.id.tv_side_avatar);
            if (sideAvatar != null && !name.isEmpty()) {
                sideAvatar.setText(name.substring(0, 1));
            }
            if (tvTabletLevel != null && s.level <= 0) {
                tvTabletLevel.setVisibility(View.GONE);
            }
            if (s.face != null && !s.face.isEmpty()) {
                ivTabletAvatar.setVisibility(View.VISIBLE);
                ImageLoader.loadCircle(ivTabletAvatar, s.face);
                android.widget.ImageView sideIv = findViewById(R.id.iv_side_avatar);
                if (sideIv != null) {
                    sideIv.setVisibility(View.VISIBLE);
                    ImageLoader.loadCircle(sideIv, s.face);
                }
                TextView sideLetter = findViewById(R.id.tv_side_avatar);
                if (sideLetter != null) sideLetter.setVisibility(View.INVISIBLE);
                ivTabletMineAvatar.setVisibility(View.VISIBLE);
                ImageLoader.loadCircle(ivTabletMineAvatar, s.face);
            } else {
                ivTabletAvatar.setVisibility(View.GONE);
                ivTabletMineAvatar.setVisibility(View.GONE);
                android.widget.ImageView sideIv2 = findViewById(R.id.iv_side_avatar);
                if (sideIv2 != null) sideIv2.setVisibility(View.GONE);
                TextView sideLetter2 = findViewById(R.id.tv_side_avatar);
                if (sideLetter2 != null) sideLetter2.setVisibility(View.VISIBLE);
            }
        } else {
            tvAccount.setText("未登录");
            if (tvTabletLevel != null) tvTabletLevel.setVisibility(View.GONE);
            View tvTabletSeniorOut = findViewById(R.id.tv_tablet_senior);
            if (tvTabletSeniorOut != null) tvTabletSeniorOut.setVisibility(View.GONE);
            if (tvTabletCoinsExp != null) tvTabletCoinsExp.setText("登录后同步收藏、硬币与观看历史");
            if (pbTabletExp != null) pbTabletExp.setVisibility(View.GONE);
            if (tabletStatsRow != null) tabletStatsRow.setVisibility(View.GONE);
            tvTabletQrLabel.setVisibility(View.VISIBLE);
            tvTabletQrLabel.setText("登录");
            TextView sideName = findViewById(R.id.tv_side_name);
            if (sideName != null) sideName.setText("哔哩哔哩 HD");
            TextView sideSub = findViewById(R.id.tv_side_sub);
            if (sideSub != null) sideSub.setText("点击登录账号");
            TextView sideAvatar = findViewById(R.id.tv_side_avatar);
            if (sideAvatar != null) sideAvatar.setText("B");
            tvTabletQrLabel.setTextColor(ThemeHelper.ctaText(this));
            btnTabletQr.setBackgroundResource(org.bili.rust.ui.R.drawable.bg_white_cta);
            ivTabletAvatar.setVisibility(View.GONE);
            ivTabletMineAvatar.setVisibility(View.GONE);
            android.widget.ImageView sideIv3 = findViewById(R.id.iv_side_avatar);
            if (sideIv3 != null) sideIv3.setVisibility(View.GONE);
            TextView sideLetter3 = findViewById(R.id.tv_side_avatar);
            if (sideLetter3 != null) sideLetter3.setVisibility(View.VISIBLE);
        }
    }

    private void openMineSublist(String title, Runnable loader) {
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先登录后查看" + title, Toast.LENGTH_SHORT).show();
            AuthHubDialog.showTabletAuth(this, ns -> {
                refreshAccountUi();
                updateModeUi();
                if (ns != null && ns.mid > 0) openMineSublist(title, loader);
            });
            return;
        }
        viewingSearch = false;
        viewingMineSublist = true;
        mineSublistKind = "观看历史".equals(title) ? 1 : (title != null && title.startsWith("收藏 · ") ? 2 : 0);
        lastMineLoader = loader;
        tvHeader.setText(title);
        minePanel.setVisibility(View.GONE);
        swipeRefresh.setVisibility(View.VISIBLE);
        applyGridColumns();
        ensureMainGridLayoutManager();
        if (rvVideos.getAdapter() != videoAdapter) rvVideos.setAdapter(videoAdapter);
        applyTopBarForPage();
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
            repo.getFavResources(currentFavFolderId, 1, 24, new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
                @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                    favHasMore = data != null && data.size() >= 24;
                    videoCallback.onSuccess(data);
                }
                @Override public void onError(String message) {
                    videoCallback.onError(message);
                }
            });
        });
    }

    private void openFavorites() {
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            org.bili.rust.ui.M3Feedback.snackbar(this, "请先登录后查看收藏夹", Toast.LENGTH_SHORT).show();
            AuthHubDialog.showTabletAuth(this, ns -> {
                refreshAccountUi();
                updateModeUi();
                if (ns != null && ns.mid > 0) openFavorites();
            });
            return;
        }
        repo.getFavFolders(s.mid, new BiliRepository.Callback<List<BiliModels.FavFolder>>() {
            @Override
            public void onSuccess(List<BiliModels.FavFolder> folders) {
                if (isFinishing() || isDestroyed()) return;
                if (folders == null || folders.isEmpty()) return;
                String[] names = new String[folders.size()];
                for (int i = 0; i < folders.size(); i++) names[i] = folders.get(i).title + " (" + folders.get(i).mediaCount + ")";
                new MaterialAlertDialogBuilder(TabletMainActivity.this).setTitle("选择收藏夹").setItems(names, (d, which) -> {
                    BiliModels.FavFolder f = folders.get(which);
                    openFavFolder(f);
                }).show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                org.bili.rust.ui.M3Feedback.snackbar(TabletMainActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    /**
     * Differentiated top bar per page (search box only on home/popular):
     * dynamic/live = title + refresh; mine = title + bell + login;
     * search results / sublists = title only. Bar height stays 60dp.
     */
    private void applyTopBarForPage() {
        boolean homeFamily = currentTab == R.id.rail_home
                && !viewingSearch && !viewingMineSublist;
        // dynamic = category tabs + plus (feed header is the top);
        // mine = icon row + account block; live = title only.
        boolean ownTop = (currentTab == R.id.rail_mine || currentTab == R.id.rail_dynamic)
                && !viewingSearch && !viewingMineSublist;
        View topBar = findViewById(R.id.tablet_top_bar);
        View topBarDivider = findViewById(R.id.tablet_top_bar_divider);
        if (topBar != null) topBar.setVisibility(ownTop ? View.GONE : View.VISIBLE);
        if (topBarDivider != null) topBarDivider.setVisibility(ownTop ? View.GONE : View.VISIBLE);
        if (ownTop) {
            applyTabletFeedSafeInsets();
            syncStatusBarForCurrentTab();
            return;
        }
        boolean refreshable = homeFamily;
        View search = findViewById(R.id.et_tablet_search);
        View mode = findViewById(R.id.btn_tablet_mode);
        View refresh = findViewById(R.id.btn_tablet_refresh);
        View bell = findViewById(R.id.btn_tablet_bell);
        View qr = findViewById(R.id.btn_tablet_qr);
        if (search != null) search.setVisibility(homeFamily ? View.VISIBLE : View.GONE);
        if (mode != null) mode.setVisibility(homeFamily ? View.VISIBLE : View.GONE);
        if (refresh != null) refresh.setVisibility(refreshable ? View.VISIBLE : View.GONE);
        boolean account = homeFamily;
        if (bell != null) bell.setVisibility(account && !viewingSearch && !viewingMineSublist
                ? View.VISIBLE : View.GONE);
        if (qr != null) qr.setVisibility(account && !viewingSearch && !viewingMineSublist
                ? View.VISIBLE : View.GONE);
        ThemeHelper.applyHeaderTint(this, tvHeader, findViewById(R.id.iv_tablet_bell));
        applyTabletFeedSafeInsets();
        syncStatusBarForCurrentTab();
    }

    private void updateVisibility() {
        viewingSearch = false;
        if (currentTab == R.id.rail_mine && !viewingMineSublist) {
            minePanel.setVisibility(View.VISIBLE);
            swipeRefresh.setVisibility(View.GONE);
            if (tabletRegionStrip != null) tabletRegionStrip.setVisibility(View.GONE);
            tvHeader.setText("我的与收藏夹");
            refreshTabletMineLibrary();
            autoRefreshProfile();
            refreshUnreadBadge();
        } else {
            minePanel.setVisibility(View.GONE);
            swipeRefresh.setVisibility(View.VISIBLE);
            if (tabletRegionStrip != null) {
                tabletRegionStrip.setVisibility(currentTab == R.id.rail_home && !viewingMineSublist ? View.VISIBLE : View.GONE);
            }
            if (currentTab == R.id.rail_home) tvHeader.setText("首页");
            else if (currentTab == R.id.rail_dynamic) tvHeader.setText("关注");
            else if (currentTab == R.id.rail_live) tvHeader.setText("直播");
        }
        applyTopBarForPage();
        updateTabletColumnTip();
    }

    private void loadBangumiTablet(final int gen) {
        if (bangumiAdapter == null) {
            bangumiAdapter = new org.bili.rust.ui.BangumiAdapter(
                    new org.bili.rust.ui.BangumiAdapter.Listener() {
                @Override public void onSubTab(int index) {
                    bangumiSubTab = index;
                    bangumiPage = 1;
                    bangumiAdapter.setSubTab(index);
                    loadBangumiTablet(++feedRequestGen);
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
                    org.bili.rust.ui.M3Feedback.snackbar(TabletMainActivity.this,
                            label + "：暂无数据", Toast.LENGTH_SHORT).show();
                }
                @Override public void onItem(BiliModels.BangumiItem item) {
                    if (item.epId <= 0 && item.score != null && item.score.startsWith("BV")) {
                        BiliModels.VideoCard c = new BiliModels.VideoCard();
                        c.bvid = item.score; c.title = item.title; c.pic = item.cover;
                        openPlayer(c); return;
                    }
                    org.bili.rust.ui.BangumiDetailDialog.show(TabletMainActivity.this, item,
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
        bangumiHasMore = true;
        if (bangumiSubTab == 2 || bangumiSubTab == 3) {
            if (bangumiSubTab == 3) repo.searchVideosOrdered(org.bili.rust.ui.BiliRegions.KIDS_FALLBACK_QUERY, bangumiPage, "totalrank", bangumiUpCallback(gen));
            else repo.getRegionFeed(1, bangumiPage, 24, bangumiUpCallback(gen));
            return;
        }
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
                    org.bili.rust.ui.M3Feedback.snackbar(TabletMainActivity.this,
                            et.label + "加载失败: " + message, Toast.LENGTH_SHORT).show();
                }
            });
            return;
        }
        repo.getBangumiSections(bangumiSubTab == 1 ? 4 : 1, bangumiPage,
                new BiliRepository.Callback<java.util.List<BiliModels.BangumiSection>>() {
            @Override public void onSuccess(java.util.List<BiliModels.BangumiSection> data) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                bangumiAdapter.setSections(data);
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                org.bili.rust.ui.M3Feedback.snackbar(TabletMainActivity.this,
                        "番剧加载失败: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private BiliRepository.Callback<java.util.List<BiliModels.VideoCard>> bangumiUpCallback(final int gen) {
        return new BiliRepository.Callback<java.util.List<BiliModels.VideoCard>>() {
            @Override public void onSuccess(java.util.List<BiliModels.VideoCard> data) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                BiliModels.BangumiSection sec = new BiliModels.BangumiSection();
                sec.title = bangumiSubTab == 3 ? "少儿" : "UP动画";
                if (data != null) for (BiliModels.VideoCard v : data) {
                    BiliModels.BangumiItem b = new BiliModels.BangumiItem();
                    b.title = v.title; b.cover = v.pic; b.stat = v.ownerName; b.score = v.bvid;
                    sec.items.add(b);
                }
                bangumiAdapter.setSections(java.util.Collections.singletonList(sec));
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                org.bili.rust.ui.M3Feedback.snackbar(TabletMainActivity.this,
                        "番剧加载失败: " + message, Toast.LENGTH_SHORT).show();
            }
        };
    }

    private void advanceAndReload() {
        if (currentTab == R.id.rail_home) {
            if (selectedRegionRid == -2) popularPage = (popularPage % 15) + 1;
            else if (selectedRegionRid == 13) bangumiPage = (bangumiPage % 8) + 1;
            else if (selectedRegionRid > 0) regionPage = (regionPage % 15) + 1;
            else freshIdx++;
        }
        else if (currentTab == R.id.rail_live) livePage = (livePage % 10) + 1;
        reloadCurrent();
    }

    private void ensureMainGridLayoutManager() {
        if (rvVideos != null && gridLayoutManager != null && rvVideos.getLayoutManager() != gridLayoutManager) {
            rvVideos.setLayoutManager(gridLayoutManager);
        }
    }

    private void reloadCurrent() {
        loadingMore = false;
        applyGridColumns();
        final int gen = ++feedRequestGen;
        if (viewingSearch && lastSearchQuery != null && !lastSearchQuery.isEmpty()) {
            searchPage = 1;
            currentListMode = org.bili.rust.ui.VideoActionSheetHelper.ContextMode.FEED;
            ensureMainGridLayoutManager();
            if (rvVideos.getAdapter() != videoAdapter) rvVideos.setAdapter(videoAdapter);
            repo.searchVideosOrdered(lastSearchQuery, 1, lastSearchOrder, newVideoCallback(gen));
            return;
        }
        if (!viewingMineSublist) {
            currentListMode = org.bili.rust.ui.VideoActionSheetHelper.ContextMode.FEED;
        }
        if (currentTab == R.id.rail_home) {
            if (selectedRegionRid == 13) { loadBangumiTablet(gen); return; }
            ensureMainGridLayoutManager();
            if (rvVideos.getAdapter() != videoAdapter) rvVideos.setAdapter(videoAdapter);
            if (selectedRegionRid == -2) {
                repo.getPopular(popularPage, 24, newVideoCallback(gen));
            } else if (selectedRegionRid > 0) {
                repo.getRegionFeed(selectedRegionRid, regionPage, 24, newVideoCallback(gen));
            } else {
                repo.getHomeFeed(freshIdx, 24, newVideoCallback(gen));
            }
        } else if (currentTab == R.id.rail_dynamic) {
            BiliModels.AccountSession sess = repo.getSavedSession();
            if (sess == null || sess.mid <= 0) {
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                org.bili.rust.ui.M3Feedback.snackbar(this, "请先登录查看关注 UP 主动态", Toast.LENGTH_SHORT).show();
                AuthHubDialog.showTabletAuth(this, s -> {
                    refreshAccountUi();
                    updateModeUi();
                    reloadCurrent();
                });
                return;
            }
            dynamicOffset = "";
            dynamicHasMore = true;
            int dynCols = computeColumns();
            ensureDynamicStaggeredLayoutManager(dynCols);
            dynamicAdapter.setColumns(dynCols, contentWidthDp());
            if (rvVideos.getAdapter() != dynamicAdapter) rvVideos.setAdapter(dynamicAdapter);
            repo.getDynamicFeed("", org.bili.rust.ui.DynamicFeedLogic.serverTypeForTab(dynamicFeedType), new BiliRepository.Callback<BiliModels.DynamicFeedPage>() {
                @Override public void onSuccess(BiliModels.DynamicFeedPage data) {
                    if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                    dynamicOffset = data.offset != null ? data.offset : "";
                    dynamicHasMore = data.hasMore && !dynamicOffset.isEmpty();
                    dynamicAdapter.setData(data.upList, data.liveUpCount, data.dynamics);
                    if (data.dynamics.isEmpty()) {
                        org.bili.rust.ui.M3Feedback.snackbar(TabletMainActivity.this, "暂无关注动态，下拉刷新试试", Toast.LENGTH_SHORT).show();
                    }
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                    org.bili.rust.ui.M3Feedback.snackbar(TabletMainActivity.this, "动态加载失败: " + message, Toast.LENGTH_SHORT).show();
                }
            });
        } else if (currentTab == R.id.rail_live) {
            ensureMainGridLayoutManager();
            if (rvVideos.getAdapter() != liveAdapter) rvVideos.setAdapter(liveAdapter);
            repo.getLiveRooms(livePage, 24, newLiveCallback(gen));
        } else if (viewingMineSublist && lastMineLoader != null) {
            ensureMainGridLayoutManager();
            if (rvVideos.getAdapter() != videoAdapter) rvVideos.setAdapter(videoAdapter);
            lastMineLoader.run();
        }
    }

    private void afterAppend(int gen, int added) {
        if (added > 0) { consecutiveEmptyAppends = 0; return; }
        consecutiveEmptyAppends++;
        if (org.bili.rust.ui.FeedPagingLogic.shouldChainAfterEmptyAppend(
                added, consecutiveEmptyAppends - 1) && feedRequestGen == gen) {
            rvVideos.post(this::loadMoreCurrent);
        }
    }

    private void onAppendError(int gen) {
        if (feedRequestGen != gen) return;
        if (org.bili.rust.ui.FeedPagingLogic.shouldRetryAfterError(loadMoreRetries)) {
            long delay = org.bili.rust.ui.FeedPagingLogic.retryDelayMs(loadMoreRetries);
            loadMoreRetries++;
            rvVideos.postDelayed(() -> {
                if (feedRequestGen != gen) { loadingMore = false; return; }
                loadingMore = false;
                loadMoreCurrent();
            }, delay);
        } else {
            loadingMore = false;
            loadMoreRetries = 0;
        }
    }

    private void loadMoreCurrent() {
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
                repo.getFavResources(currentFavFolderId, nextFav, 24, newVideoAppendCallback(gen, () -> favPage = nextFav));
            }
            return;
        }
        if (!viewingSearch && currentTab == R.id.rail_home && selectedRegionRid == 13) {
            if (bangumiSubTab != 2 && bangumiSubTab != 3) {
                loadingMore = false;
                return;
            }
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
        if (viewingSearch && lastSearchQuery != null && !lastSearchQuery.isEmpty()) {
            final int nextPage = searchPage + 1;
            repo.searchVideosOrdered(lastSearchQuery, nextPage, lastSearchOrder,
                    newVideoAppendCallback(gen, () -> searchPage = nextPage));
            return;
        }
        if (currentTab == R.id.rail_home) {
            if (selectedRegionRid == -2) {
                final int nextPage = popularPage + 1;
                repo.getPopular(nextPage, 24, newVideoAppendCallback(gen, () -> popularPage = nextPage));
            } else if (selectedRegionRid > 0) {
                final int nextPage = regionPage + 1;
                repo.getRegionFeed(selectedRegionRid, nextPage, 24,
                        newVideoAppendCallback(gen, () -> regionPage = nextPage));
            } else {
                final int nextIdx = freshIdx + 1;
                repo.getHomeFeed(nextIdx, 24, newVideoAppendCallback(gen, () -> freshIdx = nextIdx));
            }
        } else if (currentTab == R.id.rail_dynamic) {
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
        } else if (currentTab == R.id.rail_live) {
            final int nextPage = livePage + 1;
            repo.getLiveRooms(nextPage, 24, newLiveAppendCallback(gen, () -> livePage = nextPage));
        } else {
            loadingMore = false;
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
        currentListMode = org.bili.rust.ui.VideoActionSheetHelper.ContextMode.FEED;
        etSearch.setText(kw);
        minePanel.setVisibility(View.GONE);
        swipeRefresh.setVisibility(View.VISIBLE);
        applyGridColumns();
        ensureMainGridLayoutManager();
        if (rvVideos.getAdapter() != videoAdapter) rvVideos.setAdapter(videoAdapter);
        tvHeader.setText("搜索 · " + kw);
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
                List<BiliModels.VideoCard> filtered = currentListMode == org.bili.rust.ui.VideoActionSheetHelper.ContextMode.FEED
                        ? filterBlocked(data) : data;
                videoAdapter.setItems(filtered);
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                org.bili.rust.ui.M3Feedback.snackbar(TabletMainActivity.this, "加载失败: " + message, Toast.LENGTH_SHORT).show();
            }
        };
    }

    private BiliRepository.Callback<List<BiliModels.LiveRoomCard>> newLiveCallback(int gen) {
        return new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
            @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                liveAdapter.setItems(data);
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                org.bili.rust.ui.M3Feedback.snackbar(TabletMainActivity.this, "直播加载失败: " + message, Toast.LENGTH_SHORT).show();
            }
        };
    }

    private BiliRepository.Callback<List<BiliModels.VideoCard>> newVideoAppendCallback(int gen, Runnable onSuccessCommit) {
        return new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (onSuccessCommit != null) onSuccessCommit.run();
                loadingMore = false;
                loadMoreRetries = 0;
                List<BiliModels.VideoCard> filtered = currentListMode == org.bili.rust.ui.VideoActionSheetHelper.ContextMode.FEED
                        ? filterBlocked(data) : data;
                afterAppend(gen, videoAdapter.appendItems(filtered));
            }
            @Override public void onError(String message) {
                onAppendError(gen);
            }
        };
    }

    private BiliRepository.Callback<List<BiliModels.LiveRoomCard>> newLiveAppendCallback(int gen, Runnable onSuccessCommit) {
        return new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
            @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                if (isFinishing() || isDestroyed() || feedRequestGen != gen) return;
                if (onSuccessCommit != null) onSuccessCommit.run();
                loadingMore = false;
                loadMoreRetries = 0;
                afterAppend(gen, liveAdapter.appendItems(data));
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
                    List<BiliModels.VideoCard> filtered = currentListMode == org.bili.rust.ui.VideoActionSheetHelper.ContextMode.FEED
                            ? filterBlocked(data) : data;
                    videoAdapter.setItems(filtered);
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed()) return;
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                    org.bili.rust.ui.M3Feedback.snackbar(TabletMainActivity.this, "加载失败: " + message, Toast.LENGTH_SHORT).show();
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
                    org.bili.rust.ui.M3Feedback.snackbar(TabletMainActivity.this, "直播加载失败: " + message, Toast.LENGTH_SHORT).show();
                }
            };

    private final BiliRepository.Callback<List<BiliModels.VideoCard>> videoAppendCallback =
            new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
                @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                    if (isFinishing() || isDestroyed()) return;
                    loadingMore = false;
                    List<BiliModels.VideoCard> filtered = currentListMode == org.bili.rust.ui.VideoActionSheetHelper.ContextMode.FEED
                            ? filterBlocked(data) : data;
                    videoAdapter.appendItems(filtered);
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
        Intent i = new Intent(this, TabletPlayerActivity.class);
        i.putExtra("bvid", card.bvid);
        i.putExtra("title", card.title);
        if (card.startMs > 0) i.putExtra("pos_ms", card.startMs);
        if (card.seasonId > 0) i.putExtra("season_id", card.seasonId);
        if (card.epId > 0) i.putExtra("ep_id", card.epId);
        if (openComments) i.putExtra("open_comments", true);
        org.bili.rust.ui.MotionHelper.startWithSlide(this, i);
    }

    private void openLivePlayer(BiliModels.LiveRoomCard room) {
        Intent i = new Intent(this, TabletPlayerActivity.class);
        i.putExtra("live_room_id", room.roomId);
        i.putExtra("title", room.title);
        i.putExtra("live_uname", room.uname);
        org.bili.rust.ui.MotionHelper.startWithSlide(this, i);
    }

    @Override
    public void onBackPressed() {
        if (viewingSearch) {
            viewingSearch = false;
            updateVisibility();
            reloadCurrent();
            return;
        }
        if (viewingMineSublist) {
            viewingMineSublist = false;
            updateVisibility();
            if (currentTab == R.id.rail_dynamic) reloadCurrent();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (tabletRegionScrollAnimator != null) {
            tabletRegionScrollAnimator.cancel();
            tabletRegionScrollAnimator = null;
        }
        badgeHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
