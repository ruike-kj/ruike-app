package top.ruikekj.app;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.app.DownloadManager;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ScrollView;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.GeolocationPermissions;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.util.Locale;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 你睿来啦 — 个人主页 / 博客 / 导航 / 更新四合一安卓壳。
 * 内容实时从服务器加载，App 本身不依赖任何第三方浏览器。
 */
public class MainActivity extends Activity {

    private static final String[] TITLES = {"主页", "博客", "导航", "工具", "更新"};
    private static final String[] URLS = {
            "https://ruikekj.top/",
            "https://blog.ruikekj.top/",
            "https://links.ruikekj.top/",
            "https://img.ruikekj.top/",
            "https://github.com/ruike-kj/ruike-app/releases/latest"
    };
    private static final int TAB_COUNT = TITLES.length;
    private static final int FILE_CHOOSER_REQUEST = 1001;
    private static final int NOTIFICATION_REQUEST = 1002;
    private static final int LOCATION_REQUEST = 1003;
    private String pendingGeoOrigin;
    private GeolocationPermissions.Callback pendingGeoCallback;
    private static final String UPDATE_API =
            "https://api.github.com/repos/ruike-kj/ruike-app/releases/latest";

    private final WebView[] webViews = new WebView[TAB_COUNT];
    private final boolean[] loaded = new boolean[TAB_COUNT];
    private final TextView[] tabLabels = new TextView[TAB_COUNT];
    private final TabIconView[] tabIcons = new TabIconView[TAB_COUNT];
    private final LinearLayout[] tabPills = new LinearLayout[TAB_COUNT];

    private int currentTab = 0;
    private ProgressBar progressBar;
    private LinearLayout errorOverlay;
    private TextView pullIndicator;
    private View updateDot;
    private FrameLayout splash;
    private View tabBarView;
    private LinearLayout contentColumn;
    private BlogReaderView blogNativeView;
    private NavView navNativeView;
    private ImageToolView imageToolView;
    private UpdateView updateNativeView;
    private int statusInsetPx;
    private int navInsetPx;
    private View fabView;
    private boolean splashDone;
    private ValueCallback<Uri[]> filePathCallback;
    private final Map<Long, String> pendingDownloads = new HashMap<>();
    private String latestVersion;
    private String latestApkUrl;
    private long lastUpdateCheck;
    private long lastTabClickTime;
    private boolean suppressTabClick;
    private TextToSpeech tts;
    private boolean ttsReady;
    private int lastTabClicked = -1;

    private final BroadcastReceiver downloadReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
            String fileName = pendingDownloads.remove(id);
            if (fileName == null) return;
            DownloadManager manager =
                    (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            try (Cursor cursor = manager.query(
                    new DownloadManager.Query().setFilterById(id))) {
                if (cursor != null && cursor.moveToFirst()) {
                    int status = cursor.getInt(cursor.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_STATUS));
                    if (status == DownloadManager.STATUS_SUCCESSFUL) {
                        Uri uri = manager.getUriForDownloadedFile(id);
                        if (fileName.toLowerCase().endsWith(".apk") && uri != null) {
                            installApk(uri);
                        } else {
                            Toast.makeText(MainActivity.this,
                                    "下载完成：" + fileName, Toast.LENGTH_LONG).show();
                        }
                        return;
                    }
                }
            } catch (Exception ignored) {
            }
            Toast.makeText(MainActivity.this,
                    "下载失败，请重试", Toast.LENGTH_LONG).show();
        }
    };

    private boolean dark;
    private int colorBg;
    private int colorBar;
    private int colorText;
    private int colorMuted;
    private int colorAccent = Color.parseColor("#FF8A3D");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        dark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        colorBg = Color.parseColor(dark ? "#0B0E14" : "#FFFFFF");
        colorBar = Color.parseColor(dark ? "#E61A212E" : "#E6FFFFFF");
        colorText = Color.parseColor(dark ? "#F2F4F8" : "#161A22");
        colorMuted = Color.parseColor(dark ? "#98A2B3" : "#5F6B7A");
        // 动态取色：跟随壁纸的系统强调色（Android 12+），低版本用品牌橙
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                colorAccent = getColor(dark
                        ? android.R.color.system_accent1_200
                        : android.R.color.system_accent1_600);
            } catch (Exception ignored) {
            }
        }

        // 沉浸式：状态栏与系统导航栏透明，网页内容延伸到屏幕边缘
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }
        int uiFlags = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        if (!dark) {
            uiFlags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(uiFlags);

        CookieManager.getInstance().setAcceptCookie(true);
        IntentFilter downloadFilter =
                new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(downloadReceiver, downloadFilter, RECEIVER_EXPORTED);
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                        new String[]{Manifest.permission.POST_NOTIFICATIONS},
                        NOTIFICATION_REQUEST);
            }
        } else {
            registerReceiver(downloadReceiver, downloadFilter);
        }

        setContentView(buildLayout());
        if (isOnline() && webViews[0] != null) {
            // 每次启动清掉网页缓存，服务器上改了页面立刻能看到新版
            webViews[0].clearCache(false);
        }
        int startTab = tabFromIntent(getIntent());
        selectTab(startTab);
        openIntentUrl(getIntent(), startTab);
        handleShareIntent(getIntent());
        scheduleBlogWatch();
        checkForUpdate(true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // 桌面图标重新打开时不带 tab 参数：保持当前标签，
        // 避免先闪上次的页面再跳回主页
        if (handleShareIntent(intent)) {
            return;
        }
        if (intent != null && (intent.hasExtra("tab")
                || intent.hasExtra("url"))) {
            int tab = tabFromIntent(intent);
            selectTab(tab);
            openIntentUrl(intent, tab);
        }
    }

    private boolean handleShareIntent(Intent intent) {
        if (intent == null) return false;
        String action = intent.getAction();
        String type = intent.getType();
        if (type == null || !type.startsWith("image/")) return false;
        java.util.List<Uri> uris = new java.util.ArrayList<>();
        if (Intent.ACTION_SEND.equals(action)) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) uris.add(uri);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            java.util.ArrayList<Uri> list =
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (list != null) uris.addAll(list);
        }
        if (uris.isEmpty()) return false;
        selectTab(3);
        imageToolView.addImages(uris);
        return true;
    }

    private void openIntentUrl(Intent intent, int tab) {
        if (intent == null) return;
        String url = intent.getStringExtra("url");
        if (url == null || !url.startsWith("http")) return;
        if (tab == 1) {
            blogNativeView.openUrlWhenReady(url);
            return;
        }
        if (tab == 4) return; // 更新页原生，不加载外部链接
        if (webViews[tab] == null) return;
        loaded[tab] = true;
        loadFresh(webViews[tab], url);
    }

    private int tabFromIntent(Intent intent) {
        if (intent == null) return 0;
        int tab = intent.getIntExtra("tab", -1);
        if (tab < 0) {
            String s = intent.getStringExtra("tab");
            if (s != null) {
                try { tab = Integer.parseInt(s); } catch (NumberFormatException ignored) { }
            }
        }
        return (tab >= 0 && tab < TAB_COUNT) ? tab : 0;
    }

    private View buildLayout() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(colorBg);

        LinearLayout column = new LinearLayout(this);
        contentColumn = column;
        column.setOrientation(LinearLayout.VERTICAL);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        progressBar.setVisibility(View.INVISIBLE);

        FrameLayout content = new FrameLayout(this);
        for (int i = 0; i < TAB_COUNT; i++) {
            if (i == 1 || i == 2 || i == 3 || i == 4) continue; // 原生标签没有 WebView
            webViews[i] = createWebView(i);
            webViews[i].setVisibility(i == 0 ? View.VISIBLE : View.GONE);
            content.addView(webViews[i], new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        blogNativeView = new BlogReaderView(this, true,
                new BlogReaderView.Listener() {
                    @Override
                    public void onExit() {
                    }
                });
        blogNativeView.setVisibility(View.GONE);
        content.addView(blogNativeView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        navNativeView = new NavView(this);
        navNativeView.setVisibility(View.GONE);
        content.addView(navNativeView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        imageToolView = new ImageToolView(this, () -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.setType("image/*");
            pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(pick, 3001);
        });
        imageToolView.setVisibility(View.GONE);
        content.addView(imageToolView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        updateNativeView = new UpdateView(this, currentVersion(), url ->
                startDownload(url, null, null,
                        "application/vnd.android.package-archive"));
        updateNativeView.setVisibility(View.GONE);
        content.addView(updateNativeView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        errorOverlay = buildErrorOverlay();
        content.addView(errorOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        column.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
        progressParams.gravity = Gravity.TOP;
        root.addView(progressBar, progressParams);

        // 下拉刷新指示药丸
        pullIndicator = new TextView(this);
        pullIndicator.setText("下拉刷新");
        pullIndicator.setTextSize(12);
        pullIndicator.setTextColor(Color.WHITE);
        pullIndicator.setGravity(Gravity.CENTER);
        pullIndicator.setPadding(dp(14), dp(6), dp(14), dp(6));
        GradientDrawable pullBg = new GradientDrawable();
        pullBg.setCornerRadius(dp(16));
        pullBg.setColor(colorAccent);
        pullIndicator.setBackground(pullBg);
        pullIndicator.setVisibility(View.GONE);
        FrameLayout.LayoutParams pullParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        pullParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        pullParams.topMargin = dp(14);
        root.addView(pullIndicator, pullParams);

        // 悬浮胶囊底栏
        View tabBar = buildTabBar();
        tabBarView = tabBar;
        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
        barParams.gravity = Gravity.BOTTOM;
        barParams.leftMargin = dp(16);
        barParams.rightMargin = dp(16);
        barParams.bottomMargin = dp(14);
        root.addView(tabBar, barParams);

        // 右下角悬浮按钮：分享 / 收藏 / 回顶部
        TextView fab = new TextView(this);
        fab.setText("⋯");
        fab.setTextSize(22);
        fab.setTypeface(Typeface.DEFAULT_BOLD);
        fab.setTextColor(Color.WHITE);
        fab.setGravity(Gravity.CENTER);
        GradientDrawable fabBg = new GradientDrawable();
        fabBg.setShape(GradientDrawable.OVAL);
        fabBg.setColor(colorAccent);
        fab.setBackground(fabBg);
        fab.setElevation(dp(6));
        fab.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            showPageMenu();
        });
        fabView = fab;
        FrameLayout.LayoutParams fabParams = new FrameLayout.LayoutParams(dp(52), dp(52));
        fabParams.gravity = Gravity.BOTTOM | Gravity.END;
        fabParams.rightMargin = dp(20);
        fabParams.bottomMargin = dp(92);
        root.addView(fab, fabParams);

        // 系统栏高度适配：网页滚到状态栏/导航栏底下，初始内容不被遮挡
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            if (top == 0) {
                int resId = getResources().getIdentifier(
                        "status_bar_height", "dimen", "android");
                if (resId > 0) top = getResources().getDimensionPixelSize(resId);
            }
            int bottom = insets.getSystemWindowInsetBottom();
            // 状态栏透明、网页背景延伸到顶边；靠注入网页顶部
            // 内边距避开时钟，不留白条
            statusInsetPx = top;
            navInsetPx = bottom;
            blogNativeView.setTopInset(top);
            navNativeView.setTopInset(top);
            imageToolView.setTopInset(top);
            updateNativeView.setTopInset(top);
            for (WebView webView : webViews) {
                if (webView != null) injectStatusPad(webView);
            }
            for (WebView webView : webViews) {
                if (webView != null) {
                    webView.setPadding(0, 0, 0, dp(92) + bottom);
                }
            }
            FrameLayout.LayoutParams pp =
                    (FrameLayout.LayoutParams) progressBar.getLayoutParams();
            pp.topMargin = top;
            progressBar.setLayoutParams(pp);
            FrameLayout.LayoutParams pullLp =
                    (FrameLayout.LayoutParams) pullIndicator.getLayoutParams();
            pullLp.topMargin = dp(14) + top;
            pullIndicator.setLayoutParams(pullLp);
            FrameLayout.LayoutParams barLp =
                    (FrameLayout.LayoutParams) tabBarView.getLayoutParams();
            barLp.bottomMargin = dp(14) + bottom;
            tabBarView.setLayoutParams(barLp);
            FrameLayout.LayoutParams fabLp =
                    (FrameLayout.LayoutParams) fabView.getLayoutParams();
            fabLp.bottomMargin = dp(92) + bottom;
            fabView.setLayoutParams(fabLp);
            return insets;
        });

        splash = buildSplash();
        root.addView(splash, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        splash.postDelayed(this::hideSplash, 1000);
        return root;
    }

    private FrameLayout buildSplash() {
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(colorBg);
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);

        ImageView avatar = new ImageView(this);
        avatar.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams avatarParams =
                new LinearLayout.LayoutParams(dp(96), dp(96));
        avatarParams.gravity = Gravity.CENTER_HORIZONTAL;
        center.addView(avatar, avatarParams);

        TextView name = new TextView(this);
        name.setText("你睿来啦");
        name.setTextSize(26);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(colorText);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        nameParams.topMargin = dp(18);
        center.addView(name, nameParams);

        TextView slogan = new TextView(this);
        slogan.setText("生命不息，折腾不止");
        slogan.setTextSize(14);
        slogan.setTextColor(colorMuted);
        slogan.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sloganParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        sloganParams.topMargin = dp(8);
        center.addView(slogan, sloganParams);

        FrameLayout.LayoutParams centerParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        centerParams.gravity = Gravity.CENTER;
        overlay.addView(center, centerParams);
        return overlay;
    }

    private void preloadTab(int index) {
        // 只在后台预加载网页，绝不改变当前显示的标签
        if (index == 1 || index == 2 || index == 3 || index == 4) return;
        if (!loaded[index]) {
            loaded[index] = true;
            loadFresh(webViews[index], URLS[index]);
        }
    }

    private void hideSplash() {
        if (splashDone || splash == null) return;
        splashDone = true;
        splash.animate().alpha(0f).setDuration(280)
                .withEndAction(() -> splash.setVisibility(View.GONE)).start();
        // 空闲时预加载博客和导航，切过去不用等
        if (isOnline()) {
            splash.postDelayed(() -> preloadTab(1), 700);
            splash.postDelayed(() -> preloadTab(2), 1600);
        }
    }

    private LinearLayout buildErrorOverlay() {
        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(colorBg);
        overlay.setPadding(dp(32), dp(32), dp(32), dp(32));
        overlay.setVisibility(View.GONE);

        TextView title = new TextView(this);
        title.setText("页面没打开");
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(colorText);
        title.setGravity(Gravity.CENTER);
        overlay.addView(title);

        TextView hint = new TextView(this);
        hint.setText("检查一下网络，或者服务器暂时没响应。");
        hint.setTextSize(14);
        hint.setTextColor(colorMuted);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintParams.topMargin = dp(10);
        overlay.addView(hint, hintParams);

        Button retry = new Button(this);
        retry.setText("重新加载");
        retry.setOnClickListener(v -> {
            overlay.setVisibility(View.GONE);
            reloadTab(currentTab);
        });
        LinearLayout.LayoutParams retryParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        retryParams.topMargin = dp(20);
        overlay.addView(retry, retryParams);
        return overlay;
    }

    private View buildTabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        GradientDrawable barBg = new GradientDrawable();
        barBg.setCornerRadius(dp(32));
        barBg.setColor(colorBar);
        barBg.setStroke(dp(1), Color.parseColor(dark ? "#2A3342" : "#E4E8EF"));
        bar.setBackground(barBg);
        bar.setElevation(dp(10));

        for (int i = 0; i < TAB_COUNT; i++) {
            final int index = i;
            FrameLayout tab = new FrameLayout(this);
            tab.setClickable(true);
            tab.setFocusable(true);

            LinearLayout pill = new LinearLayout(this);
            pill.setOrientation(LinearLayout.VERTICAL);
            pill.setGravity(Gravity.CENTER);
            tabPills[i] = pill;

            TabIconView icon = new TabIconView(this, i);
            tabIcons[i] = icon;
            LinearLayout.LayoutParams iconParams =
                    new LinearLayout.LayoutParams(dp(24), dp(24));
            iconParams.gravity = Gravity.CENTER_HORIZONTAL;
            pill.addView(icon, iconParams);

            TextView label = new TextView(this);
            label.setText(TITLES[i]);
            label.setTextSize(11);
            label.setGravity(Gravity.CENTER);
            tabLabels[i] = label;
            pill.addView(label, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            FrameLayout.LayoutParams pillParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            pillParams.leftMargin = dp(3);
            pillParams.rightMargin = dp(3);
            tab.addView(pill, pillParams);

            if (i == TAB_COUNT - 1) {
                updateDot = new View(this);
                GradientDrawable dotBg = new GradientDrawable();
                dotBg.setShape(GradientDrawable.OVAL);
                dotBg.setColor(Color.parseColor("#F04438"));
                updateDot.setBackground(dotBg);
                updateDot.setVisibility(View.GONE);
                FrameLayout.LayoutParams dotParams =
                        new FrameLayout.LayoutParams(dp(9), dp(9));
                dotParams.gravity = Gravity.TOP | Gravity.END;
                dotParams.topMargin = dp(4);
                dotParams.rightMargin = dp(14);
                tab.addView(updateDot, dotParams);
            }

            tab.setOnTouchListener(new View.OnTouchListener() {
                private float downX;
                private float downY;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        downX = event.getX();
                        downY = event.getY();
                    } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                        float dx = event.getX() - downX;
                        float dy = event.getY() - downY;
                        if (Math.abs(dx) > dp(42)
                                && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                            suppressTabClick = true;
                            v.postDelayed(() -> suppressTabClick = false, 350);
                            switchTabBySwipe(dx < 0 ? 1 : -1, v);
                        }
                    }
                    return false;
                }
            });
            tab.setOnClickListener(v -> {
                if (suppressTabClick) return;
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                long now = System.currentTimeMillis();
                boolean doubleTap = index == currentTab
                        && index == lastTabClicked && now - lastTabClickTime < 350;
                lastTabClickTime = now;
                lastTabClicked = index;
                if (doubleTap) {
                    if (index == 1) blogNativeView.scrollTop();
                    else if (index == 2) navNativeView.scrollTop();
                    else if (index == 3) imageToolView.scrollTo(0, 0);
                    else if (index == 4) updateNativeView.scrollTop();
                    else webViews[index].scrollTo(0, 0);
                    Toast.makeText(this, "已回到顶部", Toast.LENGTH_SHORT).show();
                    return;
                }
                boolean wasCurrent = index == currentTab;
                // 原生博客/导航没有 loaded 标记，点标签一律刷新并清搜索，
                // 否则从别的标签切回来时搜索词还留着（v1.7.4 只修了已在当前页的情况）
                boolean wasLoaded = loaded[index] || index == 1 || index == 2 || index == 4;
                selectTab(index);
                if (wasLoaded) {
                    errorOverlay.setVisibility(View.GONE);
                    reloadTab(index);
                    if (wasCurrent) {
                        Toast.makeText(this, "正在刷新" + TITLES[index],
                                Toast.LENGTH_SHORT).show();
                    }
                }
            });
            tab.setOnLongClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                selectTab(index);
                if (index == 1) {
                    blogNativeView.goHome();
                } else if (index == 2) {
                    navNativeView.goHome();
                } else if (index == 3) {
                    imageToolView.scrollTo(0, 0);
                } else if (index == 4) {
                    updateNativeView.scrollTop();
                    updateNativeView.refresh();
                } else {
                    loaded[index] = true;
                    loadFresh(webViews[index], URLS[index]);
                }
                Toast.makeText(this, "已回到" + TITLES[index] + "首页",
                        Toast.LENGTH_SHORT).show();
                return true;
            });

            bar.addView(tab, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        return bar;
    }

    private WebView createWebView(final int index) {
        WebView webView = new WebView(this);
        webView.setBackgroundColor(colorBg);
        webView.setPadding(0, 0, 0, dp(92));
        webView.setClipToPadding(false);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setGeolocationEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setSupportMultipleWindows(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setUserAgentString(settings.getUserAgentString() + " RuikeApp/1.10.5");
        applyReadingSettings(settings);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUrl(request.getUrl());
            }

            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(Uri.parse(url));
            }

            private boolean handleUrl(Uri uri) {
                String scheme = uri.getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (ActivityNotFoundException e) {
                    Toast.makeText(MainActivity.this,
                            "手机上没有能打开这个链接的应用", Toast.LENGTH_SHORT).show();
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                if (index == currentTab) {
                    errorOverlay.setVisibility(View.GONE);
                    progressBar.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (index == currentTab) {
                    progressBar.setVisibility(View.INVISIBLE);
                }
                CookieManager.getInstance().flush();
                recordHistory(view);
                applyForceDark(view);
                injectStatusPad(view);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request.isForMainFrame() && index == currentTab) {
                    progressBar.setVisibility(View.INVISIBLE);
                    if (isOnline()) {
                        errorOverlay.setVisibility(View.VISIBLE);
                    } else {
                        Toast.makeText(MainActivity.this,
                                "当前离线，显示的是缓存内容", Toast.LENGTH_LONG).show();
                    }
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler,
                                           android.net.http.SslError error) {
                handler.cancel();
                if (index == currentTab) {
                    progressBar.setVisibility(View.INVISIBLE);
                    errorOverlay.setVisibility(View.VISIBLE);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin,
                    GeolocationPermissions.Callback callback) {
                handleGeolocationRequest(origin, callback);
            }

            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (index == currentTab) {
                    progressBar.setProgress(newProgress);
                    progressBar.setVisibility(newProgress >= 100
                            ? View.INVISIBLE : View.VISIBLE);
                }
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog,
                                          boolean isUserGesture, Message resultMsg) {
                WebView temp = new WebView(MainActivity.this);
                temp.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                        webViews[index].loadUrl(req.getUrl().toString());
                        return true;
                    }
                });
                WebView.WebViewTransport transport =
                        (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(temp);
                resultMsg.sendToTarget();
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView view,
                                             ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try {
                    startActivityForResult(
                            Intent.createChooser(intent, "选择文件"), FILE_CHOOSER_REQUEST);
                } catch (ActivityNotFoundException e) {
                    filePathCallback = null;
                    return false;
                }
                return true;
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, length) ->
                startDownload(url, userAgent, contentDisposition, mimeType));

        // 长按链接：分享 / 复制 / 收藏
        webView.setOnLongClickListener(v -> {
            WebView.HitTestResult result = webView.getHitTestResult();
            String extra = result != null ? result.getExtra() : null;
            int type = result != null ? result.getType() : 0;
            if (extra != null && (type == WebView.HitTestResult.SRC_ANCHOR_TYPE
                    || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                    || type == WebView.HitTestResult.IMAGE_TYPE)) {
                showLinkMenu(extra);
                return true;
            }
            return false;
        });

        // 下拉刷新 + 边缘滑动切标签（只观察手势，不拦截页面滚动）
        webView.setOnTouchListener(new View.OnTouchListener() {
            private float downX;
            private float downY;
            private long downTime;
            private boolean pullArmed;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getX();
                        downY = event.getY();
                        downTime = System.currentTimeMillis();
                        pullArmed = false;
                        break;
                    case MotionEvent.ACTION_MOVE: {
                        float dy = event.getY() - downY;
                        float dx = event.getX() - downX;
                        if (webView.getScrollY() == 0 && dy > dp(28)
                                && Math.abs(dy) > Math.abs(dx) * 1.5f) {
                            pullArmed = dy > dp(92);
                            pullIndicator.setText(pullArmed ? "松开刷新" : "下拉刷新");
                            pullIndicator.setVisibility(View.VISIBLE);
                        } else if (pullIndicator.getVisibility() == View.VISIBLE
                                && dy < dp(10)) {
                            pullIndicator.setVisibility(View.GONE);
                            pullArmed = false;
                        }
                        break;
                    }
                    case MotionEvent.ACTION_UP: {
                        float dx = event.getX() - downX;
                        float dy = event.getY() - downY;
                        long elapsed = System.currentTimeMillis() - downTime;
                        pullIndicator.setVisibility(View.GONE);
                        if (pullArmed) {
                            pullArmed = false;
                            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                            errorOverlay.setVisibility(View.GONE);
                            reloadTab(index);
                            Toast.makeText(MainActivity.this,
                                    "正在刷新" + TITLES[index],
                                    Toast.LENGTH_SHORT).show();
                        } else if (elapsed < 650
                                && Math.abs(dx) > webView.getWidth() * 0.38f
                                && Math.abs(dx) > Math.abs(dy) * 2.5f
                                && downX > dp(24)
                                && downX < webView.getWidth() - dp(24)) {
                            // 大距离横滑才切标签：避开系统边缘返回手势，也防误触
                            switchTabBySwipe(dx < 0 ? 1 : -1, v);
                        }
                        break;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        pullIndicator.setVisibility(View.GONE);
                        pullArmed = false;
                        break;
                    default:
                        break;
                }
                return false;
            }
        });

        return webView;
    }

    private boolean isOnline() {
        ConnectivityManager manager =
                (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo info = manager != null ? manager.getActiveNetworkInfo() : null;
        return info != null && info.isConnected();
    }

    /** 离线时优先读缓存，页面还能看。 */
    private void applyCacheMode(WebView webView) {
        webView.getSettings().setCacheMode(isOnline()
                ? WebSettings.LOAD_DEFAULT
                : WebSettings.LOAD_CACHE_ELSE_NETWORK);
    }

    private static final Map<String, String> NO_CACHE_HEADERS = new HashMap<>();
    static {
        NO_CACHE_HEADERS.put("Cache-Control", "no-cache");
        NO_CACHE_HEADERS.put("Pragma", "no-cache");
    }

    /** 在线加载主文档时强制向服务器校验，避免拿到缓存的旧页面。 */
    private void loadFresh(WebView webView, String url) {
        applyCacheMode(webView);
        if (isOnline()) {
            webView.loadUrl(url, NO_CACHE_HEADERS);
        } else {
            webView.loadUrl(url);
        }
    }

    private void reloadTab(int index) {
        if (index == 1) {
            blogNativeView.clearSearch();
            blogNativeView.refresh();
            return;
        }
        if (index == 2) {
            navNativeView.clearSearch();
            navNativeView.refresh();
            return;
        }
        if (index == 3) {
            return; // 工具页不刷新，保留已选图片
        }
        if (index == 4) {
            updateNativeView.refresh();
            return;
        }
        String url = webViews[index].getUrl();
        if (url != null && isOnline()) {
            loadFresh(webViews[index], url);
        } else {
            applyCacheMode(webViews[index]);
            webViews[index].reload();
        }
    }

    // ---------- 自动检查更新 ----------

    private void checkForUpdate(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - lastUpdateCheck < 30 * 60 * 1000L) return;
        lastUpdateCheck = now;
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(UPDATE_API).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                conn.setRequestProperty("User-Agent", "RuikeApp");
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                StringBuilder body = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        body.append(line);
                    }
                }
                String json = body.toString();
                Matcher tagMatcher = Pattern.compile(
                        "\"tag_name\"\\s*:\\s*\"v?([0-9.]+)\"").matcher(json);
                if (!tagMatcher.find()) return;
                String remote = tagMatcher.group(1);
                Matcher apkMatcher = Pattern.compile(
                        "\"browser_download_url\"\\s*:\\s*\"([^\"]+\\.apk)\"")
                        .matcher(json);
                String apk = apkMatcher.find() ? apkMatcher.group(1) : null;
                if (compareVersions(remote, currentVersion()) > 0) {
                    latestVersion = remote;
                    latestApkUrl = apk;
                    runOnUiThread(() -> {
                        if (updateDot != null) updateDot.setVisibility(View.VISIBLE);
                        if (force) showUpdateDialog();
                    });
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private String currentVersion() {
        try {
            return getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    private int compareVersions(String a, String b) {
        String[] pa = a.split("\\.");
        String[] pb = b.split("\\.");
        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            int va = i < pa.length ? parseIntSafe(pa[i]) : 0;
            int vb = i < pb.length ? parseIntSafe(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }

    private int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    private void showUpdateDialog() {
        if (isFinishing() || latestVersion == null) return;
        showActionSheet("有新版本 v" + latestVersion,
                "当前版本 v" + currentVersion()
                        + "，要现在更新吗？下载完会自动弹出安装。",
                new String[]{"立即更新", "看发布页", "稍后"}, 0, which -> {
                    if (which == 0) {
                        if (latestApkUrl != null) {
                            startDownload(latestApkUrl, null, null,
                                    "application/vnd.android.package-archive");
                        } else {
                            selectTab(TAB_COUNT - 1);
                        }
                    } else if (which == 1) {
                        selectTab(TAB_COUNT - 1);
                    }
                });
    }


    // ---------- 底部抽屉（二级页面） ----------

    private interface SheetPick { void onPick(int which); }

    private Dialog sheetDialog(String title, View content) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark ? 0xFF171B24 : 0xFFFFFFFF);
        bg.setCornerRadii(new float[]{dp(28), dp(28), dp(28), dp(28), 0, 0, 0, 0});
        panel.setBackground(bg);
        panel.setPadding(dp(22), dp(12), dp(22), dp(26) + navInsetPx);

        View handle = new View(this);
        GradientDrawable hb = new GradientDrawable();
        hb.setCornerRadius(dp(999));
        hb.setColor(dark ? 0xFF3A4152 : 0xFFD8DCE6);
        handle.setBackground(hb);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(42), dp(5));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(16);
        panel.addView(handle, hlp);

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextSize(18);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setTextColor(colorText);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleView.setPadding(0, 0, 0, dp(14));
        panel.addView(titleView);
        panel.addView(content);

        dialog.setContentView(panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setGravity(Gravity.BOTTOM);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setWindowAnimations(android.R.style.Animation_InputMethod);
            // 抽屉沉浸到系统导航栏：导航栏透明、抽屉背景延伸到屏幕底边
            window.addFlags(WindowManager.LayoutParams
                    .FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) {
                window.setNavigationBarContrastEnforced(false);
            }
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
            if (!dark) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            window.getDecorView().setSystemUiVisibility(flags);
        }
        dialog.show();
        return dialog;
    }

    /** 图标宫格抽屉：功能菜单用 */
    private void showGridSheet(String title, String[] items, String[] icons,
                               SheetPick pick) {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        Dialog[] holder = new Dialog[1];
        int cols = 4;
        for (int r = 0; r * cols < items.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < cols; c++) {
                int i = r * cols + c;
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setPadding(0, dp(10), 0, dp(10));
                if (i < items.length) {
                    TextView icon = new TextView(this);
                    icon.setText(icons[i]);
                    icon.setTextSize(21);
                    icon.setGravity(Gravity.CENTER);
                    GradientDrawable circle = new GradientDrawable();
                    circle.setShape(GradientDrawable.OVAL);
                    circle.setColor(dark ? 0xFF232936 : 0xFFF1F4FA);
                    icon.setBackground(circle);
                    cell.addView(icon, new LinearLayout.LayoutParams(dp(54), dp(54)));
                    TextView label = new TextView(this);
                    label.setText(items[i]);
                    label.setTextSize(12);
                    label.setTextColor(colorText);
                    label.setGravity(Gravity.CENTER);
                    label.setPadding(0, dp(7), 0, 0);
                    cell.addView(label);
                    final int which = i;
                    cell.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        if (holder[0] != null) holder[0].dismiss();
                        pick.onPick(which);
                    });
                }
                row.addView(cell, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            grid.addView(row);
        }
        holder[0] = sheetDialog(title, grid);
    }

    /** 列表抽屉：设置/收藏/历史用，可长按（longPick 可为 null） */
    private void showListSheet(String title, String[] items, String[] icons,
                               SheetPick pick, SheetPick longPick) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        Dialog[] holder = new Dialog[1];
        for (int i = 0; i < items.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(6), dp(13), dp(6), dp(13));
            if (icons != null) {
                TextView icon = new TextView(this);
                icon.setText(icons[i]);
                icon.setTextSize(17);
                icon.setGravity(Gravity.CENTER);
                GradientDrawable circle = new GradientDrawable();
                circle.setShape(GradientDrawable.OVAL);
                circle.setColor(dark ? 0xFF232936 : 0xFFF1F4FA);
                icon.setBackground(circle);
                LinearLayout.LayoutParams ilp =
                        new LinearLayout.LayoutParams(dp(42), dp(42));
                ilp.rightMargin = dp(14);
                row.addView(icon, ilp);
            }
            TextView label = new TextView(this);
            label.setText(items[i]);
            label.setTextSize(16);
            label.setTextColor(colorText);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(label, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView arrow = new TextView(this);
            arrow.setText("›");
            arrow.setTextSize(20);
            arrow.setTextColor(dark ? 0xFF5A6378 : 0xFFB9C0CF);
            row.addView(arrow);
            final int which = i;
            row.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                if (holder[0] != null) holder[0].dismiss();
                pick.onPick(which);
            });
            if (longPick != null) {
                row.setOnLongClickListener(v -> {
                    if (holder[0] != null) holder[0].dismiss();
                    longPick.onPick(which);
                    return true;
                });
            }
            list.addView(row);
            if (i < items.length - 1) {
                View divider = new View(this);
                divider.setBackgroundColor(dark ? 0xFF232936 : 0xFFF0F2F7);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 1);
                dlp.leftMargin = icons != null ? dp(62) : dp(6);
                list.addView(divider, dlp);
            }
        }
        scroll.addView(list);
        int maxH = getResources().getDisplayMetrics().heightPixels * 3 / 5;
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.min(maxH, dp(72) * items.length)));
        holder[0] = sheetDialog(title, scroll);
    }

    private interface TextPick { void onText(String text); }

    private TextView sheetButton(String text, boolean primary) {
        TextView button = new TextView(this);
        button.setText(text);
        button.setTextSize(16);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(999));
        bg.setColor(primary ? colorAccent : (dark ? 0xFF232936 : 0xFFF1F4FA));
        button.setBackground(bg);
        button.setTextColor(primary ? Color.WHITE : colorText);
        if (primary) button.setTypeface(Typeface.DEFAULT_BOLD);
        return button;
    }

    /**
     * 说明+按钮抽屉：更新提示/关于/查找控制用。第一个按钮为主按钮整行，
     * 其余并排为次按钮；keepOpenMask 里置位的按钮点了不关抽屉（查找上一个/下一个）。
     */
    private void showActionSheet(String title, String message, String[] buttons,
                                 int keepOpenMask, SheetPick pick) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        if (message != null && !message.isEmpty()) {
            TextView body = new TextView(this);
            body.setText(message);
            body.setTextSize(15);
            body.setTextColor(colorMuted);
            body.setLineSpacing(0, 1.35f);
            body.setPadding(0, 0, 0, dp(18));
            content.addView(body);
        }
        Dialog[] holder = new Dialog[1];
        for (int i = 0; i < buttons.length; i++) {
            final int which = i;
            TextView button = sheetButton(buttons[i], i == 0);
            button.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                if ((keepOpenMask & (1 << which)) == 0 && holder[0] != null) {
                    holder[0].dismiss();
                }
                pick.onPick(which);
            });
            if (i == 0) {
                content.addView(button, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
            } else if (i == 1) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = dp(10);
                content.addView(row, rlp);
                row.addView(button, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                LinearLayout row = (LinearLayout) content.getChildAt(
                        content.getChildCount() - 1);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                blp.leftMargin = dp(10);
                row.addView(button, blp);
            }
        }
        holder[0] = sheetDialog(title, content);
    }

    /** 输入抽屉：页内查找/搜索博客用，圆角输入框+药丸按钮，打开自动弹键盘 */
    private void showInputSheet(String title, String hint, String confirm,
                                TextPick pick) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);
        input.setTextSize(16);
        input.setTextColor(colorText);
        input.setHintTextColor(colorMuted);
        input.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable ibg = new GradientDrawable();
        ibg.setCornerRadius(dp(16));
        ibg.setColor(dark ? 0xFF232936 : 0xFFF1F4FA);
        input.setBackground(ibg);
        content.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        Dialog[] holder = new Dialog[1];
        Runnable submit = () -> {
            if (holder[0] != null) holder[0].dismiss();
            pick.onText(input.getText().toString().trim());
        };
        input.setOnEditorActionListener((v, actionId, event) -> {
            submit.run();
            return true;
        });
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(14);
        TextView cancel = sheetButton("取消", false);
        cancel.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
        });
        row.addView(cancel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView ok = sheetButton(confirm, true);
        ok.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            submit.run();
        });
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        olp.leftMargin = dp(10);
        row.addView(ok, olp);
        content.addView(row, rlp);

        holder[0] = sheetDialog(title, content);
        Window window = holder[0].getWindow();
        if (window != null) {
            window.setSoftInputMode(WindowManager.LayoutParams
                    .SOFT_INPUT_STATE_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        input.requestFocus();
    }

    // ---------- 分享 / 收藏 ----------

    private void showPageMenu() {
        WebView current = webViews[currentTab];
        boolean blog = currentTab == 1;
        boolean nav = currentTab == 2;
        boolean tool = currentTab == 3;
        boolean update = currentTab == 4;
        String title = blog ? blogNativeView.currentTitle()
                : nav ? navNativeView.currentTitle()
                : tool ? "图片工具"
                : update ? "更新"
                : current.getTitle() != null ? current.getTitle() : TITLES[currentTab];
        String url = blog ? blogNativeView.currentUrl()
                : nav ? navNativeView.currentUrl()
                : tool ? "https://img.ruikekj.top/"
                : update ? "https://github.com/ruike-kj/ruike-app/releases"
                : current.getUrl() != null ? current.getUrl() : URLS[currentTab];
        View shown = blog ? blogNativeView : nav ? navNativeView : tool ? imageToolView : update ? updateNativeView : current;
        String[] items = {"分享本页", "截图分享", "收藏本页",
                "我的收藏", "浏览历史", "页内查找", "搜索博客", "朗读本页",
                "回到顶部", "设置"};
        showGridSheet(title, items,
                new String[]{"↗", "▣", "★", "♥", "◷", "⌕", "✎", "♪", "↑", "⚙"},
                which -> {
                    switch (which) {
                        case 0: shareText(title, url); break;
                        case 1: screenshotShare(shown, url); break;
                        case 2: addFavorite(title, url); break;
                        case 3: showFavorites(); break;
                        case 4: showHistory(); break;
                        case 5: if (blog) findInBlog(); else if (nav) navNativeView.goHome(); else if (!tool && !update) findInPage(current); break;
                        case 6: searchBlog(); break;
                        case 7: if (blog) readAloudText(blogNativeView.currentText()); else if (!nav && !tool && !update) readAloud(current); break;
                        case 8: if (blog) blogNativeView.scrollTop(); else if (nav) navNativeView.scrollTop(); else if (tool) imageToolView.scrollTo(0, 0); else if (update) updateNativeView.scrollTop(); else current.scrollTo(0, 0); break;
                        default: showSettings(); break;
                    }
                });
    }

    private void showLinkMenu(String url) {
        String[] items = {"分享链接", "复制链接", "收藏链接"};
        showGridSheet(url, items, new String[]{"↗", "⧉", "★"}, which -> {
                    if (which == 0) {
                        shareText(url, url);
                    } else if (which == 1) {
                        ClipboardManager clipboard = (ClipboardManager)
                                getSystemService(Context.CLIPBOARD_SERVICE);
                        clipboard.setPrimaryClip(ClipData.newPlainText("链接", url));
                        Toast.makeText(this, "链接已复制", Toast.LENGTH_SHORT).show();
                    } else {
                        addFavorite(url, url);
                    }
                });
    }

    private void shareText(String title, String url) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, title);
        intent.putExtra(Intent.EXTRA_TEXT, title + "\n" + url);
        try {
            startActivity(Intent.createChooser(intent, "分享"));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "没有能分享的应用", Toast.LENGTH_SHORT).show();
        }
    }

    private SharedPreferences favoritesPrefs() {
        return getSharedPreferences("favorites", MODE_PRIVATE);
    }

    private void addFavorite(String title, String url) {
        Set<String> set = new HashSet<>(
                favoritesPrefs().getStringSet("items", new HashSet<>()));
        set.add(title + "\n" + url);
        favoritesPrefs().edit().putStringSet("items", set).apply();
        Toast.makeText(this, "已收藏", Toast.LENGTH_SHORT).show();
    }

    private void showFavorites() {
        Set<String> set = favoritesPrefs().getStringSet("items", new HashSet<>());
        if (set.isEmpty()) {
            Toast.makeText(this, "还没有收藏，点右下角按钮可以收藏本页",
                    Toast.LENGTH_LONG).show();
            return;
        }
        List<String> entries = new ArrayList<>(set);
        String[] titles = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            titles[i] = entries.get(i).split("\n", 2)[0];
        }
        showListSheet("我的收藏（长按删除）", titles, null, which -> {
            String[] parts = entries.get(which).split("\n", 2);
            if (parts.length == 2) {
                openSavedUrl(parts[1]);
            }
        }, pos -> {
            Set<String> updated = new HashSet<>(
                    favoritesPrefs().getStringSet("items", new HashSet<>()));
            updated.remove(entries.get(pos));
            favoritesPrefs().edit().putStringSet("items", updated).apply();
            Toast.makeText(this, "已删除收藏", Toast.LENGTH_SHORT).show();
        });
    }


    // ---------- 设置 / 历史 / 查找 / 朗读 ----------

    private SharedPreferences settingsPrefs() {
        return getSharedPreferences("settings", MODE_PRIVATE);
    }

    private void applyReadingSettings(WebSettings settings) {
        settings.setTextZoom(settingsPrefs().getInt("text_zoom", 100));
        settings.setBlockNetworkImage(
                settingsPrefs().getBoolean("no_image", false));
    }

    private void applyStatusIcons(int tab) {
        // 导航页顶部深色、GitHub 顶栏黑色：图标切白色；
        // 主页/博客浅色：图标深色。深色模式一律白色。
        boolean darkTop = dark;
        View decor = getWindow().getDecorView();
        int flags = decor.getSystemUiVisibility();
        if (darkTop) {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        } else {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        }
        decor.setSystemUiVisibility(flags);
    }


    private void injectStatusPad(WebView view) {
        if (statusInsetPx <= 0) return;
        int cssPx = Math.round(statusInsetPx
                / getResources().getDisplayMetrics().density);
        int tab = -1;
        for (int i = 0; i < TAB_COUNT; i++) {
            if (webViews[i] == view) tab = i;
        }
        String css;
        if (tab == 2) {
            // 导航页是 iframe 内嵌：内边距加在 iframe 上，
            // 顶部条用导航同款背景图填充，不露白
            css = "body{padding-top:0 !important}"
                    + "iframe{padding-top:" + cssPx + "px !important;"
                    + "box-sizing:border-box !important;"
                    + "background:#242c3a !important}";
        } else if (tab == 4) {
            // GitHub 页：内边距加在顶栏上，顶栏背景填满状态栏区
            css = "body{padding-top:0 !important}"
                    + ".Header,header{padding-top:" + cssPx + "px !important}";
        } else {
            css = "body{padding-top:" + cssPx + "px !important}";
        }
        String js = "(function(){var s=document.getElementById('ruike-pad');"
                + "if(!s){s=document.createElement('style');s.id='ruike-pad';"
                + "document.head.appendChild(s);}"
                + "s.textContent='" + css + "';})()";
        view.evaluateJavascript(js, null);
    }

    private void applyForceDark(WebView view) {
        boolean on = settingsPrefs().getBoolean("force_dark", false);
        String js = on
                ? "document.documentElement.style.filter='invert(1) hue-rotate(180deg)';"
                + "document.querySelectorAll('img,video').forEach("
                + "e=>e.style.filter='invert(1) hue-rotate(180deg)')"
                : "document.documentElement.style.filter='';"
                + "document.querySelectorAll('img,video').forEach("
                + "e=>e.style.filter='')";
        view.evaluateJavascript(js, null);
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void handleGeolocationRequest(String origin,
            GeolocationPermissions.Callback callback) {
        // 只给自己的站点精准定位，其他网页一律拒绝
        String host = origin == null ? "" : Uri.parse(origin).getHost();
        boolean own = host != null && (host.equals("ruikekj.top")
                || host.endsWith(".ruikekj.top"));
        if (!own) {
            callback.invoke(origin, false, false);
            return;
        }
        if (hasLocationPermission()) {
            callback.invoke(origin, true, false);
            return;
        }
        pendingGeoOrigin = origin;
        pendingGeoCallback = callback;
        requestPermissions(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION},
                LOCATION_REQUEST);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions,
                grantResults);
        if (requestCode != LOCATION_REQUEST) return;
        boolean granted = hasLocationPermission();
        if (pendingGeoCallback != null) {
            pendingGeoCallback.invoke(pendingGeoOrigin, granted, false);
            pendingGeoCallback = null;
            pendingGeoOrigin = null;
        }
        Toast.makeText(this, granted
                ? "位置权限已允许，刷新主页看精准位置"
                : "未允许位置权限，主页将用 IP 定位",
                Toast.LENGTH_SHORT).show();
        if (granted && webViews[0] != null) webViews[0].reload();
    }

    private void requestLocationPermission() {
        if (hasLocationPermission()) {
            Toast.makeText(this, "位置权限已允许", Toast.LENGTH_SHORT).show();
            return;
        }
        pendingGeoCallback = null;
        pendingGeoOrigin = null;
        requestPermissions(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION},
                LOCATION_REQUEST);
    }

    private void showSettings() {
        SharedPreferences prefs = settingsPrefs();
        int zoom = prefs.getInt("text_zoom", 100);
        String zoomLabel = zoom <= 85 ? "小" : zoom <= 100 ? "标准"
                : zoom <= 115 ? "大" : "特大";
        String[] items = {
                "字体大小：" + zoomLabel + "（点按切换）",
                "无图模式（省流量）：" + (prefs.getBoolean("no_image", false) ? "开" : "关"),
                "强制夜间模式：" + (prefs.getBoolean("force_dark", false) ? "开" : "关"),
                "博客新文章通知：" + (prefs.getBoolean("notify_enabled", true) ? "开" : "关"),
                "清除网页缓存",
                "添加桌面小组件",
                "位置权限（主页精准定位）：" + (hasLocationPermission() ? "已允许" : "未允许，点按申请"),
                "检查更新",
                "关于你睿来啦 v1.10.5"};
        showListSheet("设置", items,
                new String[]{"A", "▦", "☾", "♪", "✕", "▣", "◎", "↻", "♥"},
                which -> {
                    switch (which) {
                        case 0: {
                            int[] levels = {85, 100, 115, 130};
                            int next = levels[0];
                            for (int i = 0; i < levels.length; i++) {
                                if (levels[i] == zoom) {
                                    next = levels[(i + 1) % levels.length];
                                }
                            }
                            prefs.edit().putInt("text_zoom", next).apply();
                            for (WebView w : webViews) if (w != null) applyReadingSettings(w.getSettings());
                            showSettings();
                            break;
                        }
                        case 1:
                            prefs.edit().putBoolean("no_image",
                                    !prefs.getBoolean("no_image", false)).apply();
                            for (WebView w : webViews) if (w != null) applyReadingSettings(w.getSettings());
                            reloadTab(currentTab);
                            showSettings();
                            break;
                        case 2:
                            prefs.edit().putBoolean("force_dark",
                                    !prefs.getBoolean("force_dark", false)).apply();
                            if (webViews[currentTab] != null) applyForceDark(webViews[currentTab]);
                            showSettings();
                            break;
                        case 3:
                            prefs.edit().putBoolean("notify_enabled",
                                    !prefs.getBoolean("notify_enabled", true)).apply();
                            showSettings();
                            break;
                        case 4:
                            for (WebView w : webViews) if (w != null) w.clearCache(true);
                            Toast.makeText(this, "缓存已清除", Toast.LENGTH_SHORT).show();
                            break;
                        case 5:
                            pinWidget();
                            break;
                        case 6:
                            requestLocationPermission();
                            break;
                        case 7:
                            checkForUpdate(true);
                            break;
                        default:
                            showActionSheet("你睿来啦 v1.10.5",
                                    "主页 / 博客 / 导航 / 工具 / 更新五合一\n"
                                            + "生命不息，折腾不止",
                                    new String[]{"好"}, 0, w -> { });
                            break;
                    }
                }, null);
    }

    private void pinWidget() {
        if (android.os.Build.VERSION.SDK_INT < 26) {
            Toast.makeText(this, "长按桌面空白处，在小组件里添加「你睿来啦」",
                    Toast.LENGTH_LONG).show();
            return;
        }
        android.appwidget.AppWidgetManager manager =
                android.appwidget.AppWidgetManager.getInstance(this);
        android.content.ComponentName provider =
                new android.content.ComponentName(this, BlogWidget.class);
        if (manager.isRequestPinAppWidgetSupported()) {
            manager.requestPinAppWidget(provider, null, null);
        } else {
            Toast.makeText(this, "长按桌面空白处，在小组件里添加「你睿来啦」",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void recordHistory(WebView view) {
        String url = view.getUrl();
        if (url == null || !url.startsWith("http")) return;
        String title = view.getTitle() != null ? view.getTitle() : url;
        SharedPreferences prefs = getSharedPreferences("history", MODE_PRIVATE);
        String old = prefs.getString("entries", "");
        StringBuilder sb = new StringBuilder(title + "\n" + url);
        int count = 1;
        if (!old.isEmpty()) {
            for (String entry : old.split("\n\n")) {
                if (count >= 50) break;
                if (!entry.endsWith("\n" + url)) {
                    sb.append("\n\n").append(entry);
                    count++;
                }
            }
        }
        prefs.edit().putString("entries", sb.toString()).apply();
    }

    private void showHistory() {
        SharedPreferences prefs = getSharedPreferences("history", MODE_PRIVATE);
        String raw = prefs.getString("entries", "");
        if (raw.isEmpty()) {
            Toast.makeText(this, "还没有浏览历史", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] entries = raw.split("\n\n");
        String[] titles = new String[entries.length];
        for (int i = 0; i < entries.length; i++) {
            titles[i] = entries[i].split("\n", 2)[0];
        }
        String[] withClear = new String[titles.length + 1];
        System.arraycopy(titles, 0, withClear, 0, titles.length);
        withClear[titles.length] = "清空浏览历史";
        showListSheet("浏览历史", withClear, null, which -> {
            if (which == titles.length) {
                prefs.edit().remove("entries").apply();
                Toast.makeText(this, "历史已清空", Toast.LENGTH_SHORT).show();
                return;
            }
            String[] parts = entries[which].split("\n", 2);
            if (parts.length == 2) {
                openSavedUrl(parts[1]);
            }
        }, null);
    }

    private void findInPage(WebView view) {
        showInputSheet("页内查找", "输入要查找的文字", "查找", keyword -> {
            if (keyword.isEmpty()) return;
            view.setFindListener((active, total, done) -> {
                if (done) {
                    Toast.makeText(this, total == 0
                            ? "没找到「" + keyword + "」"
                            : "共 " + total + " 处",
                            Toast.LENGTH_SHORT).show();
                }
            });
            view.findAllAsync(keyword);
            // 下一个/上一个点了不关抽屉，可连续跳；关闭才清高亮
            showActionSheet("查找：" + keyword, null,
                    new String[]{"下一个", "上一个", "关闭"}, 0b011, which -> {
                        if (which == 0) view.findNext(true);
                        else if (which == 1) view.findNext(false);
                        else view.clearMatches();
                    });
        });
    }


    /** 打开收藏/历史：博客文章走原生阅读，其余走网页标签，绝不加载到隐藏的博客 WebView */
    private void openSavedUrl(String url) {
        if (blogNativeView.openUrl(url)) {
            selectTab(1);
            return;
        }
        int tab = currentTab == 0 ? 0 : 0;
        selectTab(tab);
        loaded[tab] = true;
        loadFresh(webViews[tab], url);
    }

    private void findInBlog() {
        showInputSheet("页内查找", blogNativeView.isShowingArticle()
                ? "输入要在文章里查找的文字" : "输入关键词筛选文章", "查找",
                keyword -> {
                    if (keyword.isEmpty()) return;
                    if (blogNativeView.isShowingArticle()) {
                        int count = blogNativeView.findInArticle(keyword);
                        Toast.makeText(this, count == 0
                                ? "没找到「" + keyword + "」"
                                : "共 " + count + " 处，已跳到第一处",
                                Toast.LENGTH_SHORT).show();
                    } else {
                        blogNativeView.search(keyword);
                    }
                });
    }

    private void searchBlog() {
        showInputSheet("搜索博客", "输入关键词搜索博客文章", "搜索", keyword -> {
            selectTab(1);
            blogNativeView.search(keyword);
        });
    }

    private void readAloudText(String rawText) {
        if (tts != null && tts.isSpeaking()) {
            tts.stop();
            Toast.makeText(this, "已停止朗读", Toast.LENGTH_SHORT).show();
            return;
        }
        String text = rawText == null ? "" : rawText.trim();
        if (text.length() > 3000) text = text.substring(0, 3000);
        if (text.isEmpty()) {
            Toast.makeText(this, "这一页没有可朗读的文字",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final String speak = text;
        if (tts == null) {
            tts = new TextToSpeech(this, status -> {
                ttsReady = status == TextToSpeech.SUCCESS;
                if (ttsReady) {
                    tts.setLanguage(Locale.CHINA);
                    tts.speak(speak, TextToSpeech.QUEUE_FLUSH, null, "page");
                } else {
                    Toast.makeText(this, "手机没有可用的语音引擎",
                            Toast.LENGTH_SHORT).show();
                }
            });
        } else if (ttsReady) {
            tts.speak(speak, TextToSpeech.QUEUE_FLUSH, null, "page");
        }
        Toast.makeText(this, "开始朗读，再点一次朗读可停止",
                Toast.LENGTH_SHORT).show();
    }

    private void readAloud(WebView view) {
        if (tts != null && tts.isSpeaking()) {
            tts.stop();
            Toast.makeText(this, "已停止朗读", Toast.LENGTH_SHORT).show();
            return;
        }
        view.evaluateJavascript(
                "document.body ? document.body.innerText.slice(0,3000) : ''",
                value -> {
                    String text = value == null ? "" : value
                            .replaceAll("^\"|\"$", "")
                            .replace("\\n", "。")
                            .replace("\\\"", "\"")
                            .trim();
                    if (text.isEmpty()) {
                        Toast.makeText(this, "这一页没有可朗读的文字",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (tts == null) {
                        tts = new TextToSpeech(this, status -> {
                            ttsReady = status == TextToSpeech.SUCCESS;
                            if (ttsReady) {
                                tts.setLanguage(Locale.CHINA);
                                tts.speak(text, TextToSpeech.QUEUE_FLUSH,
                                        null, "page");
                            } else {
                                Toast.makeText(this, "手机没有可用的语音引擎",
                                        Toast.LENGTH_SHORT).show();
                            }
                        });
                    } else if (ttsReady) {
                        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "page");
                    }
                    Toast.makeText(this, "开始朗读，再点一次朗读可停止",
                            Toast.LENGTH_SHORT).show();
                });
    }

    @SuppressWarnings("deprecation")
    private void screenshotShare(View view, String description) {
        try {
            Bitmap bitmap = Bitmap.createBitmap(view.getWidth(),
                    view.getHeight(), Bitmap.Config.ARGB_8888);
            view.draw(new Canvas(bitmap));
            String path = MediaStore.Images.Media.insertImage(
                    getContentResolver(), bitmap,
                    "你睿来啦截图", description);
            if (path == null) throw new Exception("save failed");
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("image/*");
            intent.putExtra(Intent.EXTRA_STREAM, Uri.parse(path));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "分享截图"));
        } catch (Exception e) {
            Toast.makeText(this, "截图失败", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- 博客新文章后台检查 ----------

    private void scheduleBlogWatch() {
        try {
            JobScheduler scheduler =
                    (JobScheduler) getSystemService(Context.JOB_SCHEDULER_SERVICE);
            JobInfo job = new JobInfo.Builder(42,
                    new ComponentName(this, BlogCheckJobService.class))
                    .setPeriodic(6 * 60 * 60 * 1000L)
                    .setPersisted(true)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build();
            scheduler.schedule(job);
        } catch (Exception ignored) {
        }
    }

    // ---------- 下载与安装 ----------

    private void startDownload(String url, String userAgent,
                               String contentDisposition, String mimeType) {
        try {
            String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
            DownloadManager.Request request =
                    new DownloadManager.Request(Uri.parse(url));
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null) request.addRequestHeader("Cookie", cookie);
            if (userAgent != null) request.addRequestHeader("User-Agent", userAgent);
            request.setTitle(fileName);
            request.setMimeType(mimeType);
            request.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS, fileName);
            DownloadManager manager =
                    (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            long id = manager.enqueue(request);
            pendingDownloads.put(id, fileName);
            Toast.makeText(this, "开始下载：" + fileName, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (ActivityNotFoundException ignored) {
                Toast.makeText(this, "这个文件暂时下载不了", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void installApk(Uri uri) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "下载完成，请到下载文件夹里点开安装",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void switchTabBySwipe(int direction, View source) {
        int next = currentTab + direction;
        if (next < 0 || next >= TAB_COUNT) return;
        source.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        selectTab(next);
        if (loaded[next] || next == 1 || next == 2 || next == 4) reloadTab(next);
    }

    private void hideKeyboard() {
        View focused = getCurrentFocus();
        if (focused != null) focused.clearFocus();
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager)
                        getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(
                    getWindow().getDecorView().getWindowToken(), 0);
        }
    }

    private void selectTab(int index) {
        currentTab = index;
        progressBar.setVisibility(View.INVISIBLE); // 别把上个标签的加载条带过来
        pullIndicator.setVisibility(View.GONE);
        hideKeyboard(); // 搜索框/网页输入框的键盘别带到别的标签
        applyStatusIcons(index);
        errorOverlay.setVisibility(View.GONE);
        for (int i = 0; i < TAB_COUNT; i++) {
            boolean selected = i == index;
            boolean nativeBlog = i == 1 || i == 2 || i == 3 || i == 4;
            if (webViews[i] != null) {
                webViews[i].setVisibility(selected && !nativeBlog
                        ? View.VISIBLE : View.GONE);
            }
            if (selected) {
                View shown = i == 1 ? blogNativeView : i == 2 ? navNativeView : i == 3 ? imageToolView : i == 4 ? updateNativeView : webViews[i];
                shown.setAlpha(0f);
                shown.setTranslationY(dp(14));
                shown.animate().alpha(1f).translationY(0f)
                        .setDuration(220).start();
            }
            if (webViews[i] != null) {
                if (selected) webViews[i].onResume();
                else webViews[i].onPause();
            }
            tabLabels[i].setTextColor(selected ? colorAccent : colorMuted);
            tabLabels[i].setTypeface(selected
                    ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tabIcons[i].setColor(selected ? colorAccent : colorMuted);
            GradientDrawable pillBg = new GradientDrawable();
            pillBg.setCornerRadius(dp(22));
            pillBg.setColor(selected
                    ? Color.argb(38, Color.red(colorAccent),
                            Color.green(colorAccent), Color.blue(colorAccent))
                    : Color.TRANSPARENT);
            tabPills[i].setBackground(pillBg);
        }
        blogNativeView.setVisibility(index == 1
                ? View.VISIBLE : View.GONE);
        navNativeView.setVisibility(index == 2
                ? View.VISIBLE : View.GONE);
        imageToolView.setVisibility(index == 3
                ? View.VISIBLE : View.GONE);
        updateNativeView.setVisibility(index == 4
                ? View.VISIBLE : View.GONE);
        if (index == 4 && !loaded[4]) {
            loaded[4] = true;
            updateNativeView.refresh();
        }
        if (!loaded[index] && index != 1 && index != 2 && index != 3 && index != 4) {
            loaded[index] = true;
            loadFresh(webViews[index], URLS[index]);
        }
    }

    @Override
    public void onBackPressed() {
        if (currentTab == 1
                && blogNativeView.handleBack()) {
            return;
        }
        if (currentTab == 2 && navNativeView.handleBack()) {
            return;
        }
        WebView current = webViews[currentTab];
        if (errorOverlay.getVisibility() == View.VISIBLE) {
            errorOverlay.setVisibility(View.GONE);
            if (current != null && current.canGoBack()) {
                current.goBack();
                return;
            }
        }
        if (current != null && current.canGoBack()) {
            current.goBack();
        } else if (currentTab != 0) {
            selectTab(0);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 3001) {
            if (resultCode == RESULT_OK && data != null) {
                java.util.List<Uri> uris = new java.util.ArrayList<>();
                if (data.getClipData() != null) {
                    for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                        uris.add(data.getClipData().getItemAt(i).getUri());
                    }
                } else if (data.getData() != null) {
                    uris.add(data.getData());
                }
                if (!uris.isEmpty()) imageToolView.addImages(uris);
            }
            return;
        }
        if (requestCode != FILE_CHOOSER_REQUEST || filePathCallback == null) return;

        Uri[] results = null;
        if (resultCode == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                List<Uri> uris = new ArrayList<>();
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    uris.add(data.getClipData().getItemAt(i).getUri());
                }
                results = uris.toArray(new Uri[0]);
            } else if (data.getData() != null) {
                results = new Uri[]{data.getData()};
            }
        }
        filePathCallback.onReceiveValue(results);
        filePathCallback = null;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (webViews[currentTab] != null) webViews[currentTab].onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webViews[currentTab] != null) webViews[currentTab].onResume();
        checkForUpdate(false);
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        try {
            unregisterReceiver(downloadReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        for (WebView webView : webViews) {
            if (webView != null) webView.destroy();
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** 底部标签线条图标：主页 / 文章 / 指南针 / 更新箭头。 */
    private static class TabIconView extends View {
        private final int type;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        TabIconView(Context context, int type) {
            super(context);
            this.type = type;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        void setColor(int color) {
            paint.setColor(color);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float u = Math.min(w, h) / 24f;
            paint.setStrokeWidth(1.9f * u);
            Path path = new Path();
            if (type == 0) { // 主页：房子
                path.moveTo(4 * u, 11 * u);
                path.lineTo(12 * u, 4 * u);
                path.lineTo(20 * u, 11 * u);
                path.moveTo(6.5f * u, 9.5f * u);
                path.lineTo(6.5f * u, 20 * u);
                path.lineTo(17.5f * u, 20 * u);
                path.lineTo(17.5f * u, 9.5f * u);
                path.moveTo(10 * u, 20 * u);
                path.lineTo(10 * u, 14.5f * u);
                path.lineTo(14 * u, 14.5f * u);
                path.lineTo(14 * u, 20 * u);
                canvas.drawPath(path, paint);
            } else if (type == 1) { // 博客：文章
                canvas.drawRoundRect(new RectF(5 * u, 3.5f * u, 19 * u, 20.5f * u),
                        2.5f * u, 2.5f * u, paint);
                path.moveTo(8.5f * u, 8.5f * u);
                path.lineTo(15.5f * u, 8.5f * u);
                path.moveTo(8.5f * u, 12.5f * u);
                path.lineTo(15.5f * u, 12.5f * u);
                path.moveTo(8.5f * u, 16.5f * u);
                path.lineTo(12.5f * u, 16.5f * u);
                canvas.drawPath(path, paint);
            } else if (type == 2) { // 导航：指南针
                canvas.drawCircle(12 * u, 12 * u, 8.5f * u, paint);
                path.moveTo(15.5f * u, 8.5f * u);
                path.lineTo(13.2f * u, 13.2f * u);
                path.lineTo(8.5f * u, 15.5f * u);
                path.lineTo(10.8f * u, 10.8f * u);
                path.close();
                canvas.drawPath(path, paint);
            } else if (type == 3) { // 工具：图片
                canvas.drawRoundRect(new RectF(3.5f * u, 5 * u, 20.5f * u, 19 * u),
                        2.5f * u, 2.5f * u, paint);
                canvas.drawCircle(8.5f * u, 10 * u, 1.8f * u, paint);
                path.moveTo(4 * u, 17.5f * u);
                path.lineTo(9.5f * u, 12.5f * u);
                path.lineTo(13 * u, 15.5f * u);
                path.lineTo(15.5f * u, 13.5f * u);
                path.lineTo(20 * u, 17.5f * u);
                canvas.drawPath(path, paint);
            } else { // 更新：下载箭头
                path.moveTo(12 * u, 4 * u);
                path.lineTo(12 * u, 15 * u);
                path.moveTo(7 * u, 10.5f * u);
                path.lineTo(12 * u, 15.5f * u);
                path.lineTo(17 * u, 10.5f * u);
                path.moveTo(4.5f * u, 19.5f * u);
                path.lineTo(19.5f * u, 19.5f * u);
                canvas.drawPath(path, paint);
            }
        }
    }
}
