package top.ruikekj.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.RemoteViews;

/** 桌面小组件：显示博客最新文章，点开直达博客。 */
public class BlogWidget extends AppWidgetProvider {

    private void push(Context context, AppWidgetManager manager, int[] ids,
                      String title, String url) {
        for (int id : ids) {
            RemoteViews views = new RemoteViews(
                    context.getPackageName(), R.layout.widget_blog);
            views.setTextViewText(R.id.widget_title,
                    title != null ? title : "点开看看博客");
            Intent intent = new Intent(context, MainActivity.class);
            intent.putExtra("tab", 1);
            if (url != null) intent.putExtra("url", url);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pending = PendingIntent.getActivity(
                    context, id, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            views.setOnClickPendingIntent(R.id.widget_root, pending);
            manager.updateAppWidget(id, views);
        }
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        SharedPreferences prefs =
                context.getSharedPreferences("widget", Context.MODE_PRIVATE);
        // 先用上次的标题立刻刷新一遍，保证小组件一添加就能点
        push(context, manager, ids,
                prefs.getString("title", null), prefs.getString("url", null));
        // goAsync 保活：onUpdate 返回后进程不会在拉 RSS 中途被系统杀掉
        PendingResult result = goAsync();
        new Thread(() -> {
            try {
                String[] latest = BlogCheckJobService.fetchLatestPost();
                if (latest != null) {
                    prefs.edit().putString("title", latest[0])
                            .putString("url", latest[1]).apply();
                    push(context, manager, ids, latest[0], latest[1]);
                }
                // 拉取失败保留已有标题，不覆盖
            } finally {
                result.finish();
            }
        }).start();
    }
}
