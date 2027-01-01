package org.bili.rust.ui;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import com.google.android.material.materialswitch.MaterialSwitch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 发布动态 page (official layout): back / title / 发布 pill, 选择话题,
 * optional title (20 chars), body, 九宫格 images (max 9, uploaded through
 * the same upload_bfs endpoint as reply images), 定时发布 / 允许评论 /
 * 所有人可见 rows, bottom toolbar 表情 / @ / 投票 / 更多.
 * Publish goes through Rust publish_dynamic -> x/dynamic/feed/create/dyn.
 */
public final class PublishDynamicActivity extends AppCompatActivity {
    private static final int REQ_PICK_IMAGES = 41;
    private static final int MAX_IMAGES = 9;

    private BiliRepository repo;
    private EditText titleInput;
    private EditText bodyInput;
    private TextView titleCount;
    private TextView topicChip;
    private TextView publishBtn;
    private GridLayout imageGrid;
    private TextView scheduleValue;
    private TextView visibilityValue;
    private MaterialSwitch commentSwitch;
    private TextView voteChip;

    private String topic = "";
    private long timerPubTime;
    private boolean onlyFans;
    private long voteId;
    private String voteTitle = "";
    private final List<Uri> imageUris = new ArrayList<>();
    private final JSONArray atList = new JSONArray();
    private boolean publishing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyActivityTransitions(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        repo = BiliRepository.get(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ContextCompat.getColor(this, R.color.yt_surface_root));
        DisplaySafeAreaHelper.applySafePadding(root);

        wideTopBar = buildTopBar();
        root.addView(wideTopBar);

        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(6), dp(16), dp(16));
        wideContent = content;
        scroll.addView(content);
        root.addView(scroll);

        topicChip = chip("# 选择话题");
        topicChip.setOnClickListener(v -> pickTopic());
        LinearLayout topicRow = new LinearLayout(this);
        topicRow.setOrientation(LinearLayout.HORIZONTAL);
        topicRow.addView(topicChip);
        content.addView(topicRow);

        titleInput = plainInput("标题（选填）", 17f, true);
        titleInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(20)});
        titleInput.setSingleLine(true);
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(titleInput, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleCount = tv("0/20", 12f, secondary(), false);
        titleRow.addView(titleCount);
        content.addView(titleRow);
        titleInput.addTextChangedListener(new SimpleWatcher() {
            @Override public void afterTextChanged(Editable s) {
                titleCount.setText(s.length() + "/20");
                refreshPublishState();
            }
        });
        content.addView(divider());

        bodyInput = plainInput("分享你的想法…", 15.5f, false);
        bodyInput.setMinLines(5);
        bodyInput.setGravity(Gravity.TOP | Gravity.START);
        content.addView(bodyInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bodyInput.addTextChangedListener(new SimpleWatcher() {
            @Override public void afterTextChanged(Editable s) { refreshPublishState(); }
        });

        voteChip = chip("");
        voteChip.setVisibility(View.GONE);
        voteChip.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                .setItems(new String[]{"移除投票"}, (d, w) -> {
                    voteId = 0;
                    voteTitle = "";
                    voteChip.setVisibility(View.GONE);
                    refreshPublishState();
                }).show());
        LinearLayout voteRow = new LinearLayout(this);
        voteRow.setOrientation(LinearLayout.HORIZONTAL);
        voteRow.addView(voteChip);
        content.addView(voteRow);

        imageGrid = new GridLayout(this);
        imageGrid.setColumnCount(3);
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gridLp.topMargin = dp(10);
        imageGrid.setLayoutParams(gridLp);
        content.addView(imageGrid);
        rebuildImageGrid();

        content.addView(dividerWithMargin());
        scheduleValue = tv("立即发布", 14f, secondary(), false);
        content.addView(optionRow(R.drawable.ic_line_clock, "定时发布", scheduleValue, v -> pickSchedule()));
        content.addView(divider());
        commentSwitch = new MaterialSwitch(this);
        commentSwitch.setChecked(true);
        content.addView(optionRow(R.drawable.ic_line_chat, "允许评论", commentSwitch, null));
        content.addView(divider());
        visibilityValue = tv("所有人可见", 14f, secondary(), false);
        content.addView(optionRow(R.drawable.ic_line_eye, "可见范围", visibilityValue, v -> pickVisibility()));

        wideToolbar = buildToolbar();
        root.addView(wideToolbar);
        setContentView(root);
        applyWideLayout();
        refreshPublishState();
    }

    private View wideTopBar;
    private View wideContent;
    private View wideToolbar;

    private void applyWideLayout() {
        applyWideLayout(null);
    }

    private void applyWideLayout(android.content.res.Configuration config) {
        WideLayoutHelper.applyCenteredMaxWidth(wideTopBar, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 8, config);
        WideLayoutHelper.applyCenteredMaxWidth(wideContent, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 16, config);
        WideLayoutHelper.applyCenteredMaxWidth(wideToolbar, LandscapeLayoutLogic.READER_MAX_WIDTH_DP, 10, config);
        if (bodyInput != null) {
            boolean shortLand = LandscapeLayoutLogic.isShortLandscape(
                    WideLayoutHelper.windowWidthDp(this, config),
                    WideLayoutHelper.windowHeightDp(this, config));
            int targetMinLines = shortLand ? 2 : 5;
            if (bodyInput.getMinLines() != targetMinLines) {
                bodyInput.setMinLines(targetMinLines);
            }
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyWideLayout(newConfig);
    }

    private View buildTopBar() {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(8), dp(16), dp(8));
        ImageView back = IconHelper.iconButton(this, R.drawable.ic_line_chevron_left,
                primary(), 24, 10, "返回");
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        top.addView(back);
        TextView title = tv("发布动态", 18f, primary(), true);
        top.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        publishBtn = tv("发布", 14.5f, ThemeHelper.contrastOnColor(ThemeHelper.brandPink(this)), true);
        publishBtn.setGravity(Gravity.CENTER);
        publishBtn.setPadding(dp(20), dp(7), dp(20), dp(7));
        publishBtn.setClickable(true);
        publishBtn.setOnClickListener(v -> publish());
        top.addView(publishBtn);
        return top;
    }

    private View buildToolbar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), dp(6), dp(10), dp(10));
        bar.addView(toolButton(R.drawable.ic_line_emote, "表情", v -> pickEmote()));
        TextView at = tv("@", 20f, primary(), false);
        at.setGravity(Gravity.CENTER);
        at.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(44)));
        at.setClickable(true);
        at.setContentDescription("@用户");
        at.setOnClickListener(v -> pickAt());
        bar.addView(at);
        bar.addView(toolButton(R.drawable.ic_line_sliders, "投票", v -> createVote()));
        View spacer = new View(this);
        bar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        bar.addView(toolButton(R.drawable.ic_line_more_vert, "更多", v -> showMore()));
        return bar;
    }

    private ImageView toolButton(int icon, String desc, View.OnClickListener click) {
        ImageView btn = IconHelper.iconButton(this, icon, primary(), 24, 12, desc);
        btn.setClickable(true);
        btn.setOnClickListener(click);
        return btn;
    }

    // ---- pickers ----

    private void pickTopic() {
        EditText input = M3Inputs.editText(this);
        input.setHint("话题名称");
        input.setText(topic);
        new MaterialAlertDialogBuilder(this)
                .setTitle("选择话题")
                .setView(M3Inputs.wrap(this, input, "话题名称"))
                .setPositiveButton("确定", (d, w) -> {
                    topic = input.getText().toString().trim().replace("#", "");
                    topicChip.setText(topic.isEmpty() ? "# 选择话题" : "#" + topic + "#");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void pickSchedule() {
        if (timerPubTime > 0) {
            new MaterialAlertDialogBuilder(this)
                    .setItems(new String[]{"修改时间", "改为立即发布"}, (d, w) -> {
                        if (w == 0) showSchedulePickers();
                        else {
                            timerPubTime = 0;
                            scheduleValue.setText("立即发布");
                        }
                    }).show();
        } else {
            showSchedulePickers();
        }
    }

    private void showSchedulePickers() {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.HOUR_OF_DAY, 1);
        new DatePickerDialog(this, (view, year, month, day) -> {
            Calendar picked = Calendar.getInstance();
            picked.set(year, month, day);
            new TimePickerDialog(this, (v2, hour, minute) -> {
                picked.set(Calendar.HOUR_OF_DAY, hour);
                picked.set(Calendar.MINUTE, minute);
                picked.set(Calendar.SECOND, 0);
                long sec = picked.getTimeInMillis() / 1000;
                if (sec <= System.currentTimeMillis() / 1000 + 60) {
                    M3Feedback.snackbar(this, "定时时间需晚于当前时间", Toast.LENGTH_SHORT).show();
                    return;
                }
                timerPubTime = sec;
                scheduleValue.setText(new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                        .format(new Date(picked.getTimeInMillis())));
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show();
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void pickVisibility() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("可见范围")
                .setItems(new String[]{"所有人可见", "仅粉丝可见"}, (d, w) -> {
                    onlyFans = w == 1;
                    visibilityValue.setText(onlyFans ? "仅粉丝可见" : "所有人可见");
                }).show();
    }

    private void pickEmote() {
        String[] emotes = {"[doge]", "[笑哭]", "[打call]", "[OK]", "[星星眼]",
                "[疑惑]", "[吃瓜]", "[脱单doge]", "[给心心]", "[妙啊]"};
        new MaterialAlertDialogBuilder(this)
                .setTitle("表情")
                .setItems(emotes, (d, w) -> insertAtCursor(emotes[w]))
                .show();
    }

    private void pickAt() {
        BiliModels.AccountSession session = repo.getSavedSession();
        if (session == null || session.mid <= 0) {
            M3Feedback.snackbar(this, "登录后才能 @ 用户", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<BiliModels.RelationUser> allUsers = new ArrayList<>();
        loadAtPage(session.mid, 1, allUsers);
    }

    private void loadAtPage(long mid, int page, List<BiliModels.RelationUser> acc) {
        final int pageSize = 50;
        repo.getRelations(mid, "followings", page, pageSize,
                new BiliRepository.Callback<List<BiliModels.RelationUser>>() {
                    @Override
                    public void onSuccess(List<BiliModels.RelationUser> users) {
                        if (isFinishing() || isDestroyed()) return;
                        if (users != null) acc.addAll(users);
                        if (acc.isEmpty()) {
                            M3Feedback.snackbar(PublishDynamicActivity.this,
                                    "暂无关注用户可 @", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        boolean hasMore = users != null && users.size() >= pageSize;
                        String[] names = new String[acc.size() + (hasMore ? 1 : 0)];
                        for (int i = 0; i < acc.size(); i++) names[i] = acc.get(i).uname;
                        if (hasMore) names[acc.size()] = "加载更多关注…";
                        new MaterialAlertDialogBuilder(PublishDynamicActivity.this)
                                .setTitle("@ 用户")
                                .setItems(names, (d, w) -> {
                                    if (hasMore && w == acc.size()) {
                                        loadAtPage(mid, page + 1, acc);
                                        return;
                                    }
                                    BiliModels.RelationUser u = acc.get(w);
                                    try {
                                        atList.put(new JSONObject()
                                                .put("name", u.uname).put("uid", u.mid));
                                    } catch (Exception ignored) { }
                                    insertAtCursor("@" + u.uname + " ");
                                }).show();
                    }

                    @Override
                    public void onError(String message) {
                        if (!isFinishing() && !isDestroyed()) {
                            M3Feedback.snackbar(PublishDynamicActivity.this, message,
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
    }

    private void createVote() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText voteTitleInput = M3Inputs.editText(this);
        voteTitleInput.setHint("投票标题");
        EditText opt1 = M3Inputs.editText(this);
        opt1.setHint("选项一");
        EditText opt2 = M3Inputs.editText(this);
        opt2.setHint("选项二");
        box.addView(M3Inputs.wrap(this, voteTitleInput, "投票标题"));
        box.addView(M3Inputs.wrap(this, opt1, "选项一"));
        box.addView(M3Inputs.wrap(this, opt2, "选项二"));
        new MaterialAlertDialogBuilder(this)
                .setTitle("发起投票")
                .setView(box)
                .setPositiveButton("创建", (d, w) -> {
                    String t = voteTitleInput.getText().toString().trim();
                    List<String> options = new ArrayList<>();
                    options.add(opt1.getText().toString().trim());
                    options.add(opt2.getText().toString().trim());
                    if (t.isEmpty() || options.get(0).isEmpty() || options.get(1).isEmpty()) {
                        M3Feedback.snackbar(this, "投票需要标题和两个选项", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    repo.createVote(t, options, new BiliRepository.Callback<Long>() {
                        @Override
                        public void onSuccess(Long id) {
                            if (isFinishing() || isDestroyed()) return;
                            voteId = id != null ? id : 0;
                            voteTitle = t;
                            voteChip.setText("投票 · " + t);
                            voteChip.setVisibility(View.VISIBLE);
                            refreshPublishState();
                        }

                        @Override
                        public void onError(String message) {
                            if (!isFinishing() && !isDestroyed()) {
                                M3Feedback.snackbar(PublishDynamicActivity.this, message,
                                        Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showMore() {
        new MaterialAlertDialogBuilder(this)
                .setItems(new String[]{"选择话题", "定时发布", "可见范围", "添加图片"},
                        (d, w) -> {
                            if (w == 0) pickTopic();
                            else if (w == 1) pickSchedule();
                            else if (w == 2) pickVisibility();
                            else pickImages();
                        }).show();
    }

    // ---- images (九宫格) ----

    private void pickImages() {
        if (imageUris.size() >= MAX_IMAGES) {
            M3Feedback.snackbar(this, "最多添加 9 张图片", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(intent, REQ_PICK_IMAGES);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_IMAGES || resultCode != RESULT_OK || data == null) return;
        List<Uri> picked = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) picked.add(clip.getItemAt(i).getUri());
        } else if (data.getData() != null) {
            picked.add(data.getData());
        }
        for (Uri uri : picked) {
            if (imageUris.size() >= MAX_IMAGES) break;
            imageUris.add(uri);
        }
        rebuildImageGrid();
        refreshPublishState();
    }

    private void rebuildImageGrid() {
        imageGrid.removeAllViews();
        int cell = (getResources().getDisplayMetrics().widthPixels - dp(32) - dp(16)) / 3;
        for (int i = 0; i < imageUris.size(); i++) {
            final int index = i;
            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setImageURI(imageUris.get(i));
            thumb.setContentDescription("已选图片 " + (i + 1) + "，点击移除");
            thumb.setClickable(true);
            thumb.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                    .setItems(new String[]{"移除这张图片"}, (d, w) -> {
                        imageUris.remove(index);
                        rebuildImageGrid();
                        refreshPublishState();
                    }).show());
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = cell;
            lp.height = cell;
            lp.setMargins(dp(2), dp(2), dp(2), dp(2));
            thumb.setLayoutParams(lp);
            imageGrid.addView(thumb);
        }
        if (imageUris.size() < MAX_IMAGES) {
            ImageView add = new ImageView(this);
            add.setImageResource(R.drawable.ic_line_plus);
            add.setImageTintList(android.content.res.ColorStateList.valueOf(secondary()));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(ContextCompat.getColor(this, R.color.cinema_surface_3));
            bg.setCornerRadius(dp(8));
            add.setBackground(bg);
            add.setPadding(dp(28), dp(28), dp(28), dp(28));
            add.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            add.setContentDescription("添加图片");
            add.setClickable(true);
            add.setOnClickListener(v -> pickImages());
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = cell;
            lp.height = cell;
            lp.setMargins(dp(2), dp(2), dp(2), dp(2));
            add.setLayoutParams(lp);
            imageGrid.addView(add);
        }
    }

    // ---- publish ----

    private void refreshPublishState() {
        boolean hasContent = bodyInput != null
                && (!bodyInput.getText().toString().trim().isEmpty()
                || !imageUris.isEmpty() || voteId > 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(dp(999));
        bg.setColor(hasContent && !publishing
                ? ThemeHelper.brandPink(this)
                : ContextCompat.getColor(this, R.color.cinema_surface_3));
        publishBtn.setBackground(bg);
        publishBtn.setTextColor(hasContent && !publishing
                ? ThemeHelper.contrastOnColor(ThemeHelper.brandPink(this)) : secondary());
    }

    private void publish() {
        if (publishing) return;
        BiliModels.AccountSession session = repo.getSavedSession();
        if (session == null || session.mid <= 0) {
            M3Feedback.snackbar(this, "登录后才能发布动态", Toast.LENGTH_SHORT).show();
            return;
        }
        String body = bodyInput.getText().toString().trim();
        if (body.isEmpty() && imageUris.isEmpty() && voteId <= 0) {
            M3Feedback.snackbar(this, "写点什么或选张图吧", Toast.LENGTH_SHORT).show();
            return;
        }
        publishing = true;
        publishBtn.setText(timerPubTime > 0 ? "定时发布中…" : "发布中…");
        refreshPublishState();
        uploadImagesSequentially(0, new JSONArray(), pics -> {
            String text = topic.isEmpty() ? body : "#" + topic + "# " + body;
            repo.publishDynamic(titleInput.getText().toString().trim(), text, pics.toString(),
                    !commentSwitch.isChecked(), onlyFans, timerPubTime,
                    voteId, voteTitle, atList.toString(),
                    new BiliRepository.Callback<String>() {
                        @Override
                        public void onSuccess(String dynId) {
                            if (isFinishing() || isDestroyed()) return;
                            M3Feedback.snackbar(PublishDynamicActivity.this,
                                    timerPubTime > 0 ? "已定时发布" : "动态发布成功",
                                    Toast.LENGTH_SHORT).show();
                            finish();
                        }

                        @Override
                        public void onError(String message) {
                            publishing = false;
                            publishBtn.setText("发布");
                            refreshPublishState();
                            if (!isFinishing() && !isDestroyed()) {
                                M3Feedback.snackbar(PublishDynamicActivity.this, message,
                                        Toast.LENGTH_LONG).show();
                            }
                        }
                    });
        });
    }

    private interface PicsDone { void onDone(JSONArray pics); }

    /** Reuse the reply-image upload (same upload_bfs endpoint, biz=new_dyn). */
    private void uploadImagesSequentially(int index, JSONArray pics, PicsDone done) {
        if (index >= imageUris.size()) {
            done.onDone(pics);
            return;
        }
        Uri uri = imageUris.get(index);
        byte[] bytes;
        String mime = getContentResolver().getType(uri);
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            Bitmap bmp = BitmapFactory.decodeStream(in);
            if (bmp == null) throw new IllegalStateException("无法读取图片");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, out);
            bytes = out.toByteArray();
            mime = "image/jpeg";
        } catch (Exception e) {
            publishing = false;
            publishBtn.setText("发布");
            refreshPublishState();
            M3Feedback.snackbar(this, "图片读取失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
            return;
        }
        repo.uploadReplyImage(bytes, "dyn_" + index + ".jpg",
                mime != null ? mime : "image/jpeg",
                new BiliRepository.Callback<BiliModels.ReplyPicture>() {
                    @Override
                    public void onSuccess(BiliModels.ReplyPicture pic) {
                        try {
                            pics.put(new JSONObject()
                                    .put("url", pic.url)
                                    .put("width", pic.width)
                                    .put("height", pic.height)
                                    .put("size_kb", pic.sizeKb));
                        } catch (Exception ignored) { }
                        uploadImagesSequentially(index + 1, pics, done);
                    }

                    @Override
                    public void onError(String message) {
                        publishing = false;
                        publishBtn.setText("发布");
                        refreshPublishState();
                        if (!isFinishing() && !isDestroyed()) {
                            M3Feedback.snackbar(PublishDynamicActivity.this,
                                    "图片上传失败：" + message, Toast.LENGTH_LONG).show();
                        }
                    }
                });
    }

    // ---- small view helpers ----

    private void insertAtCursor(String text) {
        int start = Math.max(0, bodyInput.getSelectionStart());
        bodyInput.getText().insert(start, text);
        bodyInput.requestFocus();
    }

    private TextView chip(String text) {
        TextView chip = tv(text, 13.5f, ThemeHelper.brandPink(this), false);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(dp(999));
        bg.setColor(ContextCompat.getColor(this, R.color.cinema_surface_3));
        chip.setBackground(bg);
        chip.setPadding(dp(12), dp(6), dp(12), dp(6));
        chip.setClickable(true);
        return chip;
    }

    private View optionRow(int icon, String label, View trailing, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.addView(IconHelper.iconView(this, icon, secondary(), 22));
        TextView name = tv(label, 15f, primary(), false);
        name.setPadding(dp(14), 0, 0, 0);
        row.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(trailing);
        if (click != null) {
            row.setClickable(true);
            row.setOnClickListener(click);
            ImageView chevron = IconHelper.iconView(this,
                    R.drawable.ic_line_chevron_right, secondary(), 18);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(18), dp(18));
            lp.leftMargin = dp(6);
            chevron.setLayoutParams(lp);
            row.addView(chevron);
        }
        return row;
    }

    private EditText plainInput(String hint, float size, boolean bold) {
        EditText input = M3Inputs.editText(this);
        input.setHint(hint);
        input.setTextSize(size);
        input.setTextColor(primary());
        input.setHintTextColor(secondary());
        input.setBackground(null);
        input.setPadding(0, dp(12), 0, dp(12));
        if (bold) input.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return input;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(ContextCompat.getColor(this, R.color.cinema_surface_3));
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)));
        return v;
    }

    private View dividerWithMargin() {
        View v = divider();
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
        lp.topMargin = dp(14);
        return v;
    }

    private TextView tv(String text, float size, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(size);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return tv;
    }

    private int primary() { return ThemeHelper.textPrimary(this); }
    private int secondary() { return ThemeHelper.textSecondary(this); }
    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private abstract static class SimpleWatcher implements TextWatcher {
        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
        @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
    }

    @Override
    public void finish() {
        super.finish();
        MotionHelper.finishWithSlide(this);
    }
}
