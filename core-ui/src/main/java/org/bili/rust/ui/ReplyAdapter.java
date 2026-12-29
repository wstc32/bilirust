package org.bili.rust.ui;

import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.style.ClickableSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;

public final class ReplyAdapter extends RecyclerView.Adapter<ReplyAdapter.Holder> {
    public interface OnReplyLikeListener {
        void onLikeClick(BiliModels.ReplyItem item, boolean nextLike, Runnable onSuccessUi);
    }

    public interface OnTimestampClickListener {
        void onTimestampClick(long targetMs, String label);
    }

    public interface OnReplyActionListener {
        void onReplyClick(BiliModels.ReplyItem item);
    }

    public interface OnSubReplyClickListener {
        void onSubReplyClick(BiliModels.ReplyItem item);
    }

    private static final java.util.regex.Pattern TS_PATTERN =
            java.util.regex.Pattern.compile("(?<!\\d)(\\d{1,2})[:：](\\d{2})(?:[:：](\\d{2}))?(?!\\d)");

    /** Valid timestamps in text as [start,end,targetMs]; rejects 12:99 etc. */
    static java.util.List<long[]> findTimestamps(String text) {
        java.util.List<long[]> out = new java.util.ArrayList<>();
        if (text == null || (!text.contains(":") && !text.contains("："))) return out;
        Matcher m = TS_PATTERN.matcher(text);
        while (m.find()) {
            long g1 = Long.parseLong(m.group(1));
            long g2 = Long.parseLong(m.group(2));
            String g3 = m.group(3);
            long sec;
            if (g3 != null) {
                long g3v = Long.parseLong(g3);
                if (g2 >= 60 || g3v >= 60) continue;
                sec = g1 * 3600L + g2 * 60L + g3v;
            } else {
                if (g2 >= 60) continue;
                sec = g1 * 60L + g2;
            }
            out.add(new long[]{m.start(), m.end(), sec * 1000L});
        }
        return out;
    }
    private static final int[] COLORS = {0xFFFB7299, 0xFF2563EB, 0xFF7C3AED, 0xFF059669, 0xFFD97706};

    private static final class Row {
        final BiliModels.ReplyItem item;
        final boolean isSub;
        final boolean isMore;
        final long rootRpid;
        final int nextPn;

        Row(BiliModels.ReplyItem item, boolean isSub, boolean isMore, long rootRpid, int nextPn) {
            this.item = item;
            this.isSub = isSub;
            this.isMore = isMore;
            this.rootRpid = rootRpid;
            this.nextPn = nextPn;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private final Set<Long> rootIds = new HashSet<>();
    private int rootCount = 0;
    private final Set<Long> likedRpids = new HashSet<>();
    private final Set<Long> expandedRoots = new HashSet<>();
    private final Map<Long, List<BiliModels.ReplyItem>> subCache = new HashMap<>();
    private final Map<Long, Boolean> subHasMore = new HashMap<>();
    private final Map<Long, Integer> subNextPn = new HashMap<>();
    private OnReplyLikeListener likeListener;
    private OnTimestampClickListener timestampListener;
    private OnReplyActionListener replyActionListener;
    private OnSubReplyClickListener subReplyClickListener;
    private RichTextHelper.OnSegmentClickListener segmentListener;
    private BiliRepository subRepo;
    private long subAid;
    private int subReplyType = 1;

    public void setOnReplyLikeListener(OnReplyLikeListener l) {
        this.likeListener = l;
    }

    public void setOnTimestampClickListener(OnTimestampClickListener l) {
        this.timestampListener = l;
    }

    public void setOnReplyActionListener(OnReplyActionListener l) {
        this.replyActionListener = l;
    }

    public void setOnSubReplyClickListener(OnSubReplyClickListener l) {
        this.subReplyClickListener = l;
    }

    /** Topic/@/web segment clicks (links dispatched in-app by host). */
    public void setOnSegmentClickListener(RichTextHelper.OnSegmentClickListener l) {
        this.segmentListener = l;
    }

    /** Enables inline (first-level) sub-reply expansion instead of a popup dialog. */
    public void setInlineSubReplies(BiliRepository repo, long aid) {
        setInlineSubReplies(repo, aid, 1);
    }

    public void setInlineSubReplies(BiliRepository repo, long aid, int replyType) {
        this.subRepo = repo;
        this.subAid = aid;
        this.subReplyType = replyType;
    }

    public void setItems(List<BiliModels.ReplyItem> list) {
        rows.clear();
        rootIds.clear();
        rootCount = 0;
        expandedRoots.clear();
        subCache.clear();
        subHasMore.clear();
        subNextPn.clear();
        if (list != null) {
            for (BiliModels.ReplyItem item : list) {
                if (item == null) continue;
                if (item.rpid != 0 && !rootIds.add(item.rpid)) continue;
                rows.add(new Row(item, false, false, 0, 0));
                rootCount++;
            }
        }
        notifyDataSetChanged();
    }

    /**
     * Appends root replies, skipping ones already present (hot pagination can overlap between
     * API cursors). Returns how many new roots were inserted.
     */
    public int appendItems(List<BiliModels.ReplyItem> list) {
        if (list == null || list.isEmpty()) return 0;
        int start = rows.size();
        int inserted = 0;
        for (BiliModels.ReplyItem item : list) {
            if (item == null) continue;
            if (item.rpid != 0 && !rootIds.add(item.rpid)) continue;
            rows.add(new Row(item, false, false, 0, 0));
            inserted++;
        }
        if (inserted > 0) {
            rootCount += inserted;
            notifyItemRangeInserted(start, inserted);
        }
        return inserted;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_reply, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        Row row = rows.get(position);
        float d = h.itemView.getResources().getDisplayMetrics().density;
        if (row.isMore) {
            h.itemView.setPadding((int) (30 * d), (int) (6 * d), (int) (14 * d), (int) (6 * d));
            h.user.setText("");
            h.msg.setText("加载更多回复...");
            h.msg.setTextColor(ThemeHelper.brandPink(h.itemView.getContext()));
            h.msg.setMovementMethod(null);
            h.stats.setText("");
            h.avatar.setVisibility(View.GONE);
            if (h.ivAvatar != null) h.ivAvatar.setVisibility(View.GONE);
            if (h.replyAction != null) h.replyAction.setVisibility(View.GONE);
            if (h.pictures != null) h.pictures.setVisibility(View.GONE);
            h.itemView.setOnClickListener(v -> loadMoreSubReplies(row, h.getBindingAdapterPosition()));
            h.itemView.setOnLongClickListener(null);
            return;
        }
        BiliModels.ReplyItem item = row.item;
        h.itemView.setPadding(row.isSub
                ? (int) (30 * d) : (int) (14 * d),
                row.isSub ? (int) (6 * d) : (int) (10 * d),
                (int) (14 * d),
                row.isSub ? (int) (6 * d) : (int) (10 * d));
        h.avatar.setVisibility(View.VISIBLE);
        if (h.ivAvatar != null) h.ivAvatar.setVisibility(View.VISIBLE);
        if (h.replyAction != null) h.replyAction.setVisibility(View.VISIBLE);
        String uname = item.uname != null && !item.uname.isEmpty() ? item.uname : "用户";
        h.user.setText(uname);
        String rawMsg = item.message != null ? item.message : "";
        if (item.segments != null && !item.segments.isEmpty()) {
            RichTextHelper.apply(h.msg, item.segments, rawMsg, segmentListener);
        } else if (segmentListener != null && rawMsg.contains("http")) {
            RichTextHelper.apply(h.msg, null, rawMsg, segmentListener);
            android.text.SpannableString withEmote =
                    new android.text.SpannableString(h.msg.getText());
            EmoteManager.getInstance().applyEmoteSpans(h.msg, withEmote);
            h.msg.setText(withEmote);
        } else {
            SpannableString ss = new SpannableString(rawMsg);
            EmoteManager.getInstance().applyEmoteSpans(h.msg, ss);
            h.msg.setText(ss);
        }
        // Timestamp jump spans on the final rendered text (segment/emote
        // rendering shifts offsets vs the raw message).
        boolean matched = false;
        if (timestampListener != null) {
            CharSequence rendered = h.msg.getText();
            java.util.List<long[]> stamps = findTimestamps(
                    rendered != null ? rendered.toString() : "");
            if (!stamps.isEmpty()) {
                android.text.SpannableString withTs =
                        new android.text.SpannableString(rendered);
                for (long[] ts : stamps) {
                    final long targetMs = ts[2];
                    final String label = rendered.subSequence(
                            (int) ts[0], (int) ts[1]).toString();
                    withTs.setSpan(new ClickableSpan() {
                        @Override public void onClick(@NonNull View widget) {
                            timestampListener.onTimestampClick(targetMs, label);
                        }
                        @Override public void updateDrawState(
                                @NonNull android.text.TextPaint ds) {
                            ds.setColor(ThemeHelper.brandPink(h.itemView.getContext()));
                            ds.setUnderlineText(false);
                            ds.setFakeBoldText(true);
                        }
                    }, (int) ts[0], (int) ts[1],
                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                h.msg.setText(withTs);
                matched = true;
            }
        }
        RichTextHelper.makeSelectable(h.msg);
        bindPictures(h, item);
        h.msg.setTextColor(ThemeHelper.textPrimary(h.itemView.getContext()));
        h.msg.setMovementMethod((matched || segmentListener != null)
                ? android.text.method.LinkMovementMethod.getInstance() : null);
        boolean isLiked = likedRpids.contains(item.rpid);
        String subHint = (!row.isSub && item.rcount > 0) ? " · " + item.rcount + " 条回复" : "";
        h.stats.setText((isLiked ? "已赞 " : "赞 ") + FormatUtils.formatCount(item.like) + subHint);
        h.stats.setTextColor(isLiked
                ? ThemeHelper.brandPink(h.itemView.getContext())
                : ThemeHelper.textSecondary(h.itemView.getContext()));
        h.stats.setOnClickListener(v -> {
            if (likeListener == null) return;
            boolean next = !likedRpids.contains(item.rpid);
            likeListener.onLikeClick(item, next, () -> {
                if (next) {
                    likedRpids.add(item.rpid);
                    item.like++;
                } else {
                    likedRpids.remove(item.rpid);
                    item.like = Math.max(0, item.like - 1);
                }
                int pos = h.getBindingAdapterPosition();
                if (pos >= 0) notifyItemChanged(pos);
            });
        });
        if (h.replyAction != null) {
            if (!row.isSub && item.rcount > 0 && subRepo != null && subAid > 0) {
                h.replyAction.setText(expandedRoots.contains(item.rpid)
                        ? "收起回复" : "展开 " + item.rcount + " 回复");
                h.replyAction.setOnClickListener(v -> toggleSubReplies(item.rpid, h.getBindingAdapterPosition()));
            } else if (!row.isSub && item.rcount > 0 && subReplyClickListener != null) {
                h.replyAction.setText("展开 " + item.rcount + " 回复");
                h.replyAction.setOnClickListener(v -> subReplyClickListener.onSubReplyClick(item));
            } else {
                h.replyAction.setText("回复");
                h.replyAction.setOnClickListener(v -> {
                    if (replyActionListener != null) replyActionListener.onReplyClick(item);
                });
            }
        }
        h.itemView.setOnClickListener(v -> {
            if (!row.isSub && item.rcount > 0 && subRepo != null && subAid > 0) {
                toggleSubReplies(item.rpid, h.getBindingAdapterPosition());
            } else if (!row.isSub && item.rcount > 0 && subReplyClickListener != null) {
                subReplyClickListener.onSubReplyClick(item);
            }
        });
        h.itemView.setOnLongClickListener(v -> {
            if (replyActionListener != null) {
                replyActionListener.onReplyClick(item);
                return true;
            }
            return false;
        });
        if (h.avatar != null) {
            h.avatar.setText(uname.substring(0, 1));
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(COLORS[Math.abs(uname.hashCode()) % COLORS.length]);
            h.avatar.setBackground(bg);
        }
        if (h.ivAvatar != null) {
            ImageLoader.loadCircle(h.ivAvatar, item.avatar);
        }
    }

    private void bindPictures(Holder h, BiliModels.ReplyItem item) {
        if (h.pictures == null) return;
        h.pictures.removeAllViews();
        if (item.pictures == null || item.pictures.isEmpty()) {
            h.pictures.setVisibility(View.GONE);
            return;
        }
        h.pictures.setVisibility(View.VISIBLE);
        android.content.Context ctx = h.itemView.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;
        java.util.List<String> urls = new java.util.ArrayList<>();
        for (BiliModels.ReplyPicture pic : item.pictures) urls.add(pic.url);
        int count = Math.min(urls.size(), 9);
        for (int i = 0; i < count; i++) {
            final int idx = i;
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            int size = Math.round((count == 1 ? 180 : 96) * d);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMarginEnd(Math.round(6 * d));
            lp.topMargin = Math.round(4 * d);
            iv.setLayoutParams(lp);
            ImageLoader.loadSized(iv, urls.get(i), size, size);
            iv.setOnClickListener(v -> ImageViewerDialog.show(ctx, urls, idx));
            h.pictures.addView(iv);
        }
    }

    private void toggleSubReplies(long rootRpid, int rootPos) {
        if (rootPos < 0 || rootPos >= rows.size()) return;
        if (expandedRoots.remove(rootRpid)) {
            int from = rootPos + 1;
            int to = from;
            while (to < rows.size() && (rows.get(to).isSub || rows.get(to).isMore)) to++;
            if (to > from) {
                rows.subList(from, to).clear();
                notifyItemRangeRemoved(from, to - from);
            }
            notifyItemChanged(rootPos);
            return;
        }
        expandedRoots.add(rootRpid);
        List<BiliModels.ReplyItem> cached = subCache.get(rootRpid);
        if (cached != null) {
            insertSubRows(rootPos + 1, rootRpid, cached, Boolean.TRUE.equals(subHasMore.get(rootRpid)),
                    subNextPn.getOrDefault(rootRpid, 2));
            notifyItemChanged(rootPos);
        } else {
            notifyItemChanged(rootPos);
            loadSubReplies(rootRpid, 1, rootPos + 1);
        }
    }

    private void loadSubReplies(long rootRpid, int pn, int insertAt) {
        subRepo.getSubRepliesTyped(subAid, subReplyType, rootRpid, pn, 20, new BiliRepository.Callback<BiliModels.ReplyPage>() {
            @Override
            public void onSuccess(BiliModels.ReplyPage page) {
                List<BiliModels.ReplyItem> list = page != null && page.items != null
                        ? page.items : java.util.Collections.emptyList();
                subCache.put(rootRpid, new ArrayList<>(list));
                boolean hasMore = page != null && !page.isEnd && !list.isEmpty();
                subHasMore.put(rootRpid, hasMore);
                subNextPn.put(rootRpid, pn + 1);
                int pos = Math.min(Math.max(0, insertAt), rows.size());
                insertSubRows(pos, rootRpid, list, hasMore, pn + 1);
                notifyItemRangeInserted(pos, (hasMore ? list.size() + 1 : list.size()));
            }
            @Override
            public void onError(String message) {}
        });
    }

    private void loadMoreSubReplies(Row moreRow, int position) {
        if (position < 0 || position >= rows.size() || subRepo == null) return;
        int pn = moreRow.nextPn;
        subRepo.getSubRepliesTyped(subAid, subReplyType, moreRow.rootRpid, pn, 20, new BiliRepository.Callback<BiliModels.ReplyPage>() {
            @Override
            public void onSuccess(BiliModels.ReplyPage page) {
                List<BiliModels.ReplyItem> list = page != null && page.items != null
                        ? page.items : java.util.Collections.emptyList();
                List<BiliModels.ReplyItem> cached = subCache.get(moreRow.rootRpid);
                if (cached == null) cached = new ArrayList<>();
                cached.addAll(list);
                subCache.put(moreRow.rootRpid, cached);
                boolean hasMore = page != null && !page.isEnd && !list.isEmpty();
                subHasMore.put(moreRow.rootRpid, hasMore);
                subNextPn.put(moreRow.rootRpid, pn + 1);
                int pos = Math.min(Math.max(0, position), rows.size());
                if (pos < rows.size() && rows.get(pos).isMore) {
                    rows.remove(pos);
                    notifyItemRemoved(pos);
                }
                insertSubRows(pos, moreRow.rootRpid, list, hasMore, pn + 1);
                notifyItemRangeInserted(pos, (hasMore ? list.size() + 1 : list.size()));
            }
            @Override
            public void onError(String message) {}
        });
    }

    private void insertSubRows(int at, long rootRpid, List<BiliModels.ReplyItem> list,
                               boolean hasMore, int nextPn) {
        int pos = Math.min(Math.max(0, at), rows.size());
        for (BiliModels.ReplyItem item : list) {
            rows.add(pos++, new Row(item, true, false, rootRpid, 0));
        }
        if (hasMore) {
            rows.add(pos, new Row(null, false, true, rootRpid, nextPn));
        }
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    public int getRootCount() {
        return rootCount;
    }

    public List<BiliModels.ReplyItem> getRootItems() {
        List<BiliModels.ReplyItem> out = new ArrayList<>(rootCount);
        for (Row r : rows) if (!r.isSub && !r.isMore) out.add(r.item);
        return out;
    }

    /** First {@code max} root replies without scanning the whole (possibly huge) list. */
    public List<BiliModels.ReplyItem> getFirstRootItems(int max) {
        List<BiliModels.ReplyItem> out = new ArrayList<>();
        if (max <= 0) return out;
        for (Row r : rows) {
            if (r.isSub || r.isMore) continue;
            out.add(r.item);
            if (out.size() >= max) break;
        }
        return out;
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView avatar;
        final ImageView ivAvatar;
        final TextView user;
        final TextView msg;
        final TextView stats;
        final TextView replyAction;
        final android.widget.LinearLayout pictures;

        Holder(@NonNull View itemView) {
            super(itemView);
            avatar = itemView.findViewById(R.id.tv_reply_avatar);
            ivAvatar = itemView.findViewById(R.id.iv_reply_avatar);
            user = itemView.findViewById(R.id.tv_reply_user);
            msg = itemView.findViewById(R.id.tv_reply_msg);
            stats = itemView.findViewById(R.id.tv_reply_stats);
            replyAction = itemView.findViewById(R.id.tv_reply_action);
            pictures = itemView.findViewById(R.id.ll_reply_pictures);
        }
    }
}
