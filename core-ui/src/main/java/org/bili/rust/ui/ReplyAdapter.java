package org.bili.rust.ui;

import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.bili.rust.bridge.BiliModels;

import java.util.ArrayList;
import java.util.List;

public final class ReplyAdapter extends RecyclerView.Adapter<ReplyAdapter.Holder> {
    public interface OnReplyLikeListener {
        void onLikeClick(BiliModels.ReplyItem item, boolean nextLike, Runnable onSuccessUi);
    }

    private static final int[] COLORS = {0xFFFB7299, 0xFF2563EB, 0xFF7C3AED, 0xFF059669, 0xFFD97706};
    private final List<BiliModels.ReplyItem> items = new ArrayList<>();
    private final java.util.Set<Long> likedRpids = new java.util.HashSet<>();
    private OnReplyLikeListener likeListener;

    public void setOnReplyLikeListener(OnReplyLikeListener l) {
        this.likeListener = l;
    }

    public void setItems(List<BiliModels.ReplyItem> list) {
        items.clear();
        if (list != null) items.addAll(list);
        notifyDataSetChanged();
    }

    public void appendItems(List<BiliModels.ReplyItem> list) {
        if (list == null || list.isEmpty()) return;
        int start = items.size();
        items.addAll(list);
        notifyItemRangeInserted(start, list.size());
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_reply, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        BiliModels.ReplyItem item = items.get(position);
        String uname = item.uname != null && !item.uname.isEmpty() ? item.uname : "用户";
        h.user.setText(uname);
        h.msg.setText(item.message != null ? item.message : "");
        boolean isLiked = likedRpids.contains(item.rpid);
        h.stats.setText((isLiked ? "已赞 " : "赞 ") + FormatUtils.formatCount(item.like) + " · " + item.rcount + " 条回复");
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

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView avatar;
        final ImageView ivAvatar;
        final TextView user;
        final TextView msg;
        final TextView stats;

        Holder(@NonNull View itemView) {
            super(itemView);
            avatar = itemView.findViewById(R.id.tv_reply_avatar);
            ivAvatar = itemView.findViewById(R.id.iv_reply_avatar);
            user = itemView.findViewById(R.id.tv_reply_user);
            msg = itemView.findViewById(R.id.tv_reply_msg);
            stats = itemView.findViewById(R.id.tv_reply_stats);
        }
    }
}
