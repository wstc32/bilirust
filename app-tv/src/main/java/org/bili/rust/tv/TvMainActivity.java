package org.bili.rust.tv;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;
import org.bili.rust.cast.TvCastReceiverController;
import org.bili.rust.ui.DisplaySafeAreaHelper;
import org.bili.rust.ui.FormatUtils;
import org.bili.rust.ui.ImageLoader;
import org.bili.rust.ui.LiveRoomAdapter;
import org.bili.rust.ui.QrLoginDialog;
import org.bili.rust.ui.SettingsCenterDialog;
import org.bili.rust.ui.VideoCardAdapter;

import java.util.List;

/**
 * Netflix TV 2025 + Google 10-foot UI Main Screen:
 * - Floating top centered glass navigation bar (L1/R1 & D-Pad)
 * - 100% Full-width Dynamic Hero Billboard synced on card focus
 * - Dual horizontal snap-scroll swimlanes with Double-Ring pure white focus
 * - Native Remote D-Pad + Bluetooth/USB Gamepad (A/B/X/Y/L1/R1 + Left Stick)
 */
public final class TvMainActivity extends AppCompatActivity {
    private BiliRepository repo;
    private VideoCardAdapter videoAdapter;
    private LiveRoomAdapter liveAdapter;
    private TvCastReceiverController castReceiver;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private ImageView ivHeroBg;
    private TextView tvHeroTitle, tvHeroMeta, tvCastStatus, tvLane1Title;
    private TextView tvNavLogin, tvNavMode;
    private View searchRow;
    private EditText etSearch;
    private TextView[] topTabs;
    private int activeTabIdx = 1; // 0=search, 1=home, 2=popular, 3=region, 4=dynamic, 5=live, 6=history, 7=toview, 8=fav
    private int tvFreshIdx = 1;
    private int tvPopularPage = 1;
    private int tvLivePage = 1;
    private int tvSelectedRegionRid = 0;
    private String tvSelectedRegionName = "分区";
    private int tvRegionPage = 1;
    private String tvDynamicOffset = "";
    private boolean tvDynamicHasMore = true;
    private boolean tvLoadingMore = false;
    private String lastSearchQuery = "";
    private String lastSearchOrder = "totalrank";

    private BiliModels.VideoCard currentHeroVideo;
    private BiliModels.LiveRoomCard currentHeroLive;
    private long lastStickMoveMs = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_tv_main);
        androidx.core.view.WindowInsetsControllerCompat sysCtrl =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (sysCtrl != null) {
            sysCtrl.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            sysCtrl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        }

        View topBarScroll = findViewById(R.id.tv_top_bar_scroll);
        View tvRoot = findViewById(R.id.tv_root);
        DisplaySafeAreaHelper.listenSafeInsets(tvRoot, (l, t, r, b) -> {
            if (topBarScroll != null && topBarScroll.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                float d = getResources().getDisplayMetrics().density;
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) topBarScroll.getLayoutParams();
                lp.topMargin = t + (int) (10 * d);
                lp.leftMargin = Math.max(l, (int) (12 * d));
                lp.rightMargin = Math.max(r, (int) (12 * d));
                topBarScroll.setLayoutParams(lp);
            }
        });
        applyResponsiveHeroLayout();

        repo = BiliRepository.get(this);
        ivHeroBg = findViewById(R.id.iv_hero_bg);
        tvHeroTitle = findViewById(R.id.tv_hero_title);
        tvHeroMeta = findViewById(R.id.tv_hero_meta);
        tvCastStatus = findViewById(R.id.tv_cast_status);
        tvLane1Title = findViewById(R.id.tv_lane1_title);
        tvNavLogin = findViewById(R.id.tv_nav_login);
        tvNavMode = findViewById(R.id.tv_nav_mode);
        searchRow = findViewById(R.id.tv_search_row);
        etSearch = findViewById(R.id.et_tv_search);

        topTabs = new TextView[]{
                findViewById(R.id.tv_nav_search),
                findViewById(R.id.tv_nav_home),
                findViewById(R.id.tv_nav_popular),
                findViewById(R.id.tv_nav_region),
                findViewById(R.id.tv_nav_dynamic),
                findViewById(R.id.tv_nav_live),
                findViewById(R.id.tv_nav_history),
                findViewById(R.id.tv_nav_toview),
                findViewById(R.id.tv_nav_favorites)
        };

        RecyclerView rvVideos = findViewById(R.id.rv_tv_videos);
        LinearLayoutManager vidLm = new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false);
        rvVideos.setLayoutManager(vidLm);
        new LinearSnapHelper().attachToRecyclerView(rvVideos);
        videoAdapter = new VideoCardAdapter(this::openPlayer, VideoCardAdapter.CardStyle.TV_SWIMLANE);
        videoAdapter.setOnVideoFocusListener((card, pos) -> {
            updateHeroVideo(card);
            if (!tvLoadingMore && pos >= videoAdapter.getItemCount() - 3) {
                loadMoreSwimlane();
            }
        });
        rvVideos.setAdapter(videoAdapter);

        RecyclerView rvLive = findViewById(R.id.rv_tv_live);
        rvLive.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        new LinearSnapHelper().attachToRecyclerView(rvLive);
        liveAdapter = new LiveRoomAdapter(this::openLivePlayer, true);
        liveAdapter.setOnLiveFocusListener((room, pos) -> {
            updateHeroLive(room);
            if (!tvLoadingMore && pos >= liveAdapter.getItemCount() - 3) {
                tvLoadingMore = true;
                tvLivePage++;
                repo.getLiveRooms(tvLivePage, 16, new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
                    @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                        tvLoadingMore = false;
                        if (!isFinishing() && !isDestroyed()) liveAdapter.appendItems(data);
                    }
                    @Override public void onError(String message) { tvLoadingMore = false; }
                });
            }
        });
        rvLive.setAdapter(liveAdapter);

        findViewById(R.id.btn_hero_play).setOnClickListener(v -> {
            if (currentHeroVideo != null) openPlayer(currentHeroVideo);
            else if (currentHeroLive != null) openLivePlayer(currentHeroLive);
        });

        setupTopNav();
        refreshAccountUi();
        updateModeUi();
        startCastReceiver();

        // Load both Netflix-style swimlanes immediately!
        selectTab(1);
        repo.getLiveRooms(1, 16, liveCallback);
        autoRefreshProfile();
    }

    private void applyResponsiveHeroLayout() {
        float d = getResources().getDisplayMetrics().density;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        float widthDp = screenW / Math.max(1f, d);
        View heroContainer = findViewById(R.id.hero_container);
        if (heroContainer != null) {
            ViewGroup.LayoutParams lp = heroContainer.getLayoutParams();
            int targetH = Math.round(screenH * 0.44f);
            int maxHeroDp = widthDp >= 1400f ? 440 : 320;
            int minHeroDp = widthDp < 340f ? 190 : 240;
            lp.height = Math.max((int) (minHeroDp * d), Math.min((int) (maxHeroDp * d), targetH));
            heroContainer.setLayoutParams(lp);
        }
        View heroTextBox = findViewById(R.id.hero_text_box);
        if (heroTextBox != null) {
            ViewGroup.LayoutParams lp = heroTextBox.getLayoutParams();
            int maxTextDp = widthDp >= 1400f ? 760 : 560;
            lp.width = Math.min((int) (maxTextDp * d), Math.max((int) (220 * d), screenW - (int) (20 * d)));
            heroTextBox.setLayoutParams(lp);
        }
        if (tvHeroTitle != null) {
            tvHeroTitle.setTextSize(widthDp < 340f ? 17f : (widthDp < 520f ? 19f : (widthDp >= 1400f ? 28f : 22f)));
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyResponsiveHeroLayout();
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

    private void refreshAccountUi() {
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s != null && s.mid > 0) {
            String name = (s.uname != null && !s.uname.isEmpty()) ? s.uname : "已登录";
            tvNavLogin.setText(name);
            tvNavLogin.setTextColor(0xFFFFFFFF);
        } else {
            tvNavLogin.setText("登录");
            tvNavLogin.setTextColor(0xFFFB7299);
        }
    }

    private void updateModeUi() {
        boolean anon = repo.isIncognito();
        tvNavMode.setVisibility(View.VISIBLE);
        tvNavMode.setText(anon ? "无痕" : "有痕");
        tvNavMode.setTextColor(anon ? 0xFFFB7299 : 0xFFD4D4D8);
    }

    private void setupTopNav() {
        for (int i = 0; i < topTabs.length; i++) {
            final int idx = i;
            topTabs[i].setOnClickListener(v -> selectTab(idx));
        }
        findViewById(R.id.tv_nav_settings).setOnClickListener(v ->
                SettingsCenterDialog.showForTv(this, () -> { refreshAccountUi(); updateModeUi(); }));
        tvCastStatus.setOnClickListener(v ->
                new AlertDialog.Builder(this)
                        .setTitle("手机 / 平板投屏指引")
                        .setMessage("1. 确保手机/平板与本电视连接同一 Wi-Fi\n2. 在手机版或平板 HD 版播放视频\n3. 点击视频下方的「投屏」选择本电视即可同步大屏播放与弹幕")
                        .setPositiveButton("知道了", null)
                        .show());
        tvNavMode.setOnClickListener(v -> {
            boolean next = !repo.isIncognito();
            repo.setIncognito(next);
            updateModeUi();
            Toast.makeText(this, next ? "已切为无痕模式（不影响推荐）" : "已切为有痕模式（正常个性推荐）", Toast.LENGTH_SHORT).show();
            selectTab(activeTabIdx);
        });
        tvNavLogin.setOnClickListener(v -> {
            BiliModels.AccountSession s = repo.getSavedSession();
            boolean anon = repo.isIncognito();
            if (s != null && s.mid > 0) {
                String[] opts = {
                        "消息中心（回复 / @我 / 点赞 / 通知）",
                        "我的关注与粉丝",
                        anon ? "退出无痕浏览（恢复推荐）" : "开启无痕浏览（不污染推荐）",
                        "切换账号（重新扫码）",
                        "退出登录"
                };
                new AlertDialog.Builder(this)
                        .setTitle(s.uname)
                        .setItems(opts, (d, which) -> {
                            if (which == 0) {
                                org.bili.rust.ui.MessageCenterDialog.show(this, (bv, t) -> {
                                    Intent i = new Intent(this, TvPlayerActivity.class);
                                    i.putExtra("bvid", bv);
                                    i.putExtra("title", t != null ? t : bv);
                                    startActivity(i);
                                });
                            } else if (which == 1) {
                                org.bili.rust.ui.RelationListDialog.show(this, false, this::openPlayer);
                            } else if (which == 2) {
                                repo.setIncognito(!anon);
                                updateModeUi();
                                Toast.makeText(this, !anon ? "已开启无痕浏览" : "已退出无痕浏览", Toast.LENGTH_SHORT).show();
                                selectTab(activeTabIdx);
                            } else if (which == 3) {
                                QrLoginDialog.show(this, ns -> {
                                    Toast.makeText(this, "登录成功: " + ns.uname, Toast.LENGTH_LONG).show();
                                    refreshAccountUi();
                                    selectTab(activeTabIdx);
                                });
                            } else {
                                repo.clearSession();
                                refreshAccountUi();
                                Toast.makeText(this, "已退出登录", Toast.LENGTH_SHORT).show();
                            }
                        }).show();
            } else {
                QrLoginDialog.show(this, ns -> {
                    Toast.makeText(this, "登录成功: " + ns.uname, Toast.LENGTH_LONG).show();
                    refreshAccountUi();
                    selectTab(activeTabIdx);
                });
            }
        });

        findViewById(R.id.btn_tv_do_search).setOnClickListener(v -> performSearch());
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                performSearch();
                return true;
            }
            return false;
        });
    }

    private void selectTab(int idx) {
        activeTabIdx = idx;
        for (int i = 0; i < topTabs.length; i++) {
            boolean sel = (i == idx);
            topTabs[i].setBackgroundResource(org.bili.rust.ui.R.drawable.bg_tv_pill_focus);
            topTabs[i].setSelected(sel);
            topTabs[i].setTextColor(sel ? 0xFFFFFFFF : 0xFFD4D4D8);
        }
        View rvVid = findViewById(R.id.rv_tv_videos);
        searchRow.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        boolean liveOnly = (idx == 5);
        if (rvVid != null) rvVid.setVisibility(liveOnly ? View.GONE : View.VISIBLE);
        tvLane1Title.setVisibility(liveOnly ? View.GONE : View.VISIBLE);
        tvLoadingMore = false;
        if (idx == 0) {
            org.bili.rust.ui.SearchHubDialog.show(this, lastSearchQuery, lastSearchOrder, (kw, order) -> {
                lastSearchQuery = kw;
                lastSearchOrder = order;
                etSearch.setText(kw);
                tvLane1Title.setText("搜索 · " + kw);
                if (kw.startsWith("BV") && kw.length() >= 10) {
                    BiliModels.VideoCard direct = new BiliModels.VideoCard();
                    direct.bvid = kw;
                    direct.title = kw;
                    openPlayer(direct);
                    return;
                }
                repo.searchVideosOrdered(kw, 1, order, videoCallback);
            });
        } else if (idx == 1) {
            tvLane1Title.setText("为你推荐");
            repo.getHomeFeed(tvFreshIdx++, 20, videoCallback);
        } else if (idx == 2) {
            tvLane1Title.setText("全站热门");
            repo.getPopular(tvPopularPage, 20, videoCallback);
            tvPopularPage = (tvPopularPage % 15) + 1;
        } else if (idx == 3) {
            showTvRegionPicker();
        } else if (idx == 4) {
            BiliModels.AccountSession s = repo.getSavedSession();
            if (s == null || s.mid <= 0) {
                Toast.makeText(this, "请先扫码登录查看关注动态", Toast.LENGTH_SHORT).show();
                QrLoginDialog.show(this, ns -> {
                    refreshAccountUi();
                    if (ns != null && ns.mid > 0) selectTab(4);
                });
                return;
            }
            tvLane1Title.setText("关注动态");
            tvDynamicOffset = "";
            tvDynamicHasMore = true;
            repo.getDynamicFeed("", new BiliRepository.Callback<BiliModels.DynamicFeedPage>() {
                @Override public void onSuccess(BiliModels.DynamicFeedPage data) {
                    if (isFinishing() || isDestroyed()) return;
                    tvDynamicOffset = data.offset != null ? data.offset : "";
                    tvDynamicHasMore = data.hasMore && !tvDynamicOffset.isEmpty();
                    videoCallback.onSuccess(data.items);
                }
                @Override public void onError(String message) {
                    if (!isFinishing() && !isDestroyed()) Toast.makeText(TvMainActivity.this, "动态加载失败: " + message, Toast.LENGTH_SHORT).show();
                }
            });
        } else if (idx == 5) {
            repo.getLiveRooms(tvLivePage, 20, liveCallback);
            tvLivePage = (tvLivePage % 10) + 1;
        } else if (idx == 6) {
            BiliModels.AccountSession s = repo.getSavedSession();
            if (s == null || s.mid <= 0) {
                Toast.makeText(this, "请先扫码登录查看观看历史", Toast.LENGTH_SHORT).show();
                QrLoginDialog.show(this, ns -> {
                    refreshAccountUi();
                    if (ns != null && ns.mid > 0) selectTab(6);
                });
                return;
            }
            tvLane1Title.setText("观看历史");
            repo.getHistory(24, videoCallback);
        } else if (idx == 7) {
            BiliModels.AccountSession s = repo.getSavedSession();
            if (s == null || s.mid <= 0) {
                Toast.makeText(this, "请先扫码登录查看稍后再看", Toast.LENGTH_SHORT).show();
                QrLoginDialog.show(this, ns -> {
                    refreshAccountUi();
                    if (ns != null && ns.mid > 0) selectTab(7);
                });
                return;
            }
            tvLane1Title.setText("稍后再看");
            repo.getWatchLater(videoCallback);
        } else if (idx == 8) {
            openFavorites();
        }
    }

    private void showTvRegionPicker() {
        java.util.List<org.bili.rust.ui.BiliRegions.Region> list = org.bili.rust.ui.BiliRegions.getEnabledRegions(this);
        String[] labels = new String[list.size() + 1];
        for (int i = 0; i < list.size(); i++) labels[i] = list.get(i).name;
        labels[list.size()] = "+ 自定义显示分区";
        new AlertDialog.Builder(this)
                .setTitle("选择 B 站分区")
                .setItems(labels, (d, which) -> {
                    if (which == list.size()) {
                        org.bili.rust.ui.BiliRegions.showPickerDialog(this, this::showTvRegionPicker);
                        return;
                    }
                    org.bili.rust.ui.BiliRegions.Region r = list.get(which);
                    tvSelectedRegionRid = r.rid;
                    tvSelectedRegionName = r.name;
                    tvRegionPage = 1;
                    tvLane1Title.setText("分区 · " + r.name);
                    repo.getRegionFeed(r.rid, tvRegionPage, 20, videoCallback);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void loadMoreSwimlane() {
        tvLoadingMore = true;
        BiliRepository.Callback<List<BiliModels.VideoCard>> appendCb = new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
            @Override public void onSuccess(List<BiliModels.VideoCard> data) {
                tvLoadingMore = false;
                if (isFinishing() || isDestroyed()) return;
                videoAdapter.appendItems(filterBlocked(data));
            }
            @Override public void onError(String message) { tvLoadingMore = false; }
        };
        if (activeTabIdx == 1) {
            repo.getHomeFeed(tvFreshIdx++, 20, appendCb);
        } else if (activeTabIdx == 2) {
            repo.getPopular(tvPopularPage++, 20, appendCb);
        } else if (activeTabIdx == 3 && tvSelectedRegionRid > 0) {
            repo.getRegionFeed(tvSelectedRegionRid, ++tvRegionPage, 20, appendCb);
        } else if (activeTabIdx == 4 && tvDynamicHasMore && !tvDynamicOffset.isEmpty()) {
            repo.getDynamicFeed(tvDynamicOffset, new BiliRepository.Callback<BiliModels.DynamicFeedPage>() {
                @Override public void onSuccess(BiliModels.DynamicFeedPage data) {
                    tvLoadingMore = false;
                    if (isFinishing() || isDestroyed()) return;
                    tvDynamicOffset = data.offset != null ? data.offset : "";
                    tvDynamicHasMore = data.hasMore && !tvDynamicOffset.isEmpty();
                    videoAdapter.appendItems(filterBlocked(data.items));
                }
                @Override public void onError(String message) { tvLoadingMore = false; }
            });
        } else {
            tvLoadingMore = false;
        }
    }

    private List<BiliModels.VideoCard> filterBlocked(List<BiliModels.VideoCard> raw) {
        if (raw == null || raw.isEmpty()) return raw;
        java.util.Set<Long> blocked = org.bili.rust.ui.UiPrefs.get(this).getBlockedMids();
        if (blocked.isEmpty()) return raw;
        java.util.List<BiliModels.VideoCard> out = new java.util.ArrayList<>(raw.size());
        for (BiliModels.VideoCard c : raw) {
            if (c != null && (c.ownerMid <= 0 || !blocked.contains(c.ownerMid))) out.add(c);
        }
        return out;
    }

    private void updateHeroVideo(BiliModels.VideoCard card) {
        if (card == null) return;
        currentHeroVideo = card;
        currentHeroLive = null;
        tvHeroTitle.setText(card.title != null ? card.title : "");
        String owner = card.ownerName != null ? card.ownerName : "";
        tvHeroMeta.setText("精选推荐 · " + owner + " · " + FormatUtils.formatCount(card.view) + "次观看 · " + FormatUtils.formatDuration(card.duration));
        ImageLoader.load(ivHeroBg, card.pic);
    }

    private void updateHeroLive(BiliModels.LiveRoomCard room) {
        if (room == null) return;
        currentHeroLive = room;
        currentHeroVideo = null;
        tvHeroTitle.setText(room.title != null ? room.title : "");
        tvHeroMeta.setText("LIVE 正在直播 · " + room.uname + " · " + FormatUtils.formatCount(room.online) + "人气");
        ImageLoader.load(ivHeroBg, room.cover);
    }

    private void openFavorites() {
        BiliModels.AccountSession s = repo.getSavedSession();
        if (s == null || s.mid <= 0) {
            Toast.makeText(this, "请先扫码登录查看收藏夹", Toast.LENGTH_SHORT).show();
            QrLoginDialog.show(this, ns -> {
                refreshAccountUi();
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
                new AlertDialog.Builder(TvMainActivity.this).setTitle("选择收藏夹").setItems(names, (d, which) -> {
                    BiliModels.FavFolder f = folders.get(which);
                    tvLane1Title.setText("我的收藏 · " + f.title);
                    repo.getFavResources(f.id, 1, 20, videoCallback);
                }).show();
            }
            @Override public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TvMainActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void startCastReceiver() {
        castReceiver = new TvCastReceiverController(this);
        castReceiver.start(new TvCastReceiverController.CommandListener() {
            @Override
            public void onStarted(int port) {
                tvCastStatus.setText("手机投屏已就绪");
            }
            @Override
            public void onCommand(BiliModels.CastCommand cmd) {
                if ("play".equals(cmd.cmd) && cmd.bvid != null && !cmd.bvid.isEmpty()) {
                    Intent intent = new Intent(TvMainActivity.this, TvPlayerActivity.class);
                    intent.putExtra("bvid", cmd.bvid);
                    intent.putExtra("cid", cmd.cid);
                    intent.putExtra("title", cmd.title);
                    intent.putExtra("pos_ms", cmd.posMs);
                    intent.putExtra("qn", cmd.qn);
                    intent.putExtra("danmaku", cmd.danmaku);
                    startActivity(intent);
                }
            }
        });
    }

    private void performSearch() {
        String kw = etSearch.getText().toString().trim();
        if (kw.isEmpty()) return;
        tvLane1Title.setText("搜索 · " + kw);
        if (kw.startsWith("BV") && kw.length() >= 10) {
            BiliModels.VideoCard direct = new BiliModels.VideoCard();
            direct.bvid = kw;
            direct.title = kw;
            openPlayer(direct);
            return;
        }
        repo.searchVideos(kw, 1, videoCallback);
    }

    private final BiliRepository.Callback<List<BiliModels.VideoCard>> videoCallback =
            new BiliRepository.Callback<List<BiliModels.VideoCard>>() {
                @Override
                public void onSuccess(List<BiliModels.VideoCard> data) {
                    if (isFinishing() || isDestroyed()) return;
                    List<BiliModels.VideoCard> filtered = filterBlocked(data);
                    videoAdapter.setItems(filtered);
                    if (filtered != null && !filtered.isEmpty()) updateHeroVideo(filtered.get(0));
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(TvMainActivity.this, "加载失败: " + message, Toast.LENGTH_SHORT).show();
                }
            };

    private final BiliRepository.Callback<List<BiliModels.LiveRoomCard>> liveCallback =
            new BiliRepository.Callback<List<BiliModels.LiveRoomCard>>() {
                @Override public void onSuccess(List<BiliModels.LiveRoomCard> data) {
                    if (isFinishing() || isDestroyed()) return;
                    liveAdapter.setItems(data);
                }
                @Override public void onError(String message) {}
            };

    private void openPlayer(BiliModels.VideoCard card) {
        Intent i = new Intent(this, TvPlayerActivity.class);
        i.putExtra("bvid", card.bvid);
        i.putExtra("title", card.title);
        startActivity(i);
    }

    private void openLivePlayer(BiliModels.LiveRoomCard room) {
        Intent i = new Intent(this, TvPlayerActivity.class);
        i.putExtra("live_room_id", room.roomId);
        i.putExtra("title", room.title);
        startActivity(i);
    }

    // Native Gamepad + TV Remote shortcuts
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L1) {
            selectTab((activeTabIdx + topTabs.length - 1) % topTabs.length);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_R1) {
            selectTab((activeTabIdx + 1) % topTabs.length);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            selectTab(0);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_X) {
            SettingsCenterDialog.showForTv(this, () -> { refreshAccountUi(); updateModeUi(); });
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // Left Analog Stick support with 0.35 deadzone & throttle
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
                dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, x > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT));
                return true;
            }
            if (Math.abs(y) > 0.35f) {
                lastStickMoveMs = now;
                dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, y > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP));
                return true;
            }
        }
        return super.onGenericMotionEvent(event);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (castReceiver != null) castReceiver.resumePolling();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (castReceiver != null) castReceiver.pausePolling();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (castReceiver != null) castReceiver.stop();
        super.onDestroy();
    }
}
