package top.ruikekj.app;

import android.content.Intent;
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
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.method.LinkMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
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
 * 原生博客阅读视图：数据走博客 RSS 全文，
 * 列表和阅读界面全部原生绘制，不经过 WebView。
 * 可嵌入主界面博客标签，也可由 BlogActivity 独立承载。
 */
public class BlogReaderView extends FrameLayout {

    public interface Listener {
        void onWebVersion(String url);
        void onExit();
    }

    private final boolean embedded;
    private final Listener listener;
    private int topInset;
    private String filter = "";

    private static final String FEED_URL = "https://blog.ruikekj.top/feed/";

    private boolean dark;
    private int colorBg;
    private int colorCard;
    private int colorText;
    private int colorMuted;
    private final int colorAccent = 0xFFFF8A3D;

    private FrameLayout root;
    private LinearLayout listBox;
    private ScrollView scrollView;
    private ProgressBar progress;
    private final List<Post> posts = new ArrayList<>();
    private boolean showingArticle;
    private Post currentPost;
    private TextView articleContent;

    private static class Post {
        String title;
        String link;
        String date;
        String category;
        String summary;
        String contentHtml;
        String cover = "";
    }

    public BlogReaderView(android.content.Context context,
                          boolean embedded, Listener listener) {
        super(context);
        this.embedded = embedded;
        this.listener = listener;
        dark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        colorBg = dark ? 0xFF121212 : 0xFFF6F6F8;
        colorCard = dark ? 0xFF1E1E22 : Color.WHITE;
        colorText = dark ? 0xFFF2F2F2 : 0xFF1A1A1A;
        colorMuted = dark ? 0xFF9A9AA3 : 0xFF7A7A82;

        root = this;
        setBackgroundColor(colorBg);
        showList();

        // 先用缓存秒开，再后台刷新
        String cached = getContext().getSharedPreferences("blog_reader", android.content.Context.MODE_PRIVATE)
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
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout header(String title, boolean backToList) {
        LinearLayout bar = new LinearLayout(getContext());
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(10), dp(16), dp(10));

        if (!embedded || backToList) {
            TextView back = text("‹", 30, colorAccent, false);
            back.setPadding(dp(10), 0, dp(10), dp(4));
            back.setOnClickListener(v -> {
                if (backToList) showList();
                else if (listener != null) listener.onExit();
            });
            bar.addView(back);
        } else {
            TextView spacer = text("", 19, colorText, true);
            spacer.setPadding(dp(10), 0, 0, 0);
            bar.addView(spacer);
        }

        TextView titleView = text(title, 19, colorText, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(titleView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return bar;
    }

    /** 渐变头图区：站名 + 副标题 + 刷新药丸 */
    private LinearLayout heroHeader() {
        LinearLayout hero = new LinearLayout(getContext());
        hero.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFFFF8A3D, 0xFFFF5E7A, 0xFF8B5CF6});
        g.setCornerRadii(new float[]{0, 0, 0, 0,
                dp(28), dp(28), dp(28), dp(28)});
        hero.setBackground(g);
        hero.setPadding(dp(22), topInset + dp(18), dp(22), dp(22));

        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text("你睿来啦", 26, Color.WHITE, true);
        row.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView refresh = text("↻ 刷新", 13, Color.WHITE, true);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(999));
        pill.setColor(0x33FFFFFF);
        pill.setStroke(dp(1), 0x66FFFFFF);
        refresh.setBackground(pill);
        refresh.setPadding(dp(14), dp(7), dp(14), dp(7));
        refresh.setOnClickListener(v -> loadFeed(true));
        row.addView(refresh);
        hero.addView(row);

        TextView sub = text("生命不息，折腾不止 · 博客", 14, 0xE6FFFFFF, false);
        sub.setPadding(0, dp(6), 0, 0);
        hero.addView(sub);
        return hero;
    }

    private TextView chip(String label) {
        TextView c = text(label, 11, colorAccent, true);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(999));
        bg.setColor(dark ? 0x33FF8A3D : 0x1AFF8A3D);
        c.setBackground(bg);
        c.setPadding(dp(10), dp(4), dp(10), dp(4));
        return c;
    }

    private void loadCover(ImageView view, String url) {
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(url).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                Bitmap bitmap;
                try (InputStream in = conn.getInputStream()) {
                    bitmap = BitmapFactory.decodeStream(in);
                }
                if (bitmap != null) {
                    post(() -> view.setImageBitmap(bitmap));
                }
            } catch (Exception ignored) {
            }
        }).start();
    }

    private void showList() {
        showingArticle = false;
        currentPost = null;
        articleContent = null;
        root.removeAllViews();

        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);

        column.addView(heroHeader());

        ScrollView scroll = new ScrollView(getContext());
        scrollView = scroll;
        listBox = new LinearLayout(getContext());
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(dp(16), dp(16), dp(16), embedded ? dp(110) : dp(28));
        scroll.addView(listBox);
        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(column);

        progress = new ProgressBar(getContext());
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(dp(44), dp(44));
        pp.gravity = Gravity.CENTER;
        root.addView(progress, pp);
        progress.setVisibility(posts.isEmpty() ? View.VISIBLE : View.GONE);

        renderCards();
    }

    /** 回到博客首页：清搜索、回文章列表顶部并刷新 */
    public void goHome() {
        filter = "";
        showList();
        loadFeed(true);
    }

    public void scrollTop() {
        if (scrollView != null) scrollView.smoothScrollTo(0, 0);
    }

    public void search(String keyword) {
        filter = keyword == null ? "" : keyword.trim();
        showList();
    }

    private void renderCards() {
        if (listBox == null || showingArticle) return;
        listBox.removeAllViews();
        int shown = 0;
        for (Post post : posts) {
            if (!filter.isEmpty()
                    && !post.title.contains(filter)
                    && !post.summary.contains(filter)
                    && !post.category.contains(filter)) {
                continue;
            }
            shown++;
            LinearLayout card = new LinearLayout(getContext());
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(24));
            bg.setColor(colorCard);
            card.setBackground(bg);
            card.setPadding(dp(18), dp(16), dp(18), dp(18));
            card.setElevation(dp(3));
            card.setClipToOutline(true);

            if (!post.cover.isEmpty()) {
                ImageView cover = new ImageView(getContext());
                cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
                GradientDrawable ph = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{0xFFFFB37A, 0xFFFF8FA3});
                cover.setBackground(ph);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(168));
                clp.setMargins(-dp(18), -dp(16), -dp(18), dp(14));
                card.addView(cover, clp);
                loadCover(cover, post.cover);
            }

            LinearLayout metaRow = new LinearLayout(getContext());
            metaRow.setOrientation(LinearLayout.HORIZONTAL);
            metaRow.setGravity(Gravity.CENTER_VERTICAL);
            if (!post.category.isEmpty()) metaRow.addView(chip(post.category));
            TextView date = text(post.date, 12, colorMuted, false);
            date.setPadding(dp(10), 0, 0, 0);
            metaRow.addView(date);
            card.addView(metaRow);

            TextView title = text(post.title, 19, colorText, true);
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
            lp.bottomMargin = dp(18);
            listBox.addView(card, lp);
        }
        if (shown == 0 && !posts.isEmpty()) {
            TextView empty = text("没有找到含「" + filter + "」的文章",
                    15, colorMuted, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(40), 0, 0);
            listBox.addView(empty);
        }
    }

    private void showArticle(Post post) {
        showingArticle = true;
        currentPost = post;
        root.removeAllViews();

        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = header("博客", true);
        column.addView(bar);

        ScrollView scroll = new ScrollView(getContext());
        scrollView = scroll;
        LinearLayout body = new LinearLayout(getContext());
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(6), dp(20), embedded ? dp(120) : dp(40));

        if (!post.cover.isEmpty()) {
            ImageView cover = new ImageView(getContext());
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable ph = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFFFFB37A, 0xFFFF8FA3});
            ph.setCornerRadius(dp(20));
            cover.setBackground(ph);
            cover.setClipToOutline(true);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(200));
            clp.bottomMargin = dp(18);
            body.addView(cover, clp);
            loadCover(cover, post.cover);
        }
        TextView title = text(post.title, 26, colorText, true);
        title.setLineSpacing(0, 1.3f);
        body.addView(title);

        TextView meta = text(post.date
                + (post.category.isEmpty() ? "" : " · " + post.category)
                + " · Ruike", 13, colorMuted, false);
        meta.setPadding(0, dp(10), 0, dp(16));
        body.addView(meta);

        TextView content = text("", 16, colorText, false);
        articleContent = content;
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
                    post(() -> {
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
                conn.setRequestProperty("User-Agent", "RuikeApp/1.6.0");
                StringBuilder sb = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(),
                                StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line);
                }
                String xml = sb.toString();
                getContext().getSharedPreferences("blog_reader", android.content.Context.MODE_PRIVATE)
                        .edit().putString("feed", xml).apply();
                post(() -> {
                    if (progress != null) progress.setVisibility(View.GONE);
                    parseAndRender(xml);
                });
            } catch (Exception e) {
                post(() -> {
                    if (progress != null) progress.setVisibility(View.GONE);
                    if (posts.isEmpty()) {
                        Toast.makeText(getContext(), "博客加载失败，检查网络后点刷新",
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
            Matcher img = Pattern.compile("<img[^>]+src=\"([^\"]+)\"")
                    .matcher(post.contentHtml);
            if (img.find()) post.cover = img.group(1);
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


    public boolean isShowingArticle() {
        return showingArticle && currentPost != null;
    }

    public String currentTitle() {
        return isShowingArticle() ? currentPost.title : "博客";
    }

    public String currentUrl() {
        return isShowingArticle() && currentPost.link != null
                && !currentPost.link.isEmpty()
                ? currentPost.link : "https://blog.ruikekj.top/";
    }

    public String currentText() {
        if (!isShowingArticle()) {
            StringBuilder sb = new StringBuilder("博客");
            for (Post post : posts) {
                sb.append("。").append(post.title);
                if (!post.summary.isEmpty()) sb.append("。").append(post.summary);
            }
            return sb.toString();
        }
        return currentPost.title + "。" + clean(currentPost.contentHtml);
    }

    /** 收藏/历史里是博客文章链接时，在原生阅读里打开 */
    public boolean openUrl(String url) {
        if (url == null) return false;
        String target = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        for (Post post : posts) {
            String link = post.link == null ? "" : post.link;
            String normalized = link.endsWith("/")
                    ? link.substring(0, link.length() - 1) : link;
            if (target.equals(normalized)) {
                showArticle(post);
                return true;
            }
        }
        return false;
    }

    /** 文章页内查找：高亮全部命中并滚到第一处，返回命中数 */
    public int findInArticle(String keyword) {
        if (!isShowingArticle() || articleContent == null
                || keyword == null || keyword.isEmpty()) return 0;
        CharSequence text = articleContent.getText();
        SpannableString spanned = new SpannableString(text);
        String plain = text.toString();
        int count = 0;
        int first = -1;
        int from = 0;
        while (true) {
            int at = plain.indexOf(keyword, from);
            if (at < 0) break;
            if (first < 0) first = at;
            spanned.setSpan(new BackgroundColorSpan(0xFFFFD54F), at,
                    at + keyword.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            count++;
            from = at + keyword.length();
        }
        articleContent.setText(spanned);
        if (first >= 0 && scrollView != null) {
            final int offset = first;
            articleContent.post(() -> {
                if (articleContent.getLayout() == null) return;
                int line = articleContent.getLayout().getLineForOffset(offset);
                int y = articleContent.getLayout().getLineTop(line)
                        + articleContent.getTop();
                scrollView.smoothScrollTo(0, Math.max(0, y - dp(80)));
            });
        }
        return count;
    }

    public void setTopInset(int px) {
        topInset = px;
        setPadding(0, px, 0, 0);
    }

    public void refresh() {
        loadFeed(true);
    }

    public boolean handleBack() {
        if (showingArticle) {
            showList();
            return true;
        }
        return false;
    }
}
