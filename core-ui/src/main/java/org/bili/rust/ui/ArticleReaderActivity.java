package org.bili.rust.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.ArrayList;

/**
 * 专栏阅读页：正文节点（段落/标题/图片/引用）由 Rust 解析，Java 只渲染；
 * 评论区复用 ReplyAdapter（type=12），分页 + 发表框（文字/表情）。
 * 正文接口拿不到时降级为封面+摘要+评论并明确提示，不假装完成阅读页。
 */
public final class ArticleReaderActivity extends AppCompatActivity {
    public static final String EXTRA_FOCUS_COMMENT = "focus_comment";
    private static BiliModels.DynamicItem pendingItem;

    public static void launch(Context ctx, BiliModels.DynamicItem item) {
        launch(ctx, item, false);
    }

    public static void launch(Context ctx, BiliModels.DynamicItem item, boolean focusComment) {
        pendingItem = item;
        Intent i = new Intent(ctx, ArticleReaderActivity.class);
        if (item != null) i.putExtra("article_id", item.articleId);
        if (focusComment) i.putExtra(EXTRA_FOCUS_COMMENT, true);
        MotionHelper.startWithSlide(ctx, i);
    }

    private BiliRepository repo;
    private BiliModels.DynamicItem item;
    private ScrollView scrollView;
    private View commentsSection;
    private boolean focusComment;
    private boolean didAutoScrollToComments;
    private LinearLayout contentBox;
    private TextView statusTv;
    private ReplyAdapter replyAdapter;
    private String nextOffset = "";
    private boolean loadingReplies;
    private boolean repliesEnd;
    private int replyPageGuard;
    private BiliModels.ReplyItem replyTarget;
    private EditText etInput;
    private boolean sending;
    private View wideTopBar;
    private View wideComposer;

    private void applyWideLayout() {
        WideLayoutHelper.applyCenteredMaxWidth(wideTopBar, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 8);
        WideLayoutHelper.applyCenteredMaxWidth(contentBox, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 16);
        WideLayoutHelper.applyCenteredMaxWidth(wideComposer, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 12);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyWideLayout();
    }

    private long articleId() {
        long id = getIntent().getLongExtra("article_id", 0);
        if (id <= 0 && item != null) id = item.articleId;
        return id;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        SmoothFeedHelper.requestHighRefreshRate(this);
        repo = BiliRepository.get(this);
        item = pendingItem;
        pendingItem = null;
        focusComment = getIntent().getBooleanExtra(EXTRA_FOCUS_COMMENT, false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ContextCompat.getColor(this, R.color.yt_surface_root));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(6), dp(16), dp(6));
        wideTopBar = top;
        TextView back = text("返回", 16f, ThemeHelper.textPrimary(this), true);
        IconHelper.compoundStart(back, R.drawable.ic_line_chevron_left,
                ThemeHelper.textPrimary(this), 18);
        back.setPadding(dp(8), dp(8), dp(12), dp(8));
        back.setOnClickListener(v -> finish());
        top.addView(back);
        top.addView(text("专栏", 16f, ThemeHelper.textPrimary(this), true));
        root.addView(top);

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

        wideComposer = buildComposer();
        root.addView(wideComposer);
        DisplaySafeAreaHelper.applySafePadding(root);
        setContentView(root);
        applyWideLayout();

        renderFallback();
        buildCommentsSection();
        long id = articleId();
        if (id > 0) {
            repo.getArticleDetail(id, new BiliRepository.Callback<BiliModels.ArticleDetail>() {
                @Override public void onSuccess(BiliModels.ArticleDetail data) {
                    if (isFinishing() || isDestroyed() || data == null) return;
                    renderArticle(data);
                }
                @Override public void onError(String message) {
                    if (isFinishing() || isDestroyed()) return;
                    M3Feedback.snackbar(ArticleReaderActivity.this,
                            "专栏正文加载失败，已降级为摘要+评论", Toast.LENGTH_SHORT).show();
                }
            });
            loadReplies(true);
        } else if (statusTv != null) {
            statusTv.setText("该专栏缺少 article id，无法加载正文与评论");
        }
    }

    /** Summary+cover from the dynamic card while the body loads / if it fails. */
    private void renderFallback() {
        contentBox.removeAllViews();
        if (item == null) {
            contentBox.addView(text("加载中…", 14f, ThemeHelper.textSecondary(this), false));
            return;
        }
        addAuthorHeader(item.authorName, item.authorFace,
                item.articleView > 0 ? FormatUtils.formatCount(item.articleView) + "阅读" : "");
        String cover = !item.articleCover.isEmpty() ? item.articleCover
                : (!item.images.isEmpty() ? item.images.get(0) : "");
        if (!cover.isEmpty()) addCover(cover);
        if (!item.title.isEmpty()) addTitle(item.title);
        if (!item.articleSummary.isEmpty()) addParagraph(item.articleSummary, false);
    }

    private void renderArticle(BiliModels.ArticleDetail a) {
        int keepFrom = -1;
        for (int i = 0; i < contentBox.getChildCount(); i++) {
            if ("comments".equals(contentBox.getChildAt(i).getTag())) { keepFrom = i; break; }
        }
        if (keepFrom >= 0) contentBox.removeViews(0, keepFrom);
        else contentBox.removeAllViews();

        String meta = a.view > 0 ? FormatUtils.formatCount(a.view) + "阅读" : "";
        addAuthorHeader(a.authorName.isEmpty() && item != null ? item.authorName : a.authorName,
                a.authorFace.isEmpty() && item != null ? item.authorFace : a.authorFace, meta);
        if (!a.cover.isEmpty()) addCover(a.cover);
        if (!a.title.isEmpty()) addTitle(a.title);
        if (a.nodes.isEmpty()) {
            // Honest degradation: no body from the API.
            if (!a.summary.isEmpty()) addParagraph(a.summary, false);
            TextView note = text("正文暂不可用（接口未返回正文），以下为摘要与评论。",
                    12.5f, ThemeHelper.textSecondary(this), false);
            LinearLayout.LayoutParams lp = wrapLp();
            lp.topMargin = dp(10);
            note.setLayoutParams(lp);
            contentBox.addView(note, insertIndex());
            return;
        }
        java.util.List<String> imageUrls = new ArrayList<>();
        for (BiliModels.ArticleNode n : a.nodes) {
            if ("image".equals(n.kind) && !n.url.isEmpty()) imageUrls.add(n.url);
        }
        int imageIdx = 0;
        for (BiliModels.ArticleNode n : a.nodes) {
            switch (n.kind) {
                case "heading": {
                    TextView h = text(n.text, n.level <= 1 ? 19f : n.level == 2 ? 17f : 15.5f,
                            ThemeHelper.textPrimary(this), true);
                    RichTextHelper.makeSelectable(h);
                    LinearLayout.LayoutParams lp = wrapLp();
                    lp.topMargin = dp(16);
                    h.setLayoutParams(lp);
                    contentBox.addView(h, insertIndex());
                    break;
                }
                case "image": {
                    if (n.url.isEmpty()) break;
                    final int idx = imageIdx++;
                    ImageView iv = new ImageView(this);
                    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    iv.setAdjustViewBounds(true);
                    int maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.65f);
                    iv.setMaxHeight(maxH);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.topMargin = dp(10);
                    iv.setLayoutParams(lp);
                    ImageLoader.load(iv, n.url);
                    iv.setOnClickListener(v -> ImageViewerDialog.show(this, imageUrls, idx));
                    contentBox.addView(iv, insertIndex());
                    break;
                }
                case "quote":
                    addParagraph(n.text, true);
                    break;
                default:
                    addParagraph(n.text, false);
                    break;
            }
        }
    }

    private int insertIndex() {
        for (int i = 0; i < contentBox.getChildCount(); i++) {
            if ("comments".equals(contentBox.getChildAt(i).getTag())) return i;
        }
        return contentBox.getChildCount();
    }

    private void addAuthorHeader(String name, String face, String meta) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView avatar = new ImageView(this);
        avatar.setBackgroundResource(R.drawable.bg_circle_avatar);
        avatar.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ImageLoader.loadCircle(avatar, face);
        header.addView(avatar);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginStart(dp(10));
        col.setLayoutParams(lp);
        col.addView(text(name != null && !name.isEmpty() ? name : "UP主",
                15.5f, ThemeHelper.textPrimary(this), true));
        if (meta != null && !meta.isEmpty()) {
            col.addView(text(meta, 12f, ThemeHelper.textSecondary(this), false));
        }
        header.addView(col);
        TextView chip = text("专栏", 11f, ThemeHelper.brandPink(this), true);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(ContextCompat.getColor(this, R.color.bili_pink_translucent));
        bg.setCornerRadius(dp(999));
        chip.setBackground(bg);
        chip.setPadding(dp(9), dp(4), dp(9), dp(4));
        header.addView(chip);
        contentBox.addView(header, insertIndex());
    }

    private void addCover(String url) {
        AspectRatioFrameLayout wrap = new AspectRatioFrameLayout(this);
        wrap.setAspectRatio(16f / 9f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        wrap.setLayoutParams(lp);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        wrap.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ImageLoader.load(iv, url);
        contentBox.addView(wrap, insertIndex());
    }

    private void addTitle(String title) {
        TextView t = text(title, 20f, ThemeHelper.textPrimary(this), true);
        t.setLineSpacing(0, 1.25f);
        RichTextHelper.makeSelectable(t);
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(14);
        t.setLayoutParams(lp);
        contentBox.addView(t, insertIndex());
    }

    private void addParagraph(String body, boolean quote) {
        if (body == null || body.trim().isEmpty()) return;
        TextView t = text(body.trim(), 15.5f,
                quote ? ThemeHelper.textSecondary(this) : ThemeHelper.textPrimary(this), false);
        t.setLineSpacing(0, 1.45f);
        RichTextHelper.makeSelectable(t);
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(10);
        t.setLayoutParams(lp);
        if (quote) t.setPadding(dp(12), dp(4), 0, dp(4));
        contentBox.addView(t, insertIndex());
    }

    private void buildCommentsSection() {
        LinearLayout section = new LinearLayout(this);
        section.setTag("comments");
        section.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(20);
        section.setLayoutParams(lp);
        section.addView(text("评论", 15.5f, ThemeHelper.textPrimary(this), true));
        statusTv = text("评论加载中…", 13f, ThemeHelper.textSecondary(this), false);
        statusTv.setPadding(0, dp(8), 0, dp(8));
        section.addView(statusTv);
        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new SmoothFeedHelper.SmoothLinearLayoutManager(this));
        rv.setNestedScrollingEnabled(false);
        replyAdapter = new ReplyAdapter();
        long id = articleId();
        if (id > 0) replyAdapter.setInlineSubReplies(repo, id, 12);
        replyAdapter.setOnReplyActionListener(target -> {
            replyTarget = target;
            if (etInput != null) {
                etInput.setHint("回复 @" + target.uname);
                etInput.requestFocus();
            }
        });
        rv.setAdapter(replyAdapter);
        section.addView(rv);
        commentsSection = section;
        contentBox.addView(section);
        maybeScrollToComments();
    }

    private void maybeScrollToComments() {
        if (!focusComment || didAutoScrollToComments || scrollView == null || commentsSection == null) return;
        scrollView.post(() -> {
            if (isFinishing() || isDestroyed() || didAutoScrollToComments) return;
            scrollView.smoothScrollTo(0, Math.max(0, commentsSection.getTop()));
            didAutoScrollToComments = true;
        });
    }

    private void loadReplies(boolean first) {
        long id = articleId();
        if (id <= 0 || loadingReplies || (repliesEnd && !first)) return;
        loadingReplies = true;
        if (first) {
            nextOffset = "";
            repliesEnd = false;
            replyPageGuard = 0;
        }
        final String requestOffset = nextOffset;
        repo.getRepliesTyped(id, 12, nextOffset, 3,
                new BiliRepository.Callback<BiliModels.ReplyPage>() {
                    @Override public void onSuccess(BiliModels.ReplyPage page) {
                        loadingReplies = false;
                        if (isFinishing() || isDestroyed()) return;
                        if (replyAdapter != null) {
                            if (first) replyAdapter.setItems(page.items);
                            else replyAdapter.appendItems(page.items);
                        }
                        nextOffset = page.nextOffset != null ? page.nextOffset : "";
                        repliesEnd = page.isEnd || nextOffset.isEmpty()
                                || nextOffset.equals(requestOffset) || page.items.isEmpty();
                        if (statusTv != null) {
                            statusTv.setText(page.items.isEmpty() && first
                                    ? "暂无评论，来抢沙发"
                                    : (repliesEnd ? "没有更多评论了" : "加载中…"));
                        }
                        if (!repliesEnd && ++replyPageGuard < 30) loadReplies(false);
                        if (first) maybeScrollToComments();
                    }
                    @Override public void onError(String message) {
                        loadingReplies = false;
                        if (statusTv != null) statusTv.setText("评论加载失败: " + message);
                    }
                });
    }

    private View buildComposer() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(6), dp(12), dp(4));

        etInput = M3Inputs.editText(this);
        etInput.setHint("发一条友善的评论...");
        etInput.setTextSize(13.5f);
        etInput.setMaxLines(4);
        etInput.setMinHeight(dp(42));
        etInput.setPadding(dp(14), dp(9), dp(14), dp(9));
                etInput.setTextColor(ThemeHelper.textPrimary(this));
        etInput.setHintTextColor(ThemeHelper.textSecondary(this));
        row.addView(M3Inputs.wrapComposer(this, etInput), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView btnEmote = new ImageView(this);
        btnEmote.setImageResource(R.drawable.ic_reply_emote);
        btnEmote.setImageTintList(android.content.res.ColorStateList.valueOf(
                androidx.core.content.ContextCompat.getColor(this, R.color.bili_icon)));
        btnEmote.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        btnEmote.setPadding(dp(8), dp(8), dp(8), dp(8));
        btnEmote.setContentDescription("表情");
        btnEmote.setOnClickListener(v -> EmotePickerDialog.show(btnEmote, token -> {
            int start = Math.max(0, etInput.getSelectionStart());
            int end = Math.max(start, etInput.getSelectionEnd());
            etInput.getText().replace(start, Math.min(end, etInput.getText().length()), token);
            etInput.requestFocus();
        }));
        row.addView(btnEmote);

        TextView btnSend = text("发送", 14.5f, ThemeHelper.brandPink(this), true);
        btnSend.setPadding(dp(10), dp(10), dp(4), dp(10));
        btnSend.setOnClickListener(v -> submit());
        row.addView(btnSend);
        return row;
    }

    private void submit() {
        long id = articleId();
        if (sending || id <= 0) return;
        String body = etInput.getText().toString().trim();
        if (body.isEmpty()) {
            M3Feedback.snackbar(this, "写点什么吧", Toast.LENGTH_SHORT).show();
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
        long root = replyTarget != null ? replyTarget.rpid : 0;
        repo.postReplyTyped(id, 12, body, root, root, new ArrayList<>(),
                new BiliRepository.Callback<Boolean>() {
                    @Override public void onSuccess(Boolean data) {
                        sending = false;
                        if (isFinishing() || isDestroyed()) return;
                        M3Feedback.snackbar(ArticleReaderActivity.this, "评论发布成功", Toast.LENGTH_SHORT).show();
                        etInput.setText("");
                        etInput.setHint("发一条友善的评论...");
                        replyTarget = null;
                        repliesEnd = false;
                        loadReplies(true);
                    }
                    @Override public void onError(String message) {
                        sending = false;
                        M3Feedback.snackbar(ArticleReaderActivity.this,
                                "发布失败: " + message, Toast.LENGTH_LONG).show();
                    }
                });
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
}
