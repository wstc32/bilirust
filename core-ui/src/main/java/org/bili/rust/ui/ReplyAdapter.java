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
            java.util.regex.Pattern.compile("(?<!\\d)(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?!\\d)");
    private static final int[] COLORS = {0xFFFB7299, 0xFF2563EB, 0xFF7C3AED, 0xFF059669, 0xFFD97706};
    private final List<BiliModels.ReplyItem> items = new ArrayList<>();
    private final java.util.Set<Long> likedRpids = new java.util.HashSet<>();
    private OnReplyLikeListener likeListener;
    private OnTimestampClickListener timestampListener;
    private OnReplyActionListener replyActionListener;
    private OnSubReplyClickListener subReplyClickListener;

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
        String rawMsg = item.message != null ? item.message : "";
        if (timestampListener != null && rawMsg.contains(":")) {
            android.text.SpannableString ss = new android.text.SpannableString(rawMsg);
            java.util.regex.Matcher m = TS_PATTERN.matcher(rawMsg);
            boolean matched = false;
            while (m.find()) {
                String g1 = m.group(1);
                String g2 = m.group(2);
                String g3 = m.group(3);
                long sec;
                if (g3 != null) {
                    sec = Long.parseLong(g1) * 3600L + Long.parseLong(g2) * 60L + Long.parseLong(g3);
                } else {
                    sec = Long.parseLong(g1) * 60L + Long.parseLong(g2);
                }
                final long targetMs = sec * 1000L;
                final String label = m.group(0);
                matched = true;
                ss.setSpan(new android.text.style.ClickableSpan() {
                    @Override
                    public void onClick(@NonNull View widget) {
                        timestampListener.onTimestampClick(targetMs, label);
                    }
                    @Override
                    public void updateDrawState(@NonNull android.text.TextPaint ds) {
                        ds.setColor(0xFFD81B60);
                        ds.setUnderlineText(false);
                        ds.setFakeBoldText(true);
                    }
                }, m.start(), m.end(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (matched) {
                h.msg.setText(ss);
                h.msg.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
            } else {
                h.msg.setText(rawMsg);
                h.msg.setMovementMethod(null);
            }
        } else {
            h.msg.setText(rawMsg);
            h.msg.setMovementMethod(null);
        }
        boolean isLiked = likedRpids.contains(item.rpid);
        String subHint = item.rcount > 0 ? " · 查看 " + item.rcount + " 条回复 ›" : "";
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
            h.replyAction.setText(item.rcount > 0 && subReplyClickListener != null
                    ? "展开 " + item.rcount + " 回复" : "回复");
            h.replyAction.setOnClickListener(v -> {
                if (item.rcount > 0 && subReplyClickListener != null) {
                    subReplyClickListener.onSubReplyClick(item);
                } else if (replyActionListener != null) {
                    replyActionListener.onReplyClick(item);
                }
            });
        }
        h.itemView.setOnClickListener(v -> {
            if (item.rcount > 0 && subReplyClickListener != null) {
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
        final TextView replyAction;

        Holder(@NonNull View itemView) {
            super(itemView);
            avatar = itemView.findViewById(R.id.tv_reply_avatar);
            ivAvatar = itemView.findViewById(R.id.iv_reply_avatar);
            user = itemView.findViewById(R.id.tv_reply_user);
            msg = itemView.findViewById(R.id.tv_reply_msg);
            stats = itemView.findViewById(R.id.tv_reply_stats);
            replyAction = itemView.findViewById(R.id.tv_reply_action);
        }
    }
}
