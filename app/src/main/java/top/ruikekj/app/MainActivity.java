package top.ruikekj.app;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import android.webkit.DownloadListener;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 你睿来啦 — 个人主页 / 博客 / 导航 / 更新四合一安卓壳。
 * 内容实时从服务器加载，App 本身不依赖任何第三方浏览器。
 */
public class MainActivity extends Activity {

    private static final String[] TITLES = {"主页", "博客", "导航", "更新"};
    private static final String[] URLS = {
            "https://ruikekj.top/",
            "https://blog.ruikekj.top/",
            "https://links.ruikekj.top/",
            "https://github.com/ruike-kj/ruike-app/releases/latest"
    };
    private static final int TAB_COUNT = TITLES.length;
    private static final int FILE_CHOOSER_REQUEST = 1001;

    private final WebView[] webViews = new WebView[TAB_COUNT];
    private final boolean[] loaded = new boolean[TAB_COUNT];
    private final TextView[] tabLabels = new TextView[TAB_COUNT];
    private final View[] tabIndicators = new View[TAB_COUNT];

    private int currentTab = 0;
    private ProgressBar progressBar;
    private LinearLayout errorOverlay;
    private ValueCallback<Uri[]> filePathCallback;
    private final Map<Long, String> pendingDownloads = new HashMap<>();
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
    private final int colorAccent = Color.parseColor("#FF8A3D");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        dark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        colorBg = Color.parseColor(dark ? "#0B0E14" : "#FFFFFF");
        colorBar = Color.parseColor(dark ? "#11161F" : "#F7F8FA");
        colorText = Color.parseColor(dark ? "#F2F4F8" : "#161A22");
        colorMuted = Color.parseColor(dark ? "#98A2B3" : "#5F6B7A");

        getWindow().setStatusBarColor(colorBg);
        getWindow().setNavigationBarColor(colorBar);
        if (!dark) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }

        CookieManager.getInstance().setAcceptCookie(true);
        IntentFilter downloadFilter =
                new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(downloadReceiver, downloadFilter, RECEIVER_EXPORTED);
        } else {
            registerReceiver(downloadReceiver, downloadFilter);
        }

        setContentView(buildLayout());
        selectTab(tabFromIntent(getIntent()));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        selectTab(tabFromIntent(intent));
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
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(colorBg);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        progressBar.setVisibility(View.INVISIBLE);
        root.addView(progressBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        FrameLayout content = new FrameLayout(this);
        for (int i = 0; i < TAB_COUNT; i++) {
            webViews[i] = createWebView(i);
            webViews[i].setVisibility(i == 0 ? View.VISIBLE : View.GONE);
            content.addView(webViews[i], new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        errorOverlay = buildErrorOverlay();
        content.addView(errorOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor(dark ? "#232A36" : "#E4E8EF"));
        root.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        root.addView(buildTabBar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));
        return root;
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
            webViews[currentTab].reload();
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
        bar.setBackgroundColor(colorBar);

        for (int i = 0; i < TAB_COUNT; i++) {
            final int index = i;
            LinearLayout tab = new LinearLayout(this);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER);
            tab.setClickable(true);
            tab.setFocusable(true);

            TextView label = new TextView(this);
            label.setText(TITLES[i]);
            label.setTextSize(15);
            label.setGravity(Gravity.CENTER);
            tabLabels[i] = label;
            tab.addView(label, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            View indicator = new View(this);
            tabIndicators[i] = indicator;
            LinearLayout.LayoutParams indParams = new LinearLayout.LayoutParams(dp(28), dp(3));
            indParams.topMargin = dp(5);
            tab.addView(indicator, indParams);

            tab.setOnClickListener(v -> {
                boolean wasCurrent = index == currentTab;
                boolean wasLoaded = loaded[index];
                selectTab(index);
                if (wasLoaded) {
                    // 点标签刷新当前页（停留在正在看的页面，不跳回首页）
                    errorOverlay.setVisibility(View.GONE);
                    webViews[index].reload();
                    if (wasCurrent) {
                        Toast.makeText(this, "正在刷新" + TITLES[index],
                                Toast.LENGTH_SHORT).show();
                    }
                }
            });
            tab.setOnLongClickListener(v -> {
                selectTab(index);
                webViews[index].loadUrl(URLS[index]);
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

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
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
        settings.setUserAgentString(settings.getUserAgentString() + " RuikeApp/1.0.2");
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
                    return false; // 所有网页都在 App 内打开，不跳浏览器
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
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request.isForMainFrame() && index == currentTab) {
                    progressBar.setVisibility(View.INVISIBLE);
                    errorOverlay.setVisibility(View.VISIBLE);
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
                // target=_blank 的链接也留在当前标签里打开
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

        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent,
                                        String contentDisposition, String mimeType,
                                        long contentLength) {
                startDownload(url, userAgent, contentDisposition, mimeType);
            }
        });

        return webView;
    }

    /** App 内下载（带登录 Cookie，私有仓库的 Release 附件也能下），APK 下完直接弹安装。 */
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

    private void selectTab(int index) {
        currentTab = index;
        errorOverlay.setVisibility(View.GONE);
        for (int i = 0; i < TAB_COUNT; i++) {
            boolean selected = i == index;
            webViews[i].setVisibility(selected ? View.VISIBLE : View.GONE);
            if (selected) {
                webViews[i].onResume();
            } else {
                webViews[i].onPause();
            }
            tabLabels[i].setTextColor(selected ? colorText : colorMuted);
            tabLabels[i].setTypeface(selected
                    ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tabIndicators[i].setBackgroundColor(selected
                    ? colorAccent : Color.TRANSPARENT);
        }
        if (!loaded[index]) {
            loaded[index] = true;
            webViews[index].loadUrl(URLS[index]);
        }
    }

    @Override
    public void onBackPressed() {
        WebView current = webViews[currentTab];
        if (errorOverlay.getVisibility() == View.VISIBLE) {
            errorOverlay.setVisibility(View.GONE);
            if (current.canGoBack()) {
                current.goBack();
                return;
            }
        }
        if (current.canGoBack()) {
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
        webViews[currentTab].onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onResume() {
        super.onResume();
        webViews[currentTab].onResume();
    }

    @Override
    protected void onDestroy() {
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
}
