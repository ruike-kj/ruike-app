package top.ruikekj.app;

import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 原生导航视图：数据走 iLinks 公开接口实时拉取，
 * 分类标签 + 图标宫格 + 搜索，点开在视图内网页浏览。
 */
public class NavView extends FrameLayout {

    private static final String API_URL =
            "https://xydh.fun/api/v1/allsiteandlinks/bjbjbj";

    private static class Link {
        String name;
        String url;
        String info;
    }

    private static class Folder {
        String name;
        final List<Link> links = new ArrayList<>();
    }

    private final List<Folder> folders = new ArrayList<>();
    private int selectedFolder = -1; // -1 = 全部
    private String filter = "";
    private int topInset;

    private final boolean dark;
    private final int colorBg;
    private final int colorCard;
    private final int colorText;
    private final int colorMuted;
    private final int colorAccent = 0xFFFF8A3D;

    private LinearLayout chipRow;
    private LinearLayout gridBox;
    private ProgressBar progress;
    private WebView webView;
    private LinearLayout webPage;
    private TextView webTitle;

    public NavView(android.content.Context context) {
        super(context);
        dark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        colorBg = dark ? 0xFF121212 : 0xFFF6F6F8;
        colorCard = dark ? 0xFF1E1E22 : Color.WHITE;
        colorText = dark ? 0xFFF2F2F2 : 0xFF1A1A1A;
        colorMuted = dark ? 0xFF9A9AA3 : 0xFF7A7A82;
        setBackgroundColor(colorBg);
        buildList();
        String cached = getContext()
                .getSharedPreferences("nav_native", android.content.Context.MODE_PRIVATE)
                .getString("data", null);
        if (cached != null) parseAndRender(cached);
        loadData(cached == null);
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
        if (inset == topInset) return; // 键盘弹出也会触发 insets，重建会丢焦点关键盘
        topInset = inset;
        if (webPage == null || webPage.getVisibility() != View.VISIBLE) {
            buildList();
            renderChips();
            renderGrid();
        }
    }

    public void refresh() {
        loadData(false);
    }

    private void hideKeyboard() {
        View focused = findFocus();
        if (focused != null) focused.clearFocus();
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getContext()
                        .getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if (imm != null && getWindowToken() != null) {
            imm.hideSoftInputFromWindow(getWindowToken(), 0);
        }
    }

    /** 清空搜索与分类，回到全部书签首页。 */
    public void clearSearch() {
        hideKeyboard();
        if (filter.isEmpty() && selectedFolder == -1
                && (webPage == null || webPage.getVisibility() != View.VISIBLE)) {
            return;
        }
        filter = "";
        selectedFolder = -1;
        buildList();
        renderChips();
        renderGrid();
    }

    public void goHome() {
        hideKeyboard();
        if (webPage != null && webPage.getVisibility() == View.VISIBLE) {
            closeWeb();
        }
        selectedFolder = -1;
        filter = "";
        buildList();
        renderChips();
        renderGrid();
        loadData(false);
    }

    public void scrollTop() {
        // 列表重建即回顶部
        if (webPage == null || webPage.getVisibility() != View.VISIBLE) {
            buildList();
            renderChips();
            renderGrid();
        } else if (webView != null) {
            webView.scrollTo(0, 0);
        }
    }

    public boolean handleBack() {
        if (webPage != null && webPage.getVisibility() == View.VISIBLE) {
            if (webView != null && webView.canGoBack()) {
                webView.goBack();
            } else {
                closeWeb();
            }
            return true;
        }
        return false;
    }

    public String currentTitle() {
        if (webPage != null && webPage.getVisibility() == View.VISIBLE
                && webView != null && webView.getTitle() != null) {
            return webView.getTitle();
        }
        return "导航";
    }

    public String currentUrl() {
        if (webPage != null && webPage.getVisibility() == View.VISIBLE
                && webView != null && webView.getUrl() != null) {
            return webView.getUrl();
        }
        return "https://links.ruikekj.top/";
    }

    private void buildList() {
        removeAllViews();
        webPage = null;
        webView = null;

        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, topInset, 0, 0);

        LinearLayout bar = new LinearLayout(getContext());
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(22), dp(14), dp(22), dp(6));
        TextView title = text("导航", 22, colorText, true);
        bar.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView refresh = text("刷新", 15, colorAccent, false);
        refresh.setPadding(dp(10), dp(6), dp(2), dp(6));
        refresh.setOnClickListener(v -> loadData(true));
        bar.addView(refresh);
        column.addView(bar);

        EditText search = new EditText(getContext());
        search.setHint("搜索书签");
        search.setTextSize(15);
        search.setTextColor(colorText);
        search.setHintTextColor(colorMuted);
        search.setSingleLine(true);
        search.setFocusable(true);
        search.setFocusableInTouchMode(true);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setOnClickListener(v -> {
            search.requestFocus();
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getContext()
                            .getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(search,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        });
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setCornerRadius(dp(999));
        searchBg.setColor(colorCard);
        search.setBackground(searchBg);
        search.setPadding(dp(18), dp(11), dp(18), dp(11));
        if (!filter.isEmpty()) search.setText(filter);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                filter = s.toString().trim();
                renderGrid();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(dp(16), dp(6), dp(16), dp(10));
        column.addView(search, slp);

        HorizontalScrollView chipScroll = new HorizontalScrollView(getContext());
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipRow = new LinearLayout(getContext());
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(dp(16), dp(2), dp(16), dp(10));
        chipScroll.addView(chipRow);
        column.addView(chipScroll);

        ScrollView scroll = new ScrollView(getContext());
        gridBox = new LinearLayout(getContext());
        gridBox.setOrientation(LinearLayout.VERTICAL);
        gridBox.setPadding(dp(12), dp(2), dp(12), dp(110));
        scroll.addView(gridBox);
        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        addView(column);

        progress = new ProgressBar(getContext());
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(dp(44), dp(44));
        pp.gravity = Gravity.CENTER;
        addView(progress, pp);
        progress.setVisibility(folders.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void renderChips() {
        if (chipRow == null) return;
        chipRow.removeAllViews();
        addChip("全部", -1);
        for (int i = 0; i < folders.size(); i++) {
            if (!folders.get(i).links.isEmpty()) {
                addChip(folders.get(i).name, i);
            }
        }
    }

    private void addChip(String label, int index) {
        boolean selected = selectedFolder == index;
        TextView chip = text(label, 14,
                selected ? Color.WHITE : colorText, selected);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(999));
        bg.setColor(selected ? colorAccent : colorCard);
        chip.setBackground(bg);
        chip.setPadding(dp(16), dp(8), dp(16), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(10);
        chip.setOnClickListener(v -> {
            selectedFolder = index;
            renderChips();
            renderGrid();
        });
        chipRow.addView(chip, lp);
    }

    private void renderGrid() {
        if (gridBox == null) return;
        gridBox.removeAllViews();
        List<Link> shown = new ArrayList<>();
        for (int i = 0; i < folders.size(); i++) {
            if (selectedFolder >= 0 && i != selectedFolder) continue;
            for (Link link : folders.get(i).links) {
                if (filter.isEmpty()
                        || link.name.contains(filter)
                        || link.info.contains(filter)
                        || link.url.contains(filter)) {
                    shown.add(link);
                }
            }
        }
        if (shown.isEmpty()) {
            if (!folders.isEmpty()) {
                TextView empty = text("没有找到相关书签", 15, colorMuted, false);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, dp(40), 0, 0);
                gridBox.addView(empty);
            }
            return;
        }
        int cols = 4;
        for (int r = 0; r * cols < shown.size(); r++) {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < cols; c++) {
                int i = r * cols + c;
                LinearLayout cell = new LinearLayout(getContext());
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setPadding(dp(4), dp(10), dp(4), dp(10));
                if (i < shown.size()) {
                    Link link = shown.get(i);
                    TextView icon = text(
                            link.name.isEmpty() ? "?" : link.name.substring(0, 1),
                            20, Color.WHITE, true);
                    icon.setGravity(Gravity.CENTER);
                    GradientDrawable circle = new GradientDrawable();
                    circle.setShape(GradientDrawable.OVAL);
                    circle.setColor(avatarColor(link.name));
                    icon.setBackground(circle);
                    cell.addView(icon, new LinearLayout.LayoutParams(dp(52), dp(52)));
                    TextView label = text(link.name, 12, colorText, false);
                    label.setGravity(Gravity.CENTER);
                    label.setSingleLine(true);
                    label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    label.setPadding(0, dp(7), 0, 0);
                    cell.addView(label, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                    cell.setOnClickListener(v -> openLink(link));
                }
                row.addView(cell, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            gridBox.addView(row);
        }
    }

    private int avatarColor(String name) {
        int[] palette = {0xFFFF8A3D, 0xFFFF5E7A, 0xFF8B5CF6, 0xFF3B82F6,
                0xFF10B981, 0xFFF59E0B, 0xFFEC4899, 0xFF06B6D4};
        return palette[Math.abs(name.hashCode()) % palette.length];
    }

    private void openLink(Link link) {
        removeAllViews();
        webPage = new LinearLayout(getContext());
        webPage.setOrientation(LinearLayout.VERTICAL);
        webPage.setPadding(0, topInset, 0, 0);
        webPage.setBackgroundColor(colorBg);

        LinearLayout bar = new LinearLayout(getContext());
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(10), dp(16), dp(10));
        TextView back = text("‹", 28, colorAccent, false);
        back.setPadding(dp(10), 0, dp(6), 0);
        back.setOnClickListener(v -> handleBack());
        bar.addView(back);
        webTitle = text(link.name, 17, colorText, true);
        webTitle.setSingleLine(true);
        webTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(webTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        webPage.addView(bar);

        webView = new WebView(getContext());
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        if (Build.VERSION.SDK_INT >= 21) {
            settings.setMixedContentMode(
                    WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (title != null && !title.isEmpty()) webTitle.setText(title);
            }
        });
        webView.setPadding(0, 0, 0, dp(92));
        webView.setClipToPadding(false);
        webPage.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        addView(webPage);
        webView.loadUrl(link.url);
    }

    private void closeWeb() {
        buildList();
        renderChips();
        renderGrid();
    }

    private void loadData(boolean showProgress) {
        if (showProgress && progress != null) {
            progress.setVisibility(View.VISIBLE);
        }
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(API_URL).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("User-Agent", "RuikeApp/1.10.2");
                StringBuilder sb = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(),
                                StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line);
                }
                String json = sb.toString();
                getContext().getSharedPreferences("nav_native",
                                android.content.Context.MODE_PRIVATE)
                        .edit().putString("data", json).apply();
                post(() -> {
                    if (progress != null) progress.setVisibility(View.GONE);
                    parseAndRender(json);
                });
            } catch (Exception e) {
                post(() -> {
                    if (progress != null) progress.setVisibility(View.GONE);
                    if (folders.isEmpty()) {
                        Toast.makeText(getContext(), "导航加载失败，检查网络后点刷新",
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        }).start();
    }

    private void parseAndRender(String json) {
        try {
            JSONObject root = new JSONObject(json);
            JSONArray folderArray = root.getJSONObject("data")
                    .getJSONArray("folder_with_links");
            List<Folder> parsed = new ArrayList<>();
            for (int i = 0; i < folderArray.length(); i++) {
                JSONObject fo = folderArray.getJSONObject(i);
                Folder folder = new Folder();
                folder.name = fo.optString("name");
                JSONArray links = fo.optJSONArray("links");
                if (links != null) {
                    for (int j = 0; j < links.length(); j++) {
                        JSONObject lo = links.getJSONObject(j);
                        Link link = new Link();
                        link.name = lo.optString("name");
                        link.url = lo.optString("url");
                        link.info = lo.optString("info");
                        if (!link.name.isEmpty() && !link.url.isEmpty()) {
                            folder.links.add(link);
                        }
                    }
                }
                if (!folder.links.isEmpty()) parsed.add(folder);
            }
            if (!parsed.isEmpty()) {
                folders.clear();
                folders.addAll(parsed);
                if (webPage == null || webPage.getVisibility() != View.VISIBLE) {
                    renderChips();
                    renderGrid();
                }
            }
        } catch (Exception ignored) {
        }
    }
}
