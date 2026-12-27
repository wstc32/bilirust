package org.bili.rust.ui;

import android.content.Context;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * Followed-users dynamic feed (图文/视频/转发/专栏/直播推荐) for Phone & Tablet.
 * Programmatic cards so one adapter serves both form factors; colours come
 * from the cinema_* palette so day/night themes both stay readable.
 */
public final class DynamicFeedAdapter extends RecyclerView.Adapter<DynamicFeedAdapter.Holder> {

    public interface OnVideoClickListener {
        void onVideoClick(BiliModels.VideoCard card);
    }

    public interface OnLiveClickListener {
        void onLiveClick(long roomId, String title, String uname);
    }

    public interface OnAuthorClickListener {
        void onAuthorClick(BiliModels.DynamicItem item);
    }

    public interface OnDetailClickListener {
        void onDetailClick(BiliModels.DynamicItem item);
    }

    private OnDetailClickListener detailListener;

    public void setOnDetailClickListener(OnDetailClickListener l) {
        this.detailListener = l;
    }

    private final List<BiliModels.DynamicItem> items = new ArrayList<>();
    private final List<BiliModels.DynamicUp> upList = new ArrayList<>();
    private boolean upExpanded;

    /** Top-strip UPs （最常访问/最新未读）; empty hides the strip entirely. */
    public void setUpList(List<BiliModels.DynamicUp> list) {
        upList.clear();
        if (list != null) upList.addAll(list);
        notifyDataSetChanged();
    }

    private int headerCount() {
        return upList.isEmpty() ? 0 : 1;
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

    public void setItems(List<BiliModels.DynamicItem> list) {
        items.clear();
        if (list != null) items.addAll(list);
        notifyDataSetChanged();
    }

    public int appendItems(List<BiliModels.DynamicItem> list) {
        if (list == null || list.isEmpty()) return 0;
        HashSet<String> seen = new HashSet<>();
        for (BiliModels.DynamicItem d : items) {
            if (d.idStr != null && !d.idStr.isEmpty()) seen.add(d.idStr);
        }
        int start = items.size() + headerCount();
        int added = 0;
        for (BiliModels.DynamicItem d : list) {
            if (d.idStr != null && !d.idStr.isEmpty() && !seen.add(d.idStr)) continue;
            items.add(d);
            added++;
        }
        if (added > 0) notifyItemRangeInserted(start, added);
        return added;
    }

    @Override
    public int getItemCount() {
        return items.size() + headerCount();
    }

    @Override
    public int getItemViewType(int position) {
        return headerCount() > 0 && position == 0 ? 0 : 1;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Context ctx = parent.getContext();
        if (viewType == 0) {
            LinearLayout strip = new LinearLayout(ctx);
            strip.setOrientation(LinearLayout.VERTICAL);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            strip.setLayoutParams(lp);
            return new Holder(strip);
        }
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_dialog_card);
        int pad = dp(ctx, 12);
        card.setPadding(pad, dp(ctx, 12), pad, dp(ctx, 10));
        RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        // Official follow feed is near edge-to-edge: <=8dp side margins
        // (6dp phone / 8dp tablet-HD, which keeps its wider canvas).
        float widthDp = ctx.getResources().getDisplayMetrics().widthPixels
                / Math.max(1f, ctx.getResources().getDisplayMetrics().density);
        int side = dp(ctx, widthDp >= 600f ? 8 : 6);
        lp.setMarginStart(side);
        lp.setMarginEnd(side);
        lp.topMargin = dp(ctx, 4);
        lp.bottomMargin = dp(ctx, 4);
        card.setLayoutParams(lp);
        return new Holder(card);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        if (getItemViewType(position) == 0) {
            buildUpStrip((LinearLayout) holder.itemView);
            return;
        }
        BiliModels.DynamicItem item = items.get(position - headerCount());
        LinearLayout card = (LinearLayout) holder.itemView;
        card.removeAllViews();
        Context ctx = card.getContext();
        buildHeader(ctx, card, item, false);
        buildBody(ctx, card, item);
        card.setOnClickListener(v -> {
            if (detailListener != null) detailListener.onDetailClick(item);
        });
        // Stat row: 转发 / 评论 / 点赞
        TextView stat = text(ctx, "↗ 转发 " + FormatUtils.formatCount(item.forwardCount)
                + "    💬 评论 " + FormatUtils.formatCount(item.commentCount)
                + "    ♥ 点赞 " + FormatUtils.formatCount(item.likeCount),
                12.5f, secondary(ctx), false);
        LinearLayout.LayoutParams statLp = wrapLp();
        statLp.topMargin = dp(ctx, 10);
        stat.setLayoutParams(statLp);
        stat.setOnClickListener(v -> {
            if (detailListener != null) detailListener.onDetailClick(item);
        });
        card.addView(stat);
    }


    /**
     * Official-style top strip: horizontally scrolling UP avatars with
     * name, unread dot and a clickable 直播中 badge; 更多 › expands inline.
     */
    private void buildUpStrip(LinearLayout root) {
        root.removeAllViews();
        Context ctx = root.getContext();
        root.setPadding(dp(ctx, 6), dp(ctx, 8), dp(ctx, 6), dp(ctx, 4));

        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(ctx, "最常访问", 14f, primary(ctx), true);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(title);
        TextView more = text(ctx, upExpanded ? "收起 ‹" : "更多 ›", 13f, secondary(ctx), false);
        more.setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 4), dp(ctx, 8));
        more.setClickable(true);
        more.setOnClickListener(v -> {
            upExpanded = !upExpanded;
            notifyItemChanged(0);
        });
        titleRow.addView(more);
        root.addView(titleRow);

        if (upExpanded) {
            // Wrapped rows of every UP.
            LinearLayout row = null;
            for (int i = 0; i < upList.size(); i++) {
                if (i % 5 == 0) {
                    row = new LinearLayout(ctx);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    root.addView(row);
                }
                View cell = buildUpCell(ctx, upList.get(i));
                cell.setLayoutParams(new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(cell);
            }
        } else {
            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(ctx);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (BiliModels.DynamicUp up : upList) {
                row.addView(buildUpCell(ctx, up));
            }
            hsv.addView(row);
            root.addView(hsv);
        }
    }

    private View buildUpCell(Context ctx, BiliModels.DynamicUp up) {
        LinearLayout cell = new LinearLayout(ctx);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(dp(ctx, 6), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6));
        cell.setLayoutParams(new LinearLayout.LayoutParams(
                dp(ctx, 68), ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout avatarWrap = new FrameLayout(ctx);
        avatarWrap.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, 52), dp(ctx, 52)));
        ImageView avatar = new ImageView(ctx);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ImageLoader.loadCircle(avatar, up.face);
        avatarWrap.addView(avatar);
        if (up.hasUpdate) {
            View dot = new View(ctx);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(ThemeHelper.brandPink(ctx));
            dot.setBackground(dotBg);
            FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(dp(ctx, 10), dp(ctx, 10));
            dotLp.gravity = Gravity.TOP | Gravity.END;
            avatarWrap.addView(dot, dotLp);
        }
        cell.addView(avatarWrap);

        if (up.liveStatus == 1 && up.liveRoomId > 0) {
            TextView badge = text(ctx, "直播中", 10.5f, 0xFFFFFFFF, true);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setColor(ContextCompat.getColor(ctx, R.color.live_red));
            bg.setCornerRadius(dp(ctx, 999));
            badge.setBackground(bg);
            badge.setPadding(dp(ctx, 8), dp(ctx, 3), dp(ctx, 8), dp(ctx, 3));
            LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeLp.topMargin = dp(ctx, -8);
            badge.setLayoutParams(badgeLp);
            badge.setClickable(true);
            badge.setContentDescription("进入直播间");
            badge.setOnClickListener(v -> {
                if (liveListener != null) liveListener.onLiveClick(up.liveRoomId, "", up.name);
            });
            cell.addView(badge);
        }
        TextView name = text(ctx, up.name != null ? up.name : "", 11.5f, primary(ctx), false);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        cell.addView(name);

        cell.setClickable(true);
        cell.setOnClickListener(v -> {
            if (up.liveStatus == 1 && up.liveRoomId > 0 && liveListener != null) {
                liveListener.onLiveClick(up.liveRoomId, "", up.name);
            } else if (authorListener != null) {
                BiliModels.DynamicItem synthetic = new BiliModels.DynamicItem();
                synthetic.authorMid = up.mid;
                synthetic.authorName = up.name;
                synthetic.authorFace = up.face;
                authorListener.onAuthorClick(synthetic);
            }
        });
        return cell;
    }

    private void buildHeader(Context ctx, LinearLayout parent, BiliModels.DynamicItem item, boolean embedded) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        ImageView avatar = new ImageView(ctx);
        int avatarSize = dp(ctx, embedded ? 30 : 40);
        avatar.setLayoutParams(new LinearLayout.LayoutParams(avatarSize, avatarSize));
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ImageLoader.loadCircle(avatar, item.authorFace);
        row.addView(avatar);

        LinearLayout nameCol = new LinearLayout(ctx);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.setMarginStart(dp(ctx, 10));
        nameCol.setLayoutParams(nameLp);
        nameCol.addView(text(ctx,
                item.authorName != null && !item.authorName.isEmpty() ? item.authorName : "UP主",
                embedded ? 13.5f : 15f, primary(ctx), true));
        String when = timeLabel(item);
        if (!when.isEmpty()) {
            nameCol.addView(text(ctx, when, 11.5f, secondary(ctx), false));
        }
        row.addView(nameCol);

        String kindLabel = kindLabel(item);
        if (!kindLabel.isEmpty()) {
            TextView chip = text(ctx, kindLabel, 11f, ThemeHelper.brandPink(ctx), true);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setColor(ContextCompat.getColor(ctx, R.color.bili_pink_translucent));
            bg.setCornerRadius(dp(ctx, 999));
            chip.setBackground(bg);
            chip.setPadding(dp(ctx, 9), dp(ctx, 4), dp(ctx, 9), dp(ctx, 4));
            if (item.liveRoomId > 0 && item.liveStatus != 0) {
                // 直播中 chip is a direct entry to the room; it consumes the
                // tap ahead of the author row / whole-card click.
                chip.setText("● 直播中");
                chip.setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8));
                chip.setClickable(true);
                chip.setContentDescription("进入直播间");
                chip.setOnClickListener(v -> {
                    if (liveListener != null) {
                        liveListener.onLiveClick(item.liveRoomId, item.title, item.authorName);
                    }
                });
            }
            row.addView(chip);
        }
        if (authorListener != null && item.authorMid > 0) {
            row.setClickable(true);
            row.setOnClickListener(v -> authorListener.onAuthorClick(item));
        }
        parent.addView(row);
    }

    private void buildBody(Context ctx, LinearLayout parent, BiliModels.DynamicItem item) {
        if (item.isArticle) {
            parent.addView(buildArticleCard(ctx, item));
            return;
        }
        if (item.text != null && !item.text.trim().isEmpty()) {
            TextView body = text(ctx, "", 14.5f, primary(ctx), false);
            RichTextHelper.apply(body, item.segments, item.text.trim());
            RichTextHelper.makeSelectable(body);
            body.setLineSpacing(0, 1.25f);
            body.setMaxLines(10);
            body.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = wrapLp();
            lp.topMargin = dp(ctx, 10);
            body.setLayoutParams(lp);
            parent.addView(body);
        }
        if (item.title != null && !item.title.trim().isEmpty() && item.video == null && item.liveRoomId <= 0) {
            TextView title = text(ctx, item.title.trim(), 15.5f, primary(ctx), true);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = wrapLp();
            lp.topMargin = dp(ctx, 8);
            title.setLayoutParams(lp);
            parent.addView(title);
        }
        if (item.video != null) {
            parent.addView(buildVideoCard(ctx, item.video));
        } else if (item.liveRoomId > 0) {
            parent.addView(buildLiveCard(ctx, item));
        } else if (!item.images.isEmpty()) {
            parent.addView(buildImageGrid(ctx, item));
        }
        if (item.forward != null) {
            LinearLayout box = new LinearLayout(ctx);
            box.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setColor(ContextCompat.getColor(ctx, R.color.cinema_surface_2));
            bg.setCornerRadius(dp(ctx, 14));
            box.setBackground(bg);
            int pad = dp(ctx, 12);
            box.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams lp = wrapLp();
            lp.topMargin = dp(ctx, 10);
            box.setLayoutParams(lp);
            buildHeader(ctx, box, item.forward, true);
            buildBody(ctx, box, item.forward);
            parent.addView(box);
        }
    }


    /** 专栏 card: cover + title + summary + 专栏 chip + 阅读量 (not 图文). */
    private View buildArticleCard(Context ctx, BiliModels.DynamicItem item) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(ctx, 10);
        box.setLayoutParams(lp);
        String cover = item.articleCover != null && !item.articleCover.isEmpty()
                ? item.articleCover
                : (!item.images.isEmpty() ? item.images.get(0) : "");
        if (!cover.isEmpty()) {
            FrameLayout coverWrap = new FrameLayout(ctx);
            coverWrap.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 180)));
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            roundCorners(iv, dp(ctx, 12));
            ImageLoader.load(iv, cover);
            coverWrap.addView(iv);
            TextView chip = text(ctx, "专栏", 11f, 0xFFFFFFFF, true);
            GradientDrawable chipBg = new GradientDrawable();
            chipBg.setShape(GradientDrawable.RECTANGLE);
            chipBg.setColor(ThemeHelper.brandPink(ctx));
            chipBg.setCornerRadius(dp(ctx, 4));
            chip.setBackground(chipBg);
            chip.setPadding(dp(ctx, 7), dp(ctx, 3), dp(ctx, 7), dp(ctx, 3));
            FrameLayout.LayoutParams chipLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            chipLp.gravity = Gravity.TOP | Gravity.START;
            chipLp.setMarginStart(dp(ctx, 8));
            chipLp.topMargin = dp(ctx, 8);
            chip.setLayoutParams(chipLp);
            coverWrap.addView(chip);
            box.addView(coverWrap);
        }
        if (item.title != null && !item.title.trim().isEmpty()) {
            TextView title = text(ctx, item.title.trim(), 16f, primary(ctx), true);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams titleLp = wrapLp();
            titleLp.topMargin = dp(ctx, 8);
            title.setLayoutParams(titleLp);
            box.addView(title);
        }
        if (item.articleSummary != null && !item.articleSummary.trim().isEmpty()) {
            TextView summary = text(ctx, item.articleSummary.trim(), 13.5f, secondary(ctx), false);
            summary.setMaxLines(3);
            summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
            summary.setLineSpacing(0, 1.3f);
            LinearLayout.LayoutParams sumLp = wrapLp();
            sumLp.topMargin = dp(ctx, 4);
            summary.setLayoutParams(sumLp);
            box.addView(summary);
        }
        if (item.articleView > 0) {
            TextView view = text(ctx, FormatUtils.formatCount(item.articleView) + "阅读",
                    12f, secondary(ctx), false);
            LinearLayout.LayoutParams viewLp = wrapLp();
            viewLp.topMargin = dp(ctx, 4);
            view.setLayoutParams(viewLp);
            box.addView(view);
        }
        return box;
    }

    private View buildVideoCard(Context ctx, BiliModels.VideoCard card) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(ctx, 10);
        box.setLayoutParams(lp);

        FrameLayout coverWrap = new FrameLayout(ctx);
        coverWrap.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 190)));
        ImageView cover = new ImageView(ctx);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        roundCorners(cover, dp(ctx, 12));
        ImageLoader.load(cover, card.pic);
        coverWrap.addView(cover);

        TextView play = text(ctx, "▶", 20, 0xFFFFFFFF, true);
        play.setGravity(Gravity.CENTER);
        GradientDrawable playBg = new GradientDrawable();
        playBg.setShape(GradientDrawable.OVAL);
        playBg.setColor(0x66000000);
        play.setBackground(playBg);
        FrameLayout.LayoutParams playLp = new FrameLayout.LayoutParams(dp(ctx, 52), dp(ctx, 52));
        playLp.gravity = Gravity.CENTER;
        play.setLayoutParams(playLp);
        coverWrap.addView(play);

        if (card.duration > 0) {
            TextView badge = text(ctx, FormatUtils.formatDuration(card.duration), 11.5f, 0xFFFFFFFF, true);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setShape(GradientDrawable.RECTANGLE);
            badgeBg.setColor(0x99000000);
            badgeBg.setCornerRadius(dp(ctx, 6));
            badge.setBackground(badgeBg);
            badge.setPadding(dp(ctx, 7), dp(ctx, 3), dp(ctx, 7), dp(ctx, 3));
            FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeLp.gravity = Gravity.BOTTOM | Gravity.END;
            badgeLp.setMarginEnd(dp(ctx, 8));
            badgeLp.bottomMargin = dp(ctx, 8);
            badge.setLayoutParams(badgeLp);
            coverWrap.addView(badge);
        }
        if (card.labels != null && !card.labels.isEmpty()) {
            TextView labels = text(ctx, String.join(" · ", card.labels), 11f, 0xFFFFFFFF, true);
            GradientDrawable labelsBg = new GradientDrawable();
            labelsBg.setShape(GradientDrawable.RECTANGLE);
            labelsBg.setColor(ThemeHelper.brandPink(ctx));
            labelsBg.setCornerRadius(dp(ctx, 4));
            labels.setBackground(labelsBg);
            labels.setPadding(dp(ctx, 7), dp(ctx, 3), dp(ctx, 7), dp(ctx, 3));
            FrameLayout.LayoutParams labelsLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            labelsLp.gravity = Gravity.TOP | Gravity.START;
            labelsLp.setMarginStart(dp(ctx, 8));
            labelsLp.topMargin = dp(ctx, 8);
            labels.setLayoutParams(labelsLp);
            coverWrap.addView(labels);
        }
        box.addView(coverWrap);

        TextView title = text(ctx, card.title != null ? card.title : "", 15f, primary(ctx), true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = wrapLp();
        titleLp.topMargin = dp(ctx, 8);
        title.setLayoutParams(titleLp);
        box.addView(title);

        StringBuilder meta = new StringBuilder();
        if (card.ownerName != null && !card.ownerName.isEmpty()) meta.append(card.ownerName);
        if (card.view > 0) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(FormatUtils.formatCount(card.view)).append("播放");
        }
        if (card.danmaku > 0) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(FormatUtils.formatCount(card.danmaku)).append("弹幕");
        }
        if (meta.length() > 0) {
            TextView metaTv = text(ctx, meta.toString(), 12f, secondary(ctx), false);
            LinearLayout.LayoutParams metaLp = wrapLp();
            metaLp.topMargin = dp(ctx, 3);
            metaTv.setLayoutParams(metaLp);
            box.addView(metaTv);
        }
        box.setClickable(true);
        box.setOnClickListener(v -> {
            if (videoListener != null) videoListener.onVideoClick(card);
        });
        return box;
    }

    private View buildLiveCard(Context ctx, BiliModels.DynamicItem item) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = wrapLp();
        lp.topMargin = dp(ctx, 10);
        box.setLayoutParams(lp);

        FrameLayout coverWrap = new FrameLayout(ctx);
        coverWrap.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 190)));
        ImageView cover = new ImageView(ctx);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        roundCorners(cover, dp(ctx, 12));
        if (!item.images.isEmpty()) ImageLoader.load(cover, item.images.get(0));
        coverWrap.addView(cover);

        TextView badge = text(ctx, "● 直播中", 11.5f, 0xFFFFFFFF, true);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.RECTANGLE);
        badgeBg.setColor(ContextCompat.getColor(ctx, R.color.live_red));
        badgeBg.setCornerRadius(dp(ctx, 6));
        badge.setBackground(badgeBg);
        badge.setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8));
        badge.setClickable(true);
        badge.setContentDescription("进入直播间");
        badge.setOnClickListener(v -> {
            if (liveListener != null) {
                liveListener.onLiveClick(item.liveRoomId, item.title, item.authorName);
            }
        });
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.gravity = Gravity.TOP | Gravity.START;
        badgeLp.setMarginStart(dp(ctx, 8));
        badgeLp.topMargin = dp(ctx, 8);
        badge.setLayoutParams(badgeLp);
        coverWrap.addView(badge);
        box.addView(coverWrap);

        if (item.title != null && !item.title.isEmpty()) {
            TextView title = text(ctx, item.title, 15f, primary(ctx), true);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams titleLp = wrapLp();
            titleLp.topMargin = dp(ctx, 8);
            title.setLayoutParams(titleLp);
            box.addView(title);
        }
        box.setClickable(true);
        box.setOnClickListener(v -> {
            if (liveListener != null) liveListener.onLiveClick(item.liveRoomId, item.title, item.authorName);
        });
        return box;
    }

    private View buildImageGrid(Context ctx, BiliModels.DynamicItem item) {
        List<String> images = item.images;
        int count = Math.min(images.size(), 9);
        if (count == 1) {
            // Single image: aspect-aware height; long images are centre-cropped
            // with a 长图 badge instead of stretching the whole card.
            BiliModels.DynamicImage meta = item.imageMetas.isEmpty() ? null : item.imageMetas.get(0);
            boolean isLong = meta != null && meta.isLong();
            int heightDp = 230;
            if (meta != null && meta.width > 0 && meta.height > 0) {
                float aspect = (float) meta.height / meta.width;
                heightDp = Math.max(180, Math.min(420, Math.round(340 * aspect)));
                if (isLong) heightDp = 320;
            }
            FrameLayout wrap = new FrameLayout(ctx);
            LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, heightDp));
            wrapLp.topMargin = dp(ctx, 10);
            wrap.setLayoutParams(wrapLp);
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            roundCorners(iv, dp(ctx, 12));
            ImageLoader.load(iv, images.get(0));
            iv.setOnClickListener(v -> ImageViewerDialog.show(ctx, images, 0));
            wrap.addView(iv);
            if (isLong) {
                TextView badge = text(ctx, "长图", 11f, 0xFFFFFFFF, true);
                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.RECTANGLE);
                bg.setColor(0x99000000);
                bg.setCornerRadius(dp(ctx, 4));
                badge.setBackground(bg);
                badge.setPadding(dp(ctx, 7), dp(ctx, 3), dp(ctx, 7), dp(ctx, 3));
                FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                badgeLp.gravity = Gravity.BOTTOM | Gravity.END;
                badgeLp.setMarginEnd(dp(ctx, 8));
                badgeLp.bottomMargin = dp(ctx, 8);
                badge.setLayoutParams(badgeLp);
                wrap.addView(badge);
            }
            return wrap;
        }
        int cols = count == 4 ? 2 : Math.min(3, count);
        int cellHeight = cols == 2 ? dp(ctx, 150) : dp(ctx, 108);
        GridLayout grid = new GridLayout(ctx);
        grid.setColumnCount(cols);
        LinearLayout.LayoutParams gridLp = wrapLp();
        gridLp.topMargin = dp(ctx, 10);
        grid.setLayoutParams(gridLp);
        for (int i = 0; i < count; i++) {
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GridLayout.LayoutParams cellLp = new GridLayout.LayoutParams(
                    GridLayout.spec(i / cols), GridLayout.spec(i % cols, 1f));
            cellLp.width = 0;
            cellLp.height = cellHeight;
            cellLp.setMargins(dp(ctx, 2), dp(ctx, 2), dp(ctx, 2), dp(ctx, 2));
            iv.setLayoutParams(cellLp);
            roundCorners(iv, dp(ctx, 8));
            ImageLoader.loadSized(iv, images.get(i), dp(ctx, 140), dp(ctx, 140));
            final int idx = i;
            iv.setOnClickListener(v -> ImageViewerDialog.show(ctx, images, idx));
            grid.addView(iv);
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

    private static String kindLabel(BiliModels.DynamicItem item) {
        if (item.kind == null) return "";
        switch (item.kind) {
            case "av": return "视频";
            case "draw": return "图文";
            case "word": return "动态";
            case "forward": return "转发";
            case "article": return "专栏";
            case "live_rcmd": return "直播";
            case "pgc": return "番剧";
            case "music": return "音频";
            default: return "";
        }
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

    private static int primary(Context ctx) {
        return ThemeHelper.textPrimary(ctx);
    }

    private static int secondary(Context ctx) {
        return ThemeHelper.textSecondary(ctx);
    }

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
        Holder(@NonNull View itemView) {
            super(itemView);
        }
    }
}
