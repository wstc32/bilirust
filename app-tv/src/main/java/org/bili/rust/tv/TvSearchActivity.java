package org.bili.rust.tv;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

/** Placeholder replaced by the full remote-driven search screen in stage 2. */
public final class TvSearchActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView tv = new TextView(this);
        tv.setText("搜索");
        setContentView(tv);
    }
}
