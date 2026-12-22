package top.ruikekj.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** 桌面小组件：显示博客最新文章，点开直达博客。 */
public class BlogWidget extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        new Thread(() -> {
            String[] latest = BlogCheckJobService.fetchLatestPost();
            for (int id : ids) {
                RemoteViews views = new RemoteViews(
                        context.getPackageName(), R.layout.widget_blog);
                views.setTextViewText(R.id.widget_title,
                        latest != null ? latest[0] : "点开看看博客");
                Intent intent = new Intent(context, MainActivity.class);
                intent.putExtra("tab", 1);
                if (latest != null) intent.putExtra("url", latest[1]);
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                PendingIntent pending = PendingIntent.getActivity(
                        context, id, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT
                                | PendingIntent.FLAG_IMMUTABLE);
                views.setOnClickPendingIntent(R.id.widget_root, pending);
                manager.updateAppWidget(id, views);
            }
        }).start();
    }
}
