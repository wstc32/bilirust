package org.bili.rust.ui;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.BitmapFactory;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Dynamic detail page: full rich text (emotes), images, and the comment
 * thread with pagination + composer (text / emote / picture).
 * All parsing and requests live in Rust; this is the Android UI shell.
 */
public final class DynamicDetailActivity extends AppCompatActivity {
    public static final String EXTRA_FOCUS_COMMENT = "focus_comment";
    public static final String EXTRA_COMMENT_OID = "comment_oid";
    public static final String EXTRA_COMMENT_TYPE = "comment_type";
    public static final String EXTRA_COMMENT_ID = "comment_id";

    public interface OnVideoClick { void onVideoClick(BiliModels.VideoCard card); }
    public interface OnLiveClick { void onLiveClick(long roomId, String title, String uname); }

    private static BiliModels.DynamicItem pendingItem;
    private static OnVideoClick pendingVideo;
    private static OnLiveClick pendingLive;

    public static void launch(Context ctx, BiliModels.DynamicItem item,
                              OnVideoClick video, OnLiveClick live) {
        launch(ctx, item, video, live, false);
    }

    public static void launch(Context ctx, BiliModels.DynamicItem item,
                              OnVideoClick video, OnLiveClick live,
                              boolean focusComment) {
        pendingItem = item;
        pendingVideo = video;
        pendingLive = live;
        Intent i = new Intent(ctx, DynamicDetailActivity.class);
        if (item != null) {
            i.putExtra("id_str", item.idStr);
            if (item.commentOid > 0) {
                i.putExtra(EXTRA_COMMENT_OID, item.commentOid);
                i.putExtra(EXTRA_COMMENT_TYPE, item.commentType);
            }
        }
        if (focusComment) i.putExtra(EXTRA_FOCUS_COMMENT, true);
        MotionHelper.startWithSlide(ctx, i);
    }

    private BiliRepository repo;
    private BiliModels.DynamicItem item;
    private OnVideoClick videoClick;
    private OnLiveClick liveClick;
    private ScrollView scrollView;
    private View commentsSection;
    private View wideTopBar;
    private View wideComposer;

    private void applyWideLayout(Configuration config) {
        WideLayoutHelper.applyCenteredMaxWidth(wideTopBar, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 8, config);
        WideLayoutHelper.applyCenteredMaxWidth(contentBox, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 16, config);
        WideLayoutHelper.applyCenteredMaxWidth(wideComposer, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 12, config);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyWideLayout(newConfig);
        if (item != null) {
            renderItem(item, newConfig);
        }
    }
    private boolean focusComment;
    private boolean didAutoScrollToComments;
    private LinearLayout contentBox;
    private TextView actionCommentLabelTv;
    private TextView commentCountTv;
    private TextView statusTv;
    private TextView footerTv;
    private ReplyAdapter replyAdapter;
    private String nextOffset = "";
    private boolean loadingReplies;
    private boolean repliesEnd;
    private int loadedReplyCount;
    private long replyTotalCount;
    private int replyPageGuard;
    private BiliModels.ReplyItem replyTarget;
    private EditText etInput;
    private TextView attachChip;
    private TextView btnSend;
    private Uri pendingImageUri;
    private boolean sending;

    private final ActivityResultLauncher<String> pickImage =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    pendingImageUri = uri;
                    if (attachChip != null) {
                        attachChip.setText("已选图片");
                        IconHelper.compoundEnd(attachChip, R.drawable.ic_line_close,
                                ThemeHelper.textSecondary(DynamicDetailActivity.this), 14);
                        attachChip.setVisibility(View.VISIBLE);
                    }
                    updateSendButtonState();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        SmoothFeedHelper.requestHighRefreshRate(this);
        repo = BiliRepository.get(this);
        item = pendingItem;
        videoClick = pendingVideo;
        liveClick = pendingLive;
        pendingItem = null;
        pendingVideo = null;
        pendingLive = null;
        focusComment = getIntent().getBooleanExtra(EXTRA_FOCUS_COMMENT, false);
        if (item != null && item.commentOid <= 0) {
            long oidExtra = getIntent().getLongExtra(EXTRA_COMMENT_OID, 0L);
            if (oidExtra > 0) {
                item.commentOid = oidExtra;
                item.commentType = getIntent().getIntExtra(EXTRA_COMMENT_TYPE, item.commentType > 0 ? item.commentType : 17);
            }
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ContextCompat.getColor(this, R.color.yt_surface_root));

        // Top bar (full-bleed solid background + bottom divider so scrolled content never bleeds through)
        LinearLayout topBarContainer = new LinearLayout(this);
        topBarContainer.setOrientation(LinearLayout.VERTICAL);
        topBarContainer.setBackgroundColor(ContextCompat.getColor(this, R.color.yt_surface_root));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(6), dp(16), dp(6));
        wideTopBar = top;
        ImageView back = IconHelper.iconButton(this, R.drawable.ic_line_chevron_left,
                ThemeHelper.textPrimary(this), 22, 11, "返回");
        back.setOnClickListener(v -> finish());
        top.addView(back);
        TextView topTitle = text("动态详情", 16f, ThemeHelper.textPrimary(this), true);
        LinearLayout.LayoutParams topTitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topTitleLp.setMarginStart(dp(4));
        top.addView(topTitle, topTitleLp);
        topBarContainer.addView(top);
        topBarContainer.addView(IconHelper.divider(this));
        root.addView(topBarContainer);

        scrollView = new ScrollView(this);
        scrollView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        scrollView.setFillViewport(true);
        contentBox = new LinearLayout(this);
        contentBox.setOrientation(LinearLayout.VERTICAL);
        contentBox.setPadding(dp(16), dp(8), dp(16), dp(16));
        scrollView.addView(contentBox);
        root.addView(scrollView);
        scrollView.getViewTreeObserver().addOnScrollChangedListener(() -> {
            View child = scrollView.getChildAt(0);
            if (child == null) return;
            int diff = child.getBottom() - (scrollView.getHeight() + scrollView.getScrollY());
            if (diff < dp(400)) loadReplies(false);
        });

        LinearLayout composerContainer = new LinearLayout(this);
        composerContainer.setOrientation(LinearLayout.VERTICAL);
        composerContainer.setBackgroundColor(ContextCompat.getColor(this, R.color.cinema_surface_1));
        composerContainer.addView(IconHelper.divider(this));
        wideComposer = buildComposer();
        composerContainer.addView(wideComposer);
        root.addView(composerContainer);

        // Apply left/top/right safe padding on root; bottom/IME insets are handled once on composerContainer.
        DisplaySafeAreaHelper.applySafePadding(root, true, true, true, false);
        ViewCompat.setOnApplyWindowInsetsListener(composerContainer, (v, insets) -> {
            int sysBottom = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()).bottom;
            int imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            int bottom = Math.max(sysBottom, imeBottom);
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), bottom);
            return insets;
        });
        if (ViewCompat.isAttachedToWindow(composerContainer)) {
            ViewCompat.requestApplyInsets(composerContainer);
        } else {
            composerContainer.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {
                    v.removeOnAttachStateChangeListener(this);
                    ViewCompat.requestApplyInsets(v);
                }
                @Override public void onViewDetachedFromWindow(View v) {}
            });
        }
        setContentView(root);
        applyWideLayout(getResources().getConfiguration());

        if (item != null) {
            renderItem(item, getResources().getConfiguration());
            if (item.commentOid > 0) {
                loadReplies(true);
            } else {
                updateCommentStatus(true, true, false, "");
            }
            // Refresh full detail in background (richer segments/images and comment_oid).
            if (item.idStr != null && !item.idStr.isEmpty()) {
                repo.getDynamicDetail(item.idStr, new BiliRepository.Callback<BiliModels.DynamicItem>() {
                    @Override public void onSuccess(BiliModels.DynamicItem data) {
                        if (isFinishing() || isDestroyed() || data == null) return;
                        item = data;
                        renderItem(item, getResources().getConfiguration());
                        if (replyAdapter != null && item.commentOid > 0) {
                            replyAdapter.setInlineSubReplies(repo, item.commentOid, item.commentType);
                        }
                        if (loadedReplyCount == 0 && !loadingReplies) {
                            loadReplies(true);
                        }
                    }
                    @Override public void onError(String message) {
                        if (isFinishing() || isDestroyed()) return;
                        if (item != null && item.commentOid <= 0) {
                            updateCommentStatus(true, false, true, message);
                        }
                    }
                });
            } else if (item.commentOid <= 0) {
                updateCommentStatus(false, false, false, "");
            }
        } else {
            String id = getIntent().getStringExtra("id_str");
            statusTv = text("加载中…", 14f, ThemeHelper.textSecondary(this), false);
            contentBox.addView(statusTv);
            repo.getDynamicDetail(id != null ? id : "", new BiliRepository.Callback<BiliModels.DynamicItem>() {
                @Override public void onSuccess(BiliModels.DynamicItem data) {
                    if (isFinishing() || isDestroyed()) return;
                    item = data;
                    renderItem(item, getResources().getConfiguration());
                    loadReplies(true);
                }
                @Override public void onError(String message) {
                    if (statusTv != null) {
                        statusTv.setText("加载失败: " + message);
                        statusTv.setVisibility(View.VISIBLE);
                    }
                }
            });
        }
    }

    private void renderItem(BiliModels.DynamicItem d, Configuration config) {
        if (d == null) return;
        float windowWidthDp = WideLayoutHelper.windowWidthDp(this, config);
        float windowHeightDp = WideLayoutHelper.windowHeightDp(this, config);
        float contentWidthDp = DynamicDetailLogic.contentWidthDp(
                windowWidthDp, windowHeightDp, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 16);

        // Keep comments section if already built.
        int keepFrom = -1;
        for (int i = 0; i < contentBox.getChildCount(); i++) {
            if ("comments".equals(contentBox.getChildAt(i).getTag())) { keepFrom = i; break; }
        }
        if (keepFrom >= 0) {
            contentBox.removeViews(0, keepFrom);
        } else {
            contentBox.removeAllViews();
        }
        int insertAt = 0;

        // Author header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, dp(4), 0, dp(2));
        ImageView avatar = new ImageView(this);
        avatar.setBackgroundResource(R.drawable.bg_circle_avatar);
        avatar.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ImageLoader.loadCircle(avatar, d.authorFace);
        header.addView(avatar);
        LinearLayout nameCol = new LinearLayout(this);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.setMarginStart(dp(12));
        nameCol.setLayoutParams(nameLp);
        nameCol.addView(text(d.authorName != null && !d.authorName.isEmpty() ? d.authorName : "UP主",
                15.5f, ThemeHelper.textPrimary(this), true));
        if (d.pubTime != null && !d.pubTime.isEmpty()) {
            TextView timeTv = text(d.pubTime, 12f, ThemeHelper.textSecondary(this), false);
            LinearLayout.LayoutParams timeLp = wrapLp();
            timeLp.topMargin = dp(2);
            timeTv.setLayoutParams(timeLp);
            nameCol.addView(timeTv);
        }
        header.addView(nameCol);
        contentBox.addView(header, insertAt++);

        DynamicFeedLogic.BodyPlan plan = DynamicFeedLogic.planBody(
                d.title, d.text, d.images.size());
        if (plan.showTitle) {
            TextView title = text(d.title.trim(), 17f, ThemeHelper.textPrimary(this), true);
            RichTextHelper.makeSelectable(title);
            LinearLayout.LayoutParams lp = wrapLp();
            lp.topMargin = dp(12);
            title.setLayoutParams(lp);
            contentBox.addView(title, insertAt++);
        }
        if (plan.showBody || !d.segments.isEmpty()) {
            TextView body = text("", 15.5f, ThemeHelper.textPrimary(this), false);
            body.setLineSpacing(0, 1.3f);
            RichTextHelper.apply(body, d.segments, d.text, this::onSegmentClick);
            RichTextHelper.makeSelectable(body);
            LinearLayout.LayoutParams lp = wrapLp();
            lp.topMargin = dp(10);
            body.setLayoutParams(lp);
            contentBox.addView(body, insertAt++);
        }
        if (d.video != null) {
            View card = buildVideoCard(d.video);
            contentBox.addView(card, insertAt++);
        } else if (d.liveRoomId > 0) {
            TextView live = text("直播中，点击进入直播间", 14f,
                    ContextCompat.getColor(this, R.color.live_red), true);
            IconHelper.compoundStart(live, R.drawable.ic_line_live_dot,
                    ContextCompat.getColor(this, R.color.live_red), 9);
            live.setPadding(0, dp(12), 0, dp(4));
            live.setFocusable(true);
            live.setOnClickListener(v -> {
                if (liveClick != null) liveClick.onLiveClick(d.liveRoomId, d.title, d.authorName);
            });
            contentBox.addView(live, insertAt++);
            if (!d.images.isEmpty()) {
                contentBox.addView(buildImages(d, contentWidthDp, windowHeightDp), insertAt++);
            }
        } else if (!d.images.isEmpty()) {
            contentBox.addView(buildImages(d, contentWidthDp, windowHeightDp), insertAt++);
        }
        if (d.forward != null) {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setColor(ContextCompat.getColor(this, R.color.cinema_surface_2));
            bg.setCornerRadius(dp(14));
            box.setBackground(bg);
            int pad = dp(12);
            box.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams lp = wrapLp();
            lp.topMargin = dp(12);
            box.setLayoutParams(lp);
            box.addView(text("@" + (d.forward.authorName != null ? d.forward.authorName : ""),
                    13.5f, ThemeHelper.textPrimary(this), true));
            TextView fbody = text("", 14.5f, ThemeHelper.textPrimary(this), false);
            RichTextHelper.apply(fbody, d.forward.segments, d.forward.text, this::onSegmentClick);
            RichTextHelper.makeSelectable(fbody);
            box.addView(fbody);
            if (!d.forward.images.isEmpty()) {
                box.addView(buildImages(d.forward,
                        DynamicDetailLogic.forwardContentWidthDp(contentWidthDp), windowHeightDp));
            }
            if (d.forward.video != null) box.addView(buildVideoCard(d.forward.video));
            final BiliModels.DynamicItem fwd = d.forward;
            box.setClickable(true);
            box.setFocusable(true);
            MotionHelper.addRipple(box);
            box.setOnClickListener(v -> {
                if (fwd.video != null && videoClick != null) {
                    videoClick.onVideoClick(fwd.video);
                } else {
                    DynamicDetailActivity.launch(DynamicDetailActivity.this, fwd, videoClick, liveClick, false);
                }
            });
            contentBox.addView(box, insertAt++);
        }

        // Action row (forward/like are display-only since no dynamic repost/like API exists in Rust)
        LinearLayout actionBlock = new LinearLayout(this);
        actionBlock.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams blockLp = wrapLp();
        blockLp.topMargin = dp(14);
        actionBlock.setLayoutParams(blockLp);
        actionBlock.addView(IconHelper.divider(this));
        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        actionRow.addView(buildActionCell(
                R.drawable.ic_line_share,
                DynamicFeedLogic.statLabel("转发", d.forwardCount),
                null));
        LinearLayout commentCell = buildActionCell(
                R.drawable.ic_line_chat,
                DynamicFeedLogic.statLabel("评论", Math.max(d.commentCount, replyTotalCount)),
                v -> scrollToComments());
        actionCommentLabelTv = (TextView) commentCell.getChildAt(1);
        actionRow.addView(commentCell);
        actionRow.addView(buildActionCell(
                R.drawable.ic_line_heart,
                DynamicFeedLogic.statLabel("点赞", d.likeCount),
                null));
        actionBlock.addView(actionRow);
        actionBlock.addView(IconHelper.divider(this));
        contentBox.addView(actionBlock, insertAt);

        if (keepFrom < 0) buildCommentsSection();
        updateCommentHeaderCount();
        maybeScrollToComments();
    }

    private LinearLayout buildActionCell(int iconRes, String label, View.OnClickListener onClick) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.HORIZONTAL);
        cell.setGravity(Gravity.CENTER);
        cell.setMinimumHeight(dp(44));
        cell.setPadding(dp(8), dp(8), dp(8), dp(8));
        cell.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int color = ThemeHelper.textSecondary(this);
        cell.addView(IconHelper.iconView(this, iconRes, color, 18));
        TextView tv = text(label, 13f, color, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(dp(6));
        cell.addView(tv, lp);
        if (onClick != null) {
            cell.setClickable(true);
            cell.setFocusable(true);
            MotionHelper.addRipple(cell);
            cell.setOnClickListener(onClick);
        } else {
            cell.setClickable(false);
            cell.setFocusable(false);
        }
        return cell;
    }

    private View buildVideoCard(BiliModels.VideoCard card) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(12);
        box.setLayoutParams(lp);
        AspectRatioFrameLayout coverWrap = new AspectRatioFrameLayout(this);
        coverWrap.setAspectRatio(16f / 9f);
        roundCorners(coverWrap, dp(12));
        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverWrap.addView(cover, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ImageLoader.load(cover, card.pic);
        box.addView(coverWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView title = text(card.title != null ? card.title : "", 15f,
                ThemeHelper.textPrimary(this), true);
        LinearLayout.LayoutParams titleLp = wrapLp();
        titleLp.topMargin = dp(8);
        title.setLayoutParams(titleLp);
        RichTextHelper.makeSelectable(title);
        box.addView(title);
        box.setClickable(true);
        box.setFocusable(true);
        MotionHelper.addRipple(box);
        box.setOnClickListener(v -> {
            if (videoClick != null) videoClick.onVideoClick(card);
        });
        return box;
    }

    private View buildImages(BiliModels.DynamicItem owner, float mediaWidthDp, float windowHeightDp) {
        List<String> images = owner.images;
        if (images.size() == 1) {
            BiliModels.DynamicImage meta = owner.imageMetas.isEmpty() ? null : owner.imageMetas.get(0);
            int metaW = meta != null ? meta.width : 0;
            int metaH = meta != null ? meta.height : 0;
            boolean isLong = meta != null && meta.isLong();
            int heightDp = DynamicDetailLogic.singleImageHeightDp(
                    mediaWidthDp, windowHeightDp, metaW, metaH, isLong);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            roundCorners(iv, dp(12));
            iv.setFocusable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp));
            lp.topMargin = dp(10);
            iv.setLayoutParams(lp);
            ImageLoader.load(iv, images.get(0));
            iv.setOnClickListener(v -> ImageViewerDialog.show(this, images, 0));
            return iv;
        }
        int cols = images.size() == 4 ? 2 : 3;
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(cols);
        LinearLayout.LayoutParams gridLp = wrapLp();
        gridLp.topMargin = dp(10);
        grid.setLayoutParams(gridLp);
        for (int i = 0; i < Math.min(images.size(), 9); i++) {
            final int idx = i;
            AspectRatioFrameLayout cellWrap = new AspectRatioFrameLayout(this);
            cellWrap.setAspectRatio(1f);
            GridLayout.LayoutParams cell = new GridLayout.LayoutParams(
                    GridLayout.spec(i / cols), GridLayout.spec(i % cols, 1f));
            cell.width = 0;
            cell.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            cell.setMargins(dp(3), dp(3), dp(3), dp(3));
            cellWrap.setLayoutParams(cell);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            roundCorners(iv, dp(12));
            iv.setFocusable(true);
            cellWrap.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ImageLoader.loadSized(iv, images.get(i), dp(140), dp(140));
            iv.setOnClickListener(v -> ImageViewerDialog.show(this, images, idx));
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

    private void buildCommentsSection() {
        LinearLayout section = new LinearLayout(this);
        section.setTag("comments");
        section.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(18);
        section.setLayoutParams(lp);
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(0, 0, 0, dp(4));
        headerRow.addView(text("评论", 15.5f, ThemeHelper.textPrimary(this), true));
        commentCountTv = text("", 13.5f, ThemeHelper.textSecondary(this), false);
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        countLp.setMarginStart(dp(6));
        headerRow.addView(commentCountTv, countLp);
        section.addView(headerRow);

        statusTv = text("", 13f, ThemeHelper.textSecondary(this), false);
        statusTv.setPadding(0, dp(8), 0, dp(8));
        statusTv.setVisibility(View.GONE);
        section.addView(statusTv);

        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new SmoothFeedHelper.SmoothLinearLayoutManager(this));
        rv.setNestedScrollingEnabled(false);
        replyAdapter = new ReplyAdapter();
        if (item != null && item.commentOid > 0) {
            replyAdapter.setInlineSubReplies(repo, item.commentOid, item.commentType);
        }
        replyAdapter.setOnSegmentClickListener(this::onSegmentClick);
        replyAdapter.setOnTimestampClickListener((targetMs, label) -> {
            BiliModels.VideoCard card = item != null ? item.video : null;
            if (card == null && item != null && item.forward != null) card = item.forward.video;
            if (card != null && videoClick != null) {
                card.startMs = targetMs;
                videoClick.onVideoClick(card);
            }
        });
        replyAdapter.setOnReplyActionListener(target -> {
            replyTarget = target;
            if (etInput != null) {
                etInput.setHint("回复 @" + target.uname);
                etInput.requestFocus();
            }
        });
        rv.setAdapter(replyAdapter);
        section.addView(rv);

        footerTv = text("", 12f, ThemeHelper.textTertiary(this), false);
        footerTv.setGravity(Gravity.CENTER);
        footerTv.setPadding(0, dp(12), 0, dp(8));
        footerTv.setVisibility(View.GONE);
        section.addView(footerTv);

        commentsSection = section;
        contentBox.addView(section);
        updateCommentHeaderCount();
    }

    private void updateCommentHeaderCount() {
        long total = replyTotalCount > 0 ? replyTotalCount : (item != null ? item.commentCount : 0);
        if (commentCountTv != null) {
            String label = DynamicDetailLogic.commentCountLabel(total);
            commentCountTv.setText(label);
            commentCountTv.setVisibility(label.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (actionCommentLabelTv != null) {
            actionCommentLabelTv.setText(DynamicFeedLogic.statLabel("评论", total));
        }
    }

    private void updateCommentStatus(boolean supported, boolean loading,
                                     boolean hasError, String errorMessage) {
        if (statusTv == null) return;
        String msg = DynamicDetailLogic.commentStatusText(
                supported, loading, hasError, errorMessage, loadedReplyCount, repliesEnd);
        statusTv.setText(msg);
        statusTv.setVisibility(msg.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void updateCommentFooter() {
        if (footerTv == null) return;
        String msg = DynamicDetailLogic.commentFooterText(loadedReplyCount, repliesEnd);
        footerTv.setText(msg);
        footerTv.setVisibility(msg.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void scrollToComments() {
        if (scrollView == null || commentsSection == null) return;
        scrollView.post(() -> {
            if (isFinishing() || isDestroyed() || scrollView == null || commentsSection == null) return;
            scrollView.smoothScrollTo(0, Math.max(0, commentsSection.getTop()));
        });
    }

    private void maybeScrollToComments() {
        if (!focusComment || didAutoScrollToComments || scrollView == null || commentsSection == null) return;
        scrollView.post(() -> {
            if (isFinishing() || isDestroyed() || didAutoScrollToComments) return;
            scrollView.smoothScrollTo(0, Math.max(0, commentsSection.getTop()));
            didAutoScrollToComments = true;
        });
    }

    /** Links stay in-app: live/video/dynamic/space/short-link dispatch. */
    private void onSegmentClick(BiliModels.RichSegment seg) {
        if ("web".equals(seg.kind)) {
            String url = seg.jumpUrl != null && !seg.jumpUrl.isEmpty() ? seg.jumpUrl : seg.text;
            LinkRouter.dispatch(this, url, new LinkRouter.Host() {
                @Override public void onVideo(BiliModels.VideoCard card) {
                    if (videoClick != null) videoClick.onVideoClick(card);
                }
                @Override public void onLive(long roomId) {
                    if (liveClick != null) liveClick.onLiveClick(roomId, "", "");
                }
                @Override public void onDynamic(String idStr) {
                    LinkRouter.openDynamic(DynamicDetailActivity.this, idStr,
                            videoClick, liveClick);
                }
                @Override public void onSpace(long mid) {
                    UpSpaceDialog.show(DynamicDetailActivity.this, mid, "", "",
                            card -> { if (videoClick != null) videoClick.onVideoClick(card); });
                }
            });
        } else if ("at".equals(seg.kind) && seg.rid > 0) {
            UpSpaceDialog.show(this, seg.rid,
                    seg.text != null ? seg.text.replace("@", "") : "", "",
                    card -> { if (videoClick != null) videoClick.onVideoClick(card); });
        } else if ("topic".equals(seg.kind)) {
            M3Feedback.snackbar(this, seg.text, Toast.LENGTH_SHORT).show();
        }
    }

    private void loadReplies(boolean first) {
        if (item == null || loadingReplies || (repliesEnd && !first)) return;
        if (item.commentOid <= 0) {
            updateCommentStatus(false, false, false, "");
            return;
        }
        loadingReplies = true;
        if (first) {
            nextOffset = ""; repliesEnd = false;
            loadedReplyCount = 0; replyTotalCount = 0; replyPageGuard = 0;
            updateCommentStatus(true, true, false, "");
            updateCommentFooter();
        }
        final String requestOffset = nextOffset;
        repo.getRepliesTyped(item.commentOid, item.commentType, nextOffset, 3,
                new BiliRepository.Callback<BiliModels.ReplyPage>() {
                    @Override public void onSuccess(BiliModels.ReplyPage page) {
                        loadingReplies = false;
                        if (isFinishing() || isDestroyed()) return;
                        if (replyAdapter != null) {
                            if (first) replyAdapter.setItems(page.items);
                            else replyAdapter.appendItems(page.items);
                        }
                        loadedReplyCount += page.items.size();
                        if (page.totalCount > 0) replyTotalCount = page.totalCount;
                        else if (item.commentCount > 0) replyTotalCount = item.commentCount;
                        String prevOffset = requestOffset;
                        nextOffset = page.nextOffset != null ? page.nextOffset : "";
                        repliesEnd = page.isEnd || nextOffset.isEmpty()
                                || nextOffset.equals(prevOffset) || page.items.isEmpty();
                        updateCommentHeaderCount();
                        updateCommentStatus(true, false, false, "");
                        updateCommentFooter();
                        // Short pages (e.g. 2 hot comments) never trigger the
                        // scroll listener, so keep paging until the server
                        // says end or the cursor stops advancing.
                        if (!repliesEnd && ++replyPageGuard < 30) {
                            loadReplies(false);
                        }
                        if (first) maybeScrollToComments();
                    }
                    @Override public void onError(String message) {
                        loadingReplies = false;
                        updateCommentStatus(true, false, true, message);
                        updateCommentFooter();
                    }
                });
    }

    private View buildComposer() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(12), dp(8), dp(12), dp(8));

        attachChip = text("", 12.5f, ThemeHelper.brandPink(this), true);
        attachChip.setVisibility(View.GONE);
        attachChip.setPadding(dp(4), dp(4), dp(4), dp(4));
        attachChip.setFocusable(true);
        attachChip.setOnClickListener(v -> {
            pendingImageUri = null;
            attachChip.setVisibility(View.GONE);
            updateSendButtonState();
        });
        wrap.addView(attachChip);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TypedValue rippleTv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, rippleTv, true);

        ImageView btnImage = new ImageView(this);
        btnImage.setImageResource(R.drawable.ic_reply_image);
        btnImage.setImageTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.bili_icon)));
        btnImage.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        btnImage.setPadding(dp(8), dp(8), dp(8), dp(8));
        btnImage.setClickable(true);
        btnImage.setFocusable(true);
        if (rippleTv.resourceId != 0) btnImage.setBackgroundResource(rippleTv.resourceId);
        btnImage.setContentDescription("添加图片");
        btnImage.setOnClickListener(v -> pickImage.launch("image/*"));
        row.addView(btnImage);

        etInput = M3Inputs.editText(this);
        etInput.setHint("发一条友善的评论...");
        etInput.setTextSize(13.5f);
        etInput.setMaxLines(4);
        etInput.setMinHeight(dp(42));
        etInput.setPadding(dp(14), dp(9), dp(14), dp(9));
        etInput.setTextColor(ThemeHelper.textPrimary(this));
        etInput.setHintTextColor(ThemeHelper.textSecondary(this));
        etInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                updateSendButtonState();
            }
        });
        row.addView(M3Inputs.wrapComposer(this, etInput), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView btnEmote = new ImageView(this);
        btnEmote.setImageResource(R.drawable.ic_reply_emote);
        btnEmote.setImageTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.bili_icon)));
        btnEmote.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        btnEmote.setPadding(dp(8), dp(8), dp(8), dp(8));
        btnEmote.setClickable(true);
        btnEmote.setFocusable(true);
        if (rippleTv.resourceId != 0) btnEmote.setBackgroundResource(rippleTv.resourceId);
        btnEmote.setContentDescription("表情");
        btnEmote.setOnClickListener(v -> EmotePickerDialog.show(btnEmote, token -> {
            int start = Math.max(0, etInput.getSelectionStart());
            int end = Math.max(start, etInput.getSelectionEnd());
            etInput.getText().replace(start, Math.min(end, etInput.getText().length()), token);
            etInput.requestFocus();
        }));
        row.addView(btnEmote);

        btnSend = text("发送", 14.5f, ThemeHelper.textSecondary(this), true);
        btnSend.setGravity(Gravity.CENTER);
        btnSend.setMinHeight(dp(40));
        btnSend.setPadding(dp(12), dp(8), dp(8), dp(8));
        btnSend.setClickable(true);
        btnSend.setFocusable(true);
        MotionHelper.addRipple(btnSend);
        btnSend.setOnClickListener(v -> submit());
        row.addView(btnSend);
        wrap.addView(row);
        updateSendButtonState();
        return wrap;
    }

    private void updateSendButtonState() {
        if (btnSend == null) return;
        boolean canSend = DynamicDetailLogic.canSendComment(
                etInput != null ? etInput.getText() : null, pendingImageUri != null, sending);
        btnSend.setTextColor(canSend ? ThemeHelper.brandPink(this) : ThemeHelper.textSecondary(this));
        btnSend.setAlpha(sending ? 0.5f : 1f);
    }

    private void submit() {
        if (sending || item == null || item.commentOid <= 0) return;
        String text = etInput.getText().toString().trim();
        if (text.isEmpty() && pendingImageUri == null) {
            M3Feedback.snackbar(this, "写点什么或选张图吧", Toast.LENGTH_SHORT).show();
            return;
        }
        BiliModels.AccountSession sess = repo.getSavedSession();
        if (sess == null || sess.mid <= 0) {
            M3Feedback.snackbar(this, "请先登录后发表评论", Toast.LENGTH_SHORT).show();
            AuthHubDialog.showPhoneTabletAuth(this, ns -> {
                if (ns != null && ns.mid > 0) submit();
            });
            return;
        }
        sending = true;
        updateSendButtonState();
        long root = replyTarget != null ? replyTarget.rpid : 0;
        long parent = replyTarget != null ? replyTarget.rpid : 0;
        if (pendingImageUri == null) {
            post(text, root, parent, new ArrayList<>());
            return;
        }
        // Read + downscale-check on a background thread, upload via Rust.
        final Uri uri = pendingImageUri;
        new Thread(() -> {
            try {
                byte[] bytes = readBytes(uri);
                String mime = getContentResolver().getType(uri);
                if (mime == null || mime.isEmpty()) mime = "image/jpeg";
                String name = "comment." + (mime.contains("png") ? "png" : mime.contains("gif") ? "gif" : "jpg");
                repo.uploadReplyImage(bytes, name, mime,
                        new BiliRepository.Callback<BiliModels.ReplyPicture>() {
                            @Override public void onSuccess(BiliModels.ReplyPicture pic) {
                                List<BiliModels.ReplyPicture> pics = new ArrayList<>();
                                pics.add(pic);
                                post(text, root, parent, pics);
                            }
                            @Override public void onError(String message) {
                                sending = false;
                                updateSendButtonState();
                                M3Feedback.snackbar(DynamicDetailActivity.this,
                                        "图片上传失败: " + message, Toast.LENGTH_LONG).show();
                            }
                        });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    sending = false;
                    updateSendButtonState();
                    M3Feedback.snackbar(this, "读取图片失败", Toast.LENGTH_SHORT).show();
                });
            }
        }).start();
    }

    private void post(String text, long root, long parent, List<BiliModels.ReplyPicture> pics) {
        repo.postReplyTyped(item.commentOid, item.commentType, text, root, parent, pics,
                new BiliRepository.Callback<Boolean>() {
                    @Override public void onSuccess(Boolean data) {
                        sending = false;
                        if (isFinishing() || isDestroyed()) return;
                        M3Feedback.snackbar(DynamicDetailActivity.this, "评论发布成功", Toast.LENGTH_SHORT).show();
                        etInput.setText("");
                        etInput.setHint("发一条友善的评论...");
                        replyTarget = null;
                        pendingImageUri = null;
                        if (attachChip != null) attachChip.setVisibility(View.GONE);
                        updateSendButtonState();
                        repliesEnd = false;
                        loadReplies(true);
                    }
                    @Override public void onError(String message) {
                        sending = false;
                        updateSendButtonState();
                        M3Feedback.snackbar(DynamicDetailActivity.this,
                                "发布失败: " + message, Toast.LENGTH_LONG).show();
                    }
                });
    }

    private byte[] readBytes(Uri uri) throws Exception {
        try (InputStream is = getContentResolver().openInputStream(uri);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            if (is == null) throw new IllegalStateException("no stream");
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) != -1) {
                bos.write(buf, 0, n);
                if (bos.size() > 20 * 1024 * 1024) throw new IllegalStateException("too large");
            }
            return bos.toByteArray();
        }
    }

    private TextView text(String s, float sizeSp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s != null ? s : "");
        tv.setTextSize(sizeSp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(null, android.graphics.Typeface.BOLD);
        return tv;
    }

    private LinearLayout.LayoutParams wrapLp() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onBackPressed() {
        if (replyTarget != null) {
            replyTarget = null;
            if (etInput != null) etInput.setHint("发一条友善的评论...");
            return;
        }
        super.onBackPressed();
    }

    @Override
    public void finish() {
        super.finish();
        MotionHelper.finishWithSlide(this);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }
}
