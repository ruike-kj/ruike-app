package top.ruikekj.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 后台定时查博客 RSS，有新文章时弹通知。 */
public class BlogCheckJobService extends JobService {

    static final String FEED_URL = "https://blog.ruikekj.top/feed/";
    static final String PREFS = "blog_watch";
    static final String KEY_LAST_LINK = "last_post_link";
    private static final String CHANNEL_ID = "blog_new_post";

    @Override
    public boolean onStartJob(JobParameters params) {
        if (!getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getBoolean("notify_enabled", true)) {
            jobFinished(params, false);
            return false;
        }
        new Thread(() -> {
            try {
                String[] latest = fetchLatestPost();
                if (latest != null) {
                    SharedPreferences prefs =
                            getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                    String last = prefs.getString(KEY_LAST_LINK, null);
                    if (last != null && !last.equals(latest[1])) {
                        notifyNewPost(latest[0], latest[1]);
                    }
                    prefs.edit().putString(KEY_LAST_LINK, latest[1]).apply();
                }
            } catch (Exception ignored) {
            }
            jobFinished(params, false);
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }

    /** 返回 {标题, 链接}，失败返回 null。 */
    static String[] fetchLatestPost() {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(FEED_URL).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent", "RuikeApp");
            StringBuilder body = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null
                        && body.length() < 200000) {
                    body.append(line).append('\n');
                }
            }
            String xml = body.toString();
            int itemStart = xml.indexOf("<item>");
            if (itemStart < 0) return null;
            String item = xml.substring(itemStart);
            String title = extract(item, "title");
            String link = extract(item, "link");
            if (title == null || link == null) return null;
            return new String[]{title.trim(), link.trim()};
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String extract(String xml, String tag) {
        Matcher m = Pattern.compile(
                "<" + tag + ">(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</" + tag + ">",
                Pattern.DOTALL).matcher(xml);
        return m.find() ? m.group(1) : null;
    }

    private void notifyNewPost(String title, String link) {
        NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "博客新文章", NotificationManager.IMPORTANCE_DEFAULT);
            manager.createNotificationChannel(channel);
        }
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra("tab", 1);
        intent.putExtra("url", link);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        Notification notification = builder
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("博客有新文章")
                .setContentText(title)
                .setStyle(new Notification.BigTextStyle().bigText(title))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build();
        manager.notify(1001, notification);
    }
}
