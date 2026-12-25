package top.ruikekj.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 原生图片工具：压缩与格式转换，全本地运行，不走网络。
 */
public class ImageToolView extends ScrollView {

    public interface Picker {
        void pickImages();
    }

    private static class Item {
        Uri uri;
        String name = "图片";
        long origSize;
        int width;
        int height;
        Bitmap thumb;
        byte[] result;
        String resultName;
        String resultMime;
        Uri savedUri;
        boolean keptOriginal;
        boolean synthetic; // 拼图结果，没有原图 uri
        String watermarkApplied; // 结果里已烘焙的水印 "文字|位置"，空串=无水印
        String note = "";
    }

    private final Picker picker;
    private final List<Item> items = new ArrayList<>();
    private int topInset;

    private final boolean dark;
    private final int colorBg;
    private final int colorCard;
    private final int colorText;
    private final int colorMuted;
    private final int colorAccent = 0xFFFF8A3D;

    private boolean processing;
    private String format = "keep"; // keep/jpeg/png/webp
    private int quality = 80;
    private String sizeMode = "orig"; // orig/width/percent
    private LinearLayout root;
    private LinearLayout listBox;
    private TextView summaryView;
    private ProgressBar progress;
    private EditText widthInput;
    private EditText percentInput;
    private EditText targetInput;
    private EditText watermarkInput;
    private ImageView previewImage;
    private TextView previewHint;
    private Bitmap previewBitmap;
    private Item previewItem;
    private Item previewTarget; // 预览盯住的那张（新选图/拼图/处理完成时更新）
    private Bitmap previewBase;
    private Item previewBaseItem;
    private byte[] previewBaseResult;
    private boolean previewBaseFromResult;
    private int listGeneration; // 清空列表后让进行中的拼图作废
    private boolean watermarkOn = true;
    private String toolMode = "compress"; // compress / watermark
    private boolean scrollTopOnBuild;
    private String watermarkPos = "br"; // br/bl/center

    public ImageToolView(android.content.Context context, Picker picker) {
        super(context);
        this.picker = picker;
        dark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        colorBg = dark ? 0xFF121212 : 0xFFF6F6F8;
        colorCard = dark ? 0xFF1E1E22 : Color.WHITE;
        colorText = dark ? 0xFFF2F2F2 : 0xFF1A1A1A;
        colorMuted = dark ? 0xFF9A9AA3 : 0xFF7A7A82;
        setBackgroundColor(colorBg);
        setFillViewport(true);
        build();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    public void setTopInset(int inset) {
        if (inset == topInset) return;
        topInset = inset;
        build();
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(radiusDp));
        bg.setColor(color);
        return bg;
    }

    private void build() {
        String keepWidth = widthInput == null ? ""
                : widthInput.getText().toString();
        String keepPercent = percentInput == null ? ""
                : percentInput.getText().toString();
        String keepTarget = targetInput == null ? ""
                : targetInput.getText().toString();
        String keepWatermark = watermarkInput == null ? "Ruike"
                : watermarkInput.getText().toString();
        int keepScroll = scrollTopOnBuild ? 0 : getScrollY();
        scrollTopOnBuild = false;
        removeAllViews();
        root = new LinearLayout(getContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), topInset + dp(14), dp(18), dp(110));
        addView(root, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(text("图片工具", 22, colorText, true));
        TextView sub = text("全在手机本地处理，不上传",
                13, colorMuted, false);
        sub.setPadding(0, dp(4), 0, dp(14));
        root.addView(sub);

        TextView pick = text("＋ 选择图片（可多选）", 16, Color.WHITE, true);
        pick.setGravity(Gravity.CENTER);
        pick.setBackground(rounded(colorAccent, 16));
        pick.setPadding(0, dp(15), 0, dp(15));
        pick.setOnClickListener(v -> picker.pickImages());
        root.addView(pick);

        // 两个小页面：压缩转换 / 水印拼图
        LinearLayout modeRow = chipRow();
        modeRow.setPadding(0, dp(14), 0, dp(2));
        addChip(modeRow, "压缩转换", "compress".equals(toolMode),
                () -> { toolMode = "compress"; scrollTopOnBuild = true; build(); });
        addChip(modeRow, "水印拼图", "watermark".equals(toolMode),
                () -> { toolMode = "watermark"; scrollTopOnBuild = true; build(); });
        root.addView(modeRow);

        if ("compress".equals(toolMode)) {
        // 输出格式
        root.addView(sectionTitle("输出格式"));
        LinearLayout formatRow = chipRow();
        addChip(formatRow, "保持原格式", "keep".equals(format),
                () -> { format = "keep"; build(); });
        addChip(formatRow, "JPG", "jpeg".equals(format),
                () -> { format = "jpeg"; build(); });
        addChip(formatRow, "PNG", "png".equals(format),
                () -> { format = "png"; build(); });
        addChip(formatRow, "WebP", "webp".equals(format),
                () -> { format = "webp"; build(); });
        root.addView(formatRow);

        // 质量
        LinearLayout qualityHead = new LinearLayout(getContext());
        qualityHead.setOrientation(LinearLayout.HORIZONTAL);
        qualityHead.setPadding(0, dp(16), 0, 0);
        TextView qTitle = text("压缩质量", 15, colorText, true);
        qualityHead.addView(qTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView qValue = text(String.valueOf(quality), 15, colorAccent, true);
        qualityHead.addView(qValue);
        root.addView(qualityHead);
        SeekBar seek = new SeekBar(getContext());
        seek.setMax(95);
        seek.setProgress(quality - 5);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                quality = p + 5;
                qValue.setText(String.valueOf(quality));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        root.addView(seek);

        // 尺寸
        root.addView(sectionTitle("尺寸"));
        LinearLayout sizeRow = chipRow();
        addChip(sizeRow, "原尺寸", "orig".equals(sizeMode),
                () -> { sizeMode = "orig"; build(); });
        addChip(sizeRow, "限制宽度", "width".equals(sizeMode),
                () -> { sizeMode = "width"; build(); });
        addChip(sizeRow, "按百分比", "percent".equals(sizeMode),
                () -> { sizeMode = "percent"; build(); });
        root.addView(sizeRow);
        if ("width".equals(sizeMode)) {
            widthInput = numberInput("最大宽度（像素），如 1280");
            widthInput.setText(keepWidth);
            root.addView(widthInput, inputParams());
        } else if ("percent".equals(sizeMode)) {
            percentInput = numberInput("缩放百分比，如 50");
            percentInput.setText(keepPercent);
            root.addView(percentInput, inputParams());
        }

        root.addView(sectionTitle("目标大小（可选）"));
        targetInput = numberInput("压到多少 KB 以内，如 200；不填则不限制");
        targetInput.setText(keepTarget);
        root.addView(targetInput, inputParams());
        } else {
        root.addView(sectionTitle("水印"));
        LinearLayout wmRow = chipRow();
        addChip(wmRow, "无水印", !watermarkOn,
                () -> { watermarkOn = false; build(); });
        addChip(wmRow, "加水印", watermarkOn,
                () -> { watermarkOn = true; build(); });
        root.addView(wmRow);
        if (watermarkOn) {
            watermarkInput = new EditText(getContext());
            watermarkInput.setHint("水印文字，如 Ruike");
            watermarkInput.setText(keepWatermark);
            watermarkInput.setTextSize(15);
            watermarkInput.setTextColor(colorText);
            watermarkInput.setHintTextColor(colorMuted);
            watermarkInput.setSingleLine(true);
            watermarkInput.setBackground(rounded(colorCard, 14));
            watermarkInput.setPadding(dp(16), dp(12), dp(16), dp(12));
            watermarkInput.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s,
                        int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s,
                        int start, int before, int count) {}
                @Override public void afterTextChanged(Editable e) {
                    refreshPreview();
                }
            });
            root.addView(watermarkInput, inputParams());
            LinearLayout posRow = chipRow();
            posRow.setPadding(0, dp(10), 0, 0);
            addChip(posRow, "右下角", "br".equals(watermarkPos),
                    () -> { watermarkPos = "br"; build(); });
            addChip(posRow, "左下角", "bl".equals(watermarkPos),
                    () -> { watermarkPos = "bl"; build(); });
            addChip(posRow, "居中", "center".equals(watermarkPos),
                    () -> { watermarkPos = "center"; build(); });
            root.addView(posRow);
        }

        root.addView(sectionTitle("拼图（用已选图片）"));
        LinearLayout collageRow = chipRow();
        addChip(collageRow, "纵向长图", false, () -> makeCollage("vertical"));
        addChip(collageRow, "横向长图", false, () -> makeCollage("horizontal"));
        addChip(collageRow, "九宫格", false, () -> makeCollage("grid"));
        root.addView(collageRow);

        root.addView(sectionTitle("预览"));
        previewImage = new ImageView(getContext());
        previewImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewImage.setBackground(rounded(colorCard, 16));
        previewImage.setPadding(dp(8), dp(8), dp(8), dp(8));
        previewImage.setOnClickListener(v -> showLargePreview());
        root.addView(previewImage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(280)));
        previewHint = text("", 13, colorMuted, false);
        previewHint.setPadding(0, dp(8), 0, 0);
        root.addView(previewHint);
        LinearLayout previewActions = new LinearLayout(getContext());
        previewActions.setOrientation(LinearLayout.HORIZONTAL);
        previewActions.setPadding(0, dp(10), 0, 0);
        TextView viewLarge = actionButton("查看大图");
        viewLarge.setOnClickListener(v -> showLargePreview());
        previewActions.addView(viewLarge, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView downloadPreview = actionButton("下载预览图");
        LinearLayout.LayoutParams dplp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dplp.leftMargin = dp(10);
        downloadPreview.setOnClickListener(v -> downloadPreview());
        previewActions.addView(downloadPreview, dplp);
        root.addView(previewActions);
        }

        TextView process = text("compress".equals(toolMode)
                ? "开始处理" : "开始加水印", 16, Color.WHITE, true);
        process.setGravity(Gravity.CENTER);
        process.setBackground(rounded(colorAccent, 16));
        process.setPadding(0, dp(15), 0, dp(15));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        pp.topMargin = dp(18);
        process.setOnClickListener(v -> processAll());
        root.addView(process, pp);

        progress = new ProgressBar(getContext());
        progress.setVisibility(processing ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams prp = new LinearLayout.LayoutParams(dp(40), dp(40));
        prp.gravity = Gravity.CENTER_HORIZONTAL;
        prp.topMargin = dp(14);
        root.addView(progress, prp);

        summaryView = text("", 13, colorMuted, false);
        summaryView.setPadding(0, dp(14), 0, dp(4));
        root.addView(summaryView);

        listBox = new LinearLayout(getContext());
        listBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(listBox);
        renderList();
        refreshPreview();
        post(() -> scrollTo(0, keepScroll));
    }

    private TextView sectionTitle(String s) {
        TextView t = text(s, 15, colorText, true);
        t.setPadding(0, dp(16), 0, dp(8));
        return t;
    }

    private LinearLayout chipRow() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private void addChip(LinearLayout row, String label, boolean selected,
                         Runnable action) {
        TextView chip = text(label, 14,
                selected ? Color.WHITE : colorText, selected);
        chip.setGravity(Gravity.CENTER);
        chip.setBackground(rounded(selected ? colorAccent : colorCard, 999));
        chip.setPadding(dp(6), dp(9), dp(6), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = dp(8);
        chip.setOnClickListener(v -> action.run());
        row.addView(chip, lp);
    }

    private EditText numberInput(String hint) {
        EditText input = new EditText(getContext());
        input.setHint(hint);
        input.setTextSize(15);
        input.setTextColor(colorText);
        input.setHintTextColor(colorMuted);
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setBackground(rounded(colorCard, 14));
        input.setPadding(dp(16), dp(12), dp(16), dp(12));
        return input;
    }

    private LinearLayout.LayoutParams inputParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        return lp;
    }

    public void addImages(List<Uri> uris) {
        new Thread(() -> {
            // 先收进本地列表，回主线程再并入，避免与界面遍历/清空撞车
            List<Item> loaded = new ArrayList<>();
            for (Uri uri : uris) {
                Item item = readItem(uri);
                if (item != null) loaded.add(item);
            }
            post(() -> {
                items.addAll(loaded);
                if (!loaded.isEmpty()) previewTarget = loaded.get(0);
                renderList();
            });
        }).start();
    }

    private Item readItem(Uri uri) {
        try {
            Item item = new Item();
            item.uri = uri;
            try (Cursor cursor = getContext().getContentResolver().query(
                    uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    int sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE);
                    if (nameIdx >= 0) item.name = cursor.getString(nameIdx);
                    if (sizeIdx >= 0) item.origSize = cursor.getLong(sizeIdx);
                }
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = getContext().getContentResolver()
                    .openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, bounds);
            }
            item.width = bounds.outWidth;
            item.height = bounds.outHeight;
            int sample = 1;
            while (Math.max(item.width, item.height) / sample > 256) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            try (InputStream in = getContext().getContentResolver()
                    .openInputStream(uri)) {
                item.thumb = BitmapFactory.decodeStream(in, null, opts);
            }
            if (item.thumb != null) {
                item.thumb = applyExifRotation(uri, item.thumb);
            }
            if (item.origSize <= 0) {
                try (InputStream in = getContext().getContentResolver()
                        .openInputStream(uri)) {
                    long total = 0;
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) total += n;
                    item.origSize = total;
                }
            }
            return item;
        } catch (Exception e) {
            return null;
        }
    }

    private void renderList() {
        if (listBox == null) return;
        // 列表变化后预览跟着变（build 里也会再刷一次，无副作用）
        post(this::refreshPreview);
        listBox.removeAllViews();
        if (items.isEmpty()) {
            TextView empty = text("还没有选择图片。也可以在相册里分享图片到「你睿来啦」直接处理。",
                    13, colorMuted, false);
            empty.setPadding(0, dp(10), 0, 0);
            listBox.addView(empty);
            summaryView.setText("");
            return;
        }
        long origTotal = 0;
        long resultTotal = 0;
        boolean hasResult = false;
        for (Item item : items) {
            origTotal += item.origSize;
            if (item.result != null) {
                resultTotal += item.result.length;
                hasResult = true;
            }
            listBox.addView(itemCard(item));
        }
        String summary = "共 " + items.size() + " 张，原图合计 " + human(origTotal);
        if (hasResult) {
            long saved = origTotal - resultTotal;
            summary += "，处理后 " + human(resultTotal)
                    + (saved > 0 ? "，省了 " + human(saved) : "");
        }
        summaryView.setText(summary);

        if (hasResult) {
            LinearLayout actions = new LinearLayout(getContext());
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setPadding(0, dp(12), 0, 0);
            TextView saveAll = actionButton("全部保存到相册");
            saveAll.setOnClickListener(v -> saveAll());
            actions.addView(saveAll, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView shareAll = actionButton("全部分享");
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            slp.leftMargin = dp(10);
            shareAll.setOnClickListener(v -> shareAll());
            actions.addView(shareAll, slp);
            listBox.addView(actions);
        }
        TextView clear = text("清空列表", 14, colorMuted, false);
        clear.setGravity(Gravity.CENTER);
        clear.setPadding(0, dp(16), 0, dp(6));
        clear.setOnClickListener(v -> {
            items.clear();
            previewTarget = null;
            previewBase = null;
            previewBaseItem = null;
            listGeneration++;
            renderList();
        });
        listBox.addView(clear);
    }

    private TextView actionButton(String label) {
        TextView button = text(label, 15, colorAccent, true);
        button.setGravity(Gravity.CENTER);
        button.setBackground(rounded(colorCard, 14));
        button.setPadding(0, dp(13), 0, dp(13));
        return button;
    }

    private View itemCard(Item item) {
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackground(rounded(colorCard, 16));
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        card.setLayoutParams(lp);

        ImageView thumb = new ImageView(getContext());
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (item.thumb != null) thumb.setImageBitmap(item.thumb);
        thumb.setOnClickListener(v -> showItemLarge(item));
        card.addView(thumb, new LinearLayout.LayoutParams(dp(56), dp(56)));

        LinearLayout info = new LinearLayout(getContext());
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(12), 0, 0, 0);
        TextView name = text(item.name, 14, colorText, true);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(name);
        String meta = item.width + "×" + item.height + " · " + human(item.origSize);
        if (item.result != null) {
            meta += " → " + human(item.result.length);
            if (item.keptOriginal) meta += "（保留原图）";
        }
        if (!item.note.isEmpty()) meta += "\n" + item.note;
        info.addView(text(meta, 12, colorMuted, false));
        {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(8), 0, 0);
            if (item.result != null) {
            TextView save = text("保存", 14, colorAccent, true);
            save.setPadding(0, 0, dp(22), 0);
            save.setOnClickListener(v -> {
                Uri uri = saveItem(item);
                Toast.makeText(getContext(),
                        uri != null ? "已保存到相册" : "保存失败",
                        Toast.LENGTH_SHORT).show();
            });
            row.addView(save);
            TextView share = text("分享", 14, colorAccent, true);
            share.setPadding(0, 0, dp(22), 0);
            share.setOnClickListener(v -> shareItem(item));
            row.addView(share);
            }
            TextView remove = text("移除", 14, colorMuted, false);
            remove.setOnClickListener(v -> {
                items.remove(item);
                if (previewTarget == item) previewTarget = null;
                renderList();
            });
            row.addView(remove);
            info.addView(row);
        }
        card.addView(info, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return card;
    }

    private Item pickPreviewItem() {
        if (previewTarget != null && items.contains(previewTarget)) {
            return previewTarget;
        }
        for (Item item : items) {
            if (!item.synthetic) return item;
        }
        return items.isEmpty() ? null : items.get(0);
    }

    private String currentWatermarkText() {
        if (!watermarkOn || watermarkInput == null) return "";
        return watermarkInput.getText().toString().trim();
    }

    private String currentWatermarkKey() {
        String text = currentWatermarkText();
        return text.isEmpty() ? "" : text + "|" + watermarkPos;
    }

    // 处理完又改了水印设置：列表里的结果已过期，预览/下载按新设置走
    private boolean previewStale(Item item) {
        return item.result != null && !item.synthetic
                && item.watermarkApplied != null
                && !item.watermarkApplied.equals(currentWatermarkKey());
    }

    private Bitmap decodeBytesSampled(byte[] data, int maxLong) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / sample > maxLong) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
    }

    private Bitmap decodeUriSampled(Item item, int maxLong) {
        try {
            int sample = 1;
            while (Math.max(item.width, item.height) / sample > maxLong) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap bitmap;
            try (InputStream in = getContext().getContentResolver()
                    .openInputStream(item.uri)) {
                bitmap = BitmapFactory.decodeStream(in, null, opts);
            }
            if (bitmap != null) bitmap = applyExifRotation(item.uri, bitmap);
            return bitmap;
        } catch (Exception e) {
            return null;
        }
    }

    private void refreshPreview() {
        if (previewImage == null || !"watermark".equals(toolMode)) return;
        previewItem = pickPreviewItem();
        if (previewItem == null) {
            previewBitmap = null;
            previewBase = null;
            previewBaseItem = null;
            previewImage.setImageBitmap(null);
            previewHint.setText("先选择图片，这里会实时预览水印效果；拼图完成后预览拼图结果。");
            return;
        }
        boolean stale = previewStale(previewItem);
        boolean useResult = previewItem.result != null && !stale;
        Bitmap base;
        if (previewBase != null && previewBaseItem == previewItem
                && previewBaseFromResult == useResult
                && (!useResult || previewBaseResult == previewItem.result)) {
            base = previewBase;
        } else if (useResult) {
            // 按长边约 1024 解码，水印比例和成品一致，大图也不糊
            base = decodeBytesSampled(previewItem.result, 1024);
            if (base == null) base = previewItem.thumb;
            previewBase = base;
            previewBaseItem = previewItem;
            previewBaseResult = previewItem.result;
            previewBaseFromResult = true;
        } else {
            base = previewItem.uri != null
                    ? decodeUriSampled(previewItem, 1024) : null;
            if (base == null) base = previewItem.thumb;
            previewBase = base;
            previewBaseItem = previewItem;
            previewBaseResult = null;
            previewBaseFromResult = false;
        }
        if (base == null) {
            previewHint.setText("这张图预览不了，换一张试试。");
            return;
        }
        String wmText = currentWatermarkText();
        previewBitmap = !useResult && !wmText.isEmpty()
                ? drawWatermark(base, wmText, watermarkPos)
                : base;
        previewImage.setImageBitmap(previewBitmap);
        previewHint.setText(previewItem.synthetic
                ? "拼图结果预览，点图看大图，可直接下载；改水印设置需重新拼图。"
                : stale
                        ? "水印设置已改，预览是新效果；点「下载预览图」按新设置生成，点「开始加水印」更新列表结果。"
                        : previewItem.result != null
                                ? "处理结果预览，点图看大图，可直接下载。"
                                : "水印效果预览，改文字或位置实时变化，点图看大图。");
    }

    private void showLargePreview() {
        if (previewBitmap == null) {
            Toast.makeText(getContext(), "先选择图片", Toast.LENGTH_SHORT).show();
            return;
        }
        showBitmapDialog(previewBitmap, previewItem);
    }

    private void showItemLarge(Item item) {
        new Thread(() -> {
            Bitmap bitmap = null;
            if (item.result != null) {
                bitmap = decodeBytesSampled(item.result, 2048);
            }
            if (bitmap == null && item.uri != null) {
                bitmap = decodeUriSampled(item, 2048);
            }
            if (bitmap == null) bitmap = item.thumb;
            Bitmap shown = bitmap;
            post(() -> {
                if (shown == null) {
                    Toast.makeText(getContext(), "这张图预览不了",
                            Toast.LENGTH_SHORT).show();
                } else {
                    showBitmapDialog(shown, item);
                }
            });
        }).start();
    }

    private void showBitmapDialog(Bitmap bitmap, Item item) {
        Dialog dialog = new Dialog(getContext());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(getContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(0xFF000000);
        panel.setPadding(dp(12), dp(12), dp(12), dp(16));
        ImageView image = new ImageView(getContext());
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImageBitmap(bitmap);
        panel.addView(image, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(12), 0, 0);
        if (item != null && item.result != null) {
            TextView save = text("下载到相册", 15, Color.WHITE, true);
            save.setGravity(Gravity.CENTER);
            save.setBackground(rounded(colorAccent, 14));
            save.setPadding(0, dp(13), 0, dp(13));
            save.setOnClickListener(v -> {
                Uri uri = saveItem(item);
                Toast.makeText(getContext(),
                        uri != null ? "已保存到相册" : "保存失败",
                        Toast.LENGTH_SHORT).show();
            });
            row.addView(save, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        TextView close = text("关闭", 15, Color.WHITE, true);
        close.setGravity(Gravity.CENTER);
        close.setBackground(rounded(0xFF2A2A2E, 14));
        close.setPadding(0, dp(13), 0, dp(13));
        close.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (row.getChildCount() > 0) clp.leftMargin = dp(10);
        row.addView(close, clp);
        panel.addView(row);
        dialog.setContentView(panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        }
        dialog.show();
    }

    private void downloadPreview() {
        if (processing) {
            Toast.makeText(getContext(), "正在处理，等一下再下载",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        Item item = previewItem;
        if (item == null) {
            Toast.makeText(getContext(), "先选择图片", Toast.LENGTH_SHORT).show();
            return;
        }
        if (item.result != null && !previewStale(item)) {
            Uri uri = saveItem(item);
            Toast.makeText(getContext(),
                    uri != null ? "已保存到相册" : "保存失败",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        // 还没处理：按当前水印设置生成一张保存到相册
        String wm = currentWatermarkText();
        String pos = watermarkPos;
        Toast.makeText(getContext(), "正在生成预览图…",
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                Bitmap bitmap = decodeFull(item, 0, 100);
                if (bitmap == null) throw new Exception("decode");
                bitmap = applyExifRotation(item.uri, bitmap);
                if (!wm.isEmpty()) bitmap = drawWatermark(bitmap, wm, pos);
                Item out = new Item();
                out.synthetic = true;
                String base = item.name.replaceAll("\\.[^.]+$", "");
                out.name = base + (wm.isEmpty() ? "_预览.jpg" : "_水印.jpg");
                out.watermarkApplied = wm.isEmpty() ? "" : wm + "|" + pos;
                out.resultName = out.name;
                out.resultMime = "image/jpeg";
                out.result = encode(bitmap, "jpeg", 92, 0);
                post(() -> {
                    Uri uri = saveItem(out);
                    Toast.makeText(getContext(),
                            uri != null ? "已保存到相册" : "保存失败",
                            Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                post(() -> Toast.makeText(getContext(),
                        "生成失败，换一张图试试", Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) {
            return String.format(Locale.CHINA, "%.1f KB", bytes / 1024f);
        }
        return String.format(Locale.CHINA, "%.2f MB", bytes / 1024f / 1024f);
    }

    private int parseInt(EditText input, int fallback) {
        if (input == null) return fallback;
        try {
            return Integer.parseInt(input.getText().toString().trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private void processAll() {
        if (processing) return; // 防连点重入
        if (items.isEmpty()) {
            Toast.makeText(getContext(), "先选择图片", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean compressMode = "compress".equals(toolMode);
        int maxWidth = compressMode && "width".equals(sizeMode)
                ? parseInt(widthInput, 0) : 0;
        int percent = compressMode && "percent".equals(sizeMode)
                ? parseInt(percentInput, 100) : 100;
        int targetKb = compressMode ? parseInt(targetInput, 0) : 0;
        // 整批用同一份设置快照，处理中途改格式/质量不影响这一批
        String formatSnapshot = compressMode ? format : "keep";
        int qualitySnapshot = compressMode ? quality : 92;
        String watermarkSnapshot = !compressMode && watermarkOn
                && watermarkInput != null
                ? watermarkInput.getText().toString().trim() : "";
        String watermarkPosSnapshot = watermarkPos;
        processing = true;
        progress.setVisibility(View.VISIBLE);
        java.util.List<Item> snapshot = new ArrayList<>(items);
        new Thread(() -> {
            for (Item item : snapshot) {
                processItem(item, maxWidth, percent, targetKb,
                        formatSnapshot, qualitySnapshot,
                        watermarkSnapshot, watermarkPosSnapshot);
            }
            post(() -> {
                processing = false;
                progress.setVisibility(View.GONE);
                if (!compressMode) {
                    for (Item item : snapshot) {
                        if (!item.synthetic && items.contains(item)) {
                            previewTarget = item;
                            break;
                        }
                    }
                }
                renderList();
            });
        }).start();
    }

    private void processItem(Item item, int maxWidth, int percent, int targetKb,
                             String format, int quality,
                             String watermark, String watermarkPos) {
        if (item.synthetic) return; // 拼图结果不重复处理
        boolean hasWatermark = watermark != null && !watermark.isEmpty();
        item.note = "";
        item.keptOriginal = false;
        item.savedUri = null;
        item.watermarkApplied = hasWatermark
                ? watermark + "|" + watermarkPos : "";
        try {
            String mime = getContext().getContentResolver().getType(item.uri);
            String outFormat = format;
            if ("keep".equals(outFormat)) {
                if ("image/png".equals(mime)) outFormat = "png";
                else if ("image/webp".equals(mime)) outFormat = "webp";
                else outFormat = "jpeg";
            }
            // 原图已在目标内且不改格式尺寸：直接保留
            boolean noResize = maxWidth <= 0 && percent >= 100;
            if ("image/gif".equals(mime) && "keep".equals(format) && noResize && !hasWatermark) {
                item.result = readAll(item.uri);
                item.keptOriginal = true;
                item.resultMime = "image/gif";
                item.resultName = item.name;
                item.note = "GIF 保留原图（动画不丢失）";
                return;
            }
            if (targetKb > 0 && item.origSize <= targetKb * 1024L
                    && "keep".equals(format) && noResize && !hasWatermark) {
                item.result = readAll(item.uri);
                item.keptOriginal = true;
                setResultMeta(item, outFormat);
                return;
            }
            Bitmap bitmap = decodeFull(item, maxWidth, percent);
            if (bitmap == null) {
                item.note = "这张图系统无法解码（可能是 HEIC/AVIF），已跳过";
                item.result = null;
                return;
            }
            bitmap = applyExifRotation(item.uri, bitmap);
            int targetW = bitmap.getWidth();
            int targetH = bitmap.getHeight();
            if (maxWidth > 0 && targetW > maxWidth) {
                targetH = Math.max(1, targetH * maxWidth / targetW);
                targetW = maxWidth;
            }
            if (percent < 100 && percent > 0) {
                targetW = Math.max(1, targetW * percent / 100);
                targetH = Math.max(1, targetH * percent / 100);
            }
            if (targetW != bitmap.getWidth() || targetH != bitmap.getHeight()) {
                bitmap = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true);
            }
            if ("jpeg".equals(outFormat) && bitmap.hasAlpha()) {
                Bitmap flat = Bitmap.createBitmap(bitmap.getWidth(),
                        bitmap.getHeight(), Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(flat);
                canvas.drawColor(Color.WHITE);
                canvas.drawBitmap(bitmap, 0, 0, null);
                bitmap = flat;
            }
            if (hasWatermark) {
                bitmap = drawWatermark(bitmap, watermark, watermarkPos);
            }
            byte[] encoded = encode(bitmap, outFormat, quality, targetKb);
            if (targetKb > 0 && encoded.length > targetKb * 1024L) {
                item.note = "png".equals(outFormat)
                        ? "PNG 是无损格式，压不到目标大小，可改选 JPG/WebP"
                        : "已压到最小，仍超过目标大小，可再缩小尺寸";
            }
            if (encoded == null) {
                item.note = "编码失败，已跳过";
                item.result = null;
                return;
            }
            if (encoded.length >= item.origSize && "keep".equals(format)
                    && noResize && targetKb <= 0 && !hasWatermark) {
                item.result = readAll(item.uri);
                item.keptOriginal = true;
                item.note = "压缩后反而更大，已保留原图";
            } else {
                item.result = encoded;
            }
            setResultMeta(item, outFormat);
        } catch (OutOfMemoryError e) {
            item.note = "图片太大，内存不足，已跳过";
            item.result = null;
        } catch (Exception e) {
            item.note = "处理失败，已跳过";
            item.result = null;
        }
    }

    private Bitmap drawWatermark(Bitmap src, String text, String pos) {
        Bitmap out = src.copy(Bitmap.Config.ARGB_8888, true);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float size = Math.max(12f, out.getWidth() * 0.04f);
        paint.setTextSize(size);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setColor(Color.WHITE);
        paint.setAlpha(215);
        paint.setShadowLayer(size * 0.12f, 0, size * 0.05f,
                Color.argb(160, 0, 0, 0));
        float tw = paint.measureText(text);
        if (tw > out.getWidth() * 0.92f) {
            // 长水印文字缩小到放得下，不被裁掉
            size *= out.getWidth() * 0.92f / tw;
            paint.setTextSize(size);
            paint.setShadowLayer(size * 0.12f, 0, size * 0.05f,
                    Color.argb(160, 0, 0, 0));
            tw = paint.measureText(text);
        }
        float pad = size * 0.7f;
        float x;
        float y;
        if ("center".equals(pos)) {
            x = (out.getWidth() - tw) / 2f;
            y = out.getHeight() / 2f + size / 3f;
        } else if ("bl".equals(pos)) {
            x = pad;
            y = out.getHeight() - pad;
        } else {
            x = out.getWidth() - tw - pad;
            y = out.getHeight() - pad;
        }
        canvas.drawText(text, x, y, paint);
        return out;
    }

    private void makeCollage(String mode) {
        if (processing) return;
        java.util.List<Item> snapshot = new ArrayList<>();
        for (Item item : items) if (!item.synthetic) snapshot.add(item);
        if (snapshot.size() < 2) {
            Toast.makeText(getContext(), "拼图至少选 2 张图片",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        String wmSnapshot = watermarkOn && watermarkInput != null
                ? watermarkInput.getText().toString().trim() : "";
        String posSnapshot = watermarkPos;
        int generation = listGeneration;
        processing = true;
        progress.setVisibility(View.VISIBLE);
        new Thread(() -> {
            Item collage = null;
            String error = null;
            try {
                collage = buildCollage(snapshot, mode, wmSnapshot, posSnapshot);
            } catch (OutOfMemoryError e) {
                error = "图片太多太大，拼图内存不足";
            } catch (Exception e) {
                error = "拼图失败，换几张图试试";
            }
            Item result = collage;
            String err = error;
            post(() -> {
                processing = false;
                progress.setVisibility(View.GONE);
                if (result != null && generation == listGeneration) {
                    items.add(0, result);
                    previewTarget = result;
                    renderList();
                    Toast.makeText(getContext(),
                            "拼图完成，在列表最上面，可保存或分享",
                            Toast.LENGTH_SHORT).show();
                } else if (result != null) {
                    Toast.makeText(getContext(),
                            "列表已清空，拼图未加入",
                            Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(getContext(),
                            err == null ? "拼图失败" : err,
                            Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    private Item buildCollage(java.util.List<Item> src, String mode,
                              String wm, String pos) throws Exception {
        java.util.List<Bitmap> bitmaps = new ArrayList<>();
        long origTotal = 0;
        for (Item item : src) {
            Bitmap b = decodeFull(item, 1600, 100);
            if (b == null) continue;
            b = applyExifRotation(item.uri, b);
            // 单张先压到长边 1600，防拼图画布爆内存
            int longest = Math.max(b.getWidth(), b.getHeight());
            if (longest > 1600) {
                float scale = 1600f / longest;
                b = Bitmap.createScaledBitmap(b,
                        Math.max(1, Math.round(b.getWidth() * scale)),
                        Math.max(1, Math.round(b.getHeight() * scale)), true);
            }
            bitmaps.add(b);
            origTotal += item.origSize;
        }
        if (bitmaps.size() < 2) return null;
        int gap = 8;
        Bitmap canvasBitmap;
        Canvas canvas;
        if ("grid".equals(mode)) {
            int cols = bitmaps.size() <= 4 ? 2 : 3;
            int rows = (bitmaps.size() + cols - 1) / cols;
            int cell = 540;
            canvasBitmap = Bitmap.createBitmap(
                    cols * cell + gap * (cols + 1),
                    rows * cell + gap * (rows + 1),
                    Bitmap.Config.ARGB_8888);
            canvas = new Canvas(canvasBitmap);
            canvas.drawColor(Color.WHITE);
            for (int i = 0; i < bitmaps.size(); i++) {
                Bitmap b = bitmaps.get(i);
                float scale = Math.max((float) cell / b.getWidth(),
                        (float) cell / b.getHeight());
                int w = Math.round(b.getWidth() * scale);
                int h = Math.round(b.getHeight() * scale);
                Bitmap scaled = Bitmap.createScaledBitmap(b, w, h, true);
                int x = gap + (i % cols) * (cell + gap) - (w - cell) / 2;
                int y = gap + (i / cols) * (cell + gap) - (h - cell) / 2;
                canvas.save();
                canvas.clipRect(gap + (i % cols) * (cell + gap),
                        gap + (i / cols) * (cell + gap),
                        gap + (i % cols) * (cell + gap) + cell,
                        gap + (i / cols) * (cell + gap) + cell);
                canvas.drawBitmap(scaled, x, y, null);
                canvas.restore();
            }
        } else if ("horizontal".equals(mode)) {
            int targetH = 1080;
            int totalW = gap;
            java.util.List<Bitmap> scaledList = new ArrayList<>();
            for (Bitmap b : bitmaps) {
                int w = Math.max(1, b.getWidth() * targetH / b.getHeight());
                scaledList.add(Bitmap.createScaledBitmap(b, w, targetH, true));
                totalW += w + gap;
            }
            if (totalW > 12000) throw new Exception("too wide");
            canvasBitmap = Bitmap.createBitmap(totalW, targetH + gap * 2,
                    Bitmap.Config.ARGB_8888);
            canvas = new Canvas(canvasBitmap);
            canvas.drawColor(Color.WHITE);
            int x = gap;
            for (Bitmap b : scaledList) {
                canvas.drawBitmap(b, x, gap, null);
                x += b.getWidth() + gap;
            }
        } else {
            int targetW = 1080;
            int totalH = gap;
            java.util.List<Bitmap> scaledList = new ArrayList<>();
            for (Bitmap b : bitmaps) {
                int h = Math.max(1, b.getHeight() * targetW / b.getWidth());
                scaledList.add(Bitmap.createScaledBitmap(b, targetW, h, true));
                totalH += h + gap;
            }
            if (totalH > 16000) throw new Exception("too tall");
            canvasBitmap = Bitmap.createBitmap(targetW + gap * 2, totalH,
                    Bitmap.Config.ARGB_8888);
            canvas = new Canvas(canvasBitmap);
            canvas.drawColor(Color.WHITE);
            int y = gap;
            for (Bitmap b : scaledList) {
                canvas.drawBitmap(b, gap, y, null);
                y += b.getHeight() + gap;
            }
        }
        if (wm != null && !wm.isEmpty()) {
            canvasBitmap = drawWatermark(canvasBitmap, wm, pos);
        }
        Item item = new Item();
        item.synthetic = true;
        item.name = "拼图_" + bitmaps.size() + "张.jpg";
        item.resultName = item.name;
        item.resultMime = "image/jpeg";
        item.width = canvasBitmap.getWidth();
        item.height = canvasBitmap.getHeight();
        item.origSize = origTotal;
        item.watermarkApplied = wm == null || wm.isEmpty()
                ? "" : wm + "|" + pos;
        item.result = encode(canvasBitmap, "jpeg", 92, 0);
        item.note = "拼图结果 " + item.width + "×" + item.height;
        int sample = 1;
        while (Math.max(item.width, item.height) / sample > 256) sample *= 2;
        item.thumb = Bitmap.createScaledBitmap(canvasBitmap,
                Math.max(1, item.width / sample),
                Math.max(1, item.height / sample), true);
        return item;
    }

    private void setResultMeta(Item item, String outFormat) {
        String ext = "jpeg".equals(outFormat) ? "jpg" : outFormat;
        item.resultMime = "image/" + outFormat;
        String base = item.name.replaceAll("\\.[^.]+$", "");
        item.resultName = base + "_压缩." + ext;
    }

    private Bitmap decodeFull(Item item, int maxWidth, int percent) throws Exception {
        int limit = 4096;
        if (maxWidth > 0) limit = Math.max(limit, maxWidth * 2);
        if (percent > 0 && percent < 100) {
            // 百分比要按原图算，采样不能先把图缩过头
            int need = Math.max(item.width, item.height) * percent / 100;
            limit = Math.max(limit, need * 2);
        }
        int sample = 1;
        while (Math.max(item.width, item.height) / sample > limit) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        try (InputStream in = getContext().getContentResolver()
                .openInputStream(item.uri)) {
            return BitmapFactory.decodeStream(in, null, opts);
        }
    }

    private Bitmap applyExifRotation(Uri uri, Bitmap bitmap) {
        try (InputStream in = getContext().getContentResolver()
                .openInputStream(uri)) {
            ExifInterface exif = new ExifInterface(in);
            int orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
            Matrix matrix = new Matrix();
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    matrix.postRotate(90); break;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    matrix.postRotate(180); break;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    matrix.postRotate(270); break;
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                    matrix.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                    matrix.postScale(1, -1); break;
                default:
                    return bitmap;
            }
            return Bitmap.createBitmap(bitmap, 0, 0,
                    bitmap.getWidth(), bitmap.getHeight(), matrix, true);
        } catch (Exception e) {
            return bitmap;
        }
    }

    private byte[] encode(Bitmap bitmap, String outFormat, int q, int targetKb) {
        Bitmap.CompressFormat compressFormat;
        if ("png".equals(outFormat)) compressFormat = Bitmap.CompressFormat.PNG;
        else if ("webp".equals(outFormat)) {
            compressFormat = Build.VERSION.SDK_INT >= 30
                    ? Bitmap.CompressFormat.WEBP_LOSSY
                    : Bitmap.CompressFormat.WEBP;
        } else compressFormat = Bitmap.CompressFormat.JPEG;
        byte[] result = compress(bitmap, compressFormat, q);
        if (targetKb > 0 && !"png".equals(outFormat)) {
            int low = 5;
            int high = q;
            byte[] best = result;
            byte[] smallest = result;
            while (low <= high) {
                int mid = (low + high) / 2;
                byte[] attempt = compress(bitmap, compressFormat, mid);
                if (attempt.length < smallest.length) smallest = attempt;
                if (attempt.length <= targetKb * 1024L) {
                    best = attempt;
                    low = mid + 1;
                } else {
                    high = mid - 1;
                }
            }
            // 达标用达标里质量最高的；压不到目标就返回最小的那张
            result = best.length <= targetKb * 1024L ? best : smallest;
        }
        return result;
    }

    private byte[] compress(Bitmap bitmap,
                            Bitmap.CompressFormat format, int q) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(format, q, out);
        return out.toByteArray();
    }

    private byte[] readAll(Uri uri) throws Exception {
        try (InputStream in = getContext().getContentResolver()
                .openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private Uri saveItem(Item item) {
        if (item.result == null) return null;
        if (item.savedUri != null) return item.savedUri;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, item.resultName);
                values.put(MediaStore.Images.Media.MIME_TYPE, item.resultMime);
                values.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/你睿来啦");
                Uri uri = getContext().getContentResolver().insert(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (uri == null) return null;
                try (OutputStream out = getContext().getContentResolver()
                        .openOutputStream(uri)) {
                    out.write(item.result);
                }
                item.savedUri = uri;
                return uri;
            }
            Activity activity = (Activity) getContext();
            if (activity.checkSelfPermission(
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(new String[]{
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 2001);
                Toast.makeText(getContext(), "请先允许存储权限，再点一次保存",
                        Toast.LENGTH_LONG).show();
                return null;
            }
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_PICTURES), "你睿来啦");
            if (!dir.exists()) dir.mkdirs();
            File file = new File(dir, item.resultName);
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(item.result);
            }
            MediaScannerConnection.scanFile(getContext(),
                    new String[]{file.getAbsolutePath()},
                    new String[]{item.resultMime}, null);
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DATA, file.getAbsolutePath());
            values.put(MediaStore.Images.Media.MIME_TYPE, item.resultMime);
            Uri uri = getContext().getContentResolver().insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            item.savedUri = uri != null ? uri : Uri.fromFile(file);
            return item.savedUri;
        } catch (Exception e) {
            return null;
        }
    }

    private void saveAll() {
        if (Build.VERSION.SDK_INT < 29) {
            Activity activity = (Activity) getContext();
            if (activity.checkSelfPermission(
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(new String[]{
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 2001);
                Toast.makeText(getContext(), "请先允许存储权限，再点一次保存",
                        Toast.LENGTH_LONG).show();
                return;
            }
        }
        java.util.List<Item> snapshot = new ArrayList<>(items);
        new Thread(() -> {
            int ok = 0;
            for (Item item : snapshot) {
                if (item.result != null && saveItem(item) != null) ok++;
            }
            int count = ok;
            post(() -> Toast.makeText(getContext(),
                    "已保存 " + count + " 张到相册", Toast.LENGTH_SHORT).show());
        }).start();
    }

    private void shareItem(Item item) {
        Uri uri = saveItem(item);
        if (uri == null) {
            Toast.makeText(getContext(), "分享失败", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(item.resultMime);
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        getContext().startActivity(Intent.createChooser(intent, "分享图片"));
    }

    private void shareAll() {
        ArrayList<Uri> uris = new ArrayList<>();
        for (Item item : items) {
            if (item.result == null) continue;
            Uri uri = saveItem(item);
            if (uri != null) uris.add(uri);
        }
        if (uris.isEmpty()) return;
        Intent intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
        intent.setType("image/*");
        intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        getContext().startActivity(Intent.createChooser(intent, "分享图片"));
    }
}
