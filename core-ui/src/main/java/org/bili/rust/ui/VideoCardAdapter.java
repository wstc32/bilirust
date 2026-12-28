package org.bili.rust.ui;

import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;

import java.util.ArrayList;
import java.util.List;

/**
 * Multi-form-factor video card adapter supporting:
 * - PHONE_FULL_BLEED (YouTube 2025 0dp edge-to-edge 16:9 card)
 * - TABLET_BORDERLESS (YouTube Tablet 12dp rounded borderless card)
 * - TV_SWIMLANE (Netflix 2025 horizontal swimlane card with Double-Ring pure white focus)
 */
public final class VideoCardAdapter extends RecyclerView.Adapter<VideoCardAdapter.Holder> {
    public enum CardStyle {
        PHONE_FULL_BLEED,
        TABLET_BORDERLESS,
        TV_SWIMLANE,
        TV_GRID
    }

    public interface OnVideoClickListener {
        void onVideoClick(BiliModels.VideoCard card);
    }

    public interface OnVideoFocusListener {
        void onVideoFocused(BiliModels.VideoCard card, int position);
    }

    public interface OnVideoLongClickListener {
        void onVideoLongClick(BiliModels.VideoCard card, int position);
    }

    private static final int[] AVATAR_COLORS = {
            0xFF2563EB, 0xFFDB2777, 0xFF7C3AED, 0xFF059669, 0xFF0284C7, 0xFFD97706
    };
    private static final PathInterpolator EMPHASIZED = new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f);

    private final List<BiliModels.VideoCard> items = new ArrayList<>();
    private final OnVideoClickListener clickListener;
    private final CardStyle style;
    private boolean showAvatar;
    private int columns = 1;
    private float contentWidthDp = 0f;

    /** Column count the grid is actually using; drives title/capsule/
     *  meta shrinking on narrow cards instead of hiding anything.
     *  Rebinds when the effective card width changes (fold/split). */
    public void setColumns(int cols) { setColumns(cols, contentWidthDp); }

    public void setColumns(int cols, float contentWidthDp) {
        int c = Math.max(1, cols);
        if (c != columns || Math.abs(contentWidthDp - this.contentWidthDp) > 1f) {
            columns = c;
            this.contentWidthDp = contentWidthDp;
            notifyDataSetChanged();
        }
    }

    /** Actual card width: content width (sidebar/padding already
     *  removed by the caller) split by columns; screen width only
     *  as a fallback before the caller reports content width. */
    private float cardWidthDp(android.content.res.Resources res) {
        float base = contentWidthDp > 0 ? contentWidthDp
                : res.getDisplayMetrics().widthPixels / res.getDisplayMetrics().density;
        return base / columns;
    }
    private OnVideoFocusListener focusListener;
    private int imagePriority = ImageLoadLogic.PRIORITY_VISIBLE;
    /** TV home: first row = FIRST_SCREEN, below-fold rows lower. */
    public void setImagePriority(int priority) { this.imagePriority = priority; }
    private OnVideoLongClickListener longClickListener;

    public VideoCardAdapter(OnVideoClickListener listener, CardStyle style) {
        this.clickListener = listener;
        this.style = style;
        this.showAvatar = style == CardStyle.PHONE_FULL_BLEED;
    }

    public VideoCardAdapter(OnVideoClickListener listener, boolean tvFocusMode) {
        this(listener, tvFocusMode ? CardStyle.TV_SWIMLANE : CardStyle.TABLET_BORDERLESS);
    }

    public void setOnVideoFocusListener(OnVideoFocusListener listener) {
        this.focusListener = listener;
    }

    public void setOnVideoLongClickListener(OnVideoLongClickListener listener) {
        this.longClickListener = listener;
    }

    public void removeByBvid(String bvid) {
        if (bvid == null || bvid.isEmpty()) return;
        for (int i = 0; i < items.size(); i++) {
            if (bvid.equals(items.get(i).bvid)) {
                items.remove(i);
                notifyItemRemoved(i);
                return;
            }
        }
    }

    public void removeByMid(long mid) {
        if (mid <= 0) return;
        boolean changed = false;
        for (int i = items.size() - 1; i >= 0; i--) {
            if (items.get(i).ownerMid == mid) {
                items.remove(i);
                changed = true;
            }
        }
        if (changed) notifyDataSetChanged();
    }

    public void setItems(List<BiliModels.VideoCard> list) {
        items.clear();
        if (list != null) {
            items.addAll(list);
        }
        notifyDataSetChanged();
    }

    public int appendItems(List<BiliModels.VideoCard> list) {
        if (list == null || list.isEmpty()) return 0;
        java.util.HashSet<String> seen = new java.util.HashSet<>(items.size() * 2);
        for (BiliModels.VideoCard existing : items) {
            if (existing.bvid != null && !existing.bvid.isEmpty()) seen.add(existing.bvid);
        }
        int start = items.size();
        int added = 0;
        for (BiliModels.VideoCard c : list) {
            if (c.bvid != null && !c.bvid.isEmpty() && !seen.add(c.bvid)) continue;
            items.add(c);
            added++;
        }
        if (added > 0) notifyItemRangeInserted(start, added);
        return added;
    }

    /** Multi-column cards hide the UP avatar (cover+title+name only);
     *  single-column large cards keep it. Owner avatar in top bar unaffected. */
    public void setShowAvatar(boolean show) {
        if (showAvatar != show) { showAvatar = show; notifyDataSetChanged(); }
    }

    public List<BiliModels.VideoCard> snapshotItems() {
        return new ArrayList<>(items);
    }

    public BiliModels.VideoCard getItem(int pos) {
        if (pos >= 0 && pos < items.size()) return items.get(pos);
        return null;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layoutId;
        if (style == CardStyle.PHONE_FULL_BLEED) {
            layoutId = R.layout.item_video_phone;
        } else if (style == CardStyle.TV_SWIMLANE || style == CardStyle.TV_GRID) {
            layoutId = R.layout.item_video_tv;
        } else {
            layoutId = R.layout.item_video_tablet;
        }
        View v = LayoutInflater.from(parent.getContext()).inflate(layoutId, parent, false);
        if (style == CardStyle.TV_GRID) {
            // Grid cell: fill the column instead of the fixed swimlane width.
            float d = parent.getResources().getDisplayMetrics().density;
            ViewGroup.MarginLayoutParams lp = new ViewGroup.MarginLayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(Math.round(8 * d));
            lp.bottomMargin = Math.round(8 * d);
            v.setLayoutParams(lp);
        }
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        BiliModels.VideoCard card = items.get(position);
        h.title.setText(card.title != null ? card.title : "");
        String owner = card.ownerName != null ? card.ownerName.trim() : "";
        float cardDp = cardWidthDp(h.itemView.getResources());
        boolean phoneOrTablet = style == CardStyle.PHONE_FULL_BLEED
                || style == CardStyle.TABLET_BORDERLESS;
        if (phoneOrTablet) {
            // Single column: large bold title; more columns shrink it.
            h.title.setTextSize(CompactLayoutLogic.titleTextSp(cardDp));
            h.title.setLineSpacing(0f, columns == 1 ? 1.15f : 1.12f);
            h.meta.setTextSize(CompactLayoutLogic.metaTextSp(cardDp));
        }
        // UP name first and, on narrow cards, alone: plays/time must
        // never truncate it (plays already sit on the cover).
        StringBuilder meta = new StringBuilder(owner);
        if (!phoneOrTablet || CompactLayoutLogic.showFullMeta(cardDp)) {
            if (card.view > 0) {
                if (meta.length() > 0) meta.append(" · ");
                meta.append(FormatUtils.formatCount(card.view)).append("播放");
            }
            String when = relativeTime(card.pubdate);
            if (!when.isEmpty()) {
                if (meta.length() > 0) meta.append(" · ");
                meta.append(when);
            }
        }
        h.meta.setText(meta.toString());
        h.meta.setVisibility(meta.length() > 0 ? View.VISIBLE : View.GONE);

        if (h.coverStats != null) {
            java.util.List<Object> stats = new java.util.ArrayList<>();
            if (card.view > 0) {
                stats.add(R.drawable.ic_line_play);
                stats.add(" " + FormatUtils.formatCount(card.view));
            }
            if (card.danmaku > 0 && (!phoneOrTablet
                    || CompactLayoutLogic.showDanmakuOnCover(cardDp))) {
                if (!stats.isEmpty()) stats.add("  ");
                stats.add(R.drawable.ic_line_danmaku);
                stats.add(" " + FormatUtils.formatCount(card.danmaku));
            }
            h.coverStats.setVisibility(stats.isEmpty() ? View.GONE : View.VISIBLE);
            float capsuleSp = CompactLayoutLogic.capsuleTextSp(cardDp);
            h.coverStats.setTextSize(capsuleSp);
            float density = h.itemView.getResources().getDisplayMetrics().density;
            int capPadH = Math.round((cardDp >= 180f ? 5f : 4f) * density);
            int capPadV = Math.round(2f * density);
            h.coverStats.setPadding(capPadH, capPadV, capPadH, capPadV);
            if (h.badge != null) {
                h.badge.setTextSize(capsuleSp);
                h.badge.setPadding(capPadH, capPadV, capPadH, capPadV);
            }
            if (h.labels != null) h.labels.setTextSize(Math.max(9f, capsuleSp - 0.5f));
            h.coverStats.setText(IconHelper.inline(h.coverStats.getContext(),
                    0xFFFFFFFF, capsuleSp + 1f, stats.toArray()));
        }
        if (h.badge != null) {
            if (card.duration > 0) {
                h.badge.setVisibility(View.VISIBLE);
                h.badge.setText(FormatUtils.formatDuration(card.duration));
            } else {
                h.badge.setVisibility(View.GONE);
            }
        }

        if (h.labels != null) {
            if (card.labels != null && !card.labels.isEmpty()) {
                h.labels.setVisibility(View.VISIBLE);
                java.util.List<String> shown = new java.util.ArrayList<>();
            for (String l : card.labels) {
                if (l != null && !l.contains("付费") && !l.contains("充电")) shown.add(l);
            }
            h.labels.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
            h.labels.setText(String.join(" · ", shown));
            } else {
                h.labels.setVisibility(View.GONE);
            }
        }

        if (h.avatar != null && h.avatar.getParent() instanceof View) {
            ((View) h.avatar.getParent()).setVisibility(showAvatar ? View.VISIBLE : View.GONE);
        }
        if (h.meta.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp =
                    (ViewGroup.MarginLayoutParams) h.meta.getLayoutParams();
            int want = showAvatar ? Math.round(7 * h.meta.getResources().getDisplayMetrics().density) : 0;
            if (mlp.getMarginStart() != want) {
                mlp.setMarginStart(want);
                h.meta.setLayoutParams(mlp);
            }
        }
        if (h.avatar != null) {
            h.avatar.setText(owner.isEmpty() ? "U" : owner.substring(0, 1));
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(AVATAR_COLORS[Math.abs(owner.hashCode()) % AVATAR_COLORS.length]);
            h.avatar.setBackground(bg);
        }

        if (h.ivAvatar != null) {
            ImageLoader.loadCircle(h.ivAvatar, card.ownerFace);
        }

        if (phoneOrTablet) {
            float density = h.itemView.getResources().getDisplayMetrics().density;
            int coverPx = Math.round(cardDp * density);
            ImageLoader.loadSized(h.cover, card.pic, coverPx, Math.round(coverPx * 9f / 16f));
            // Prefetch the next two rows at lowest priority; skipped
            // mid-fling so bandwidth stays with the visible screen.
            if (position % columns == 0 && !ImageLoader.isFastScrolling()) {
                int[] range = ImageLoadLogic.prefetchRange(position, columns, items.size());
                for (int i = range[0]; i < range[1]; i++) {
                    BiliModels.VideoCard next = items.get(i);
                    ImageLoader.prefetch(h.itemView.getContext(), next.pic,
                            coverPx, Math.round(coverPx * 9f / 16f));
                    if (columns == 1) {
                        ImageLoader.prefetchCircle(h.itemView.getContext(), next.ownerFace);
                    }
                }
            }
        } else {
            // TV: sized to the card (was unsized -> 1024px tier for a
            // 270dp card, starving the first screen) + row priority.
            float density = h.itemView.getResources().getDisplayMetrics().density;
            int coverPx = Math.round(cardDp * density);
            ImageLoader.loadSized(h.cover, card.pic, coverPx,
                    Math.round(coverPx * 9f / 16f), imagePriority);
        }

        h.itemView.setOnClickListener(v -> {
            if (clickListener != null) clickListener.onVideoClick(card);
        });
        if (h.more != null) {
            if (phoneOrTablet) {
                float density = h.itemView.getResources().getDisplayMetrics().density;
                int touch = Math.round(CompactLayoutLogic.MIN_TOUCH_DP * density);
                ViewGroup.LayoutParams mlp = h.more.getLayoutParams();
                if (mlp != null && (mlp.width < touch || mlp.height < touch)) {
                    mlp.width = Math.max(mlp.width, touch);
                    mlp.height = Math.max(mlp.height, touch);
                    h.more.setLayoutParams(mlp);
                }
                int iconPad = Math.round((cardDp < 140f ? 8f : 10f) * density);
                h.more.setPadding(iconPad, iconPad, iconPad, iconPad);
            }
            h.more.setOnClickListener(v -> {
                if (longClickListener != null) {
                    int pos = h.getBindingAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION) {
                        longClickListener.onVideoLongClick(card, pos);
                        return;
                    }
                }
                showCardMenu(v.getContext(), card);
            });
        }
        h.itemView.setOnLongClickListener(v -> {
            if (longClickListener != null) {
                int pos = h.getBindingAdapterPosition();
                longClickListener.onVideoLongClick(card, pos);
                return true;
            }
            return false;
        });

        if (style == CardStyle.TV_SWIMLANE || style == CardStyle.TV_GRID) {
            h.itemView.setFocusable(true);
            h.itemView.setOnFocusChangeListener((v, hasFocus) -> {
                float scale = hasFocus ? 1.07f : 1.0f;
                v.animate().scaleX(scale).scaleY(scale).setDuration(190).setInterpolator(EMPHASIZED).start();
                v.setElevation(hasFocus ? 18f : 2f);
                if (hasFocus && focusListener != null) {
                    int adapterPos = h.getBindingAdapterPosition();
                    if (adapterPos != RecyclerView.NO_POSITION) {
                        focusListener.onVideoFocused(card, adapterPos);
                    }
                }
            });
        }
    }

    static String relativeTime(long pubdateSec) {
        if (pubdateSec <= 0) return "";
        long diff = System.currentTimeMillis() / 1000L - pubdateSec;
        if (diff < 3600) return Math.max(1, diff / 60) + "分钟前";
        if (diff < 86400) return (diff / 3600) + "小时前";
        if (diff < 86400L * 30) return (diff / 86400) + "天前";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-M-d", java.util.Locale.CHINA);
        return f.format(new java.util.Date(pubdateSec * 1000L));
    }

    private void showCardMenu(android.content.Context ctx, BiliModels.VideoCard card) {
        String[] items = {"稍后再看", "不看TA", "复制链接"};
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                .setItems(items, (d, which) -> {
                    org.bili.rust.bridge.BiliRepository repo =
                            org.bili.rust.bridge.BiliRepository.get(ctx);
                    if (which == 0 && card.bvid != null && !card.bvid.isEmpty()) {
                        repo.addWatchLater(card.bvid, new org.bili.rust.bridge.BiliRepository.Callback<Boolean>() {
                            @Override public void onSuccess(Boolean ok) {
                                org.bili.rust.ui.M3Feedback.snackbar(ctx, "已加入稍后再看",
                                        android.widget.Toast.LENGTH_SHORT).show();
                            }
                            @Override public void onError(String message) {
                                org.bili.rust.ui.M3Feedback.snackbar(ctx, "加入失败: " + message,
                                        android.widget.Toast.LENGTH_SHORT).show();
                            }
                        });
                    } else if (which == 1 && card.ownerMid > 0) {
                        UiPrefs.get(ctx).blockMid(card.ownerMid);
                        removeByMid(card.ownerMid);
                        org.bili.rust.ui.M3Feedback.snackbar(ctx, "已屏蔽该UP主",
                                android.widget.Toast.LENGTH_SHORT).show();
                    } else if (which == 2) {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("bili",
                                    "https://www.bilibili.com/video/" + card.bvid));
                        }
                        org.bili.rust.ui.M3Feedback.snackbar(ctx, "链接已复制",
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView cover;
        final TextView title;
        final TextView meta;
        final TextView badge;
        final TextView coverStats;
        final TextView labels;
        final ImageView more;
        final TextView avatar;
        final ImageView ivAvatar;

        Holder(@NonNull View itemView) {
            super(itemView);
            cover = itemView.findViewById(R.id.iv_cover);
            title = itemView.findViewById(R.id.tv_title);
            meta = itemView.findViewById(R.id.tv_meta);
            badge = itemView.findViewById(R.id.tv_badge);
            coverStats = itemView.findViewById(R.id.tv_cover_stats);
            labels = itemView.findViewById(R.id.tv_labels);
            more = itemView.findViewById(R.id.tv_more);
            avatar = itemView.findViewById(R.id.tv_avatar);
            ivAvatar = itemView.findViewById(R.id.iv_avatar);
        }
    }
}
