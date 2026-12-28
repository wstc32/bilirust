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
 * Clean 16:9 Live Room adapter matching YouTube / Netflix TV cinema cards.
 */
public final class LiveRoomAdapter extends RecyclerView.Adapter<LiveRoomAdapter.Holder> {
    public interface OnLiveClickListener {
        void onLiveClick(BiliModels.LiveRoomCard room);
    }

    public interface OnLiveFocusListener {
        void onLiveFocused(BiliModels.LiveRoomCard room, int position);
    }

    private static final PathInterpolator EMPHASIZED = new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f);
    private final List<BiliModels.LiveRoomCard> items = new ArrayList<>();
    private final OnLiveClickListener clickListener;
    private int imagePriority = ImageLoadLogic.PRIORITY_VISIBLE;
    public void setImagePriority(int priority) { this.imagePriority = priority; }
    private final boolean tvFocusMode;
    private boolean gridMode;
    private OnLiveFocusListener focusListener;

    public LiveRoomAdapter(OnLiveClickListener listener, boolean tvFocusMode) {
        this.clickListener = listener;
        this.tvFocusMode = tvFocusMode;
    }

    /** Grid waterfall: cards fill their column instead of the swimlane width. */
    public void setGridMode(boolean gridMode) {
        this.gridMode = gridMode;
    }

    public void setOnLiveFocusListener(OnLiveFocusListener listener) {
        this.focusListener = listener;
    }

    public void setItems(List<BiliModels.LiveRoomCard> list) {
        items.clear();
        if (list != null) {
            items.addAll(list);
        }
        notifyDataSetChanged();
    }

    public int appendItems(List<BiliModels.LiveRoomCard> list) {
        if (list == null || list.isEmpty()) return 0;
        java.util.HashSet<Long> seen = new java.util.HashSet<>(items.size() * 2);
        for (BiliModels.LiveRoomCard existing : items) seen.add(existing.roomId);
        int start = items.size();
        int added = 0;
        for (BiliModels.LiveRoomCard r : list) {
            if (r.roomId > 0 && !seen.add(r.roomId)) continue;
            items.add(r);
            added++;
        }
        if (added > 0) notifyItemRangeInserted(start, added);
        return added;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layoutId = tvFocusMode ? R.layout.item_video_tv : R.layout.item_video_tablet;
        View v = LayoutInflater.from(parent.getContext()).inflate(layoutId, parent, false);
        if (gridMode) {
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
        BiliModels.LiveRoomCard room = items.get(position);
        h.title.setText(room.title != null ? room.title : "");
        String uname = room.uname != null && !room.uname.isEmpty() ? room.uname : "主播";
        String area = room.areaName != null && !room.areaName.isEmpty() ? " · " + room.areaName : "";
        h.meta.setText(uname + area);

        if (h.badge != null) {
            h.badge.setVisibility(View.GONE);
            if (h.badge.getParent() instanceof android.widget.FrameLayout) {
                android.widget.FrameLayout parent =
                        (android.widget.FrameLayout) h.badge.getParent();
                View existing = parent.findViewWithTag("live_badge_anim");
                if (existing == null) {
                    LiveBadgeView anim = new LiveBadgeView(parent.getContext(), 10.5f);
                    anim.setTag("live_badge_anim");
                    android.widget.FrameLayout.LayoutParams alp =
                            new android.widget.FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT);
                    alp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
                    float d = parent.getResources().getDisplayMetrics().density;
                    alp.setMargins(Math.round(8 * d), Math.round(8 * d), 0, 0);
                    parent.addView(anim, alp);
                }
            }
        }
        if (h.coverStats != null) {
            h.coverStats.setVisibility(room.online > 0 ? View.VISIBLE : View.GONE);
            h.coverStats.setText(IconHelper.inline(h.coverStats.getContext(), 0xFFFFFFFF, 12.5f,
                    R.drawable.ic_line_eye, " " + FormatUtils.formatCount(room.online) + "人看过"));
        }
        if (h.more != null) h.more.setVisibility(View.GONE);

        if (h.avatar != null) {
            h.avatar.setText(uname.substring(0, 1));
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(0xFFFF0033);
            h.avatar.setBackground(bg);
        }

        if (h.ivAvatar != null) {
            ImageLoader.loadCircle(h.ivAvatar, room.face);
        }

        float density = h.itemView.getResources().getDisplayMetrics().density;
        int coverPx = Math.round(300f * density);
        ImageLoader.loadSized(h.cover, room.cover, coverPx,
                Math.round(coverPx * 9f / 16f), imagePriority);

        h.itemView.setOnClickListener(v -> {
            if (clickListener != null) clickListener.onLiveClick(room);
        });

        if (tvFocusMode) {
            h.itemView.setFocusable(true);
            h.itemView.setOnFocusChangeListener((v, hasFocus) -> {
                float scale = hasFocus ? 1.07f : 1.0f;
                v.animate().scaleX(scale).scaleY(scale).setDuration(190).setInterpolator(EMPHASIZED).start();
                v.setElevation(hasFocus ? 18f : 2f);
                if (hasFocus && focusListener != null) {
                    int pos = h.getBindingAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION) {
                        focusListener.onLiveFocused(room, pos);
                    }
                }
            });
        }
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
            more = itemView.findViewById(R.id.tv_more);
            avatar = itemView.findViewById(R.id.tv_avatar);
            ivAvatar = itemView.findViewById(R.id.iv_avatar);
        }
    }
}
