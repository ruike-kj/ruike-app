package top.ruikekj.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Html;
import android.text.method.LinkMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 原生博客阅读页（原型）：数据走博客 RSS 全文，
 * 列表和阅读界面全部原生绘制，不经过 WebView。
 */
public class BlogActivity extends Activity {

    private static final String FEED_URL = "https://blog.ruikekj.top/feed/";

    private boolean dark;
    private int colorBg;
    private int colorCard;
    private int colorText;
    private int colorMuted;
    private final int colorAccent = 0xFFFF8A3D;

    private FrameLayout root;
    private LinearLayout listBox;
    private ProgressBar progress;
    private final List<Post> posts = new ArrayList<>();
    private boolean showingArticle;

    private static class Post {
        String title;
        String link;
        String date;
        String category;
        String summary;
        String contentHtml;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        colorBg = dark ? 0xFF121212 : 0xFFF6F6F8;
        colorCard = dark ? 0xFF1E1E22 : Color.WHITE;
        colorText = dark ? 0xFFF2F2F2 : 0xFF1A1A1A;
        colorMuted = dark ? 0xFF9A9AA3 : 0xFF7A7A82;

        getWindow().setStatusBarColor(colorBg);
        getWindow().setNavigationBarColor(colorBg);
        if (!dark) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                            | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }

        root = new FrameLayout(this);
        root.setBackgroundColor(colorBg);
        setContentView(root);
        showList();

        // 先用缓存秒开，再后台刷新
        String cached = getSharedPreferences("blog_reader", MODE_PRIVATE)
                .getString("feed", null);
        if (cached != null) {
            parseAndRender(cached);
        }
        loadFeed(cached == null);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout header(String title, boolean backToList) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(10), dp(16), dp(10));

        TextView back = text("‹", 30, colorAccent, false);
        back.setPadding(dp(10), 0, dp(10), dp(4));
        back.setOnClickListener(v -> {
            if (backToList) showList();
            else finish();
        });
        bar.addView(back);

        TextView titleView = text(title, 19, colorText, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(titleView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return bar;
    }

    private void showList() {
        showingArticle = false;
        root.removeAllViews();

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = header("博客 · 原生阅读", false);
        TextView refresh = text("刷新", 15, colorAccent, false);
        refresh.setPadding(dp(10), dp(6), dp(2), dp(6));
        refresh.setOnClickListener(v -> loadFeed(true));
        bar.addView(refresh);
        column.addView(bar);

        ScrollView scroll = new ScrollView(this);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(dp(16), dp(4), dp(16), dp(28));
        scroll.addView(listBox);
        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(column);

        progress = new ProgressBar(this);
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(dp(44), dp(44));
        pp.gravity = Gravity.CENTER;
        root.addView(progress, pp);
        progress.setVisibility(posts.isEmpty() ? View.VISIBLE : View.GONE);

        renderCards();
    }

    private void renderCards() {
        if (listBox == null || showingArticle) return;
        listBox.removeAllViews();
        for (Post post : posts) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(18));
            bg.setColor(colorCard);
            card.setBackground(bg);
            card.setPadding(dp(18), dp(16), dp(18), dp(16));
            card.setElevation(dp(1));

            TextView meta = text(post.date
                    + (post.category.isEmpty() ? "" : " · " + post.category),
                    12, colorAccent, true);
            card.addView(meta);

            TextView title = text(post.title, 18, colorText, true);
            title.setLineSpacing(0, 1.25f);
            title.setPadding(0, dp(6), 0, 0);
            card.addView(title);

            if (!post.summary.isEmpty()) {
                TextView summary = text(post.summary, 14, colorMuted, false);
                summary.setMaxLines(3);
                summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
                summary.setLineSpacing(0, 1.35f);
                summary.setPadding(0, dp(8), 0, 0);
                card.addView(summary);
            }

            card.setOnClickListener(v -> showArticle(post));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(14);
            listBox.addView(card, lp);
        }
    }

    private void showArticle(Post post) {
        showingArticle = true;
        root.removeAllViews();

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = header("博客", true);
        TextView web = text("网页版", 15, colorAccent, false);
        web.setPadding(dp(10), dp(6), dp(2), dp(6));
        web.setOnClickListener(v -> startActivity(
                new Intent(Intent.ACTION_VIEW, Uri.parse(post.link))));
        bar.addView(web);
        column.addView(bar);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(6), dp(20), dp(40));

        TextView title = text(post.title, 24, colorText, true);
        title.setLineSpacing(0, 1.3f);
        body.addView(title);

        TextView meta = text(post.date
                + (post.category.isEmpty() ? "" : " · " + post.category)
                + " · Ruike", 13, colorMuted, false);
        meta.setPadding(0, dp(10), 0, dp(16));
        body.addView(meta);

        TextView content = text("", 16, colorText, false);
        content.setLineSpacing(0, 1.65f);
        content.setMovementMethod(LinkMovementMethod.getInstance());
        content.setLinkTextColor(colorAccent);
        body.addView(content);
        setHtmlWithImages(content, post.contentHtml);

        scroll.addView(body);
        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(column);
    }

    private void setHtmlWithImages(TextView view, String html) {
        Html.ImageGetter getter = source -> {
            BitmapDrawable placeholder = new BitmapDrawable(
                    getResources(), Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888));
            placeholder.setBounds(0, 0, dp(320), dp(180));
            new Thread(() -> {
                try {
                    HttpURLConnection conn = (HttpURLConnection)
                            new URL(source).openConnection();
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(15000);
                    Bitmap bitmap;
                    try (InputStream in = conn.getInputStream()) {
                        bitmap = BitmapFactory.decodeStream(in);
                    }
                    if (bitmap == null) return;
                    int width = Math.min(dp(340),
                            getResources().getDisplayMetrics().widthPixels - dp(40));
                    int height = bitmap.getHeight() * width / bitmap.getWidth();
                    Bitmap scaled = Bitmap.createScaledBitmap(
                            bitmap, width, height, true);
                    runOnUiThread(() -> {
                        placeholder.setBounds(0, 0, width, height);
                        // 换图后重排一次
                        view.setText(Html.fromHtml(html,
                                Html.FROM_HTML_MODE_LEGACY,
                                src -> {
                                    if (src.equals(source)) {
                                        BitmapDrawable d = new BitmapDrawable(
                                                getResources(), scaled);
                                        d.setBounds(0, 0, width, height);
                                        return d;
                                    }
                                    return placeholder;
                                }, null));
                    });
                } catch (Exception ignored) {
                }
            }).start();
            return placeholder;
        };
        view.setText(Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY, getter, null));
    }

    private void loadFeed(boolean showProgress) {
        if (showProgress && progress != null) {
            progress.setVisibility(View.VISIBLE);
        }
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(FEED_URL).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("User-Agent", "RuikeApp/1.3.1");
                StringBuilder sb = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(),
                                StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line);
                }
                String xml = sb.toString();
                getSharedPreferences("blog_reader", MODE_PRIVATE)
                        .edit().putString("feed", xml).apply();
                runOnUiThread(() -> {
                    if (progress != null) progress.setVisibility(View.GONE);
                    parseAndRender(xml);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (progress != null) progress.setVisibility(View.GONE);
                    if (posts.isEmpty()) {
                        Toast.makeText(this, "博客加载失败，检查网络后点刷新",
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        }).start();
    }

    private void parseAndRender(String xml) {
        List<Post> parsed = new ArrayList<>();
        Matcher items = Pattern.compile("<item>(.*?)</item>",
                Pattern.DOTALL).matcher(xml);
        while (items.find()) {
            String item = items.group(1);
            Post post = new Post();
            post.title = clean(tag(item, "title"));
            post.link = clean(tag(item, "link"));
            post.date = formatDate(tag(item, "pubDate"));
            post.category = clean(tag(item, "category"));
            post.summary = clean(tag(item, "description"));
            String content = tag(item, "content:encoded");
            post.contentHtml = content.isEmpty()
                    ? "<p>" + post.summary + "</p>" : unwrapCdata(content);
            if (!post.title.isEmpty()) parsed.add(post);
        }
        if (!parsed.isEmpty()) {
            posts.clear();
            posts.addAll(parsed);
            renderCards();
        }
    }

    private String tag(String xml, String name) {
        Matcher m = Pattern.compile("<" + Pattern.quote(name)
                + "(?:\\s[^>]*)?>(.*?)</" + Pattern.quote(name) + ">",
                Pattern.DOTALL).matcher(xml);
        return m.find() ? m.group(1).trim() : "";
    }

    private String unwrapCdata(String s) {
        return s.replace("<![CDATA[", "").replace("]]>", "").trim();
    }

    private String clean(String s) {
        return unwrapCdata(s)
                .replaceAll("<[^>]+>", "")
                .replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#039;", "'").trim();
    }

    private String formatDate(String pubDate) {
        try {
            SimpleDateFormat in = new SimpleDateFormat(
                    "EEE, dd MMM yyyy HH:mm:ss Z", Locale.US);
            Date date = in.parse(pubDate.trim());
            return new SimpleDateFormat("yyyy年M月d日", Locale.CHINA)
                    .format(date);
        } catch (Exception e) {
            return "";
        }
    }

    @Override
    public void onBackPressed() {
        if (showingArticle) {
            showList();
        } else {
            super.onBackPressed();
        }
    }
}
