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
 * 嵌入主界面博客标签。
 */
public class BlogReaderView extends FrameLayout {

    public interface Listener {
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

    private void showList() {
        showingArticle = false;
        currentPost = null;
        articleContent = null;
        root.removeAllViews();

        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = header(embedded ? "博客" : "博客 · 原生阅读", false);
        TextView refresh = text("刷新", 15, colorAccent, false);
        refresh.setPadding(dp(10), dp(6), dp(2), dp(6));
        refresh.setOnClickListener(v -> loadFeed(true));
        bar.addView(refresh);
        column.addView(bar);

        ScrollView scroll = new ScrollView(getContext());
        scrollView = scroll;
        listBox = new LinearLayout(getContext());
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(dp(16), dp(4), dp(16), embedded ? dp(110) : dp(28));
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

    /** 点博客标签时清掉搜索过滤回完整列表；正在读文章则不动。 */
    public void clearSearch() {
        if (showingArticle || filter.isEmpty()) return;
        filter = "";
        renderCards();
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

        TextView title = text(post.title, 24, colorText, true);
        title.setLineSpacing(0, 1.3f);
        body.addView(title);

        TextView meta = text(post.date
                + (post.category.isEmpty() ? "" : " · " + post.category)
                + " · Ruike", 13, colorMuted, false);
        meta.setPadding(0, dp(10), 0, dp(16));
        body.addView(meta);

        articleBlocks.clear();
        articleContent = null;
        renderArticleBlocks(body, post.contentHtml);

        scroll.addView(body);
        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(column);
    }

    private final java.util.List<TextView> articleBlocks = new ArrayList<>();
    // 只留最近 12 张，防长文章把内存吃满
    private final java.util.Map<String, Bitmap> bitmapCache =
            new java.util.LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        java.util.Map.Entry<String, Bitmap> eldest) {
                    return size() > 12;
                }
            };

    /** Html.fromHtml 不认的标签先转成它认的：列表加圆点、表格拆行、引用缩进。 */
    private String normalizeHtml(String html) {
        String h = html;
        h = h.replaceAll("(?is)<li[^>]*>", "<br>• ");
        h = h.replaceAll("(?is)</li>", "");
        h = h.replaceAll("(?is)</?(ul|ol)[^>]*>", "<br>");
        h = h.replaceAll("(?is)<tr[^>]*>", "<br>");
        h = h.replaceAll("(?is)</t[dh]>", "　");
        h = h.replaceAll("(?is)</?t(able|head|body|h|d|r)[^>]*>", "");
        h = h.replaceAll("(?is)<blockquote[^>]*>", "<br><i>「");
        h = h.replaceAll("(?is)</blockquote>", "」</i><br>");
        h = h.replaceAll("(?is)<hr[^>]*>", "<br>———<br>");
        h = h.replaceAll("(?is)<pre[^>]*>", "<br><tt>");
        h = h.replaceAll("(?is)</pre>", "</tt><br>");
        h = h.replaceAll("(?is)<h1[^>]*>", "<h2>");
        h = h.replaceAll("(?is)</h1>", "</h2>");
        return h;
    }

    /** 分块排版：文字是文字块、图片是图片块，间距可控，不再撑出大空白。 */
    private void renderArticleBlocks(LinearLayout body, String rawHtml) {
        String html = normalizeHtml(rawHtml);
        Matcher imgs = Pattern.compile(
                "(?is)<img[^>]*src=[\"']([^\"']+)[\"'][^>]*>").matcher(html);
        int pos = 0;
        while (imgs.find()) {
            addTextBlock(body, html.substring(pos, imgs.start()));
            addImageBlock(body, imgs.group(1));
            pos = imgs.end();
        }
        addTextBlock(body, html.substring(pos));
    }

    private void addTextBlock(LinearLayout body, String html) {
        String trimmed = html.replaceAll("(?is)^(<br>|</?p[^>]*>|\\s)+", "")
                .replaceAll("(?is)(<br>|</?p[^>]*>|\\s)+$", "");
        if (trimmed.replaceAll("<[^>]+>", "").trim().isEmpty()) return;
        TextView block = text("", 16, colorText, false);
        block.setLineSpacing(0, 1.65f);
        block.setMovementMethod(LinkMovementMethod.getInstance());
        block.setLinkTextColor(colorAccent);
        block.setText(Html.fromHtml(trimmed, Html.FROM_HTML_MODE_LEGACY));
        articleBlocks.add(block);
        if (articleContent == null) articleContent = block;
        body.addView(block);
    }

    private String resolveImageUrl(String source) {
        String url = source.replace("&amp;", "&").trim();
        if (url.startsWith("//")) return "https:" + url;
        if (url.startsWith("/")) return "https://blog.ruikekj.top" + url;
        if (url.startsWith("http://blog.ruikekj.top")) {
            return "https://" + url.substring("http://".length());
        }
        return url;
    }

    private void addImageBlock(LinearLayout body, String rawSource) {
        String source = resolveImageUrl(rawSource);
        android.widget.ImageView image = new android.widget.ImageView(getContext());
        image.setAdjustViewBounds(true);
        image.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(160));
        lp.topMargin = dp(12);
        lp.bottomMargin = dp(12);
        body.addView(image, lp);
        Bitmap cached = bitmapCache.get(source);
        if (cached != null) {
            showBitmap(image, cached);
            return;
        }
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(source).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("User-Agent", "RuikeApp/1.10.5");
                byte[] bytes;
                try (InputStream in = conn.getInputStream();
                     java.io.ByteArrayOutputStream out =
                             new java.io.ByteArrayOutputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    bytes = out.toByteArray();
                }
                // 按显示尺寸采样解码，原图再大也不全尺寸进内存
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                int sample = 1;
                while (Math.max(bounds.outWidth, bounds.outHeight) / sample
                        > 1024) sample *= 2;
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                Bitmap bitmap = BitmapFactory.decodeByteArray(
                        bytes, 0, bytes.length, opts);
                if (bitmap == null) {
                    post(() -> image.setVisibility(View.GONE));
                    return;
                }
                post(() -> {
                    bitmapCache.put(source, bitmap);
                    showBitmap(image, bitmap);
                });
            } catch (Exception ignored) {
                // 加载失败收起占位，不留大空白
                post(() -> image.setVisibility(View.GONE));
            }
        }).start();
    }

    private void showBitmap(android.widget.ImageView image, Bitmap bitmap) {
        int maxWidth = getResources().getDisplayMetrics().widthPixels - dp(40);
        int width = Math.min(maxWidth, dp(340));
        int height = bitmap.getHeight() * width / Math.max(1, bitmap.getWidth());
        if (height > dp(300)) {
            width = width * dp(300) / height;
            height = dp(300);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height);
        lp.topMargin = dp(12);
        lp.bottomMargin = dp(12);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        image.setLayoutParams(lp);
        image.setImageBitmap(bitmap);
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
                conn.setRequestProperty("User-Agent", "RuikeApp/1.10.5");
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
            if (!post.title.isEmpty()) parsed.add(post);
        }
        if (!parsed.isEmpty()) {
            posts.clear();
            posts.addAll(parsed);
            if (pendingOpenUrl != null) {
                String pending = pendingOpenUrl;
                pendingOpenUrl = null;
                if (openUrl(pending)) return;
            }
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
    private String pendingOpenUrl;

    /** feed 还没加载完时先记下，加载完自动打开。 */
    public void openUrlWhenReady(String url) {
        if (!openUrl(url)) pendingOpenUrl = url;
    }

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
        if (!isShowingArticle() || keyword == null || keyword.isEmpty()) return 0;
        int count = 0;
        TextView firstBlock = null;
        int firstOffset = -1;
        for (TextView block : articleBlocks) {
            CharSequence text = block.getText();
            String plain = text.toString();
            if (!plain.contains(keyword)) continue;
            SpannableString spanned = new SpannableString(text);
            int from = 0;
            while (true) {
                int at = plain.indexOf(keyword, from);
                if (at < 0) break;
                if (firstBlock == null) {
                    firstBlock = block;
                    firstOffset = at;
                }
                spanned.setSpan(new BackgroundColorSpan(0xFFFFD54F), at,
                        at + keyword.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                count++;
                from = at + keyword.length();
            }
            block.setText(spanned);
        }
        if (firstBlock != null && scrollView != null) {
            final TextView target = firstBlock;
            final int offset = firstOffset;
            target.post(() -> {
                if (target.getLayout() == null) return;
                int line = target.getLayout().getLineForOffset(offset);
                int y = target.getLayout().getLineTop(line) + target.getTop();
                // target 在 body 里，body 在 scroll 里，补一层偏移
                if (target.getParent() instanceof View) {
                    y += ((View) target.getParent()).getTop();
                }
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
