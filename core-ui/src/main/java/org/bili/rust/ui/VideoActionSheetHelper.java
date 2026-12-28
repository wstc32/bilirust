package org.bili.rust.ui;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.widget.Toast;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;

import java.util.ArrayList;
import java.util.List;

/**
 * PiliPlus-style long-press quick action menu for any VideoCard:
 * - Watch Later (add / remove)
 * - Open UP Space
 * - Copy BV / Video Link
 * - Block UP locally
 * - Delete from History (when in History list)
 */
public final class VideoActionSheetHelper {
    public enum ContextMode {
        FEED,
        HISTORY,
        WATCH_LATER
    }

    public interface OnMutated {
        void onRemoveBvid(String bvid);
        void onBlockMid(long mid);
    }

    private VideoActionSheetHelper() {}

    public static void show(
            Context ctx,
            BiliModels.VideoCard card,
            ContextMode mode,
            UpSpaceDialog.OnOpenVideo onOpenVideo,
            OnMutated onMutated
    ) {
        if (card == null) return;
        BiliRepository repo = BiliRepository.get(ctx);
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        if (mode == ContextMode.WATCH_LATER) {
            labels.add("移出稍后再看");
            actions.add(() -> {
                if (card.aid <= 0) {
                    M3Feedback.snackbar(ctx, "该视频缺少 AID，无法移出", Toast.LENGTH_SHORT).show();
                    return;
                }
                repo.removeWatchLater(card.aid, new BiliRepository.Callback<Boolean>() {
                    @Override
                    public void onSuccess(Boolean ok) {
                        M3Feedback.snackbar(ctx, "已移出稍后再看", Toast.LENGTH_SHORT).show();
                        if (onMutated != null) onMutated.onRemoveBvid(card.bvid);
                    }

                    @Override
                    public void onError(String message) {
                        M3Feedback.snackbar(ctx, message, Toast.LENGTH_SHORT).show();
                    }
                });
            });
        } else {
            labels.add("加入稍后再看");
            actions.add(() -> repo.addWatchLater(card.bvid, new BiliRepository.Callback<Boolean>() {
                @Override
                public void onSuccess(Boolean ok) {
                    M3Feedback.snackbar(ctx, "已加入稍后再看", Toast.LENGTH_SHORT).show();
                }

                @Override
                public void onError(String message) {
                    M3Feedback.snackbar(ctx, message, Toast.LENGTH_SHORT).show();
                }
            }));
        }

        if (mode == ContextMode.HISTORY && card.aid > 0) {
            labels.add("从观看历史删除");
            actions.add(() -> repo.deleteHistory(card.aid, new BiliRepository.Callback<Boolean>() {
                @Override
                public void onSuccess(Boolean ok) {
                    M3Feedback.snackbar(ctx, "已删除该条历史记录", Toast.LENGTH_SHORT).show();
                    if (onMutated != null) onMutated.onRemoveBvid(card.bvid);
                }

                @Override
                public void onError(String message) {
                    M3Feedback.snackbar(ctx, message, Toast.LENGTH_SHORT).show();
                }
            }));
        }

        if (card.ownerMid > 0) {
            labels.add("进入 UP 主空间 (" + (card.ownerName != null && !card.ownerName.isEmpty() ? card.ownerName : "UP") + ")");
            actions.add(() -> UpSpaceDialog.show(ctx, card.ownerMid, card.ownerName, card.ownerFace, onOpenVideo));
        }

        labels.add("复制视频链接 (" + card.bvid + ")");
        actions.add(() -> {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("bvid", "https://www.bilibili.com/video/" + card.bvid));
                M3Feedback.snackbar(ctx, "已复制链接: " + card.bvid, Toast.LENGTH_SHORT).show();
            }
        });

        if (card.ownerMid > 0) {
            labels.add("不感兴趣 / 屏蔽该 UP 主");
            actions.add(() -> {
                UiPrefs.get(ctx).blockMid(card.ownerMid);
                M3Feedback.snackbar(ctx, "已屏蔽 UP 主: " + card.ownerName, Toast.LENGTH_SHORT).show();
                if (onMutated != null) onMutated.onBlockMid(card.ownerMid);
            });
        }

        String title = card.title != null && card.title.length() > 36
                ? card.title.substring(0, 36) + "..." : (card.title != null ? card.title : card.bvid);

        new MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setItems(labels.toArray(new String[0]), (dlg, which) -> {
                    if (which >= 0 && which < actions.size()) {
                        actions.get(which).run();
                    }
                })
                .show();
    }
}
