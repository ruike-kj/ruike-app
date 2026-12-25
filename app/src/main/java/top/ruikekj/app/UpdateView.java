package top.ruikekj.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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

/**
 * 原生更新页：直接读 GitHub Releases 接口列版本，不套网页。
 */
public class UpdateView extends ScrollView {

    public interface Downloader {
        void download(String url);
    }

    private static final String API =
            "https://api.github.com/repos/ruike-kj/ruike-app/releases?per_page=20";

    private final Downloader downloader;
    private final String currentVersion;
    private int topInset;
    private boolean loading;
    private boolean loadedOnce;

    private final boolean dark;
    private final int colorBg;
    private final int colorCard;
    private final int colorText;
    private final int colorMuted;
    private final int colorAccent = 0xFFFF8A3D;

    private LinearLayout root;
    private LinearLayout listBox;
    private ProgressBar progress;
    private TextView statusView;

    public UpdateView(Context context, String currentVersion,
                      Downloader downloader) {
        super(context);
        this.currentVersion = currentVersion;
        this.downloader = downloader;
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
        // 先用缓存秒开，再后台刷新
        String cached = prefs().getString("releases_json", "");
        if (!cached.isEmpty()) render(cached);
    }

    private SharedPreferences prefs() {
        return getContext().getSharedPreferences("update_native",
                Context.MODE_PRIVATE);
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

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(radiusDp));
        bg.setColor(color);
        return bg;
    }

    public void setTopInset(int inset) {
        if (inset == topInset) return;
        topInset = inset;
        build();
        String cached = prefs().getString("releases_json", "");
        if (!cached.isEmpty()) render(cached);
    }

    public void scrollTop() {
        smoothScrollTo(0, 0);
    }

    private void build() {
        removeAllViews();
        root = new LinearLayout(getContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), topInset + dp(14), dp(18), dp(110));
        addView(root, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(text("更新", 22, colorText, true));
        TextView sub = text("当前版本 v" + currentVersion
                + " · 点下载后会自动弹出安装", 13, colorMuted, false);
        sub.setPadding(0, dp(4), 0, dp(14));
        root.addView(sub);

        TextView refresh = text("↻ 刷新版本列表", 15, Color.WHITE, true);
        refresh.setGravity(Gravity.CENTER);
        refresh.setBackground(rounded(colorAccent, 16));
        refresh.setPadding(0, dp(14), 0, dp(14));
        refresh.setOnClickListener(v -> refresh());
        root.addView(refresh);

        progress = new ProgressBar(getContext());
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams prp =
                new LinearLayout.LayoutParams(dp(40), dp(40));
        prp.gravity = Gravity.CENTER_HORIZONTAL;
        prp.topMargin = dp(16);
        root.addView(progress, prp);

        statusView = text("", 13, colorMuted, false);
        statusView.setPadding(0, dp(14), 0, dp(2));
        root.addView(statusView);

        listBox = new LinearLayout(getContext());
        listBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(listBox);
    }

    public void refresh() {
        if (loading) return;
        loading = true;
        if (progress != null) progress.setVisibility(View.VISIBLE);
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(API).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                conn.setRequestProperty("User-Agent", "RuikeApp");
                conn.setRequestProperty("Accept",
                        "application/vnd.github+json");
                StringBuilder body = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(),
                                StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        body.append(line);
                    }
                }
                String json = body.toString();
                prefs().edit().putString("releases_json", json).apply();
                post(() -> {
                    loading = false;
                    loadedOnce = true;
                    if (progress != null) progress.setVisibility(View.GONE);
                    render(json);
                });
            } catch (Exception e) {
                post(() -> {
                    loading = false;
                    if (progress != null) progress.setVisibility(View.GONE);
                    if (listBox != null && listBox.getChildCount() == 0) {
                        statusView.setText("版本列表没拉到，检查一下网络再点刷新。");
                    } else {
                        Toast.makeText(getContext(),
                                "刷新失败，显示的是上次的列表",
                                Toast.LENGTH_SHORT).show();
                    }
                });
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private void render(String json) {
        if (listBox == null) return;
        try {
            JSONArray releases = new JSONArray(json);
            listBox.removeAllViews();
            statusView.setText(releases.length() == 0
                    ? "还没有发布记录。" : "共 " + releases.length() + " 个版本");
            for (int i = 0; i < releases.length(); i++) {
                JSONObject r = releases.getJSONObject(i);
                if (r.optBoolean("draft")) continue;
                listBox.addView(releaseCard(r, i == 0));
            }
        } catch (Exception e) {
            statusView.setText("版本列表解析失败，点刷新重试。");
        }
    }

    private View releaseCard(JSONObject r, boolean latest) throws Exception {
        String tag = r.optString("tag_name", "");
        String version = tag.startsWith("v") ? tag.substring(1) : tag;
        String name = r.optString("name", tag);
        String date = r.optString("published_at", "");
        if (date.length() >= 10) date = date.substring(0, 10);
        String body = cleanBody(r.optString("body", ""));
        String apkUrl = null;
        long apkSize = 0;
        JSONArray assets = r.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                String url = a.optString("browser_download_url", "");
                if (url.endsWith(".apk")) {
                    apkUrl = url;
                    apkSize = a.optLong("size");
                    break;
                }
            }
        }

        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(colorCard, 16));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        card.setLayoutParams(lp);

        LinearLayout head = new LinearLayout(getContext());
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(name.isEmpty() ? tag : name, 16, colorText, true);
        head.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String badge = version.equals(currentVersion) ? "当前版本"
                : latest ? "最新版" : "";
        if (!badge.isEmpty()) {
            TextView b = text(badge, 12, Color.WHITE, true);
            b.setBackground(rounded(colorAccent, 999));
            b.setPadding(dp(10), dp(4), dp(10), dp(4));
            head.addView(b);
        }
        card.addView(head);

        String meta = tag + (date.isEmpty() ? "" : " · " + date)
                + (apkSize > 0 ? " · " + Math.max(1, apkSize / 1024) + " KB" : "");
        TextView metaView = text(meta, 12, colorMuted, false);
        metaView.setPadding(0, dp(4), 0, 0);
        card.addView(metaView);

        if (!body.isEmpty()) {
            TextView bodyView = text(body, 14, colorText, false);
            bodyView.setLineSpacing(0, 1.35f);
            bodyView.setPadding(0, dp(10), 0, 0);
            card.addView(bodyView);
        }

        if (apkUrl != null && !version.equals(currentVersion)) {
            final String url = apkUrl;
            TextView download = text("下载安装包", 15, Color.WHITE, true);
            download.setGravity(Gravity.CENTER);
            download.setBackground(rounded(colorAccent, 14));
            download.setPadding(0, dp(12), 0, dp(12));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = dp(12);
            download.setOnClickListener(v -> downloader.download(url));
            card.addView(download, dlp);
        }
        return card;
    }

    private String cleanBody(String body) {
        if (body == null) return "";
        String s = body.replace("\r\n", "\n").trim();
        // 去掉 markdown 标记，保留可读文本
        s = s.replaceAll("(?m)^#{1,6}\\s*", "");
        s = s.replaceAll("\\*\\*([^*]+)\\*\\*", "$1");
        s = s.replaceAll("(?m)^[-*]\\s+", "· ");
        s = s.replaceAll("\\[([^\\]]+)\\]\\([^)]+\\)", "$1");
        if (s.length() > 600) s = s.substring(0, 600) + "…";
        return s;
    }
}
