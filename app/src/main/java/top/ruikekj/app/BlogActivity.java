package top.ruikekj.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;

/** 独立承载原生博客阅读视图（菜单入口备用）。 */
public class BlogActivity extends Activity {

    private BlogReaderView reader;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        reader = new BlogReaderView(this, false, new BlogReaderView.Listener() {
            @Override
            public void onWebVersion(String url) {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                        url != null ? url : "https://blog.ruikekj.top/")));
            }

            @Override
            public void onExit() {
                finish();
            }
        });
        setContentView(reader);
    }

    @Override
    public void onBackPressed() {
        if (reader == null || !reader.handleBack()) {
            super.onBackPressed();
        }
    }
}
