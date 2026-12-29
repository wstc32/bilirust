package org.bili.rust.ui;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.widget.ScrollView;

/**
 * ScrollView that suppresses framework focus-driven auto-scroll so a single
 * cancellable {@link MotionHelper#animateVerticalScroll} animator owns
 * scrolling without fighting an internal OverScroller.
 */
public class NoAutoScrollSv extends ScrollView {
    public NoAutoScrollSv(Context context) {
        super(context);
    }

    public NoAutoScrollSv(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public NoAutoScrollSv(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
        return 0;
    }
}
